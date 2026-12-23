package cricket.player.auction.data.remote

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import cricket.player.auction.BuildConfig
import cricket.player.auction.data.local.DatabaseSchema
import cricket.player.auction.data.local.LocalDatabaseManager
import cricket.player.auction.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ParsedTournamentData(
    val tournament: Tournament?,
    val teams: List<Team>,
    val players: List<Player>,
    val matches: List<Match>,
    val ballRecords: List<BallRecord>,
    val bids: List<Bid>
)

class FirebaseCricketRepository(
    private val context: Context,
    private val dbManager: LocalDatabaseManager
) {

    private val databaseUrl = "https://cricket-auction-app-24750-default-rtdb.firebaseio.com"
    private val database: FirebaseDatabase by lazy {
        val instance = FirebaseDatabase.getInstance(databaseUrl)
        try {
            instance.setPersistenceEnabled(true)
        } catch (_: Exception) {
            // Persistence may already be initialized
        }
        instance
    }
    private val rootRef: DatabaseReference by lazy {
        database.reference.child("v2")
    }
    private val scope = CoroutineScope(Dispatchers.IO)

    private var activeListener: ValueEventListener? = null
    private var activeRef: DatabaseReference? = null

    // Master Mode Listener State (only active when explicitly called from hidden help card)
    private var isMasterAdminActive = false
    private var masterTourneysRef: DatabaseReference? = null
    private var masterTourneysListener: ValueEventListener? = null

    // Per-tournament listeners (scoped strictly to tournaments owned/joined on this device)
    private val deviceTourneyListeners = java.util.concurrent.ConcurrentHashMap<String, ValueEventListener>()
    private val deviceTourneyDataMap = java.util.concurrent.ConcurrentHashMap<String, ParsedTournamentData>()

    val deviceId: String by lazy {
        try {
            val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
                "android_$androidId"
            } else {
                getPersistentFallbackDeviceId()
            }
        } catch (_: Exception) {
            getPersistentFallbackDeviceId()
        }
    }

    private fun getPersistentFallbackDeviceId(): String {
        val prefs = context.getSharedPreferences("cricket_device_prefs", Context.MODE_PRIVATE)
        var savedId = prefs.getString("device_unique_id", null)
        if (savedId.isNullOrBlank()) {
            savedId = "android_" + UUID.randomUUID().toString().replace("-", "").take(16)
            prefs.edit().putString("device_unique_id", savedId).apply()
        }
        return savedId
    }

    var onSchemaRemoteUpdated: ((DatabaseSchema) -> Unit)? = null
    var onAuctionStateRemoteUpdated: ((tournamentId: String, readyCaptains: Map<String, Boolean>, isBiddingStarted: Boolean) -> Unit)? = null
    var onDeviceTournamentsRemoteUpdated: ((Map<String, String>) -> Unit)? = null

    init {
        ensureAuthAndListen()
    }

    private fun ensureAuthAndListen() {
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            auth.signInAnonymously().addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    attachRealtimeListener()
                } else {
                    attachRealtimeListener()
                }
            }
        } else {
            attachRealtimeListener()
        }
    }

    fun getActiveUserUid(): String {
        return FirebaseAuth.getInstance().currentUser?.uid ?: "default_user"
    }

    fun registerDeviceInfo() {
        scope.launch {
            try {
                val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                val deviceInfo = mapOf(
                    "deviceId" to deviceId,
                    "platform" to "Android",
                    "manufacturer" to Build.MANUFACTURER,
                    "model" to Build.MODEL,
                    "androidVersion" to Build.VERSION.RELEASE,
                    "sdkInt" to Build.VERSION.SDK_INT,
                    "appVersion" to BuildConfig.VERSION_NAME,
                    "lastSeenTimestamp" to System.currentTimeMillis(),
                    "lastSeenDate" to dateFormat.format(Date())
                )
                rootRef.child("devices").child(deviceId).updateChildren(deviceInfo)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    @Synchronized
    fun attachRealtimeListener() {
        if (activeListener != null) return

        registerDeviceInfo()

        // 1. Listen ONLY to this device's claimed/created tournaments
        val deviceTourneysRef = rootRef.child("devices").child(deviceId).child("myTournaments")
        activeRef = deviceTourneysRef

        val deviceListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val map = mutableMapOf<String, String>()
                val remoteIds = mutableSetOf<String>()
                for (child in snapshot.children) {
                    val tId = child.key ?: continue
                    val role = child.child("role").getValue(String::class.java) ?: "ADMIN"
                    map[tId] = role
                    remoteIds.add(tId)
                }
                onDeviceTournamentsRemoteUpdated?.invoke(map)

                // Manage single tournament listeners strictly for this device's tournaments
                for (tId in remoteIds) {
                    listenToTournament(tId)
                }

                // Remove listeners for tournaments no longer in myTournaments
                val iterator = deviceTourneyListeners.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (entry.key !in remoteIds) {
                        rootRef.child("tournaments").child(entry.key).removeEventListener(entry.value)
                        deviceTourneyDataMap.remove(entry.key)
                        iterator.remove()
                    }
                }

                if (!isMasterAdminActive) {
                    publishDeviceTourneysSchema()
                }
            }

            override fun onCancelled(error: DatabaseError) {
                error.toException().printStackTrace()
            }
        }

        activeListener = deviceListener
        deviceTourneysRef.addValueEventListener(deviceListener)
    }

    @Synchronized
    fun listenToTournament(tId: String) {
        if (tId.isBlank() || tId == "t1" || tId == "tournament_1" || tId.startsWith("demo_")) return
        if (deviceTourneyListeners.containsKey(tId)) return

        val singleRef = rootRef.child("tournaments").child(tId)
        val singleListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                if (!snap.exists()) {
                    deviceTourneyDataMap.remove(tId)
                } else {
                    val parsed = parseTournamentData(snap, tId)
                    if (parsed != null) {
                        deviceTourneyDataMap[tId] = parsed
                    } else {
                        deviceTourneyDataMap.remove(tId)
                    }
                }
                if (!isMasterAdminActive) {
                    publishDeviceTourneysSchema()
                }
            }

            override fun onCancelled(error: DatabaseError) {
                error.toException().printStackTrace()
            }
        }

        deviceTourneyListeners[tId] = singleListener
        singleRef.addValueEventListener(singleListener)
    }

    private fun publishDeviceTourneysSchema() {
        val allData = deviceTourneyDataMap.values.toList()
        val tournamentsList = allData.mapNotNull { it.tournament }
        val teamsList = allData.flatMap { it.teams }
        val playersList = allData.flatMap { it.players }
        val matchesList = allData.flatMap { it.matches }
        val ballRecordsList = allData.flatMap { it.ballRecords }
        val bidsList = allData.flatMap { it.bids }

        if (tournamentsList.isNotEmpty() || teamsList.isNotEmpty() || playersList.isNotEmpty()) {
            val remoteSchema = DatabaseSchema(
                tournaments = tournamentsList,
                teams = teamsList,
                players = playersList,
                matches = matchesList,
                ballRecords = ballRecordsList,
                bids = bidsList,
                captainInvites = emptyList(),
                activeTournamentId = tournamentsList.firstOrNull()?.id ?: ""
            )
            scope.launch {
                onSchemaRemoteUpdated?.invoke(remoteSchema)
            }
        }
    }

    @Synchronized
    fun attachMasterModeListener() {
        isMasterAdminActive = true
        if (masterTourneysListener != null) return

        val tourneysRef = rootRef.child("tournaments")
        masterTourneysRef = tourneysRef

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists() || !snapshot.hasChildren()) {
                    scope.launch {
                        val localSchema = dbManager.loadDatabase().sanitized()
                        val validTourneys = localSchema.tournaments.filter { 
                            !it.isOfflineOnly && !it.id.startsWith("demo_") && it.id != "t1" && it.id != "tournament_1" && !it.name.equals("IPL 2026 Mega Auction", ignoreCase = true)
                        }
                        if (validTourneys.isNotEmpty()) {
                            syncDatabaseToFirebase(localSchema.copy(tournaments = validTourneys))
                        }
                    }
                    return
                }

                val tournamentsList = mutableListOf<Tournament>()
                val teamsList = mutableListOf<Team>()
                val playersList = mutableListOf<Player>()
                val matchesList = mutableListOf<Match>()
                val ballRecordsList = mutableListOf<BallRecord>()
                val bidsList = mutableListOf<Bid>()

                for (tSnap in snapshot.children) {
                    val tId = tSnap.key ?: continue
                    val parsed = parseTournamentData(tSnap, tId) ?: continue
                    parsed.tournament?.let { tournamentsList.add(it) }
                    teamsList.addAll(parsed.teams)
                    playersList.addAll(parsed.players)
                    matchesList.addAll(parsed.matches)
                    ballRecordsList.addAll(parsed.ballRecords)
                    bidsList.addAll(parsed.bids)
                }

                if (tournamentsList.isNotEmpty() || teamsList.isNotEmpty() || playersList.isNotEmpty()) {
                    val remoteSchema = DatabaseSchema(
                        tournaments = tournamentsList,
                        teams = teamsList,
                        players = playersList,
                        matches = matchesList,
                        ballRecords = ballRecordsList,
                        bids = bidsList,
                        captainInvites = emptyList(),
                        activeTournamentId = tournamentsList.firstOrNull()?.id ?: ""
                    )
                    scope.launch {
                        onSchemaRemoteUpdated?.invoke(remoteSchema)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                error.toException().printStackTrace()
            }
        }

        masterTourneysListener = listener
        tourneysRef.addValueEventListener(listener)
    }

    @Synchronized
    fun detachMasterModeListener() {
        isMasterAdminActive = false
        masterTourneysListener?.let { l ->
            masterTourneysRef?.removeEventListener(l)
        }
        masterTourneysListener = null
        masterTourneysRef = null

        // Immediately publish only device tournaments to clear foreign ones from UI
        publishDeviceTourneysSchema()
    }

    fun parseTournamentData(tSnap: DataSnapshot, tId: String): ParsedTournamentData? {
        if (tId == "t1" || tId == "tournament_1" || tId.startsWith("demo_")) return null
        val infoSnap = tSnap.child("info")
        val t = if (infoSnap.exists()) {
            parseTournament(infoSnap, tId)
        } else {
            parseTournament(tSnap, tId)
        }
        if (t == null || t.name.equals("IPL 2026 Mega Auction", ignoreCase = true)) return null

        val teamsList = mutableListOf<Team>()
        for (c in tSnap.child("teams").children) {
            parseTeam(c, tId)?.let { teamsList.add(it) }
        }

        val playersList = mutableListOf<Player>()
        for (c in tSnap.child("players").children) {
            parsePlayer(c, tId)?.let { playersList.add(it) }
        }

        val matchesList = mutableListOf<Match>()
        for (c in tSnap.child("matches").children) {
            parseMatch(c, tId)?.let { matchesList.add(it) }
        }

        val ballRecordsList = mutableListOf<BallRecord>()
        for (c in tSnap.child("ballRecords").children) {
            parseBallRecord(c)?.let { ballRecordsList.add(it) }
        }

        val bidsList = mutableListOf<Bid>()
        for (c in tSnap.child("bids").children) {
            parseBid(c)?.let { bidsList.add(it) }
        }

        val auctionSnap = tSnap.child("auctionState")
        if (auctionSnap.exists()) {
            val readyMap = mutableMapOf<String, Boolean>()
            val readySnap = auctionSnap.child("readyCaptains")
            for (rChild in readySnap.children) {
                val teamK = rChild.key
                val isR = rChild.getValue(Boolean::class.java) ?: false
                if (teamK != null) readyMap[teamK] = isR
            }
            val isStarted = auctionSnap.child("isBiddingStarted").getValue(Boolean::class.java) ?: false
            onAuctionStateRemoteUpdated?.invoke(tId, readyMap, isStarted)
        }

        return ParsedTournamentData(
            tournament = t,
            teams = teamsList,
            players = playersList,
            matches = matchesList,
            ballRecords = ballRecordsList,
            bids = bidsList
        )
    }

    fun syncDatabaseToFirebase(schema: DatabaseSchema) {
        scope.launch {
            try {
                if (schema.tournaments.isEmpty() && schema.teams.isEmpty() && schema.players.isEmpty()) {
                    return@launch
                }

                // Push each tournament as a vertical, expandable object hierarchy
                for (tourney in schema.tournaments) {
                    // Skip offline-only / demo / legacy default tournaments from Firebase Realtime Database
                    if (tourney.isOfflineOnly || 
                        tourney.id.startsWith("demo_") || 
                        tourney.id == "t1" || 
                        tourney.id == "tournament_1" || 
                        tourney.name.equals("IPL 2026 Mega Auction", ignoreCase = true)) continue

                    val tRef = rootRef.child("tournaments").child(tourney.id)

                    // 1. Info node
                    val infoMap = mapOf(
                        "id" to tourney.id,
                        "name" to tourney.name,
                        "adminCode" to tourney.adminCode,
                        "scorerInviteCode" to tourney.scorerInviteCode,
                        "spectatorInviteCode" to tourney.spectatorInviteCode,
                        "defaultPurse" to tourney.defaultPurse,
                        "maxSlots" to tourney.maxSlots,
                        "maxOverseas" to tourney.maxOverseas,
                        "createdAt" to tourney.createdAt,
                        "creatorDeviceId" to if (tourney.creatorDeviceId.isNotBlank()) tourney.creatorDeviceId else deviceId,
                        "teamGroups" to tourney.teamGroups
                    )
                    tRef.child("info").setValue(infoMap)

                    // 2. Teams
                    val tourneyTeams = schema.teams.filter { it.tournamentId == tourney.id }
                    if (tourneyTeams.isNotEmpty()) {
                        val teamsMap = tourneyTeams.associate { team ->
                            team.id to mapOf(
                                "id" to team.id,
                                "tournamentId" to team.tournamentId,
                                "name" to team.name,
                                "shortCode" to team.shortCode,
                                "primaryColorHex" to team.primaryColorHex,
                                "totalPurse" to team.totalPurse,
                                "spentPurse" to team.spentPurse,
                                "inviteCode" to team.inviteCode,
                                "captainEmail" to (team.captainEmail ?: "")
                            )
                        }
                        tRef.child("teams").setValue(teamsMap)
                    } else {
                        tRef.child("teams").removeValue()
                    }

                    // 3. Players
                    val tourneyPlayers = schema.players.filter { it.tournamentId == tourney.id }
                    if (tourneyPlayers.isNotEmpty()) {
                        val playersMap = tourneyPlayers.associate { player ->
                            player.id to mapOf(
                                "id" to player.id,
                                "tournamentId" to player.tournamentId,
                                "name" to player.name,
                                "role" to player.role.name,
                                "country" to player.country,
                                "isOverseas" to player.isOverseas,
                                "basePrice" to player.basePrice,
                                "currentBid" to player.currentBid,
                                "highestBidderTeamId" to (player.highestBidderTeamId ?: ""),
                                "status" to player.status.name,
                                "soldToTeamId" to (player.soldToTeamId ?: ""),
                                "soldPrice" to (player.soldPrice ?: 0.0),
                                "imageUrl" to player.imageUrl,
                                "stats" to player.stats,
                                "setName" to player.setName,
                                "isFixedSet" to player.isFixedSet
                            )
                        }
                        tRef.child("players").setValue(playersMap)
                    } else {
                        tRef.child("players").removeValue()
                    }

                    // 4. Matches
                    val tourneyMatches = schema.matches.filter { it.tournamentId == tourney.id }
                    if (tourneyMatches.isNotEmpty()) {
                        val matchesMap = tourneyMatches.associate { match ->
                            match.id to mapOf(
                                "id" to match.id,
                                "tournamentId" to match.tournamentId,
                                "teamAId" to match.teamAId,
                                "teamBId" to match.teamBId,
                                "totalOvers" to match.totalOvers,
                                "teamARuns" to match.teamARuns,
                                "teamAWickets" to match.teamAWickets,
                                "teamAOversBatted" to match.teamAOversBatted,
                                "teamBRuns" to match.teamBRuns,
                                "teamBWickets" to match.teamBWickets,
                                "teamBOversBatted" to match.teamBOversBatted,
                                "currentInnings" to match.currentInnings,
                                "status" to match.status.name,
                                "winnerTeamId" to (match.winnerTeamId ?: ""),
                                "resultSummary" to match.resultSummary,
                                "isLastPlayerBattingAllowed" to match.isLastPlayerBattingAllowed,
                                "tossWinnerTeamId" to (match.tossWinnerTeamId ?: ""),
                                "electedTo" to (match.tossDecision ?: "BAT"),
                                "matchTag" to match.matchTag,
                                "groupName" to match.groupName
                            )
                        }
                        tRef.child("matches").setValue(matchesMap)

                        // 5. Ball Records
                        val matchIds = tourneyMatches.map { it.id }.toSet()
                        val tourneyBalls = schema.ballRecords.filter { it.matchId in matchIds }
                        if (tourneyBalls.isNotEmpty()) {
                            val ballsMap = tourneyBalls.associate { ball ->
                                ball.id to mapOf(
                                    "id" to ball.id,
                                    "matchId" to ball.matchId,
                                    "innings" to ball.innings,
                                    "overNumber" to ball.overNumber,
                                    "ballNumber" to ball.ballNumber,
                                    "strikerId" to ball.strikerId,
                                    "nonStrikerId" to (ball.nonStrikerId ?: ""),
                                    "bowlerId" to ball.bowlerId,
                                    "runsScored" to ball.runsScored,
                                    "isExtra" to (ball.extraType != ExtraType.NONE),
                                    "extraType" to ball.extraType.name,
                                    "extraRuns" to ball.extraRuns,
                                    "isWicket" to ball.isWicket,
                                    "dismissalType" to (ball.dismissalType?.name ?: ""),
                                    "dismissedPlayerId" to (ball.dismissedPlayerId ?: ""),
                                    "commentary" to ball.commentary,
                                    "timestamp" to ball.timestamp
                                )
                            }
                            tRef.child("ballRecords").setValue(ballsMap)
                        } else {
                            tRef.child("ballRecords").removeValue()
                        }
                    } else {
                        tRef.child("matches").removeValue()
                        tRef.child("ballRecords").removeValue()
                    }

                    // 6. Bids
                    val tourneyBids = schema.bids.filter { bid ->
                        tourneyPlayers.any { it.id == bid.playerId }
                    }
                    if (tourneyBids.isNotEmpty()) {
                        val bidsMap = tourneyBids.associate { bid ->
                            bid.id to mapOf(
                                "id" to bid.id,
                                "playerId" to bid.playerId,
                                "teamId" to bid.teamId,
                                "teamName" to bid.teamName,
                                "amount" to bid.amount,
                                "timestamp" to bid.timestamp,
                                "bidderEmail" to (bid.bidderEmail ?: "")
                            )
                        }
                        tRef.child("bids").setValue(bidsMap)
                    } else {
                        tRef.child("bids").removeValue()
                    }

                    // Record on device only if created by this device
                    if (tourney.creatorDeviceId.isNotBlank() && tourney.creatorDeviceId == deviceId) {
                        rootRef.child("devices").child(deviceId)
                            .child("myTournaments").child(tourney.id)
                            .setValue(mapOf(
                                "id" to tourney.id,
                                "name" to tourney.name,
                                "role" to "ADMIN",
                                "lastUpdated" to System.currentTimeMillis()
                            ))
                    }
                }

                // Update device telemetry lastSynced
                rootRef.child("devices").child(deviceId)
                    .child("lastSyncedTimestamp").setValue(System.currentTimeMillis())

            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setCaptainReady(tournamentId: String, teamId: String, isReady: Boolean) {
        if (tournamentId.isBlank() || teamId.isBlank()) return
        scope.launch {
            try {
                rootRef.child("tournaments")
                    .child(tournamentId)
                    .child("auctionState")
                    .child("readyCaptains")
                    .child(teamId)
                    .setValue(isReady)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setBiddingStarted(tournamentId: String, started: Boolean) {
        if (tournamentId.isBlank()) return
        scope.launch {
            try {
                rootRef.child("tournaments")
                    .child(tournamentId)
                    .child("auctionState")
                    .child("isBiddingStarted")
                    .setValue(started)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    suspend fun findTournamentByCode(cleanCode: String): Pair<ParsedTournamentData, String>? =
        suspendCancellableCoroutine { cont ->
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    var result: Pair<ParsedTournamentData, String>? = null
                    for (tSnap in snapshot.children) {
                        val tId = tSnap.key ?: continue
                        val parsed = parseTournamentData(tSnap, tId) ?: continue
                        val t = parsed.tournament ?: continue
                        val matchedRole = when {
                            t.adminCode.equals(cleanCode, ignoreCase = true) -> "ADMIN"
                            t.scorerInviteCode.equals(cleanCode, ignoreCase = true) -> "SCORER"
                            t.spectatorInviteCode.equals(cleanCode, ignoreCase = true) -> "SPECTATOR"
                            parsed.teams.any { it.inviteCode.equals(cleanCode, ignoreCase = true) } -> "CAPTAIN"
                            else -> null
                        }
                        if (matchedRole != null) {
                            result = Pair(parsed, matchedRole)
                            break
                        }
                    }
                    if (cont.isActive) cont.resume(result)
                }

                override fun onCancelled(error: DatabaseError) {
                    if (cont.isActive) cont.resume(null)
                }
            }
            rootRef.child("tournaments").addListenerForSingleValueEvent(listener)
        }

    fun registerDeviceTournament(tournamentId: String, role: String, tourneyName: String) {
        if (tournamentId.isBlank()) return
        listenToTournament(tournamentId)
        scope.launch {
            try {
                rootRef.child("devices").child(deviceId)
                    .child("myTournaments").child(tournamentId)
                    .setValue(mapOf(
                        "id" to tournamentId,
                        "name" to tourneyName,
                        "role" to role,
                        "joinedAt" to System.currentTimeMillis()
                    ))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun removeDeviceTournament(tournamentId: String) {
        if (tournamentId.isBlank()) return
        val l = deviceTourneyListeners.remove(tournamentId)
        if (l != null) {
            rootRef.child("tournaments").child(tournamentId).removeEventListener(l)
        }
        deviceTourneyDataMap.remove(tournamentId)
        scope.launch {
            try {
                rootRef.child("devices").child(deviceId)
                    .child("myTournaments").child(tournamentId).removeValue()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteTournament(tournamentId: String) {
        val l = deviceTourneyListeners.remove(tournamentId)
        if (l != null) {
            rootRef.child("tournaments").child(tournamentId).removeEventListener(l)
        }
        deviceTourneyDataMap.remove(tournamentId)
        scope.launch {
            try {
                rootRef.child("tournaments").child(tournamentId).removeValue()
                rootRef.child("devices").child(deviceId).child("myTournaments").child(tournamentId).removeValue()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun clearUserDatabase() {
        scope.launch {
            try {
                rootRef.child("tournaments").removeValue()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // --- SNAPSHOT PARSING HELPERS ---
    private fun parseTournament(snap: DataSnapshot, defaultId: String): Tournament? {
        val id = snap.child("id").getValue(String::class.java) ?: defaultId
        val name = snap.child("name").getValue(String::class.java) ?: return null
        val defaultPurse = snap.child("defaultPurse").getValue(Double::class.java) ?: 100.0
        val maxSlots = snap.child("maxSlots").getValue(Int::class.java) ?: 25
        val maxOverseas = snap.child("maxOverseas").getValue(Int::class.java) ?: 8
        val adminCode = snap.child("adminCode").getValue(String::class.java) ?: ""
        val scorerCode = snap.child("scorerInviteCode").getValue(String::class.java) ?: ""
        val spectatorCode = snap.child("spectatorInviteCode").getValue(String::class.java) ?: ("SPEC" + id.takeLast(4).uppercase())
        val createdAt = snap.child("createdAt").getValue(Long::class.java) ?: System.currentTimeMillis()
        val creatorDeviceId = snap.child("creatorDeviceId").getValue(String::class.java)
            ?: snap.child("info").child("creatorDeviceId").getValue(String::class.java)
            ?: ""
        val teamGroupsMap = mutableMapOf<String, String>()
        for (g in snap.child("teamGroups").children) {
            val k = g.key ?: continue
            val v = g.getValue(String::class.java) ?: continue
            teamGroupsMap[k] = v
        }

        return Tournament(
            id = id,
            name = name,
            defaultPurse = defaultPurse,
            maxSlots = maxSlots,
            maxOverseas = maxOverseas,
            adminCode = adminCode,
            scorerInviteCode = scorerCode,
            spectatorInviteCode = spectatorCode,
            createdAt = createdAt,
            creatorDeviceId = creatorDeviceId,
            teamGroups = teamGroupsMap
        )
    }

    private fun parseTeam(snap: DataSnapshot, tournamentId: String): Team? {
        val id = snap.child("id").getValue(String::class.java) ?: snap.key ?: return null
        val name = snap.child("name").getValue(String::class.java) ?: return null
        val shortCode = snap.child("shortCode").getValue(String::class.java) ?: name.take(3).uppercase()
        val primaryColorHex = snap.child("primaryColorHex").getValue(String::class.java) ?: "#004BA0"
        val totalPurse = snap.child("totalPurse").getValue(Double::class.java) ?: 100.0
        val spentPurse = snap.child("spentPurse").getValue(Double::class.java) ?: 0.0
        val inviteCode = snap.child("inviteCode").getValue(String::class.java) ?: ""
        val captainEmail = snap.child("captainEmail").getValue(String::class.java)

        return Team(
            id = id,
            tournamentId = tournamentId,
            name = name,
            shortCode = shortCode,
            primaryColorHex = primaryColorHex,
            totalPurse = totalPurse,
            spentPurse = spentPurse,
            inviteCode = inviteCode,
            captainEmail = if (captainEmail.isNullOrBlank()) null else captainEmail
        )
    }

    private fun parsePlayer(snap: DataSnapshot, tournamentId: String): Player? {
        val id = snap.child("id").getValue(String::class.java) ?: snap.key ?: return null
        val name = snap.child("name").getValue(String::class.java) ?: return null
        val roleStr = snap.child("role").getValue(String::class.java) ?: "BATSMAN"
        val role = try { PlayerRole.valueOf(roleStr) } catch (_: Exception) { PlayerRole.BATSMAN }
        val country = snap.child("country").getValue(String::class.java) ?: "India"
        val isOverseas = snap.child("isOverseas").getValue(Boolean::class.java) ?: false
        val basePrice = snap.child("basePrice").getValue(Double::class.java) ?: 2.0
        val currentBid = snap.child("currentBid").getValue(Double::class.java) ?: basePrice
        val highestBidderTeamId = snap.child("highestBidderTeamId").getValue(String::class.java)
        val statusStr = snap.child("status").getValue(String::class.java) ?: "UP_NEXT"
        val status = try { PlayerStatus.valueOf(statusStr) } catch (_: Exception) { PlayerStatus.UP_NEXT }
        val soldToTeamId = snap.child("soldToTeamId").getValue(String::class.java)
        val soldPrice = snap.child("soldPrice").getValue(Double::class.java)
        val imageUrl = snap.child("imageUrl").getValue(String::class.java) ?: ""
        val stats = snap.child("stats").getValue(String::class.java) ?: ""
        val setName = snap.child("setName").getValue(String::class.java) ?: "Set 1"
        val isFixedSet = snap.child("isFixedSet").getValue(Boolean::class.java) ?: false

        return Player(
            id = id,
            tournamentId = tournamentId,
            name = name,
            role = role,
            country = country,
            isOverseas = isOverseas,
            basePrice = basePrice,
            currentBid = currentBid,
            highestBidderTeamId = if (highestBidderTeamId.isNullOrBlank()) null else highestBidderTeamId,
            status = status,
            soldToTeamId = if (soldToTeamId.isNullOrBlank()) null else soldToTeamId,
            soldPrice = soldPrice,
            imageUrl = imageUrl,
            stats = stats,
            setName = setName,
            isFixedSet = isFixedSet
        )
    }

    private fun parseMatch(snap: DataSnapshot, tournamentId: String): Match? {
        val id = snap.child("id").getValue(String::class.java) ?: snap.key ?: return null
        val teamAId = snap.child("teamAId").getValue(String::class.java) ?: return null
        val teamBId = snap.child("teamBId").getValue(String::class.java) ?: return null
        val totalOvers = snap.child("totalOvers").getValue(Int::class.java) ?: 20
        val isLastPlayer = snap.child("isLastPlayerBattingAllowed").getValue(Boolean::class.java) ?: true
        val statusStr = snap.child("status").getValue(String::class.java) ?: "SCHEDULED"
        val status = try { MatchStatus.valueOf(statusStr) } catch (_: Exception) { MatchStatus.SCHEDULED }
        val currentInnings = snap.child("currentInnings").getValue(Int::class.java) ?: 1
        val teamARuns = snap.child("teamARuns").getValue(Int::class.java) ?: 0
        val teamAWkts = snap.child("teamAWickets").getValue(Int::class.java) ?: 0
        val teamAOvers = snap.child("teamAOversBatted").getValue(Double::class.java) ?: 0.0
        val teamBRuns = snap.child("teamBRuns").getValue(Int::class.java) ?: 0
        val teamBWkts = snap.child("teamBWickets").getValue(Int::class.java) ?: 0
        val teamBOvers = snap.child("teamBOversBatted").getValue(Double::class.java) ?: 0.0
        val winnerTeamId = snap.child("winnerTeamId").getValue(String::class.java)
        val resultSummary = snap.child("resultSummary").getValue(String::class.java) ?: ""
        val matchTag = snap.child("matchTag").getValue(String::class.java) ?: "LEAGUE"
        val groupName = snap.child("groupName").getValue(String::class.java) ?: ""

        return Match(
            id = id,
            tournamentId = tournamentId,
            teamAId = teamAId,
            teamBId = teamBId,
            totalOvers = totalOvers,
            isLastPlayerBattingAllowed = isLastPlayer,
            status = status,
            currentInnings = currentInnings,
            teamARuns = teamARuns,
            teamAWickets = teamAWkts,
            teamAOversBatted = teamAOvers,
            teamBRuns = teamBRuns,
            teamBWickets = teamBWkts,
            teamBOversBatted = teamBOvers,
            winnerTeamId = if (winnerTeamId.isNullOrBlank()) null else winnerTeamId,
            resultSummary = resultSummary,
            matchTag = matchTag,
            groupName = groupName
        )
    }

    private fun parseBallRecord(snap: DataSnapshot): BallRecord? {
        val id = snap.child("id").getValue(String::class.java) ?: snap.key ?: return null
        val matchId = snap.child("matchId").getValue(String::class.java) ?: return null
        val innings = snap.child("innings").getValue(Int::class.java) ?: 1
        val overNumber = snap.child("overNumber").getValue(Int::class.java) ?: 0
        val ballNumber = snap.child("ballNumber").getValue(Int::class.java) ?: 1
        val strikerId = snap.child("strikerId").getValue(String::class.java) ?: ""
        val nonStrikerId = snap.child("nonStrikerId").getValue(String::class.java)
        val bowlerId = snap.child("bowlerId").getValue(String::class.java) ?: ""
        val runsScored = snap.child("runsScored").getValue(Int::class.java) ?: 0
        val extraTypeStr = snap.child("extraType").getValue(String::class.java) ?: "NONE"
        val extraType = try { ExtraType.valueOf(extraTypeStr) } catch (_: Exception) { ExtraType.NONE }
        val extraRuns = snap.child("extraRuns").getValue(Int::class.java) ?: 0
        val isWicket = snap.child("isWicket").getValue(Boolean::class.java) ?: false
        val dismissalTypeStr = snap.child("dismissalType").getValue(String::class.java)
        val dismissalType = if (!dismissalTypeStr.isNullOrBlank()) {
            try { DismissalType.valueOf(dismissalTypeStr) } catch (_: Exception) { null }
        } else null
        val dismissedPlayerId = snap.child("dismissedPlayerId").getValue(String::class.java)
        val commentary = snap.child("commentary").getValue(String::class.java) ?: ""
        val timestamp = snap.child("timestamp").getValue(Long::class.java) ?: System.currentTimeMillis()

        return BallRecord(
            id = id,
            matchId = matchId,
            innings = innings,
            overNumber = overNumber,
            ballNumber = ballNumber,
            strikerId = strikerId,
            nonStrikerId = if (nonStrikerId.isNullOrBlank()) null else nonStrikerId,
            bowlerId = bowlerId,
            runsScored = runsScored,
            extraType = extraType,
            extraRuns = extraRuns,
            isWicket = isWicket,
            dismissalType = dismissalType,
            dismissedPlayerId = if (dismissedPlayerId.isNullOrBlank()) null else dismissedPlayerId,
            commentary = commentary,
            timestamp = timestamp
        )
    }

    private fun parseBid(snap: DataSnapshot): Bid? {
        val id = snap.child("id").getValue(String::class.java) ?: snap.key ?: return null
        val playerId = snap.child("playerId").getValue(String::class.java) ?: return null
        val teamId = snap.child("teamId").getValue(String::class.java) ?: return null
        val teamName = snap.child("teamName").getValue(String::class.java) ?: ""
        val amount = snap.child("amount").getValue(Double::class.java) ?: 0.0
        val timestamp = snap.child("timestamp").getValue(Long::class.java) ?: System.currentTimeMillis()
        val bidderEmail = snap.child("bidderEmail").getValue(String::class.java)

        return Bid(
            id = id,
            playerId = playerId,
            teamId = teamId,
            teamName = teamName,
            amount = amount,
            timestamp = timestamp,
            bidderEmail = bidderEmail
        )
    }
}
