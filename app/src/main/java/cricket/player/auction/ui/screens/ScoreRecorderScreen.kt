package cricket.player.auction.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cricket.player.auction.data.remote.LiveStreamSessionManager
import cricket.player.auction.model.*
import cricket.player.auction.ui.components.*
import cricket.player.auction.ui.theme.*
import cricket.player.auction.util.CricketShareHelper
import cricket.player.auction.viewmodel.AuctionViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString

fun extractYouTubeVideoId(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.length == 11 && !trimmed.contains("/") && !trimmed.contains("?") && !trimmed.contains("&")) {
        return trimmed
    }
    val youtuBeRegex = Regex("""(?:https?://)?(?:www\.)?youtu\.be/([a-zA-Z0-9_-]{11})""")
    youtuBeRegex.find(trimmed)?.let { return it.groupValues[1] }

    val watchRegex = Regex("""[?&]v=([a-zA-Z0-9_-]{11})""")
    watchRegex.find(trimmed)?.let { return it.groupValues[1] }

    val liveRegex = Regex("""(?:live|embed)/([a-zA-Z0-9_-]{11})""")
    liveRegex.find(trimmed)?.let { return it.groupValues[1] }

    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreRecorderScreen(
    viewModel: AuctionViewModel,
    onLiveMatchViewingChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val activeTournament by viewModel.activeTournament.collectAsState()
    val teams by viewModel.teams.collectAsState()
    val players by viewModel.players.collectAsState()
    val activeMatchState by viewModel.activeMatch.collectAsState()
    val activeMatch = activeMatchState
    val ballRecords by viewModel.ballRecords.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()

    val isSpectator = currentUser?.role == UserRole.SPECTATOR
    val canScore = remember(currentUser) {
        currentUser?.role == UserRole.ADMIN_AUCTIONEER || currentUser?.role == UserRole.SCORER
    }

    val screenBg = if (isDarkTheme) StadiumDark else LightPitchBackground
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val surfaceBg = if (isDarkTheme) StadiumSurface else LightPitchSurface
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    val textGold = if (isDarkTheme) IplGold else LightPitchText
    val textBlue = if (isDarkTheme) NeonBlue else LightPitchText
    val accentNavy = if (isDarkTheme) NeonBlue else LightPitchPrimary

    val matches by viewModel.matches.collectAsState()
    val pendingScorerLaunch by viewModel.pendingScorerLaunch.collectAsState()
    val tourneyMatches = remember(matches, activeTournament) {
        matches.filter { it.tournamentId == activeTournament?.id }
    }
    val isEditable = remember(activeMatch, matches) {
        activeMatch?.let { viewModel.isMatchEditable(it) } ?: true
    }

    var isViewingLiveMatch by remember { mutableStateOf(false) }
    LaunchedEffect(isViewingLiveMatch, activeMatch) {
        onLiveMatchViewingChanged(isViewingLiveMatch && activeMatch != null)
    }
    DisposableEffect(Unit) {
        onDispose { onLiveMatchViewingChanged(false) }
    }
    var scorerUiMode by remember { mutableStateOf("CLASSIC") } // "CLASSIC" (Vertical Default), "MODERN" (50/50 Split), "SPECTATOR" (Cricbuzz Preview)
    var matchFilter by remember { mutableStateOf("ALL") }
    var showCreateMatchModal by remember { mutableStateOf(false) }
    var showCoinTossModal by remember { mutableStateOf(false) }
    var showWicketModal by remember { mutableStateOf(false) }
    var selectedMatchForScorecard by remember { mutableStateOf<Match?>(null) }
    var showDeclareWinnerPopup by remember { mutableStateOf(false) }
    var lastConcludedMatchId by remember { mutableStateOf<String?>(null) }
    var showTargetModal by remember { mutableStateOf(false) }
    var showEndInningsConfirmModal by remember { mutableStateOf(false) }
    var showUndoEndInningsConfirmModal by remember { mutableStateOf(false) }
    var showChangeBowlerModal by remember { mutableStateOf(false) }
    var lastCompletedOverBowlerId by remember { mutableStateOf<String?>(null) }
    var showLiveStreamDialog by remember { mutableStateOf(false) }
    var showLiveStreamCard by remember { mutableStateOf(true) }
    var streamUrlInput by remember { mutableStateOf("") }
    var showCameraStreamPreview by remember { mutableStateOf(false) }
    var isBackgroundCameraOn by remember { mutableStateOf(false) }
    var showDirectEndMatchModal by remember { mutableStateOf(false) }
    var showMatchTagModal by remember { mutableStateOf(false) }
    var selectedNewMatchTag by remember { mutableStateOf("LEAGUE") }
    var showManualOptionsModal by remember { mutableStateOf(false) }
    var showRetiredPlayerModal by remember { mutableStateOf(false) }
    var showClubMultipleModal by remember { mutableStateOf(false) }
    var showPenaltyModal by remember { mutableStateOf(false) }
    var showTeamGroupsModal by remember { mutableStateOf(false) }
    var showRoundRobinModal by remember { mutableStateOf(false) }
    var editingMatchDetails by remember { mutableStateOf<Match?>(null) }
    var pendingTossMatchId by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val camGranted = permissions[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (camGranted) {
            showLiveStreamDialog = false
            showCameraStreamPreview = true
        } else {
            Toast.makeText(context, "📷 Camera permission is required to start live camera streaming.", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(pendingScorerLaunch) {
        val req = pendingScorerLaunch
        if (req != null) {
            scorerUiMode = req.mode
            if (req.openLive && activeMatch != null) {
                isViewingLiveMatch = true
            }
            if (req.openYouTubeDialog) {
                streamUrlInput = activeMatch?.liveStreamUrl ?: ""
                showLiveStreamDialog = true
            }
            viewModel.consumeScorerLaunch()
        }
    }

    // Match Setup Inputs
    var selectedTeamAId by remember { mutableStateOf("") }
    var selectedTeamBId by remember { mutableStateOf("") }
    var matchOversInput by remember { mutableStateOf("5") }
    var isLastPlayerBattingAllowed by remember { mutableStateOf(true) }

    val attemptCreateMatch: () -> Unit = {
        showCreateMatchModal = true
    }

    // Player Selection for Scorer
    var strikerId by remember { mutableStateOf<String?>(null) }
    var nonStrikerId by remember { mutableStateOf<String?>(null) }
    var bowlerId by remember { mutableStateOf<String?>(null) }
    var selectedExtraType by remember { mutableStateOf(ExtraType.NONE) }

    val matchBalls = remember(activeMatch, ballRecords) {
        ballRecords.filter { it.matchId == activeMatch?.id }
    }

    val currentInnings = activeMatch?.currentInnings ?: 1
    val currentInningsBalls = matchBalls.filter { it.innings == currentInnings }

    val battingTeamId = activeMatch?.let {
        if (currentInnings == 1) it.teamAId else it.teamBId
    } ?: ""

    val bowlingTeamId = activeMatch?.let {
        if (currentInnings == 1) it.teamBId else it.teamAId
    } ?: ""

    val battingTeam = teams.find { it.id == battingTeamId }
    val bowlingTeam = teams.find { it.id == bowlingTeamId }

    // Strictly filter players by team! Batting batsmen from batting team, Bowler from opponent bowling team!
    val allTourneyPlayers = players.filter { it.tournamentId == activeMatch?.tournamentId }
    val soldBatting = players.filter { it.soldToTeamId == battingTeamId }
    val battingPlayers = if (soldBatting.isNotEmpty()) {
        soldBatting
    } else {
        if (battingTeamId == activeMatch?.teamAId) {
            allTourneyPlayers.take((allTourneyPlayers.size / 2).coerceAtLeast(1)).ifEmpty { allTourneyPlayers }
        } else {
            allTourneyPlayers.drop((allTourneyPlayers.size / 2).coerceAtLeast(1)).ifEmpty { allTourneyPlayers }
        }
    }

    val soldBowling = players.filter { it.soldToTeamId == bowlingTeamId }
    val bowlingPlayers = if (soldBowling.isNotEmpty()) {
        soldBowling
    } else {
        if (bowlingTeamId == activeMatch?.teamAId) {
            allTourneyPlayers.take((allTourneyPlayers.size / 2).coerceAtLeast(1)).ifEmpty { allTourneyPlayers }
        } else {
            allTourneyPlayers.drop((allTourneyPlayers.size / 2).coerceAtLeast(1)).ifEmpty { allTourneyPlayers }
        }
    }

    val striker = players.find { it.id == strikerId }
    val nonStriker = players.find { it.id == nonStrikerId }
    val bowler = players.find { it.id == bowlerId }

    // Restore playing batters & bowler from ball history on resume/switch, or require explicit selection
    var lastObservedInnings by remember { mutableStateOf(currentInnings) }
    var lastObservedMatchId by remember { mutableStateOf(activeMatch?.id) }
    LaunchedEffect(currentInnings, battingTeamId, bowlingTeamId, activeMatch?.id, isViewingLiveMatch) {
        val matchChanged = activeMatch?.id != lastObservedMatchId
        val inningsChanged = currentInnings != lastObservedInnings
        if (matchChanged || inningsChanged) {
            lastObservedMatchId = activeMatch?.id
            lastObservedInnings = currentInnings
            lastCompletedOverBowlerId = null
            strikerId = null
            nonStrikerId = null
            bowlerId = null
            if (inningsChanged && currentInnings == 2) {
                showTargetModal = true
                Toast.makeText(context, "🏁 Innings 1 Ended! 2nd Innings Started. Target: ${(activeMatch?.teamARuns ?: 0) + 1}", Toast.LENGTH_LONG).show()
            }
        }
        val isSoloLastManNow = activeMatch != null && activeMatch.isLastPlayerBattingAllowed &&
            ((activeMatch.currentInnings == 1 && activeMatch.teamAWickets >= (battingPlayers.size - 1).coerceAtLeast(1)) ||
             (activeMatch.currentInnings == 2 && activeMatch.teamBWickets >= (battingPlayers.size - 1).coerceAtLeast(1)))
        if (activeMatch != null && (strikerId == null || (!isSoloLastManNow && nonStrikerId == null) || bowlerId == null)) {
            val lastBallOfInnings = currentInningsBalls.lastOrNull()
            if (lastBallOfInnings != null) {
                var restoredStriker: String? = lastBallOfInnings.strikerId.takeIf { it.isNotBlank() }
                var restoredNonStriker: String? = lastBallOfInnings.nonStrikerId?.takeIf { it.isNotBlank() }
                val isLegal = lastBallOfInnings.extraType != ExtraType.WIDE && lastBallOfInnings.extraType != ExtraType.NO_BALL
                val overEndedOnLastBall = isLegal && (lastBallOfInnings.ballNumber == 6)

                if (lastBallOfInnings.runsScored % 2 != 0 && restoredNonStriker != null) {
                    val tmp = restoredStriker
                    restoredStriker = restoredNonStriker
                    restoredNonStriker = tmp
                }
                if (overEndedOnLastBall && restoredNonStriker != null) {
                    val tmp = restoredStriker
                    restoredStriker = restoredNonStriker
                    restoredNonStriker = tmp
                }
                if (strikerId == null) strikerId = restoredStriker ?: battingPlayers.firstOrNull()?.id
                if (nonStrikerId == null && !isSoloLastManNow && restoredNonStriker != null) {
                    nonStrikerId = restoredNonStriker
                } else if (nonStrikerId == null && !isSoloLastManNow && !activeMatch.isLastPlayerBattingAllowed) {
                    nonStrikerId = battingPlayers.getOrNull(1)?.id ?: battingPlayers.firstOrNull()?.id
                }

                val legalTotal = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                val oversDone = legalTotal >= activeMatch.totalOvers * 6
                if (overEndedOnLastBall && !oversDone) {
                    lastCompletedOverBowlerId = lastBallOfInnings.bowlerId
                    bowlerId = null
                } else if (bowlerId == null) {
                    bowlerId = lastBallOfInnings.bowlerId.takeIf { it.isNotBlank() }
                }
            } else {
                if (strikerId == null || battingPlayers.none { it.id == strikerId }) {
                    strikerId = battingPlayers.firstOrNull()?.id
                }
                if (!isSoloLastManNow && (nonStrikerId == null || battingPlayers.none { it.id == nonStrikerId })) {
                    nonStrikerId = if (battingPlayers.size > 1) battingPlayers.getOrNull(1)?.id else null
                }
                // Do NOT auto-assign bowlerId when no balls bowled yet — force explicit bowler selection
            }
        }
    }

    // Auto-show Target Modal on Innings 2 start
    LaunchedEffect(currentInnings, activeMatch?.status) {
        if (currentInnings == 2 && activeMatch?.status == MatchStatus.LIVE_INNINGS_2) {
            showTargetModal = true
        }
    }

    // Auto-show Declare Winner Modal when Match Completes naturally (and reset when resumed)
    LaunchedEffect(activeMatch?.id, activeMatch?.status) {
        if (activeMatch?.status == MatchStatus.COMPLETED && lastConcludedMatchId != activeMatch?.id) {
            showDeclareWinnerPopup = true
            lastConcludedMatchId = activeMatch?.id
        } else if (activeMatch?.status != MatchStatus.COMPLETED) {
            lastConcludedMatchId = null
        }
    }

    val isRtmpStreaming by LiveStreamSessionManager.isRtmpStreaming.collectAsState()
    val isMicMuted by LiveStreamSessionManager.isMicMuted.collectAsState()
    val streamOrientation by LiveStreamSessionManager.streamOrientation.collectAsState()

    DisposableEffect(isViewingLiveMatch, isRtmpStreaming, streamOrientation) {
        var ctx: android.content.Context = context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) {
            ctx = ctx.baseContext
        }
        val activity = ctx as? android.app.Activity
        if (isViewingLiveMatch && isRtmpStreaming && streamOrientation == cricket.player.auction.data.remote.StreamOrientation.HORIZONTAL) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    LaunchedEffect(activeMatch, currentInningsBalls, striker, nonStriker, bowler, isRtmpStreaming) {
        val m = activeMatch
        if (m != null && isRtmpStreaming) {
            LiveStreamSessionManager.updateMatchScorebug(
                buildMatchScorebugSnapshot(
                    match = m,
                    teams = teams,
                    currentInningsBalls = currentInningsBalls,
                    striker = striker,
                    nonStriker = nonStriker,
                    bowler = bowler,
                    allMatchBalls = matchBalls,
                    allPlayers = players,
                    tournamentBalls = ballRecords
                )
            )
            LiveStreamSessionManager.updateOverlay(
                buildMatchOverlayLines(
                    match = m,
                    teams = teams,
                    currentInningsBalls = currentInningsBalls,
                    striker = striker,
                    nonStriker = nonStriker,
                    bowler = bowler
                )
            )
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        containerColor = screenBg
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isBackgroundCameraOn && !showCameraStreamPreview && isViewingLiveMatch && activeMatch != null) {
                if (isRtmpStreaming) {
                    RtmpBackgroundPreviewLayer(modifier = Modifier.fillMaxSize())
                } else {
                    BackgroundCameraPreviewLayer(modifier = Modifier.fillMaxSize())
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.40f))
                )
            }
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
            if (!isViewingLiveMatch || activeMatch == null) {
                // ==========================================
                // 🏏 CRICBUZZ SCORECARD MASTER PAGE
                // ==========================================
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CRICBUZZ MATCHES 🏏",
                            color = themeAccent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "${tourneyMatches.size} ${if (tourneyMatches.size == 1) "Match" else "Matches"} in Tournament",
                            color = textSub,
                            fontSize = 11.sp
                        )
                    }

                    val scorerCode = activeTournament?.scorerInviteCode ?: ""
                    if (scorerCode.isNotBlank()) {
                        Surface(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(scorerCode))
                                Toast.makeText(context, "📋 Scorer Code '$scorerCode' copied!", Toast.LENGTH_SHORT).show()
                            },
                            color = (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(imageVector = Icons.Default.VpnKey, contentDescription = null, tint = if (isDarkTheme) NeonBlue else LightPitchPrimary, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(scorerCode, color = textMain, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                if (canScore) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { attemptCreateMatch() },
                            colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Match / Upcoming", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = {
                                if (teams.size < 2) {
                                    Toast.makeText(context, "⚠️ Create at least 2 teams first!", Toast.LENGTH_SHORT).show()
                                } else {
                                    showRoundRobinModal = true
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, BidGreen.copy(alpha = 0.7f))
                        ) {
                            Text("📅 Auto-Schedule", color = BidGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { showTeamGroupsModal = true },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.6f))
                        ) {
                            Text("👥 Groups", color = if (isDarkTheme) NeonBlue else LightPitchPrimary, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }

                // Filter Tabs: All, Upcoming, Live, Recent (Always visible)
                run {
                    val upcomingCount = tourneyMatches.count { it.status == MatchStatus.SCHEDULED }
                    val liveCount = tourneyMatches.count { it.status != MatchStatus.COMPLETED && it.status != MatchStatus.SCHEDULED }
                    val completedCount = tourneyMatches.count { it.status == MatchStatus.COMPLETED }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = matchFilter == "ALL",
                            onClick = { matchFilter = "ALL" },
                            label = { Text("All (${tourneyMatches.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = themeAccent,
                                selectedLabelColor = if (isDarkTheme) Color.Black else Color.White,
                                containerColor = surfaceBg,
                                labelColor = textMain
                            )
                        )
                        FilterChip(
                            selected = matchFilter == "UPCOMING",
                            onClick = { matchFilter = "UPCOMING" },
                            label = { Text("Upcoming ($upcomingCount) 📅", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IplGold,
                                selectedLabelColor = Color.Black,
                                containerColor = surfaceBg,
                                labelColor = textMain
                            )
                        )
                        FilterChip(
                            selected = matchFilter == "LIVE",
                            onClick = { matchFilter = "LIVE" },
                            label = { Text("Live ($liveCount) 🔴", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BidGreen,
                                selectedLabelColor = Color.White,
                                containerColor = surfaceBg,
                                labelColor = textMain
                            )
                        )
                        FilterChip(
                            selected = matchFilter == "COMPLETED",
                            onClick = { matchFilter = "COMPLETED" },
                            label = { Text("Recent ($completedCount) 🏆", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (isDarkTheme) NeonBlue else LightPitchPrimary,
                                selectedLabelColor = Color.White,
                                containerColor = surfaceBg,
                                labelColor = textMain
                            )
                        )
                    }
                }

                // Master List / Cards View
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tourneyMatches.isEmpty()) {
                        if (matchFilter == "UPCOMING") {
                            item {
                                Surface(
                                    color = cardBg,
                                    shape = RoundedCornerShape(14.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, IplGold.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("📅 No Upcoming Matches Scheduled", color = textMain, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                        Text(
                                            "Create a single upcoming match (including TBD Semi-Final / Final), or auto-generate round-robin group fixtures.",
                                            color = textSub,
                                            fontSize = 12.sp
                                        )
                                        if (canScore) {
                                            Button(
                                                onClick = { attemptCreateMatch() },
                                                colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("+ Create Upcoming Match 📅", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    if (teams.size < 2) {
                                                        Toast.makeText(context, "⚠️ Create at least 2 teams first!", Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        showRoundRobinModal = true
                                                    }
                                                },
                                                border = androidx.compose.foundation.BorderStroke(1.dp, BidGreen),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("📅 Auto-Schedule All Teams / Groups", color = BidGreen, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (matchFilter == "LIVE" || matchFilter == "COMPLETED") {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = if (matchFilter == "LIVE") "No Live Matches Right Now 🔴" else "No Recent Completed Matches 🏆",
                                        color = textSub,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else {
                            item {
                                val needsTeams = teams.size < 2
                                val needsPlayers = players.size < 2
                                EmptyStateGuideCard(
                                    mainIcon = if (needsTeams) Icons.Default.Shield else if (needsPlayers) Icons.Default.Person else Icons.Default.SportsCricket,
                                    badgeText = if (needsTeams) "STEP 1: TEAMS & UPCOMING FIXTURES" else if (needsPlayers) "STEP 2: 2 PLAYERS REQUIRED TO SCORE" else "MATCH SCORER & SCORECARDS",
                                    title = if (needsTeams) "Create Teams or Upcoming TBD Match 🛡️" else if (needsPlayers) "Add Players or Create Upcoming Match 🏏" else "No Matches Scheduled Yet ⚡",
                                    description = if (needsTeams) {
                                        "Create franchise teams in the Teams tab, or schedule an Upcoming TBD Semi-Final / Final match right now."
                                    } else if (needsPlayers) {
                                        "Add players to score live matches, or schedule Upcoming matches & Round-Robin fixtures right now."
                                    } else {
                                        "Schedule cricket matches between franchises with coin toss, live ball-by-ball commentary, and Cricbuzz-style scorecards."
                                    },
                                    steps = listOf(
                                        GuideStep(
                                            stepNumber = 1,
                                            title = "Create Upcoming or Live Match",
                                            description = "Schedule League, Semi-Final, or Final matches (with TBD support) or auto-generate Round-Robin fixtures.",
                                            icon = Icons.Default.Casino
                                        ),
                                        GuideStep(
                                            stepNumber = 2,
                                            title = "Live Ball-by-Ball Scoring",
                                            description = "Record 0, 1, 2, 4, 6, Wides, No-Balls, and Wickets with undo support.",
                                            icon = Icons.Default.SportsCricket
                                        ),
                                        GuideStep(
                                            stepNumber = 3,
                                            title = "Cricbuzz Scorecard & Standings",
                                            description = "Full batter & bowler tables, partnerships, Net Run Rate, and Points Table update live.",
                                            icon = Icons.Default.Assessment
                                        )
                                    ),
                                    primaryButtonText = if (canScore) "+ CREATE MATCH / UPCOMING 📅" else null,
                                    onPrimaryClick = if (canScore) attemptCreateMatch else null,
                                    isDarkTheme = isDarkTheme,
                                    accentColor = themeAccent
                                )
                            }
                        }
                    } else {
                        val filteredList = when (matchFilter) {
                            "UPCOMING" -> tourneyMatches.filter { it.status == MatchStatus.SCHEDULED }
                            "LIVE" -> tourneyMatches.filter { it.status != MatchStatus.COMPLETED && it.status != MatchStatus.SCHEDULED }
                            "COMPLETED" -> tourneyMatches.filter { it.status == MatchStatus.COMPLETED }
                            else -> tourneyMatches
                        }

                        if (filteredList.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = when (matchFilter) {
                                            "UPCOMING" -> "No Upcoming Matches Scheduled 📅"
                                            "LIVE" -> "No Live Matches Right Now 🔴"
                                            else -> "No Recent Completed Matches 🏆"
                                        },
                                        color = textSub,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else {
                            items(filteredList, key = { it.id }) { m ->
                                val mEditable = viewModel.isMatchEditable(m)
                                val tA = teams.find { it.id == m.teamAId }
                                val tB = teams.find { it.id == m.teamBId }
                                MatchHistoryCard(
                                    match = m,
                                    teams = teams,
                                    isEditable = mEditable,
                                    isDarkTheme = isDarkTheme,
                                    cardBg = cardBg,
                                    surfaceBg = surfaceBg,
                                    textMain = textMain,
                                    textSub = textSub,
                                    themeAccent = themeAccent,
                                    onEnterLiveClick = {
                                        if (m.status == MatchStatus.SCHEDULED && (tA == null || tB == null)) {
                                            editingMatchDetails = m
                                        } else {
                                            viewModel.selectActiveMatch(m.id)
                                            strikerId = null
                                            nonStrikerId = null
                                            bowlerId = null
                                            isViewingLiveMatch = true
                                        }
                                    },
                                    onScorecardClick = {
                                        selectedMatchForScorecard = m
                                    },
                                    onShareClick = {
                                        CricketShareHelper.shareMatchScorecard(context, m, tA, tB, ballRecords, players)
                                    },
                                    onEditClick = if (canScore) {
                                        { editingMatchDetails = m }
                                    } else null
                                )
                            }
                        }
                    }
                }
            } else {
                // ==========================================
                // 🔴 LIVE MATCH SCORER (ISOLATED TO 2 PLAYING TEAMS)
                // ==========================================
                val topBarScrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(topBarScrollState)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Back to Master Page Button
                    Surface(
                        onClick = { isViewingLiveMatch = false },
                        color = (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "All Matches",
                                tint = if (isDarkTheme) NeonBlue else LightPitchPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "All Matches",
                                color = textMain,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // 2. Match Selector Dropdown
                    var showMatchDropdown by remember { mutableStateOf(false) }
                    Box {
                        Surface(
                            onClick = { showMatchDropdown = true },
                            color = surfaceBg,
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isEditable && activeMatch.status != MatchStatus.COMPLETED) BidGreen else if (isEditable) themeAccent else Color.Gray.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val tA = teams.find { it.id == activeMatch.teamAId }
                                val tB = teams.find { it.id == activeMatch.teamBId }
                                val allTourneyList = if (tourneyMatches.isNotEmpty()) tourneyMatches else matches
                                val mIdx = allTourneyList.indexOfFirst { it.id == activeMatch.id }
                                val matchNumStr = if (mIdx >= 0) "Match ${mIdx + 1}" else "Match"
                                val mLabel = "$matchNumStr: ${tA?.shortCode ?: "A"} v ${tB?.shortCode ?: "B"}"
                                Text(
                                    text = mLabel,
                                    color = textMain,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = themeAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showMatchDropdown,
                            onDismissRequest = { showMatchDropdown = false },
                            modifier = Modifier.background(cardBg)
                        ) {
                            if (canScore) {
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.AddCircle,
                                                contentDescription = null,
                                                tint = themeAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "+ Create New Match",
                                                color = themeAccent,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 12.sp
                                            )
                                        }
                                    },
                                    onClick = {
                                        showMatchDropdown = false
                                        attemptCreateMatch()
                                    }
                                )
                                HorizontalDivider(color = surfaceBg, thickness = 1.dp)
                            }

                            if (tourneyMatches.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("No matches created yet", color = textSub, fontSize = 11.sp) },
                                    onClick = { showMatchDropdown = false }
                                )
                            } else {
                                tourneyMatches.forEachIndexed { index, m ->
                                    val mA = teams.find { it.id == m.teamAId }
                                    val mB = teams.find { it.id == m.teamBId }
                                    val mEditable = viewModel.isMatchEditable(m)
                                    val isSelected = m.id == activeMatch.id
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Match ${index + 1}: ${mA?.shortCode ?: "T1"} vs ${mB?.shortCode ?: "T2"}",
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isSelected) themeAccent else textMain,
                                                    fontSize = 12.sp
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                val statusBadge = when {
                                                    m.status == MatchStatus.COMPLETED && mEditable -> "Editable ✏️"
                                                    m.status == MatchStatus.COMPLETED -> "Locked 🔒"
                                                    m.status == MatchStatus.INNINGS_BREAK -> "BREAK ⏸"
                                                    else -> "LIVE 🔴"
                                                }
                                                Text(
                                                    text = statusBadge,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = when {
                                                        m.status == MatchStatus.COMPLETED && mEditable -> themeAccent
                                                        m.status == MatchStatus.COMPLETED -> Color.Gray
                                                        m.status == MatchStatus.INNINGS_BREAK -> IplGold
                                                        else -> BidGreen
                                                    }
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.selectActiveMatch(m.id)
                                            strikerId = null
                                            nonStrikerId = null
                                            bowlerId = null
                                            showMatchDropdown = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 3. Scorer Invite Code Mini Chip
                    val scorerCode = activeTournament?.scorerInviteCode ?: ""
                    if (scorerCode.isNotBlank()) {
                        Surface(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(scorerCode))
                                Toast.makeText(context, "📋 Scorer Code '$scorerCode' copied!", Toast.LENGTH_SHORT).show()
                            },
                            color = if (isDarkTheme) NeonBlue.copy(alpha = 0.15f) else LightPitchSurface,
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(0.8.dp, accentNavy.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(imageVector = Icons.Default.VpnKey, contentDescription = null, tint = accentNavy, modifier = Modifier.size(11.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(scorerCode, color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    // 4. + New Match Button (Scorers/Admins) or Spectator Tag
                    if (canScore) {
                        Surface(
                            onClick = { attemptCreateMatch() },
                            color = themeAccent,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = if (isDarkTheme) Color.Black else Color.White, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("New Match", color = if (isDarkTheme) Color.Black else Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                            }
                        }
                    } else if (isSpectator) {
                        Surface(
                            color = if (isDarkTheme) NeonBlue.copy(alpha = 0.15f) else LightPitchSurface,
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(0.8.dp, accentNavy.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(imageVector = Icons.Default.Visibility, contentDescription = null, tint = accentNavy, modifier = Modifier.size(11.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Spectator", color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    // 5. Scorecard Button
                    Surface(
                        onClick = { selectedMatchForScorecard = activeMatch },
                        color = surfaceBg,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Default.Assessment, contentDescription = null, tint = themeAccent, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Scorecard", color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }

                    // 6. Share Button
                    Surface(
                        onClick = {
                            val tA = teams.find { it.id == activeMatch.teamAId }
                            val tB = teams.find { it.id == activeMatch.teamBId }
                            CricketShareHelper.shareMatchScorecard(context, activeMatch, tA, tB, ballRecords, players)
                        },
                        color = surfaceBg,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = "Share", tint = themeAccent, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Share", color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }

                    // 7. YouTube Live Stream Action Chip (Single-Line, Non-wrapping)
                    val hasStream = activeMatch.liveStreamUrl.isNotBlank()
                    Surface(
                        onClick = {
                            if (canScore) {
                                streamUrlInput = activeMatch.liveStreamUrl
                                showLiveStreamDialog = true
                            } else if (hasStream) {
                                showLiveStreamCard = !showLiveStreamCard
                            }
                        },
                        color = if (hasStream) Color(0xFFFF0000).copy(alpha = 0.15f) else surfaceBg,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (hasStream) Color(0xFFFF0000) else themeAccent),
                        modifier = Modifier.wrapContentWidth().heightIn(min = 28.dp, max = 34.dp)
                    ) {
                        Row(
                            modifier = Modifier.wrapContentWidth().padding(horizontal = 7.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayCircle,
                                contentDescription = null,
                                tint = if (hasStream) Color(0xFFFF0000) else themeAccent,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (hasStream) "Live Stream 🔴" else "YouTube Live",
                                color = textMain,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.wrapContentWidth()
                            )
                        }
                    }

                    // 8. UI Mode Switcher (Classic Crichunt / Modern / Spectator Preview) + Match Tag + BG Cam
                    if (canScore) {
                        val currentTag = MatchTag.fromKey(activeMatch?.matchTag)
                        Surface(
                            onClick = { showMatchTagModal = true },
                            color = IplGold.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, IplGold)
                        ) {
                            Text(
                                text = "🏷️ ${currentTag.shortLabel}",
                                color = if (isDarkTheme) IplGold else LightPitchText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }

                        Surface(
                            onClick = {
                                if (isBackgroundCameraOn) {
                                    isBackgroundCameraOn = false
                                } else {
                                    val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                    if (hasCam) {
                                        isBackgroundCameraOn = true
                                    } else {
                                        cameraPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                                    }
                                }
                            },
                            color = if (isBackgroundCameraOn) Color(0xFFFF0000) else surfaceBg,
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isBackgroundCameraOn) Color(0xFFFF0000) else textSub.copy(alpha = 0.35f)
                            )
                        ) {
                            Text(
                                text = if (isBackgroundCameraOn) "📹 BG ON" else "📹 BG Cam",
                                color = if (isBackgroundCameraOn) Color.White else textMain,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }

                        if (canScore) {
                            Surface(
                                onClick = { showChangeBowlerModal = true },
                                color = if (bowler == null) UnsoldRed.copy(alpha = 0.22f) else surfaceBg,
                                shape = RoundedCornerShape(6.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (bowler == null) UnsoldRed else themeAccent)
                            ) {
                                Text(
                                    text = "🎯 ${bowler?.name?.take(12) ?: "Bowler"}",
                                    color = if (bowler == null) Color(0xFFFCA5A5) else themeAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        if (isBackgroundCameraOn || isRtmpStreaming) {
                            Surface(
                                onClick = { showCameraStreamPreview = true },
                                color = Color(0xFF0EA5E9),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "↩ Stream Studio",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        if (isRtmpStreaming) {
                            Surface(
                                onClick = {
                                    LiveStreamSessionManager.toggleMicMuted(context)
                                    val nowMuted = LiveStreamSessionManager.isMicMuted.value
                                    Toast.makeText(
                                        context,
                                        if (nowMuted) "🔇 Mic Muted (DJ/Copyright Safe)" else "🎙️ Mic Unmuted",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                color = if (isMicMuted) UnsoldRed else BidGreen,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (isMicMuted) "🔇 Muted" else "🎙️ Mic ON",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        val modeOptions = listOf(
                            "CLASSIC" to "Classic",
                            "MODERN" to "Split 50/50",
                            "SPECTATOR" to "👁 Spectator"
                        )
                        modeOptions.forEach { (modeKey, modeLabel) ->
                            val isSelectedMode = scorerUiMode == modeKey
                            Surface(
                                onClick = { scorerUiMode = modeKey },
                                color = if (isSelectedMode) themeAccent else surfaceBg,
                                shape = RoundedCornerShape(6.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isSelectedMode) themeAccent else textSub.copy(alpha = 0.35f)
                                )
                            ) {
                                Text(
                                    text = modeLabel,
                                    color = if (isSelectedMode) (if (isDarkTheme) Color.Black else Color.White) else textMain,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        if (activeMatch.status == MatchStatus.COMPLETED) {
                            if (isEditable) {
                                Surface(
                                    onClick = {
                                        viewModel.resumeMatch(activeMatch.id)
                                        Toast.makeText(context, "✏️ Match reopened for editing!", Toast.LENGTH_SHORT).show()
                                    },
                                    color = themeAccent.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(imageVector = Icons.Default.Edit, contentDescription = null, tint = themeAccent, modifier = Modifier.size(11.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Edit ✏️", color = themeAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                    }
                                }
                            } else {
                                Surface(
                                    color = Color.Gray.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(11.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Locked 🔒", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        } else {
                            // Live match actions
                            Surface(
                                onClick = { showEndInningsConfirmModal = true },
                                color = UnsoldRed.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.heightIn(min = 32.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(imageVector = Icons.Default.Flag, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (currentInnings == 1) "End Innings" else "End Innings 2",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
                val match = activeMatch
                val tossWinnerTeam = teams.find { it.id == match.tossWinnerTeamId }
                val winnerTeam = teams.find { it.id == match.winnerTeamId }

                val isLandscapeScorer = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                if (isSpectator || !canScore || scorerUiMode == "SPECTATOR") {
                    cricket.player.auction.ui.components.CricbuzzSpectatorView(
                        match = match,
                        teams = teams,
                        players = players,
                        matchBalls = matchBalls,
                        striker = striker,
                        nonStriker = nonStriker,
                        bowler = bowler,
                        isDarkTheme = isDarkTheme,
                        isPreviewByScorer = canScore && !isSpectator && scorerUiMode == "SPECTATOR",
                        onExitPreview = { scorerUiMode = "CLASSIC" }
                    )
                } else if (scorerUiMode == "CLASSIC" && !isLandscapeScorer) {
                    cricket.player.auction.ui.components.ClassicCrichuntScorerView(
                        match = match,
                        teams = teams,
                        players = players,
                        currentInningsBalls = currentInningsBalls,
                        battingTeam = battingTeam,
                        bowlingTeam = bowlingTeam,
                        striker = striker,
                        nonStriker = nonStriker,
                        bowler = bowler,
                        battingPlayers = battingPlayers,
                        selectedExtraType = selectedExtraType,
                        isEditable = isEditable,
                        isDarkTheme = isDarkTheme,
                        isBackgroundCameraOn = isBackgroundCameraOn,
                        onSelectExtra = { extra ->
                            val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                            if (bowlerId == null || isOverEndedWaitingForBowler) {
                                showChangeBowlerModal = true
                                Toast.makeText(context, "⚠️ Over completed! Please select the bowler for the next over.", Toast.LENGTH_SHORT).show()
                            } else {
                                selectedExtraType = extra
                            }
                        },
                        onScoreRuns = { run ->
                            val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val oversAlreadyDone = legalBallsNow >= match.totalOvers * 6
                            val isOverEndedWaitingForBowler = !oversAlreadyDone && legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                            if (strikerId.isNullOrBlank()) {
                                Toast.makeText(context, "⚠️ Please select a Striker batter first!", Toast.LENGTH_SHORT).show()
                            } else if (bowlerId.isNullOrBlank() || isOverEndedWaitingForBowler) {
                                showChangeBowlerModal = true
                                Toast.makeText(context, "⚠️ Please select the bowler before recording runs!", Toast.LENGTH_SHORT).show()
                            } else if (isEditable) {
                                if (match.status == MatchStatus.COMPLETED) {
                                    viewModel.resumeMatch(match.id)
                                }
                                val extraRuns = if (selectedExtraType == ExtraType.WIDE || selectedExtraType == ExtraType.NO_BALL) 1 else 0
                                val isLegal = selectedExtraType != ExtraType.WIDE && selectedExtraType != ExtraType.NO_BALL
                                val legalBallsBefore = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                val overNum = legalBallsBefore / 6
                                val ballNum = (legalBallsBefore % 6) + 1
                                val ball = BallRecord(
                                    id = "b_${System.currentTimeMillis()}",
                                    matchId = match.id,
                                    innings = currentInnings,
                                    overNumber = overNum,
                                    ballNumber = ballNum,
                                    strikerId = strikerId ?: "",
                                    nonStrikerId = nonStrikerId,
                                    bowlerId = bowlerId ?: "",
                                    runsScored = run,
                                    extraType = selectedExtraType,
                                    extraRuns = extraRuns,
                                    commentary = "$run runs scored"
                                )
                                viewModel.addBallRecord(ball)
                                selectedExtraType = ExtraType.NONE

                                var newStriker = strikerId
                                var newNonStriker = nonStrikerId
                                if (run % 2 != 0 && newNonStriker != null) {
                                    val temp = newStriker
                                    newStriker = newNonStriker
                                    newNonStriker = temp
                                }
                                val newLegalTotal = legalBallsBefore + (if (isLegal) 1 else 0)
                                val oversExhausted = newLegalTotal >= match.totalOvers * 6
                                val currentRunsBefore = if (currentInnings == 1) match.teamARuns else match.teamBRuns
                                val targetChased = currentInnings == 2 && (currentRunsBefore + run + extraRuns) >= (match.teamARuns + 1)
                                val isOverComplete = isLegal && (ballNum == 6)
                                if (isOverComplete && !oversExhausted && !targetChased) {
                                    if (newNonStriker != null) {
                                        val temp = newStriker
                                        newStriker = newNonStriker
                                        newNonStriker = temp
                                    }
                                    lastCompletedOverBowlerId = bowlerId
                                    bowlerId = null
                                    showChangeBowlerModal = true
                                }
                                strikerId = newStriker
                                nonStrikerId = newNonStriker
                            }
                        },
                        onRecordExtraBall = { exType, addRuns ->
                            val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val oversAlreadyDone = legalBallsNow >= match.totalOvers * 6
                            val isOverEndedWaitingForBowler = !oversAlreadyDone && legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                            if (strikerId.isNullOrBlank()) {
                                Toast.makeText(context, "⚠️ Please select a Striker batter first!", Toast.LENGTH_SHORT).show()
                            } else if (bowlerId.isNullOrBlank() || isOverEndedWaitingForBowler) {
                                showChangeBowlerModal = true
                                Toast.makeText(context, "⚠️ Please select the bowler before recording extras!", Toast.LENGTH_SHORT).show()
                            } else if (isEditable) {
                                if (match.status == MatchStatus.COMPLETED) {
                                    viewModel.resumeMatch(match.id)
                                }
                                val isLegal = exType != ExtraType.WIDE && exType != ExtraType.NO_BALL
                                val legalBallsBefore = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                val overNum = legalBallsBefore / 6
                                val ballNum = (legalBallsBefore % 6) + 1
                                val batRuns = if (exType == ExtraType.NO_BALL) addRuns else 0
                                val exRuns = when (exType) {
                                    ExtraType.WIDE -> 1 + addRuns
                                    ExtraType.NO_BALL -> 1
                                    ExtraType.BYE, ExtraType.LEG_BYE -> addRuns
                                    else -> addRuns
                                }
                                val ball = BallRecord(
                                    id = "b_${System.currentTimeMillis()}",
                                    matchId = match.id,
                                    innings = currentInnings,
                                    overNumber = overNum,
                                    ballNumber = ballNum,
                                    strikerId = strikerId ?: "",
                                    nonStrikerId = nonStrikerId,
                                    bowlerId = bowlerId ?: "",
                                    runsScored = batRuns,
                                    extraType = exType,
                                    extraRuns = exRuns,
                                    commentary = "${exType.name} +$addRuns"
                                )
                                viewModel.addBallRecord(ball)
                                selectedExtraType = ExtraType.NONE

                                var newStriker = strikerId
                                var newNonStriker = nonStrikerId
                                if (addRuns % 2 != 0 && newNonStriker != null) {
                                    val temp = newStriker
                                    newStriker = newNonStriker
                                    newNonStriker = temp
                                }
                                val newLegalTotal = legalBallsBefore + (if (isLegal) 1 else 0)
                                val oversExhausted = newLegalTotal >= match.totalOvers * 6
                                val currentRunsBefore = if (currentInnings == 1) match.teamARuns else match.teamBRuns
                                val targetChased = currentInnings == 2 && (currentRunsBefore + batRuns + exRuns) >= (match.teamARuns + 1)
                                val isOverComplete = isLegal && (ballNum == 6)
                                if (isOverComplete && !oversExhausted && !targetChased) {
                                    if (newNonStriker != null) {
                                        val temp = newStriker
                                        newStriker = newNonStriker
                                        newNonStriker = temp
                                    }
                                    lastCompletedOverBowlerId = bowlerId
                                    bowlerId = null
                                    showChangeBowlerModal = true
                                }
                                strikerId = newStriker
                                nonStrikerId = newNonStriker
                            }
                        },
                        onOpenWicket = {
                            val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                            if (bowlerId == null || isOverEndedWaitingForBowler) {
                                showChangeBowlerModal = true
                                Toast.makeText(context, "⚠️ Over ended! Please select the bowler for the next over.", Toast.LENGTH_SHORT).show()
                            } else {
                                if (match.status == MatchStatus.COMPLETED) {
                                    viewModel.resumeMatch(match.id)
                                }
                                showWicketModal = true
                            }
                        },
                        onUndoLastBall = {
                            if (match.status == MatchStatus.COMPLETED) {
                                viewModel.resumeMatch(match.id)
                            }
                            val undone = viewModel.undoLastBall(match.id)
                            if (undone != null) {
                                Toast.makeText(context, "↩ Undone last ball", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSwapStrike = {
                            if (nonStrikerId != null) {
                                val temp = strikerId
                                strikerId = nonStrikerId
                                nonStrikerId = temp
                            }
                        },
                        onReplaceBatter = { isStr, newPlayerId ->
                            if (isStr) strikerId = newPlayerId else nonStrikerId = newPlayerId
                        },
                        onChangeBowler = { showChangeBowlerModal = true },
                        onStartChase = { viewModel.endActiveInnings() },
                        onEndInnings = { showEndInningsConfirmModal = true },
                        onDirectEndMatch = { showDirectEndMatchModal = true },
                        onUndoEndInnings = { showUndoEndInningsConfirmModal = true },
                        onOpenYouTubeStream = {
                            streamUrlInput = match.liveStreamUrl
                            showLiveStreamDialog = true
                        },
                        onOpenPenalty = { showPenaltyModal = true },
                        onUndoPenalty = {
                            viewModel.undoPenaltyRuns(match.id)
                            Toast.makeText(context, "↩️ Penalty runs reset to 0!", Toast.LENGTH_SHORT).show()
                        },
                        onOpenClubMultiple = { showClubMultipleModal = true },
                        onOpenRetiredHurt = { showRetiredPlayerModal = true }
                    )
                } else {
                    val detailsPane: @Composable (Modifier) -> Unit = { paneMod ->
                        Column(
                            modifier = paneMod.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                    // --- Ultra-Compact Main Scoreboard Banner ---
                    run {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                when (match.status) {
                                    MatchStatus.INNINGS_BREAK -> IplGold.copy(alpha = 0.7f)
                                    MatchStatus.COMPLETED -> Color.Gray.copy(alpha = 0.3f)
                                    else -> themeAccent.copy(alpha = 0.5f)
                                }
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                // Top status bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        val statusText = when {
                                            match.status == MatchStatus.INNINGS_BREAK -> "⏸ INNINGS BREAK"
                                            match.status != MatchStatus.COMPLETED -> "● INN $currentInnings LIVE"
                                            isEditable -> "COMPLETED (EDITABLE ✏️)"
                                            else -> "COMPLETED (LOCKED 🔒)"
                                        }
                                        val statusColor = when {
                                            match.status == MatchStatus.INNINGS_BREAK -> IplGold
                                            match.status != MatchStatus.COMPLETED -> BidGreen
                                            isEditable -> themeAccent
                                            else -> Color.Gray
                                        }
                                        Surface(
                                            color = statusColor.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = statusText,
                                                color = statusColor,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }

                                        if (tossWinnerTeam != null && match.tossDecision != null) {
                                            Text(
                                                text = "🪙 ${tossWinnerTeam.shortCode} (${match.tossDecision.lowercase()})",
                                                color = textSub,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }

                                    if (match.isLastPlayerBattingAllowed) {
                                        Text(
                                            text = "1-Batter Allowed",
                                            color = NeonBlue,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                // Main Score Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val runs = if (currentInnings == 1) match.teamARuns else match.teamBRuns
                                    val wkts = if (currentInnings == 1) match.teamAWickets else match.teamBWickets
                                    val overs = if (currentInnings == 1) match.teamAOversBatted else match.teamBOversBatted

                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            text = battingTeam?.name ?: "Batting Team",
                                            color = textMain,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "$runs/$wkts",
                                            color = themeAccent,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "($overs/${match.totalOvers} ov)",
                                            color = textSub,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(bottom = 2.dp)
                                        )
                                    }

                                    if (currentInnings == 2 && match.status != MatchStatus.COMPLETED) {
                                        val target = match.teamARuns + 1
                                        val needed = (target - match.teamBRuns).coerceAtLeast(0)
                                        val legalBalls = (match.teamBOversBatted.toInt() * 6) + (((match.teamBOversBatted - match.teamBOversBatted.toInt()) * 10) + 0.5).toInt()
                                        val remainingBalls = ((match.totalOvers * 6) - legalBalls).coerceAtLeast(0)
                                        val remOvers = remainingBalls / 6.0
                                        val rrrVal = if (remOvers > 0) String.format("%.2f", needed / remOvers) else "0.00"

                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            modifier = Modifier.clickable { showTargetModal = true }
                                        ) {
                                            Text(text = "T: $target", color = BidGreen, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                            Text(text = "Need $needed in $remainingBalls b", color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Text(text = "RRR: $rrrVal", color = themeAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                        }
                                    } else if (match.status == MatchStatus.COMPLETED) {
                                        val summaryStr = if (match.resultSummary.isNotBlank()) {
                                            "🏆 ${match.resultSummary}"
                                        } else {
                                            val wName = winnerTeam?.name ?: "TIE"
                                            if (wName == "TIE") "Match Tied!" else "🏆 $wName won"
                                        }
                                        Text(
                                            text = summaryStr,
                                            color = BidGreen,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                if (match.status == MatchStatus.COMPLETED) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { attemptCreateMatch() },
                                            colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = Color.Black),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f).height(36.dp)
                                        ) {
                                            Icon(Icons.Default.AddCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("+ NEXT MATCH 🏏", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                        }

                                        if (isEditable) {
                                            Button(
                                                onClick = {
                                                    viewModel.resumeMatch(match.id)
                                                    Toast.makeText(context, "✏️ Match reopened for editing!", Toast.LENGTH_SHORT).show()
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = themeAccent),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent),
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                modifier = Modifier.height(36.dp)
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text("Edit Match ✏️", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // --- Optional YouTube Live Streaming Video Player Card (hidden during active RTMP broadcast) ---
                    if (activeMatch != null && activeMatch.liveStreamUrl.isNotBlank() && !isRtmpStreaming) {
                        val streamVideoId = extractYouTubeVideoId(activeMatch.liveStreamUrl)
                        run {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardBg),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF0000).copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    // Header row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable { showLiveStreamCard = !showLiveStreamCard }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFFF0000))
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "YOUTUBE LIVE STREAM 🔴",
                                                color = textMain,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(
                                                imageVector = if (showLiveStreamCard) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = null,
                                                tint = textSub,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            // Open external in YouTube App
                                            IconButton(
                                                onClick = {
                                                    val ytUrl = if (streamVideoId != null) "https://www.youtube.com/watch?v=$streamVideoId" else activeMatch.liveStreamUrl
                                                    try {
                                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)).apply {
                                                            setPackage("com.google.android.youtube")
                                                        }
                                                        context.startActivity(intent)
                                                    } catch (e: Exception) {
                                                        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl))
                                                        context.startActivity(webIntent)
                                                    }
                                                },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.OpenInNew,
                                                    contentDescription = "Open in YouTube",
                                                    tint = themeAccent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }

                                            // Edit / Remove Stream (if canScore)
                                            if (canScore) {
                                                IconButton(
                                                    onClick = {
                                                        streamUrlInput = activeMatch.liveStreamUrl
                                                        showLiveStreamDialog = true
                                                    },
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Edit,
                                                        contentDescription = "Edit Stream URL",
                                                        tint = textSub,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // If expanded and videoId is valid, show embedded player:
                                    if (showLiveStreamCard && streamVideoId != null) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        AndroidView(
                                            factory = { ctx ->
                                                WebView(ctx).apply {
                                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                                    )
                                                    settings.javaScriptEnabled = true
                                                    settings.domStorageEnabled = true
                                                    settings.mediaPlaybackRequiresUserGesture = false
                                                    webChromeClient = WebChromeClient()
                                                    webViewClient = WebViewClient()
                                                    loadUrl("https://www.youtube-nocookie.com/embed/$streamVideoId?autoplay=1&playsinline=1&modestbranding=1&rel=0")
                                                }
                                            },
                                            update = { webView ->
                                                val embedUrl = "https://www.youtube-nocookie.com/embed/$streamVideoId?autoplay=1&playsinline=1&modestbranding=1&rel=0"
                                                if (webView.url != embedUrl) {
                                                    webView.loadUrl(embedUrl)
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(180.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                    } else if (showLiveStreamCard) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Live Stream Link: ${activeMatch.liveStreamUrl}",
                                            color = textSub,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // --- Cricbuzz-Style Unified On-Crease & Bowler Card ---
                    run {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, surfaceBg)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                // Batters Header & Strike Swap
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "🏏 BATTERS (${battingTeam?.shortCode ?: "Batting"})",
                                        color = themeAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Surface(
                                        onClick = {
                                            if (nonStrikerId != null) {
                                                val temp = strikerId
                                                strikerId = nonStrikerId
                                                nonStrikerId = temp
                                            }
                                        },
                                        color = surfaceBg,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(imageVector = Icons.Default.SwapHoriz, contentDescription = null, tint = themeAccent, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Swap Strike", color = textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                // Batters Table Header
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(surfaceBg.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("BATTER", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.3f))
                                    Text("R", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("B", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("4s", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text("6s", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text("SR", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                }

                                // Striker Row
                                if (striker != null) {
                                    val sBalls = currentInningsBalls.filter { it.strikerId == striker.id }
                                    val sRuns = sBalls.sumOf { it.runsScored }
                                    val sFaced = sBalls.count { it.extraType != ExtraType.WIDE }
                                    val s4s = sBalls.count { it.runsScored == 4 }
                                    val s6s = sBalls.count { it.runsScored == 6 }
                                    val sSR = if (sFaced > 0) String.format("%.1f", sRuns * 100.0 / sFaced) else "0.0"

                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(2.3f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).border(1.dp, themeAccent, CircleShape).background(surfaceBg)) {
                                                DriveImage(
                                                    url = striker.imageUrl,
                                                    contentDescription = striker.name,
                                                    modifier = Modifier.fillMaxSize(),
                                                    fallbackIcon = getPlayerPlaceholderIcon(striker.id, striker.name)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "${striker.name}*",
                                                color = textMain,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f)
                                            )
                                            DropdownPlayerPicker(
                                                selectedPlayer = striker,
                                                players = battingPlayers,
                                                title = "Select Striker",
                                                isCompact = true,
                                                isDarkTheme = isDarkTheme,
                                                onPlayerSelected = { strikerId = it.id }
                                            )
                                        }
                                        Text("$sRuns", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$sFaced", color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$s4s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text("$s6s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text(sSR, color = textSub, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                    }
                                }

                                // Non-Striker Row
                                val isLastBatsmanSolo = match.isLastPlayerBattingAllowed &&
                                        (nonStriker == null ||
                                        ((currentInnings == 1 && match.teamAWickets >= (battingPlayers.size - 1).coerceAtLeast(1)) ||
                                         (currentInnings == 2 && match.teamBWickets >= (battingPlayers.size - 1).coerceAtLeast(1))))

                                if (isLastBatsmanSolo) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "⚡ SOLO BATTING (NO NON-STRIKER)",
                                            color = NeonBlue,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        val remNonStrikers = battingPlayers.filter { it.id != strikerId }
                                        if (remNonStrikers.isNotEmpty()) {
                                            DropdownPlayerPicker(
                                                selectedPlayer = null,
                                                players = remNonStrikers,
                                                title = "Select Non-Striker",
                                                isCompact = true,
                                                isDarkTheme = isDarkTheme,
                                                allowNone = true,
                                                noneLabel = "No Non-Striker (Last Man)",
                                                onNoneSelected = { nonStrikerId = null },
                                                onPlayerSelected = { nonStrikerId = it.id }
                                            )
                                        }
                                    }
                                } else if (nonStriker != null) {
                                    val nsBalls = currentInningsBalls.filter { it.strikerId == nonStriker.id }
                                    val nsRuns = nsBalls.sumOf { it.runsScored }
                                    val nsFaced = nsBalls.count { it.extraType != ExtraType.WIDE }
                                    val ns4s = nsBalls.count { it.runsScored == 4 }
                                    val ns6s = nsBalls.count { it.runsScored == 6 }
                                    val nsSR = if (nsFaced > 0) String.format("%.1f", nsRuns * 100.0 / nsFaced) else "0.0"

                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(2.3f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).border(1.dp, accentNavy, CircleShape).background(surfaceBg)) {
                                                DriveImage(
                                                    url = nonStriker.imageUrl,
                                                    contentDescription = nonStriker.name,
                                                    modifier = Modifier.fillMaxSize(),
                                                    fallbackIcon = getPlayerPlaceholderIcon(nonStriker.id, nonStriker.name)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = nonStriker.name,
                                                color = textMain,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f)
                                            )
                                            DropdownPlayerPicker(
                                                selectedPlayer = nonStriker,
                                                players = battingPlayers.filter { it.id != strikerId },
                                                title = "Select Non-Striker",
                                                isCompact = true,
                                                isDarkTheme = isDarkTheme,
                                                allowNone = match.isLastPlayerBattingAllowed,
                                                noneLabel = "No Non-Striker (Last Man)",
                                                onNoneSelected = { nonStrikerId = null },
                                                onPlayerSelected = { nonStrikerId = it.id }
                                            )
                                        }
                                        Text("$nsRuns", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$nsFaced", color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$ns4s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text("$ns6s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text(nsSR, color = textSub, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                    }
                                }

                                HorizontalDivider(color = surfaceBg, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

                                // Bowler Header Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "⚡ BOWLER (${bowlingTeam?.shortCode ?: "Bowling"})",
                                        color = NeonBlue,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )

                                    DropdownPlayerPicker(
                                        selectedPlayer = bowler,
                                        players = bowlingPlayers,
                                        title = "Select Bowler",
                                        isCompact = true,
                                        isDarkTheme = isDarkTheme,
                                        onPlayerSelected = { bowlerId = it.id }
                                    )
                                }

                                Spacer(modifier = Modifier.height(3.dp))

                                // Bowler Table Header
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(surfaceBg.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("BOWLER", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.3f))
                                    Text("O", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("M", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text("R", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("W", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text("ECON", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                }

                                if (bowler != null) {
                                    val bBalls = currentInningsBalls.filter { it.bowlerId == bowler.id }
                                    val bLegal = bBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                    val bOvers = "${bLegal / 6}.${bLegal % 6}"
                                    val bRuns = bBalls.sumOf { it.runsScored + (if (it.extraType == ExtraType.WIDE || it.extraType == ExtraType.NO_BALL) it.extraRuns else 0) }
                                    val bWkts = bBalls.count { it.isWicket && it.dismissalType != DismissalType.RUN_OUT }
                                    val bEcon = if (bLegal > 0) String.format("%.2f", bRuns * 6.0 / bLegal) else "0.00"

                                    val oversMap = bBalls.groupBy { it.overNumber }
                                    val bMaidens = oversMap.count { (_, overBalls) ->
                                        val legals = overBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                        val rInOver = overBalls.sumOf { it.runsScored + it.extraRuns }
                                        legals == 6 && rInOver == 0
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(modifier = Modifier.weight(2.3f), verticalAlignment = Alignment.CenterVertically) {
                                            Box(modifier = Modifier.size(18.dp).clip(CircleShape).border(1.dp, accentNavy, CircleShape).background(surfaceBg)) {
                                                DriveImage(
                                                    url = bowler.imageUrl,
                                                    contentDescription = bowler.name,
                                                    modifier = Modifier.fillMaxSize(),
                                                    fallbackIcon = getPlayerPlaceholderIcon(bowler.id, bowler.name)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(bowler.name, color = textMain, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                        }
                                        Text(bOvers, color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$bMaidens", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text("$bRuns", color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                        Text("$bWkts", color = UnsoldRed, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                        Text(bEcon, color = textMain, fontWeight = FontWeight.Bold, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                    }
                                } else {
                                    Surface(
                                        onClick = { showChangeBowlerModal = true },
                                        color = IplGold.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, IplGold.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(imageVector = Icons.Default.PauseCircle, contentDescription = null, tint = IplGold, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "⏸️ Scoring Paused (Over Ended)",
                                                    color = themeAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = "SELECT BOWLER 🏏",
                                                color = if (isDarkTheme) IplGold else LightPitchPrimary,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // --- Over Timeline Row (inside Top Half) ---
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("THIS OVER", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold)

                        val currentOverBalls = run {
                            val legalBallsInInnings = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val currentOverIndex = legalBallsInInnings / 6
                            currentInningsBalls.filter { it.overNumber == currentOverIndex }
                        }
                        if (currentOverBalls.isEmpty()) {
                            Text("No balls bowled yet", color = textSub, fontSize = 10.sp)
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(currentOverBalls) { ball ->
                                    val text = if (ball.isWicket) "W" else if (ball.extraType != ExtraType.NONE) "${ball.runsScored}${ball.extraType.name.take(1)}" else "${ball.runsScored}"
                                    val color = if (ball.isWicket) UnsoldRed else if (ball.runsScored == 4 || ball.runsScored == 6) themeAccent else surfaceBg

                                    Surface(
                                        color = color,
                                        shape = CircleShape,
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = text,
                                                color = if (ball.runsScored == 4 || ball.runsScored == 6) Color.Black else if (ball.isWicket) Color.White else textMain,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    } // End detailsPane
                    }

                    val dialerPane: @Composable (Modifier) -> Unit = { dialerMod ->
                    Box(
                        modifier = dialerMod
                    ) {
                    if (match.status == MatchStatus.INNINGS_BREAK) {
                        run {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardBg),
                                shape = RoundedCornerShape(16.dp),
                                border = androidx.compose.foundation.BorderStroke(2.dp, themeAccent),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "🏁 INNINGS 1 COMPLETE",
                                        color = themeAccent,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val teamAName = teams.find { it.id == match.teamAId }?.name ?: "Team A"
                                    val teamBName = teams.find { it.id == match.teamBId }?.name ?: "Team B"
                                    Text(
                                        text = "$teamAName scored ${match.teamARuns}/${match.teamAWickets}",
                                        color = textMain,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "$teamBName needs ${match.teamARuns + 1} runs to win",
                                        color = textSub,
                                        fontSize = 12.sp
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    if (isEditable) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Button(
                                                onClick = {
                                                    viewModel.endActiveInnings()
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = BidGreen),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("🏏 Start Chase", fontWeight = FontWeight.ExtraBold, color = Color.White, fontSize = 13.sp, maxLines = 1)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val undone = viewModel.undoLastBall(match.id)
                                                    if (undone != null) {
                                                        Toast.makeText(context, "↩ Undone last ball", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("↩ Undo Last Ball", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!canScore || isSpectator) {
                        Surface(
                                color = NeonBlue.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Visibility,
                                            contentDescription = null,
                                            tint = NeonBlue,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "SPECTATOR LIVE MATCH VIEW",
                                            color = NeonBlue,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "You are watching live scores in read-only mode. All ball recordings, wickets, and scorecards update in real time.",
                                        color = textSub,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardBg),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, surfaceBg),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // Extras Row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("EXTRAS", color = textSub, fontSize = 9.sp, fontWeight = FontWeight.Bold)

                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            ExtraType.values().forEach { extra ->
                                                val isSel = selectedExtraType == extra
                                                Surface(
                                                    onClick = {
                                                        val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                                        val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                                                        if (bowlerId == null || isOverEndedWaitingForBowler) {
                                                            showChangeBowlerModal = true
                                                            Toast.makeText(context, "⚠️ Over completed! Please select the bowler for the next over.", Toast.LENGTH_SHORT).show()
                                                        } else {
                                                            selectedExtraType = if (isSel) ExtraType.NONE else extra
                                                        }
                                                    },
                                                    color = if (isSel) NeonBlue else surfaceBg,
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = extra.name,
                                                        color = if (isSel) Color.Black else textMain,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    val onRunClick: (Int) -> Unit = { run ->
                                        val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                        val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                                        if (bowlerId == null || isOverEndedWaitingForBowler) {
                                            showChangeBowlerModal = true
                                            Toast.makeText(context, "⚠️ Over completed! Please select the bowler for the next over.", Toast.LENGTH_SHORT).show()
                                        } else if (strikerId != null && isEditable) {
                                            if (match.status == MatchStatus.COMPLETED) {
                                                viewModel.resumeMatch(match.id)
                                            }
                                            val extraRuns = if (selectedExtraType == ExtraType.WIDE || selectedExtraType == ExtraType.NO_BALL) 1 else 0
                                            val isLegal = selectedExtraType != ExtraType.WIDE && selectedExtraType != ExtraType.NO_BALL
                                            val legalBallsBefore = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                            val overNum = legalBallsBefore / 6
                                            val ballNum = (legalBallsBefore % 6) + 1

                                            val ball = BallRecord(
                                                id = "b_${System.currentTimeMillis()}",
                                                matchId = match.id,
                                                innings = currentInnings,
                                                overNumber = overNum,
                                                ballNumber = ballNum,
                                                strikerId = strikerId ?: "",
                                                nonStrikerId = nonStrikerId,
                                                bowlerId = bowlerId ?: "",
                                                runsScored = run,
                                                extraType = selectedExtraType,
                                                extraRuns = extraRuns,
                                                commentary = "$run runs scored"
                                            )
                                            viewModel.addBallRecord(ball)
                                            selectedExtraType = ExtraType.NONE

                                            var newStriker = strikerId
                                            var newNonStriker = nonStrikerId
                                            if (run % 2 != 0 && newNonStriker != null) {
                                                val temp = newStriker
                                                newStriker = newNonStriker
                                                newNonStriker = temp
                                            }

                                            val newLegalTotal = legalBallsBefore + (if (isLegal) 1 else 0)
                                            val oversExhausted = newLegalTotal >= match.totalOvers * 6
                                            val currentRunsBefore = if (currentInnings == 1) match.teamARuns else match.teamBRuns
                                            val targetChased = currentInnings == 2 && (currentRunsBefore + run + extraRuns) >= (match.teamARuns + 1)
                                            val isOverComplete = isLegal && (ballNum == 6)
                                            if (isOverComplete && !oversExhausted && !targetChased) {
                                                if (newNonStriker != null) {
                                                    val temp = newStriker
                                                    newStriker = newNonStriker
                                                    newNonStriker = temp
                                                }
                                                lastCompletedOverBowlerId = bowlerId
                                                bowlerId = null
                                                showChangeBowlerModal = true
                                            }

                                            strikerId = newStriker
                                            nonStrikerId = newNonStriker
                                        }
                                    }

                                    // Dialer Row 1: 0, 1, 2, 3
                                    Row(
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(0, 1, 2, 3).forEach { run ->
                                            Button(
                                                onClick = { onRunClick(run) },
                                                colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(0.dp),
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                enabled = isEditable
                                            ) {
                                                Text("$run", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                            }
                                        }
                                    }

                                    // Dialer Row 2: 4, 6, WICKET
                                    Row(
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(4, 6).forEach { run ->
                                            Button(
                                                onClick = { onRunClick(run) },
                                                colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = Color.Black),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(0.dp),
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                enabled = isEditable
                                            ) {
                                                Text("$run", fontWeight = FontWeight.Black, fontSize = 22.sp)
                                            }
                                        }
                                        Button(
                                            onClick = {
                                                val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                                val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                                                if (bowlerId == null || isOverEndedWaitingForBowler) {
                                                    showChangeBowlerModal = true
                                                    Toast.makeText(context, "⚠️ Over ended! Please select the bowler for the next over.", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    if (match.status == MatchStatus.COMPLETED) {
                                                        viewModel.resumeMatch(match.id)
                                                    }
                                                    showWicketModal = true
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 6.dp),
                                            modifier = Modifier.weight(1.3f).fillMaxHeight(),
                                            enabled = isEditable
                                        ) {
                                            Icon(imageVector = Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("OUT / WKT", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1, softWrap = false)
                                        }
                                    }

                                    // Action Buttons Row: UNDO, Manual, End Inn, Declare (+ Undo Inn)
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(38.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                if (match.status == MatchStatus.COMPLETED) {
                                                    viewModel.resumeMatch(match.id)
                                                }
                                                val undone = viewModel.undoLastBall(match.id)
                                                if (undone != null) {
                                                    strikerId = undone.strikerId
                                                    nonStrikerId = undone.nonStrikerId
                                                    bowlerId = undone.bowlerId
                                                }
                                                showTargetModal = false
                                                Toast.makeText(context, "↩️ Last ball undone", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            enabled = isEditable && matchBalls.isNotEmpty()
                                        ) {
                                            Icon(imageVector = Icons.Default.Undo, contentDescription = null, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text("UNDO", fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }

                                        Button(
                                            onClick = { showClubMultipleModal = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue.copy(alpha = 0.2f), contentColor = NeonBlue),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            enabled = isEditable
                                        ) {
                                            Text("⚡ Club", fontWeight = FontWeight.ExtraBold, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }

                                        Button(
                                            onClick = { showPenaltyModal = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = IplGold.copy(alpha = 0.22f), contentColor = if (isDarkTheme) IplGold else LightPitchText),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, IplGold),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            enabled = isEditable
                                        ) {
                                            Text("⚖️ Penalty", fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }

                                        Button(
                                            onClick = { showManualOptionsModal = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, textSub.copy(alpha = 0.4f)),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                            modifier = Modifier.weight(0.95f).fillMaxHeight(),
                                            enabled = isEditable
                                        ) {
                                            Text("⋯ More", fontWeight = FontWeight.ExtraBold, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    } // End dialerPane
                    }

                    if (isLandscapeScorer) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            detailsPane(Modifier.weight(1f).fillMaxHeight())
                            VerticalDivider(color = surfaceBg, thickness = 1.dp)
                            dialerPane(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            detailsPane(Modifier.weight(1f).fillMaxWidth())
                            HorizontalDivider(color = surfaceBg, thickness = 1.dp)
                            dialerPane(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
        }
    }

    // --- End Innings Confirmation Dialog ---
    if (showEndInningsConfirmModal) {
        AlertDialog(
            onDismissRequest = { showEndInningsConfirmModal = false },
            title = { Text("End Innings $currentInnings?", color = UnsoldRed, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (currentInnings == 1)
                        "Are you sure you want to end Innings 1 now? This will declare the batting team and set the target for Innings 2."
                    else
                        "Are you sure you want to end Innings 2 now? This will complete the match.",
                    color = textSub
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.endActiveInnings()
                        showEndInningsConfirmModal = false
                        Toast.makeText(context, if (currentInnings == 1) "Innings 1 Ended! Target set. (Tap 'Undo Inn 1' to revert)" else "Innings 2 Ended!", Toast.LENGTH_LONG).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White)
                ) {
                    Text("END INNINGS NOW", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndInningsConfirmModal = false }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Undo End Innings Confirmation Dialog ---
    if (showUndoEndInningsConfirmModal) {
        AlertDialog(
            onDismissRequest = { showUndoEndInningsConfirmModal = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Replay, contentDescription = null, tint = NeonBlue)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Undo End Innings / Reopen?", color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Text(
                    text = if (activeMatch?.status == MatchStatus.COMPLETED)
                        "Are you sure you want to reopen this match? This will restore scoring mode so you can continue recording balls."
                    else
                        "Are you sure you want to reopen Innings 1? This will take the match back to the 1st innings so you can continue batting or make corrections.",
                    color = textSub,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val undone = viewModel.undoEndInnings()
                        if (undone != null) {
                            strikerId = undone.strikerId
                            nonStrikerId = undone.nonStrikerId
                            bowlerId = undone.bowlerId
                        }
                        showTargetModal = false
                        showUndoEndInningsConfirmModal = false
                        Toast.makeText(context, "↩️ Innings re-opened & last ball restored!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = Color.Black)
                ) {
                    Text("REOPEN INNINGS ↩️", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUndoEndInningsConfirmModal = false }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Direct End Match / Declare Result Dialog ---
    if (showDirectEndMatchModal && activeMatch != null) {
        val match = activeMatch!!
        val teamA = teams.find { it.id == match.teamAId }
        val teamB = teams.find { it.id == match.teamBId }

        var selectedWinnerId by remember { mutableStateOf(match.teamAId) }
        var marginType by remember { mutableStateOf("RUNS") } // RUNS, WICKETS, BALLS
        var marginInput by remember { mutableStateOf("10") }

        var teamARunsInput by remember { mutableStateOf(match.teamARuns.toString()) }
        var teamAOversInput by remember { mutableStateOf(match.teamAOversBatted.toString()) }
        var teamBRunsInput by remember { mutableStateOf(match.teamBRuns.toString()) }
        var teamBOversInput by remember { mutableStateOf(match.teamBOversBatted.toString()) }

        AlertDialog(
            onDismissRequest = { showDirectEndMatchModal = false },
            title = { Text("Declare Match Winner & NRR", color = textMain, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text("SELECT WINNING TEAM", color = themeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedWinnerId == match.teamAId,
                                onClick = { selectedWinnerId = match.teamAId },
                                label = { Text(teamA?.shortCode ?: "Team A", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = IplGold, selectedLabelColor = Color.Black)
                            )
                            FilterChip(
                                selected = selectedWinnerId == match.teamBId,
                                onClick = { selectedWinnerId = match.teamBId },
                                label = { Text(teamB?.shortCode ?: "Team B", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = IplGold, selectedLabelColor = Color.Black)
                            )
                            FilterChip(
                                selected = selectedWinnerId == "TIE",
                                onClick = { selectedWinnerId = "TIE" },
                                label = { Text("TIE / DRAW", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = NeonBlue, selectedLabelColor = Color.Black)
                            )
                        }
                    }

                    if (selectedWinnerId != "TIE") {
                        item {
                            Text("VICTORY MARGIN TYPE", color = textSub, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = marginType == "RUNS",
                                    onClick = { marginType = "RUNS" },
                                    label = { Text("By Runs", fontSize = 10.sp) }
                                )
                                FilterChip(
                                    selected = marginType == "WICKETS",
                                    onClick = { marginType = "WICKETS" },
                                    label = { Text("By Wickets", fontSize = 10.sp) }
                                )
                                FilterChip(
                                    selected = marginType == "BALLS",
                                    onClick = { marginType = "BALLS" },
                                    label = { Text("By Balls Left", fontSize = 10.sp) }
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            OutlinedTextField(
                                value = marginInput,
                                onValueChange = { marginInput = it },
                                label = { Text(when (marginType) { "RUNS" -> "Winning Margin (Runs)"; "WICKETS" -> "Wickets Left"; else -> "Balls Remaining" }) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    item {
                        Divider(color = Color.White.copy(alpha = 0.1f), modifier = Modifier.padding(vertical = 4.dp))
                        Text("FINAL SCORE & OVERS FOR NRR CALCULATION", color = NeonBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    item {
                        Text("${teamA?.name ?: "Team A"} Final Runs & Overs:", color = textSub, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = teamARunsInput,
                                onValueChange = { teamARunsInput = it },
                                label = { Text("Runs") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = teamAOversInput,
                                onValueChange = { teamAOversInput = it },
                                label = { Text("Overs (e.g. 20.0)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Text("${teamB?.name ?: "Team B"} Final Runs & Overs:", color = Color.LightGray, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = teamBRunsInput,
                                onValueChange = { teamBRunsInput = it },
                                label = { Text("Runs") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = teamBOversInput,
                                onValueChange = { teamBOversInput = it },
                                label = { Text("Overs (e.g. 18.2)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val winnerTeam = teams.find { it.id == selectedWinnerId }
                        val winnerName = winnerTeam?.name ?: if (selectedWinnerId == "TIE") "Match Tied" else "Team"
                        val valInt = marginInput.toIntOrNull() ?: 0

                        val summaryText = if (selectedWinnerId == "TIE") {
                            "Match Tied!"
                        } else {
                            when (marginType) {
                                "RUNS" -> "$winnerName won by $valInt runs"
                                "WICKETS" -> "$winnerName won by $valInt wickets"
                                else -> "$winnerName won by $valInt balls remaining"
                            }
                        }

                        val tARuns = teamARunsInput.toIntOrNull() ?: match.teamARuns
                        val tAOvers = teamAOversInput.toDoubleOrNull() ?: match.teamAOversBatted
                        val tBRuns = teamBRunsInput.toIntOrNull() ?: match.teamBRuns
                        val tBOvers = teamBOversInput.toDoubleOrNull() ?: match.teamBOversBatted

                        viewModel.endMatchDirectly(
                            matchId = match.id,
                            winnerTeamId = selectedWinnerId,
                            resultSummary = summaryText,
                            teamARuns = tARuns,
                            teamAOvers = tAOvers,
                            teamBRuns = tBRuns,
                            teamBOvers = tBOvers
                        )
                        showDirectEndMatchModal = false
                        Toast.makeText(context, "🏆 Match Completed: $summaryText", Toast.LENGTH_LONG).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.Black)
                ) {
                    Text("DECLARE WINNER 🏆", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDirectEndMatchModal = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    // --- Match Tag Selector Modal (League / Qualifier / Eliminator / Semi-Final / Final) ---
    if (showMatchTagModal && activeMatch != null) {
        val m = activeMatch!!
        AlertDialog(
            onDismissRequest = { showMatchTagModal = false },
            title = { Text("🏷️ Match Stage / Tag", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select the tag shown on this match & YouTube Live broadcast:", color = textSub, fontSize = 12.sp)
                    MatchTag.entries.forEach { tag ->
                        val selected = m.matchTag.equals(tag.name, ignoreCase = true)
                        Button(
                            onClick = {
                                viewModel.updateMatchTag(m.id, tag.name)
                                showMatchTagModal = false
                                Toast.makeText(context, "🏷️ Match tagged as ${tag.label}", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected) themeAccent else surfaceBg,
                                contentColor = if (selected) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(tag.label, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMatchTagModal = false }) { Text("Close", color = textSub) }
            },
            containerColor = cardBg
        )
    }

    // --- Manual Match Controls Modal (Retired, Declare, Change Striker, Penalty) ---
    if (showManualOptionsModal && activeMatch != null) {
        val m = activeMatch!!
        AdaptiveScoreDialog(
            onDismissRequest = { showManualOptionsModal = false },
            containerColor = cardBg,
            title = { Text("⋯ More Match Controls", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showClubMultipleModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonBlue.copy(alpha = 0.2f), contentColor = NeonBlue),
                        border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⚡ Club Multiple (NB/WD/Bye + RunOut/Runs)", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showPenaltyModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IplGold.copy(alpha = 0.2f), contentColor = if (isDarkTheme) IplGold else LightPitchText),
                        border = androidx.compose.foundation.BorderStroke(1.dp, IplGold),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⚖️ Penalty Runs (+/- Runs)", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    val curPenalty = if (currentInnings == 1) m.teamAPenaltyRuns else m.teamBPenaltyRuns
                    OutlinedButton(
                        onClick = {
                            viewModel.undoPenaltyRuns(m.id)
                            showManualOptionsModal = false
                            Toast.makeText(context, "↩️ Penalty runs reset to 0!", Toast.LENGTH_SHORT).show()
                        },
                        enabled = curPenalty != 0,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (curPenalty != 0) "↩ Undo Penalty (${if (curPenalty > 0) "+$curPenalty" else "$curPenalty"})" else "↩ Undo Penalty (None)",
                            color = if (curPenalty != 0) UnsoldRed else textSub,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showRetiredPlayerModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🩹 Retired Hurt / Resume Batting", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val tmp = strikerId
                            strikerId = nonStrikerId
                            nonStrikerId = tmp
                            showManualOptionsModal = false
                            Toast.makeText(context, "⇄ Striker swapped (Half Run / Manual)", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⇄ Change Striker (Half Run / Swap)", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showEndInningsConfirmModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed.copy(alpha = 0.85f), contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🏁 End Current Innings (${if (currentInnings == 1) "Inn 1" else "Inn 2"})", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showDirectEndMatchModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🏆 Declare Result / End Match", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    if (currentInnings == 2 || m.status == MatchStatus.COMPLETED) {
                        OutlinedButton(
                            onClick = {
                                showManualOptionsModal = false
                                showUndoEndInningsConfirmModal = true
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("↩ Undo End Innings / Reopen", color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Button(
                        onClick = {
                            showManualOptionsModal = false
                            showMatchTagModal = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🏷️ Change Match Tag (${MatchTag.fromKey(m.matchTag).label})", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManualOptionsModal = false }) { Text("Close", color = textSub) }
            }
        )
    }

    // --- Retired Hurt / Resume Batting Modal ---
    if (showRetiredPlayerModal && activeMatch != null) {
        val m = activeMatch!!
        val currentInn = m.currentInnings
        val batPlayers = if (currentInn == 1) {
            players.filter { it.soldToTeamId == m.teamAId }
        } else {
            players.filter { it.soldToTeamId == m.teamBId }
        }
        val alreadyOutIds = currentInningsBalls.filter { it.isWicket }.mapNotNull { it.dismissedPlayerId }.toSet()
        // Keep non-out players (including previously Retired Hurt players!) available so they can resume batting later
        val availableReplacements = batPlayers.filter { it.id != strikerId && it.id != nonStrikerId && !alreadyOutIds.contains(it.id) }
        var retireStriker by remember { mutableStateOf(true) }
        var replacementId by remember { mutableStateOf(availableReplacements.firstOrNull()?.id) }

        AdaptiveScoreDialog(
            onDismissRequest = { showRetiredPlayerModal = false },
            containerColor = cardBg,
            title = { Text("🩹 Retired Hurt / Resume Batting", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Retire a batter hurt without losing a wicket. They remain eligible to resume batting anytime.",
                        color = textSub,
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { retireStriker = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (retireStriker) themeAccent else surfaceBg,
                                contentColor = if (retireStriker) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Striker (${striker?.name?.take(10) ?: "-"})", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { retireStriker = false },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (!retireStriker) themeAccent else surfaceBg,
                                contentColor = if (!retireStriker) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Non-Striker (${nonStriker?.name?.take(10) ?: "-"})", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Text("Select incoming / resuming batter:", color = textSub, fontSize = 12.sp)
                    if (availableReplacements.isEmpty()) {
                        Text("No other non-out squad players available.", color = UnsoldRed, fontSize = 12.sp)
                    } else {
                        DropdownPlayerPicker(
                            selectedPlayer = availableReplacements.find { it.id == replacementId } ?: availableReplacements.first(),
                            players = availableReplacements,
                            onPlayerSelected = { replacementId = it.id }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val rep = replacementId ?: availableReplacements.firstOrNull()?.id
                        if (rep != null) {
                            val repName = batPlayers.find { it.id == rep }?.name ?: "Batter"
                            if (retireStriker) strikerId = rep else nonStrikerId = rep
                            Toast.makeText(context, "🩹 Retired Hurt! $repName is now at the crease (can resume later).", Toast.LENGTH_SHORT).show()
                        }
                        showRetiredPlayerModal = false
                    },
                    enabled = availableReplacements.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                ) {
                    Text("Confirm Retire / Resume", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRetiredPlayerModal = false }) { Text("Cancel", color = textSub) }
            }
        )
    }

    // --- Club Multiple Actions Modal (Run Out + No Ball / Wide / Bye + Runs) ---
    if (showClubMultipleModal && activeMatch != null) {
        val m = activeMatch!!
        var clubExtra by remember { mutableStateOf(ExtraType.NO_BALL) }
        var clubRuns by remember { mutableStateOf(0) }
        var clubIncludeWicket by remember { mutableStateOf(true) }
        var clubDismissedId by remember { mutableStateOf(strikerId ?: "") }
        var clubDismissalType by remember { mutableStateOf(DismissalType.RUN_OUT) }
        val alreadyOutIds = currentInningsBalls.filter { it.isWicket }.mapNotNull { it.dismissedPlayerId }.toSet()
        val availableNext = battingPlayers.filter {
            it.id != strikerId && it.id != nonStrikerId && !alreadyOutIds.contains(it.id)
        }
        var clubNextBatterId by remember { mutableStateOf(availableNext.firstOrNull()?.id) }

        val isLandscapeClub = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        AdaptiveScoreDialog(
            onDismissRequest = { showClubMultipleModal = false },
            containerColor = cardBg,
            title = { Text("⚡ Club Multiple Actions", color = NeonBlue, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                val leftCol: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Delivery / Extra Type", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExtraType.values().forEach { ex ->
                                FilterChip(
                                    selected = clubExtra == ex,
                                    onClick = { clubExtra = ex },
                                    label = { Text(ex.name.replace("_", " "), fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NeonBlue,
                                        selectedLabelColor = Color.Black,
                                        containerColor = surfaceBg,
                                        labelColor = textMain
                                    )
                                )
                            }
                        }
                        Text("2. Runs Scored on Ball ($clubRuns)", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (0..6).forEach { r ->
                                Surface(
                                    onClick = { clubRuns = r },
                                    color = if (clubRuns == r) themeAccent else surfaceBg,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                        Text("$r", color = if (clubRuns == r) Color.Black else textMain, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                val rightCol: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("3. Include Wicket / Run Out?", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Switch(checked = clubIncludeWicket, onCheckedChange = { clubIncludeWicket = it })
                        }
                        if (clubIncludeWicket) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                val sSel = clubDismissedId == strikerId
                                Surface(
                                    onClick = { clubDismissedId = strikerId ?: "" },
                                    color = if (sSel) UnsoldRed.copy(alpha = 0.25f) else surfaceBg,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (sSel) UnsoldRed else textSub.copy(alpha = 0.3f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("🏏 ${striker?.name?.take(12) ?: "Striker"}", color = textMain, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp), maxLines = 1)
                                }
                                val nsSel = clubDismissedId == nonStrikerId
                                Surface(
                                    onClick = { clubDismissedId = nonStrikerId ?: "" },
                                    color = if (nsSel) UnsoldRed.copy(alpha = 0.25f) else surfaceBg,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (nsSel) UnsoldRed else textSub.copy(alpha = 0.3f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("👤 ${nonStriker?.name?.take(12) ?: "Non-Striker"}", color = textMain, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp), maxLines = 1)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(DismissalType.RUN_OUT, DismissalType.CAUGHT, DismissalType.BOWLED, DismissalType.STUMPED, DismissalType.HIT_WICKET).forEach { dt ->
                                    FilterChip(
                                        selected = clubDismissalType == dt,
                                        onClick = { clubDismissalType = dt },
                                        label = { Text(dt.label, fontSize = 10.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = UnsoldRed,
                                            selectedLabelColor = Color.White,
                                            containerColor = surfaceBg,
                                            labelColor = textMain
                                        )
                                    )
                                }
                            }
                            if (availableNext.isNotEmpty()) {
                                DropdownPlayerPicker(
                                    selectedPlayer = availableNext.find { it.id == clubNextBatterId } ?: availableNext.first(),
                                    players = availableNext,
                                    title = "Incoming Batter",
                                    onPlayerSelected = { clubNextBatterId = it.id }
                                )
                            }
                        }
                    }
                }
                if (isLandscapeClub) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(modifier = Modifier.weight(1f)) { leftCol() }
                        Box(modifier = Modifier.weight(1f)) { rightCol() }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        leftCol()
                        rightCol()
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val legalBallsNow = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                        val isOverEndedWaitingForBowler = legalBallsNow > 0 && (legalBallsNow % 6 == 0) && (bowlerId == null || bowlerId == lastCompletedOverBowlerId)
                        if (bowlerId == null || isOverEndedWaitingForBowler) {
                            showClubMultipleModal = false
                            showChangeBowlerModal = true
                            Toast.makeText(context, "⚠️ Select bowler for the next over first.", Toast.LENGTH_SHORT).show()
                        } else if (isEditable) {
                            if (m.status == MatchStatus.COMPLETED) viewModel.resumeMatch(m.id)
                            val exRuns = if (clubExtra == ExtraType.WIDE || clubExtra == ExtraType.NO_BALL) 1 else 0
                            val isLegal = clubExtra != ExtraType.WIDE && clubExtra != ExtraType.NO_BALL
                            val overNum = legalBallsNow / 6
                            val ballNum = (legalBallsNow % 6) + 1
                            val effDismissed = clubDismissedId.ifBlank { strikerId ?: "" }
                            val ball = BallRecord(
                                id = "b_${System.currentTimeMillis()}",
                                matchId = m.id,
                                innings = currentInnings,
                                overNumber = overNum,
                                ballNumber = ballNum,
                                strikerId = strikerId ?: "",
                                nonStrikerId = nonStrikerId,
                                bowlerId = bowlerId ?: "",
                                runsScored = clubRuns,
                                extraType = clubExtra,
                                extraRuns = exRuns,
                                isWicket = clubIncludeWicket,
                                dismissalType = if (clubIncludeWicket) clubDismissalType else null,
                                dismissedPlayerId = if (clubIncludeWicket) effDismissed else null,
                                commentary = buildString {
                                    if (clubExtra != ExtraType.NONE) append("${clubExtra.name} ")
                                    append("+$clubRuns runs")
                                    if (clubIncludeWicket) append(" + ${clubDismissalType.label}")
                                }
                            )
                            viewModel.addBallRecord(ball)
                            if (clubRuns % 2 != 0 && nonStrikerId != null) {
                                val t = strikerId; strikerId = nonStrikerId; nonStrikerId = t
                            }
                            if (clubIncludeWicket) {
                                val nextId = clubNextBatterId ?: availableNext.firstOrNull()?.id
                                if (nextId != null) {
                                    if (effDismissed == strikerId) strikerId = nextId else if (effDismissed == nonStrikerId) nonStrikerId = nextId
                                } else if (m.isLastPlayerBattingAllowed) {
                                    if (effDismissed == strikerId) { strikerId = nonStrikerId; nonStrikerId = null }
                                    else if (effDismissed == nonStrikerId) nonStrikerId = null
                                }
                            }
                            if (isLegal && ballNum == 6 && (legalBallsNow + 1) < m.totalOvers * 6) {
                                if (nonStrikerId != null) {
                                    val t = strikerId; strikerId = nonStrikerId; nonStrikerId = t
                                }
                                lastCompletedOverBowlerId = bowlerId
                                bowlerId = null
                                showChangeBowlerModal = true
                            }
                            showClubMultipleModal = false
                            Toast.makeText(context, "⚡ Clubbed ball recorded!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                ) {
                    Text("Record Clubbed Ball", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClubMultipleModal = false }) { Text("Cancel", color = textSub) }
            }
        )
    }

    // --- Penalty Runs Modal (+/- Runs for Batting / Bowling Team) ---
    if (showPenaltyModal && activeMatch != null) {
        val m = activeMatch!!
        var toBatting by remember { mutableStateOf(true) }
        var penaltyRuns by remember { mutableStateOf("5") }
        AdaptiveScoreDialog(
            onDismissRequest = { showPenaltyModal = false },
            containerColor = cardBg,
            title = { Text("⚖️ Penalty Runs (+ / -)", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Adjust runs for:", color = textSub, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { toBatting = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (toBatting) themeAccent else surfaceBg,
                                contentColor = if (toBatting) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Batting Team", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { toBatting = false },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (!toBatting) themeAccent else surfaceBg,
                                contentColor = if (!toBatting) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Bowling Team", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cur = penaltyRuns.toIntOrNull() ?: 5
                                penaltyRuns = (cur - 1).coerceAtLeast(1).toString()
                            },
                            modifier = Modifier.width(48.dp)
                        ) {
                            Text("-", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        }
                        OutlinedTextField(
                            value = penaltyRuns,
                            onValueChange = { if (it.all { ch -> ch.isDigit() }) penaltyRuns = it },
                            label = { Text("Runs") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val cur = penaltyRuns.toIntOrNull() ?: 5
                                penaltyRuns = (cur + 1).coerceAtMost(50).toString()
                            },
                            modifier = Modifier.width(48.dp)
                        ) {
                            Text("+", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = {
                val pts = penaltyRuns.toIntOrNull()?.coerceIn(1, 50) ?: 5
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.applyPenaltyRuns(m.id, toBatting, -pts)
                            showPenaltyModal = false
                            Toast.makeText(context, "⚖️ -$pts runs reduced!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White)
                    ) {
                        Text("➖ Reduce (-$pts)", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            viewModel.applyPenaltyRuns(m.id, toBatting, pts)
                            showPenaltyModal = false
                            Toast.makeText(context, "⚖️ +$pts runs added!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                    ) {
                        Text("➕ Add (+$pts)", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showPenaltyModal = false }) { Text("Cancel", color = textSub) }
            }
        )
    }

    // --- Over Completed / Bowler Change Modal ---
    if (showChangeBowlerModal) {
        val eligibleBowlers = remember(bowlingPlayers, lastCompletedOverBowlerId) {
            val filtered = bowlingPlayers.filter { it.id != lastCompletedOverBowlerId }
            if (filtered.isNotEmpty()) filtered else bowlingPlayers
        }
        AdaptiveScoreDialog(
            onDismissRequest = {
                // Pause scoring on dismiss / back press
                showChangeBowlerModal = false
                bowlerId = null
                Toast.makeText(context, "⏸️ Scoring paused. Select bowler when ready to resume.", Toast.LENGTH_SHORT).show()
            },
            containerColor = cardBg,
            dismissOnClickOutside = false,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.SportsCricket, contentDescription = null, tint = IplGold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("OVER COMPLETED! ⚡", color = IplGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("The over is complete! Strike has been rotated automatically.", color = textMain, fontSize = 12.sp)
                    Text("Select new bowler from ${bowlingTeam?.name ?: "bowling team"}:", color = textSub, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                    if (eligibleBowlers.isEmpty()) {
                        Text("⚠️ No bowlers found in this team squad.", color = UnsoldRed, fontSize = 12.sp)
                    } else {
                        eligibleBowlers.forEach { b ->
                            val isSelected = bowlerId == b.id
                            Surface(
                                onClick = { bowlerId = b.id },
                                color = if (isSelected) themeAccent.copy(alpha = 0.22f) else surfaceBg,
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isSelected) themeAccent else textSub.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "⚾ ${b.name}",
                                        color = textMain,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Text("✓ SELECTED", color = themeAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }

                    if (lastCompletedOverBowlerId != null) {
                        val prevBowlerName = bowlingPlayers.find { it.id == lastCompletedOverBowlerId }?.name
                        if (prevBowlerName != null) {
                            Text(
                                text = "ℹ️ $prevBowlerName bowled the last over (cannot bowl consecutive overs).",
                                color = textSub,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (bowlerId != null) {
                            showChangeBowlerModal = false
                            Toast.makeText(context, "🎯 Bowler set: ${bowler?.name ?: "New Bowler"}", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "⚠️ Please select a bowler first", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black),
                    enabled = bowlerId != null
                ) {
                    Text("CONTINUE MATCH", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showChangeBowlerModal = false
                        bowlerId = null
                        Toast.makeText(context, "⏸️ Scoring paused. Select bowler when ready to resume.", Toast.LENGTH_SHORT).show()
                    },
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.Gray)
                ) {
                    Text("Back / Pause ⏸️", color = textSub, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // --- Optional YouTube Live Stream Setup Dialog ---
    if (showLiveStreamDialog && activeMatch != null) {
        val currentMatch = activeMatch
        AlertDialog(
            onDismissRequest = { showLiveStreamDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.PlayCircle, contentDescription = null, tint = Color(0xFFFF0000))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("YouTube Live Streaming", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Broadcast your cricket match on YouTube and display the live stream right next to real-time scores.",
                        color = textSub,
                        fontSize = 12.sp
                    )

                    // Button to request Camera permission and start direct stream + score overlay
                    Button(
                        onClick = {
                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) {
                                showLiveStreamDialog = false
                                showCameraStreamPreview = true
                            } else {
                                cameraPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF0000), contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Camera Stream & Go Live 🔴", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }

                    HorizontalDivider(color = surfaceBg, thickness = 1.dp)

                    Text(
                        text = "Once live, copy & paste the YouTube Live URL or Video ID below:",
                        color = textSub,
                        fontSize = 11.sp
                    )

                    OutlinedTextField(
                        value = streamUrlInput,
                        onValueChange = { streamUrlInput = it },
                        label = { Text("YouTube Live URL or Video ID") },
                        placeholder = { Text("https://youtube.com/live/...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = themeAccent,
                            unfocusedBorderColor = surfaceBg
                        )
                    )
                    val parsedId = extractYouTubeVideoId(streamUrlInput)
                    if (parsedId != null) {
                        Text(
                            text = "✅ Valid YouTube Video ID: $parsedId",
                            color = BidGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else if (streamUrlInput.isNotBlank()) {
                        Text(
                            text = "ℹ️ Will save link and open in YouTube browser/app.",
                            color = themeAccent,
                            fontSize = 11.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateMatchLiveStreamUrl(currentMatch.id, streamUrlInput.trim())
                        showLiveStreamDialog = false
                        showLiveStreamCard = true
                        Toast.makeText(context, "📺 YouTube Live Stream updated!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White)
                ) {
                    Text("Save Stream", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    if (currentMatch.liveStreamUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                viewModel.updateMatchLiveStreamUrl(currentMatch.id, "")
                                showLiveStreamDialog = false
                                Toast.makeText(context, "🗑️ Live stream removed", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Remove", color = UnsoldRed)
                        }
                    }
                    TextButton(onClick = { showLiveStreamDialog = false }) {
                        Text("Cancel", color = textSub)
                    }
                }
            },
            containerColor = cardBg
        )
    }

    if (showCameraStreamPreview && activeMatch != null) {
        CameraLiveBroadcastOverlayDialog(
            viewModel = viewModel,
            match = activeMatch,
            teams = teams,
            currentInningsBalls = currentInningsBalls,
            striker = striker,
            nonStriker = nonStriker,
            bowler = bowler,
            initialStreamUrl = activeMatch.liveStreamUrl,
            onSaveStreamUrl = { newUrl ->
                viewModel.updateMatchLiveStreamUrl(activeMatch.id, newUrl)
                streamUrlInput = newUrl
                showLiveStreamCard = newUrl.isNotBlank()
                Toast.makeText(
                    context,
                    if (newUrl.isNotBlank()) "📺 Live stream overlay published for Spectators!" else "⏹ Live stream ended.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onEnableBackgroundCamera = { isBackgroundCameraOn = true },
            onDismiss = { showCameraStreamPreview = false }
        )
    }

    // --- Target & Required Run Rate (RRR) Popup Modal ---
    val targetMatch = activeMatch
    if (showTargetModal && targetMatch != null) {
        val match = targetMatch
        val target = match.teamARuns + 1
        val rrr = String.format("%.2f", target.toDouble() / match.totalOvers)

        AlertDialog(
            onDismissRequest = { showTargetModal = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.EmojiEvents, contentDescription = null, tint = themeAccent)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("TARGET & REQUIRED RUN RATE", color = IplGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "${teams.find { it.id == match.teamAId }?.name ?: "Team A"} scored ${match.teamARuns}/${match.teamAWickets} in ${match.teamAOversBatted} overs",
                        color = textSub,
                        fontSize = 13.sp
                    )

                    Surface(
                        color = surfaceBg,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("TARGET FOR ${teams.find { it.id == match.teamBId }?.name ?: "TEAM B"}", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("$target RUNS", color = BidGreen, fontSize = 32.sp, fontWeight = FontWeight.Black)
                            Text("in ${match.totalOvers} Overs (${match.totalOvers * 6} Balls)", color = Color.White, fontSize = 13.sp)

                            Divider(color = Color.White.copy(alpha = 0.1f), modifier = Modifier.padding(vertical = 10.dp))

                            Text("REQUIRED RUN RATE (RRR)", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("$rrr runs/over", color = IplGold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showTargetModal = false },
                    colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black)
                ) {
                    Text("START CHASE!", fontWeight = FontWeight.ExtraBold)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Team Groups Manager Dialog (Scorer Page) ---
    if (showTeamGroupsModal && activeTournament != null) {
        val tourney = activeTournament!!
        var groupAssignments by remember(tourney.id) { mutableStateOf(tourney.teamGroups) }
        var newGroupInput by remember { mutableStateOf("") }
        val existingGroups = remember(groupAssignments) {
            (listOf("Group A", "Group B") + groupAssignments.values.filter { it.isNotBlank() }).distinct()
        }
        var customGroups by remember { mutableStateOf(existingGroups) }

        AlertDialog(
            onDismissRequest = { showTeamGroupsModal = false },
            title = { Text("👥 Tournament Team Groups", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Organize teams into groups (e.g., Group A, Group B) for group-stage fixtures:", color = textSub, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newGroupInput,
                            onValueChange = { newGroupInput = it },
                            placeholder = { Text("New group (e.g. Group C)", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val g = newGroupInput.trim()
                                if (g.isNotBlank() && g !in customGroups) {
                                    customGroups = customGroups + g
                                    newGroupInput = ""
                                }
                            },
                            enabled = newGroupInput.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text("+ Add", maxLines = 1, softWrap = false)
                        }
                    }
                    teams.forEach { team ->
                        val assigned = groupAssignments[team.id].orEmpty()
                        Surface(
                            color = surfaceBg,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${team.shortCode} • ${team.name}", color = textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        onClick = { groupAssignments = groupAssignments - team.id },
                                        color = if (assigned.isBlank()) themeAccent else cardBg,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "No Group",
                                            color = if (assigned.isBlank()) Color.Black else textSub,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    customGroups.forEach { grp ->
                                        val sel = assigned == grp
                                        Surface(
                                            onClick = { groupAssignments = groupAssignments + (team.id to grp) },
                                            color = if (sel) NeonBlue else cardBg,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = grp,
                                                color = if (sel) Color.Black else textMain,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateTournamentTeamGroups(tourney.id, groupAssignments)
                        showTeamGroupsModal = false
                        Toast.makeText(context, "✅ Team groups saved!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                ) {
                    Text("SAVE GROUPS", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTeamGroupsModal = false }) { Text("Cancel", color = textSub) }
            },
            containerColor = cardBg
        )
    }

    // --- Round-Robin Schedule Generator Dialog ---
    if (showRoundRobinModal && activeTournament != null) {
        val tourney = activeTournament!!
        val hasGroups = tourney.teamGroups.isNotEmpty()
        var useGroups by remember(tourney.id) { mutableStateOf(hasGroups) }
        var rounds by remember { mutableStateOf(1) }
        var oversStr by remember { mutableStateOf(matchOversInput.ifBlank { "5" }) }

        val previewMatchCount = remember(teams, tourney.teamGroups, useGroups, rounds) {
            val buckets = if (useGroups && tourney.teamGroups.isNotEmpty()) {
                teams.groupBy { tourney.teamGroups[it.id].orEmpty().ifBlank { "Ungrouped" } }.values.filter { it.size >= 2 }
            } else {
                listOf(teams)
            }
            buckets.sumOf { grp ->
                val n = grp.size
                (n * (n - 1) / 2) * rounds
            }
        }

        AlertDialog(
            onDismissRequest = { showRoundRobinModal = false },
            title = { Text("📅 Auto-Generate Schedule", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = NeonBlue.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("ℹ️ How Rounds Work:", color = NeonBlue, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                            Text(
                                text = "• Rounds = 1: Every team plays against every other team 1 time. For example, with 4 teams (T1, T2, T3, T4): T1 plays T2, T3 & T4; T2 plays T3 & T4; T3 plays T4 (6 matches total).\n• Rounds = 2: Every pair plays twice (home & away).",
                                color = textMain,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    if (hasGroups) {
                        Text("Schedule Mode:", color = textSub, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { useGroups = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (useGroups) themeAccent else surfaceBg,
                                    contentColor = if (useGroups) Color.Black else textMain
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("By Groups", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = { useGroups = false },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (!useGroups) themeAccent else surfaceBg,
                                    contentColor = if (!useGroups) Color.Black else textMain
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("All vs All", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    } else {
                        Text("No groups created yet — using All Teams vs All Teams (${teams.size} teams).", color = IplGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Text("Number of Rounds:", color = textSub, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(1, 2, 3).forEach { r ->
                            Button(
                                onClick = { rounds = r },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (rounds == r) themeAccent else surfaceBg,
                                    contentColor = if (rounds == r) Color.Black else textMain
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("$r ${if (r == 1) "Round" else "Rounds"}", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = oversStr,
                        onValueChange = { if (it.all { ch -> ch.isDigit() }) oversStr = it },
                        label = { Text("Overs per Match") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "📊 Preview: Will create $previewMatchCount upcoming matches.",
                        color = BidGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ov = oversStr.toIntOrNull()?.coerceIn(1, 50) ?: 5
                        val created = viewModel.generateRoundRobinSchedule(
                            tournamentId = tourney.id,
                            useGroups = useGroups,
                            rounds = rounds,
                            totalOvers = ov,
                            isLastPlayerBattingAllowed = isLastPlayerBattingAllowed
                        )
                        showRoundRobinModal = false
                        matchFilter = "UPCOMING"
                        Toast.makeText(context, "📅 Created $created upcoming matches!", Toast.LENGTH_LONG).show()
                    },
                    enabled = previewMatchCount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                ) {
                    Text("GENERATE ($previewMatchCount)", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRoundRobinModal = false }) { Text("Cancel", color = textSub) }
            },
            containerColor = cardBg
        )
    }

    // --- View / Edit Upcoming or Recent Match Dialog ---
    if (editingMatchDetails != null) {
        val m = editingMatchDetails!!
        var editTeamAId by remember(m.id) { mutableStateOf(m.teamAId) }
        var editTeamBId by remember(m.id) { mutableStateOf(m.teamBId) }
        var editOversStr by remember(m.id) { mutableStateOf(m.totalOvers.toString()) }
        var editTag by remember(m.id) { mutableStateOf(m.matchTag) }

        val teamsWithTbd = remember(teams) {
            listOf(
                Team(id = "TBD", tournamentId = activeTournament?.id ?: "", name = "TBD (To Be Called)", shortCode = "TBD", primaryColorHex = "#64748B")
            ) + teams
        }
        val canTossAndStart = m.status == MatchStatus.SCHEDULED &&
            editTeamAId.isNotBlank() && editTeamBId.isNotBlank() &&
            editTeamAId != "TBD" && editTeamBId != "TBD" && editTeamAId != editTeamBId

        AlertDialog(
            onDismissRequest = { editingMatchDetails = null },
            title = {
                Text(
                    text = if (m.status == MatchStatus.SCHEDULED) "✏️ Edit Upcoming Match" else "✏️ Edit Match Details",
                    color = themeAccent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Team 1", color = textSub, fontSize = 12.sp)
                    DropdownTeamPicker(
                        selectedTeamId = editTeamAId,
                        teams = teamsWithTbd,
                        onTeamSelected = { editTeamAId = it.id }
                    )
                    Text("Team 2", color = textSub, fontSize = 12.sp)
                    DropdownTeamPicker(
                        selectedTeamId = editTeamBId,
                        teams = teamsWithTbd.filter { it.id == "TBD" || it.id != editTeamAId },
                        onTeamSelected = { editTeamBId = it.id }
                    )
                    OutlinedTextField(
                        value = editOversStr,
                        onValueChange = { if (it.all { ch -> ch.isDigit() }) editOversStr = it },
                        label = { Text("Total Overs") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Match Stage / Tag", color = textSub, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MatchTag.entries.forEach { tag ->
                            val isSel = editTag.equals(tag.name, ignoreCase = true)
                            Surface(
                                onClick = { editTag = tag.name },
                                color = if (isSel) IplGold else surfaceBg,
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (isSel) IplGold else Color.Gray.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = tag.label,
                                    color = if (isSel) Color.Black else textMain,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (canTossAndStart) {
                        Button(
                            onClick = {
                                val ov = editOversStr.toIntOrNull()?.coerceIn(1, 50) ?: m.totalOvers
                                viewModel.updateScheduledMatch(m.id, editTeamAId, editTeamBId, ov, editTag)
                                selectedTeamAId = editTeamAId
                                selectedTeamBId = editTeamBId
                                matchOversInput = ov.toString()
                                selectedNewMatchTag = editTag
                                pendingTossMatchId = m.id
                                editingMatchDetails = null
                                showCoinTossModal = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🪙 Toss & Start This Match", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                        }
                    }

                    if (m.status == MatchStatus.SCHEDULED) {
                        OutlinedButton(
                            onClick = {
                                viewModel.deleteMatch(m.id)
                                editingMatchDetails = null
                                Toast.makeText(context, "🗑️ Upcoming match deleted", Toast.LENGTH_SHORT).show()
                            },
                            border = androidx.compose.foundation.BorderStroke(1.dp, UnsoldRed),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🗑️ Delete Match", color = UnsoldRed, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ov = editOversStr.toIntOrNull()?.coerceIn(1, 50) ?: m.totalOvers
                        viewModel.updateScheduledMatch(m.id, editTeamAId, editTeamBId, ov, editTag)
                        editingMatchDetails = null
                        Toast.makeText(context, "✅ Match updated!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.White)
                ) {
                    Text("SAVE", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingMatchDetails = null }) { Text("Cancel", color = textSub) }
            },
            containerColor = cardBg
        )
    }

    // --- Create Match Setup Dialog ---
    if (showCreateMatchModal) {
        val teamAPlayers = if (selectedTeamAId == "TBD") emptyList() else players.filter { it.soldToTeamId == selectedTeamAId }
        val teamBPlayers = if (selectedTeamBId == "TBD") emptyList() else players.filter { it.soldToTeamId == selectedTeamBId }
        val bothRealTeams = selectedTeamAId.isNotBlank() && selectedTeamBId.isNotBlank() && selectedTeamAId != "TBD" && selectedTeamBId != "TBD" && selectedTeamAId != selectedTeamBId
        val hasSquadPlayers = teamAPlayers.isNotEmpty() && teamBPlayers.isNotEmpty()

        val teamsWithTbd = remember(teams) {
            listOf(
                Team(id = "TBD", tournamentId = activeTournament?.id ?: "", name = "TBD (To Be Called)", shortCode = "TBD", primaryColorHex = "#64748B")
            ) + teams
        }

        AlertDialog(
            onDismissRequest = { showCreateMatchModal = false },
            title = { Text("Setup Cricket Match", color = textMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Select Team 1 (or TBD)", color = textSub, fontSize = 12.sp)
                    DropdownTeamPicker(
                        selectedTeamId = selectedTeamAId,
                        teams = teamsWithTbd,
                        onTeamSelected = { selectedTeamAId = it.id }
                    )

                    Text("Select Team 2 (or TBD)", color = textSub, fontSize = 12.sp)
                    DropdownTeamPicker(
                        selectedTeamId = selectedTeamBId,
                        teams = teamsWithTbd.filter { it.id == "TBD" || it.id != selectedTeamAId },
                        onTeamSelected = { selectedTeamBId = it.id }
                    )

                    if (bothRealTeams) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Team 1 Squad: ${teamAPlayers.size} players",
                                color = if (teamAPlayers.isNotEmpty()) BidGreen else UnsoldRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Team 2 Squad: ${teamBPlayers.size} players",
                                color = if (teamBPlayers.isNotEmpty()) BidGreen else UnsoldRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Text(
                            text = "ℹ️ Single team or TBD (To Be Called) is allowed for Upcoming / Semi-Final / Final fixtures. Edit later before toss.",
                            color = IplGold,
                            fontSize = 11.sp
                        )
                    }

                    Text("Match Stage / Tag", color = Color.LightGray, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MatchTag.entries.forEach { tag ->
                            val isSel = selectedNewMatchTag == tag.name
                            Surface(
                                onClick = { selectedNewMatchTag = tag.name },
                                color = if (isSel) IplGold else surfaceBg,
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (isSel) IplGold else Color.Gray.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = tag.label,
                                    color = if (isSel) Color.Black else textMain,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (!hasSquadPlayers && selectedTeamAId.isNotBlank() && selectedTeamBId.isNotBlank()) {
                        Surface(
                            color = UnsoldRed.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, UnsoldRed.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(imageVector = Icons.Default.Warning, contentDescription = null, tint = UnsoldRed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Each team must have at least 1 player in its squad before starting the match. Draft players in auction or add players to teams in the Teams tab.",
                                    color = UnsoldRed,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = matchOversInput,
                        onValueChange = { matchOversInput = it },
                        label = { Text("Match Overs Limit (e.g. 5, 10, 20)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Card(
                        colors = CardDefaults.cardColors(containerColor = surfaceBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Last Player Batting Allowed",
                                    color = themeAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "Allows the last remaining player to keep batting solo after 10 wickets fall",
                                    color = Color.Gray,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = isLastPlayerBattingAllowed,
                                onCheckedChange = { isLastPlayerBattingAllowed = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = IplGold, checkedTrackColor = StadiumDark)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val overs = matchOversInput.toIntOrNull() ?: 5
                            val t1 = selectedTeamAId.ifBlank { "TBD" }
                            val t2 = selectedTeamBId.ifBlank { "TBD" }
                            viewModel.createMatch(
                                teamAId = t1,
                                teamBId = t2,
                                totalOvers = overs,
                                isLastPlayerBattingAllowed = isLastPlayerBattingAllowed,
                                matchTag = selectedNewMatchTag
                            )
                            showCreateMatchModal = false
                            matchFilter = "UPCOMING"
                            Toast.makeText(context, "📅 Saved as Upcoming Match!", Toast.LENGTH_SHORT).show()
                        },
                        border = androidx.compose.foundation.BorderStroke(1.dp, NeonBlue),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("📅 Save Upcoming", color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            if (bothRealTeams && hasSquadPlayers) {
                                pendingTossMatchId = null
                                showCreateMatchModal = false
                                showCoinTossModal = true
                            } else if (!bothRealTeams) {
                                Toast.makeText(context, "⚠️ Select 2 real teams to Toss & Start now, or tap 'Save Upcoming'.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "⚠️ Both teams must have at least 1 player to start!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        enabled = bothRealTeams && hasSquadPlayers
                    ) {
                        Text("🪙 Toss & Start", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateMatchModal = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    // --- Interactive Coin Toss & Captain Decision Modal ---
    if (showCoinTossModal) {
        val team1 = teams.find { it.id == selectedTeamAId }
        val team2 = teams.find { it.id == selectedTeamBId }

        if (team1 != null && team2 != null) {
            CoinTossModal(
                teamA = team1,
                teamB = team2,
                isDarkTheme = isDarkTheme,
                onDismiss = { showCoinTossModal = false },
                onTossCompleted = { winnerTeam, decision ->
                    val overs = matchOversInput.toIntOrNull() ?: 5

                    // Determine Batting Team (teamAId) and Bowling Team (teamBId) based on toss winner decision
                    val (battingFirstTeamId, bowlingFirstTeamId) = if (winnerTeam.id == team1.id) {
                        if (decision == "BAT") Pair(team1.id, team2.id) else Pair(team2.id, team1.id)
                    } else {
                        if (decision == "BAT") Pair(team2.id, team1.id) else Pair(team1.id, team2.id)
                    }

                    val existingId = pendingTossMatchId
                    if (existingId != null) {
                        viewModel.updateScheduledMatch(
                            matchId = existingId,
                            teamAId = battingFirstTeamId,
                            teamBId = bowlingFirstTeamId,
                            totalOvers = overs,
                            matchTag = selectedNewMatchTag,
                            tossWinnerTeamId = winnerTeam.id,
                            tossDecision = decision
                        )
                        viewModel.selectActiveMatch(existingId)
                        pendingTossMatchId = null
                    } else {
                        viewModel.createMatch(
                            teamAId = battingFirstTeamId,
                            teamBId = bowlingFirstTeamId,
                            totalOvers = overs,
                            isLastPlayerBattingAllowed = isLastPlayerBattingAllowed,
                            tossWinnerTeamId = winnerTeam.id,
                            tossDecision = decision,
                            matchTag = selectedNewMatchTag
                        )
                    }
                    showCoinTossModal = false
                    isViewingLiveMatch = true
                    strikerId = null
                    nonStrikerId = null
                    bowlerId = null
                }
            )
        }
    }

    // --- Wicket Modal Dialog ---
    if (showWicketModal) {
        var dismissalType by remember { mutableStateOf(DismissalType.BOWLED) }
        var dismissedPlayerId by remember { mutableStateOf(strikerId ?: "") }
        var selectedNextBatsmanId by remember { mutableStateOf<String?>(null) }

        val currentWkts = if (currentInnings == 1) (activeMatch?.teamAWickets ?: 0) else (activeMatch?.teamBWickets ?: 0)
        val wicketsAfterThis = currentWkts + 1
        val squadCount = battingPlayers.size.coerceAtLeast(2)
        val allOutWickets = if (activeMatch?.isLastPlayerBattingAllowed == true) squadCount else (squadCount - 1).coerceAtLeast(1)
        val isAllOut = wicketsAfterThis >= allOutWickets

        val alreadyOutIds = currentInningsBalls.filter { it.isWicket }.mapNotNull { it.dismissedPlayerId }.toSet()
        val outIdsNow = alreadyOutIds + dismissedPlayerId
        val availableNextBatsmen = battingPlayers.filter {
            it.id != strikerId && it.id != nonStrikerId && !outIdsNow.contains(it.id)
        }

        // Initialize default next batsman
        LaunchedEffect(availableNextBatsmen) {
            if (selectedNextBatsmanId == null && availableNextBatsmen.isNotEmpty()) {
                selectedNextBatsmanId = availableNextBatsmen.firstOrNull()?.id
            }
        }

        val isLandscapeWicket = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        AdaptiveScoreDialog(
            onDismissRequest = { showWicketModal = false },
            containerColor = cardBg,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Cancel, contentDescription = null, tint = UnsoldRed, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("RECORD WICKET / OUT", color = UnsoldRed, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                }
            },
            text = {
                val leftPane: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Which Batsman Got Out?", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isStrikerSelected = dismissedPlayerId == strikerId
                            Surface(
                                onClick = { dismissedPlayerId = strikerId ?: "" },
                                color = if (isStrikerSelected) UnsoldRed.copy(alpha = 0.25f) else surfaceBg,
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, if (isStrikerSelected) UnsoldRed else textSub.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("🏏 STRIKER", color = if (isStrikerSelected) UnsoldRed else textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(striker?.name ?: "Striker", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            val isNonStrikerSelected = dismissedPlayerId == nonStrikerId
                            Surface(
                                onClick = { dismissedPlayerId = nonStrikerId ?: "" },
                                color = if (isNonStrikerSelected) UnsoldRed.copy(alpha = 0.25f) else surfaceBg,
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, if (isNonStrikerSelected) UnsoldRed else textSub.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("👤 NON-STRIKER", color = if (isNonStrikerSelected) UnsoldRed else textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(nonStriker?.name ?: "Non-Striker", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        Text("2. Dismissal Method", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(DismissalType.values()) { type ->
                                FilterChip(
                                    selected = dismissalType == type,
                                    onClick = { dismissalType = type },
                                    label = { Text(type.label, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = UnsoldRed,
                                        selectedLabelColor = Color.White,
                                        containerColor = surfaceBg,
                                        labelColor = textMain
                                    )
                                )
                            }
                        }
                    }
                }

                val rightPane: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isAllOut || availableNextBatsmen.isEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = UnsoldRed.copy(alpha = 0.2f)),
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, UnsoldRed),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("🏁 ALL OUT! ($wicketsAfterThis / $allOutWickets Wickets)", color = UnsoldRed, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (currentInnings == 1) {
                                            "Innings 1 will conclude immediately and ${bowlingTeam?.name ?: "Opponent"} will bat next!"
                                        } else {
                                            "Innings 2 concluded! Match result will be calculated automatically."
                                        },
                                        color = textMain,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        } else {
                            Text("3. Select Incoming Batsman", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = if (isLandscapeWicket) 180.dp else 140.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(availableNextBatsmen) { player ->
                                    val isSelected = selectedNextBatsmanId == player.id
                                    Surface(
                                        onClick = { selectedNextBatsmanId = player.id },
                                        color = if (isSelected) IplGold.copy(alpha = 0.25f) else surfaceBg,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, if (isSelected) IplGold else textSub.copy(alpha = 0.25f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isDarkTheme) StadiumDark else LightPitchSurface)
                                            ) {
                                                DriveImage(
                                                    url = player.imageUrl,
                                                    contentDescription = player.name,
                                                    modifier = Modifier.fillMaxSize(),
                                                    fallbackIcon = getPlayerPlaceholderIcon(player.id, player.name)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(player.name, color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                Text(player.role.label, color = textSub, fontSize = 10.sp)
                                            }
                                            if (isSelected) {
                                                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = IplGold, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLandscapeWicket) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) { leftPane() }
                        Box(modifier = Modifier.weight(1f)) { rightPane() }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        leftPane()
                        rightPane()
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val match = activeMatch
                        if (match != null && bowlerId != null && isEditable) {
                            if (match.status == MatchStatus.COMPLETED) {
                                viewModel.resumeMatch(match.id)
                            }
                            val legalBallsBefore = currentInningsBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val effectiveDismissedId = if (dismissedPlayerId.isNotBlank()) dismissedPlayerId else (strikerId ?: "")
                            val dismissedPlayerObj = players.find { it.id == effectiveDismissedId }

                            val ball = BallRecord(
                                id = "b_${System.currentTimeMillis()}",
                                matchId = match.id,
                                innings = currentInnings,
                                overNumber = legalBallsBefore / 6,
                                ballNumber = (legalBallsBefore % 6) + 1,
                                strikerId = strikerId ?: "",
                                nonStrikerId = nonStrikerId,
                                bowlerId = bowlerId ?: "",
                                runsScored = 0,
                                isWicket = true,
                                dismissalType = dismissalType,
                                dismissedPlayerId = effectiveDismissedId,
                                commentary = "WICKET! ${dismissedPlayerObj?.name ?: "Batsman"} ${dismissalType.label}"
                            )
                            viewModel.addBallRecord(ball)

                            if (!isAllOut && availableNextBatsmen.isNotEmpty()) {
                                val nextId = selectedNextBatsmanId ?: availableNextBatsmen.firstOrNull()?.id
                                if (effectiveDismissedId == strikerId) {
                                    strikerId = nextId
                                } else if (effectiveDismissedId == nonStrikerId) {
                                    nonStrikerId = nextId
                                }
                            } else if (!isAllOut && match.isLastPlayerBattingAllowed) {
                                // Last player batting alone: keep surviving batter on strike with no non-striker
                                if (effectiveDismissedId == strikerId) {
                                    strikerId = nonStrikerId
                                    nonStrikerId = null
                                } else if (effectiveDismissedId == nonStrikerId) {
                                    nonStrikerId = null
                                }
                            }

                            // Check end of over on wicket ball
                            if ((legalBallsBefore + 1) % 6 == 0 && nonStrikerId != null && !isAllOut) {
                                val temp = strikerId
                                strikerId = nonStrikerId
                                nonStrikerId = temp
                                lastCompletedOverBowlerId = bowlerId
                                bowlerId = null
                                showChangeBowlerModal = true
                            }

                            showWicketModal = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White)
                ) {
                    Text(if (isAllOut) "RECORD WICKET & END INNINGS 🏁" else "RECORD DISMISSAL", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWicketModal = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    // --- Declare Winner Modal (Concluded match pop-up with Victory Animation) ---
    if (showDeclareWinnerPopup && activeMatch != null && activeMatch.status == MatchStatus.COMPLETED) {
        val match = activeMatch
        val winnerTeam = teams.find { it.id == match.winnerTeamId }
        val teamA = teams.find { it.id == match.teamAId }
        val teamB = teams.find { it.id == match.teamBId }
        val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "victoryPulse")
        val trophyScale by infiniteTransition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.15f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(650),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "trophyScale"
        )

        val isLandscapeWin = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        AdaptiveScoreDialog(
            onDismissRequest = { showDeclareWinnerPopup = false },
            containerColor = cardBg,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(themeAccent.copy(alpha = 0.16f))
                            .border(1.5.dp, themeAccent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = null,
                            tint = themeAccent,
                            modifier = Modifier.size((24 * trophyScale).dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "✨ 🏆 VICTORY! 🏆 ✨",
                            color = themeAccent,
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp
                        )
                        Text(
                            text = match.resultSummary.ifBlank { if (winnerTeam != null) "${winnerTeam.name} won!" else "Match Tied!" },
                            color = textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            },
            text = {
                val summaryBlock: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = surfaceBg),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(teamA?.name ?: "Team A", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${match.teamARuns}/${match.teamAWickets} (${match.teamAOversBatted} ov)", color = textMain, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(teamB?.name ?: "Team B", color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${match.teamBRuns}/${match.teamBWickets} (${match.teamBOversBatted} ov)", color = textMain, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                }
                            }
                        }
                        Text(
                            text = "Saved in match history. Inspect full scorecards or undo/edit if needed.",
                            color = textSub,
                            fontSize = 10.sp
                        )
                    }
                }

                val actionsBlock: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                showDeclareWinnerPopup = false
                                selectedMatchForScorecard = match
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("VIEW SCORECARD 📊", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        if (canScore) {
                            Button(
                                onClick = {
                                    showDeclareWinnerPopup = false
                                    attemptCreateMatch()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = surfaceBg, contentColor = textMain),
                                border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(imageVector = Icons.Default.AddCircle, contentDescription = null, tint = themeAccent, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("+ CREATE NEXT MATCH 🏏", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                            if (isEditable) {
                                OutlinedButton(
                                    onClick = {
                                        showDeclareWinnerPopup = false
                                        viewModel.resumeMatch(match.id)
                                        viewModel.undoLastBall(match.id)
                                        Toast.makeText(context, "✏️ Last ball undone! Match reopened.", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = themeAccent),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent.copy(alpha = 0.6f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(imageVector = Icons.Default.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("UNDO LAST BALL & EDIT ✏️", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }

                if (isLandscapeWin) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(modifier = Modifier.weight(1f)) { summaryBlock() }
                        Box(modifier = Modifier.weight(1f)) { actionsBlock() }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        summaryBlock()
                        actionsBlock()
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDeclareWinnerPopup = false }) {
                    Text("DISMISS", color = textSub, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        )
    }

    // --- Cricbuzz-Style Full Scorecard Modal for Any Clicked Match ---
    if (selectedMatchForScorecard != null) {
        val targetMatch = selectedMatchForScorecard!!
        val targetMatchBalls = remember(targetMatch, ballRecords) {
            ballRecords.filter { it.matchId == targetMatch.id }
        }
        val isTargetEditable = viewModel.isMatchEditable(targetMatch)
        val teamA = teams.find { it.id == targetMatch.teamAId }
        val teamB = teams.find { it.id == targetMatch.teamBId }
        var selectedScorecardInnings by remember { mutableStateOf(targetMatch.currentInnings) }
        val innBalls = targetMatchBalls.filter { it.innings == selectedScorecardInnings }
        val innBattingTeamId = if (selectedScorecardInnings == 1) targetMatch.teamAId else targetMatch.teamBId
        val innBowlingTeamId = if (selectedScorecardInnings == 1) targetMatch.teamBId else targetMatch.teamAId
        val innBattingTeam = teams.find { it.id == innBattingTeamId }
        val innBowlingTeam = teams.find { it.id == innBowlingTeamId }

        AlertDialog(
            onDismissRequest = { selectedMatchForScorecard = null },
            title = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CRICBUZZ SCORECARD",
                            color = themeAccent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    CricketShareHelper.shareMatchScorecard(context, targetMatch, teamA, teamB, ballRecords, players)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Share, contentDescription = "Share Scorecard", tint = themeAccent, modifier = Modifier.size(16.dp))
                            }
                            FilterChip(
                                selected = selectedScorecardInnings == 1,
                                onClick = { selectedScorecardInnings = 1 },
                                label = { Text("Inn 1: ${teamA?.shortCode ?: "T1"}", fontSize = 10.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = themeAccent,
                                    selectedLabelColor = if (isDarkTheme) Color.Black else Color.White,
                                    containerColor = surfaceBg,
                                    labelColor = textMain
                                )
                            )
                            FilterChip(
                                selected = selectedScorecardInnings == 2,
                                onClick = { selectedScorecardInnings = 2 },
                                label = { Text("Inn 2: ${teamB?.shortCode ?: "T2"}", fontSize = 10.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = themeAccent,
                                    selectedLabelColor = if (isDarkTheme) Color.Black else Color.White,
                                    containerColor = surfaceBg,
                                    labelColor = textMain
                                )
                            )
                        }
                    }
                    if (targetMatch.resultSummary.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "🏆 ${targetMatch.resultSummary}",
                            color = BidGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Header banner for current innings
                    item {
                        val innRuns = if (selectedScorecardInnings == 1) targetMatch.teamARuns else targetMatch.teamBRuns
                        val innWkts = if (selectedScorecardInnings == 1) targetMatch.teamAWickets else targetMatch.teamBWickets
                        val innOvers = if (selectedScorecardInnings == 1) targetMatch.teamAOversBatted else targetMatch.teamBOversBatted

                        Card(
                            colors = CardDefaults.cardColors(containerColor = surfaceBg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${innBattingTeam?.name ?: "Batting"} Innings",
                                    color = textMain,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$innRuns / $innWkts ($innOvers ov)",
                                    color = themeAccent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    // --- BATTING SECTION ---
                    item {
                        Text("BATTING TABLE", color = themeAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(surfaceBg.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Batter", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.3f))
                            Text("R", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                            Text("B", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                            Text("4s", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                            Text("6s", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                            Text("SR", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                        }
                    }

                    // List each batsman who batted
                    val battedPlayerIds = innBalls.map { it.strikerId }.distinct()
                    val dismissedPlayerIds = innBalls.filter { it.isWicket }.mapNotNull { it.dismissedPlayerId }.distinct()
                    val allInningsBatsmenIds = (battedPlayerIds + dismissedPlayerIds).distinct()

                    if (allInningsBatsmenIds.isEmpty()) {
                        item {
                            Text("No batting records yet for this innings.", color = textSub, fontSize = 11.sp, modifier = Modifier.padding(6.dp))
                        }
                    } else {
                        items(allInningsBatsmenIds) { pId ->
                            val p = players.find { it.id == pId }
                            val pBalls = innBalls.filter { it.strikerId == pId }
                            val pRuns = pBalls.sumOf { it.runsScored }
                            val pFaced = pBalls.count { it.extraType != ExtraType.WIDE }
                            val p4s = pBalls.count { it.runsScored == 4 }
                            val p6s = pBalls.count { it.runsScored == 6 }
                            val pSR = if (pFaced > 0) String.format("%.1f", pRuns * 100.0 / pFaced) else "0.0"
                            val wicketBall = innBalls.find { it.isWicket && it.dismissedPlayerId == pId }
                            val isOut = wicketBall != null
                            val statusStr = if (isOut) {
                                val bName = players.find { it.id == wicketBall?.bowlerId }?.name ?: ""
                                "${wicketBall?.dismissalType?.label ?: "Out"} ${if (bName.isNotBlank()) "b $bName" else ""}"
                            } else {
                                "not out *"
                            }

                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(2.3f)) {
                                        Text(p?.name ?: pId, color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(statusStr, color = if (isOut) textSub else BidGreen, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("$pRuns", color = if (pRuns >= 50) themeAccent else textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("$pFaced", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                    Text("$p4s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text("$p6s", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                    Text(pSR, color = textSub, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                                }
                                HorizontalDivider(color = textMain.copy(alpha = 0.05f), modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }

                    // Extras
                    item {
                        val wides = innBalls.count { it.extraType == ExtraType.WIDE }
                        val noBalls = innBalls.count { it.extraType == ExtraType.NO_BALL }
                        val byes = innBalls.sumOf { if (it.extraType == ExtraType.BYE) it.extraRuns else 0 }
                        val legByes = innBalls.sumOf { if (it.extraType == ExtraType.LEG_BYE) it.extraRuns else 0 }
                        val totalExtras = innBalls.sumOf { it.extraRuns }

                        Surface(
                            color = surfaceBg,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Extras", color = textSub, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text("$totalExtras (wd $wides, nb $noBalls, b $byes, lb $legByes)", color = textMain, fontSize = 11.sp)
                            }
                        }
                    }

                    // --- BOWLING SECTION ---
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("BOWLING TABLE", color = if (isDarkTheme) NeonBlue else LightPitchText, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(surfaceBg.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bowler", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.3f))
                            Text("O", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                            Text("M", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                            Text("R", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                            Text("W", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                            Text("ECON", color = textSub, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                        }
                    }

                    val bowlingPlayerIds = innBalls.map { it.bowlerId }.distinct()
                    if (bowlingPlayerIds.isEmpty()) {
                        item {
                            Text("No bowling records yet for this innings.", color = textSub, fontSize = 11.sp, modifier = Modifier.padding(6.dp))
                        }
                    } else {
                        items(bowlingPlayerIds) { bId ->
                            val b = players.find { it.id == bId }
                            val bBalls = innBalls.filter { it.bowlerId == bId }
                            val bLegal = bBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                            val bOvers = "${bLegal / 6}.${bLegal % 6}"
                            val bRuns = bBalls.sumOf { it.runsScored + (if (it.extraType == ExtraType.WIDE || it.extraType == ExtraType.NO_BALL) it.extraRuns else 0) }
                            val bWkts = bBalls.count { it.isWicket && it.dismissalType != DismissalType.RUN_OUT }
                            val bEcon = if (bLegal > 0) String.format("%.2f", bRuns * 6.0 / bLegal) else "0.00"

                            val oversMap = bBalls.groupBy { it.overNumber }
                            val bMaidens = oversMap.count { (_, overBalls) ->
                                val legals = overBalls.count { it.extraType != ExtraType.WIDE && it.extraType != ExtraType.NO_BALL }
                                val rInOver = overBalls.sumOf { it.runsScored + it.extraRuns }
                                legals == 6 && rInOver == 0
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(b?.name ?: bId, color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(2.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(bOvers, color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                Text("$bMaidens", color = textSub, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                Text("$bRuns", color = textMain, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.7f))
                                Text("$bWkts", color = UnsoldRed, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                                Text(bEcon, color = if (isDarkTheme) NeonBlue else LightPitchText, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                            }
                            HorizontalDivider(color = textMain.copy(alpha = 0.05f), modifier = Modifier.padding(vertical = 2.dp))
                        }
                    }

                    // Fall of Wickets
                    val wicketsList = innBalls.filter { it.isWicket }
                    if (wicketsList.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("FALL OF WICKETS", color = UnsoldRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        item {
                            val fowString = wicketsList.mapIndexed { index, wBall ->
                                val outP = players.find { it.id == wBall.dismissedPlayerId }?.name ?: "Batter"
                                val runsAtWicket = innBalls.takeWhile { it.id != wBall.id }.sumOf { it.runsScored + it.extraRuns } + wBall.runsScored + wBall.extraRuns
                                "${index + 1}-$runsAtWicket ($outP, ${wBall.overNumber}.${wBall.ballNumber} ov)"
                            }.joinToString(", ")

                            Surface(
                                color = surfaceBg,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(fowString, color = textSub, fontSize = 10.sp, modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (canScore && isTargetEditable) {
                        Button(
                            onClick = {
                                viewModel.selectActiveMatch(targetMatch.id)
                                viewModel.resumeMatch(targetMatch.id)
                                viewModel.undoLastBall(targetMatch.id)
                                selectedMatchForScorecard = null
                                Toast.makeText(context, "✏️ Last ball undone! Match reopened for live scoring.", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("UNDO LAST BALL & EDIT MATCH ✏️", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            CricketShareHelper.shareMatchScorecard(context, targetMatch, teamA, teamB, ballRecords, players)
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = themeAccent, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("SHARE SCORECARD 📤", fontWeight = FontWeight.Bold, color = themeAccent, fontSize = 11.sp)
                    }
                    TextButton(
                        onClick = { selectedMatchForScorecard = null },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold, color = textSub)
                    }
                }
            },
            containerColor = cardBg
        )
    }
}

// --- Clickable Cricbuzz-Style Match History Card ---
@Composable
fun MatchHistoryCard(
    match: Match,
    teams: List<Team>,
    isEditable: Boolean,
    isDarkTheme: Boolean,
    cardBg: Color,
    surfaceBg: Color,
    textMain: Color,
    textSub: Color,
    themeAccent: Color,
    onClick: () -> Unit = {},
    onEnterLiveClick: () -> Unit = onClick,
    onScorecardClick: () -> Unit = onClick,
    onShareClick: (() -> Unit)? = null,
    onEditClick: (() -> Unit)? = null
) {
    val teamA = teams.find { it.id == match.teamAId }
    val teamB = teams.find { it.id == match.teamBId }
    val isCompleted = match.status == MatchStatus.COMPLETED
    val isUpcoming = match.status == MatchStatus.SCHEDULED
    val mTag = MatchTag.fromKey(match.matchTag)

    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            when {
                isUpcoming -> IplGold.copy(alpha = 0.6f)
                !isCompleted -> BidGreen.copy(alpha = 0.6f)
                else -> surfaceBg
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (isUpcoming && onEditClick != null) onEditClick() else onEnterLiveClick()
            }
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header: Status badge, Match Tag, Group & Overs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
                ) {
                    Surface(
                        color = when {
                            isUpcoming -> IplGold.copy(alpha = 0.18f)
                            !isCompleted -> BidGreen.copy(alpha = 0.15f)
                            else -> themeAccent.copy(alpha = 0.15f)
                        },
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = when {
                                isUpcoming -> "UPCOMING 📅"
                                !isCompleted -> "● LIVE (INN ${match.currentInnings})"
                                else -> "COMPLETED 🏆"
                            },
                            color = when {
                                isUpcoming -> IplGold
                                !isCompleted -> BidGreen
                                else -> themeAccent
                            },
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    Surface(color = surfaceBg, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = mTag.shortLabel,
                            color = if (mTag == MatchTag.FINAL || mTag == MatchTag.SEMIFINAL) IplGold else textMain,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    if (match.groupName.isNotBlank()) {
                        Surface(color = NeonBlue.copy(alpha = 0.15f), shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = match.groupName,
                                color = NeonBlue,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Surface(
                        color = surfaceBg,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "${match.totalOvers} Ov",
                            color = textSub,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (onEditClick != null) {
                        IconButton(
                            onClick = onEditClick,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Edit, contentDescription = "Edit Match", tint = NeonBlue, modifier = Modifier.size(14.dp))
                        }
                    }
                    if (onShareClick != null) {
                        IconButton(
                            onClick = onShareClick,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = "Share Match", tint = themeAccent, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Scores for both teams:
            // Team A
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(parseColorHex(teamA?.primaryColorHex.orEmpty())),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(teamA?.shortCode?.take(3) ?: "TBD", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = teamA?.name ?: "TBD (To Be Called)",
                        color = textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${match.teamARuns}/${match.teamAWickets} (${match.teamAOversBatted} ov)",
                    color = textMain,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Team B
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(parseColorHex(teamB?.primaryColorHex.orEmpty())),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(teamB?.shortCode?.take(3) ?: "TBD", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = teamB?.name ?: "TBD (To Be Called)",
                        color = textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${match.teamBRuns}/${match.teamBWickets} (${match.teamBOversBatted} ov)",
                    color = textMain,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            // Result or Live Equation Summary
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = surfaceBg, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(6.dp))

            val statusMessage = when {
                match.resultSummary.isNotBlank() -> "🏆 ${match.resultSummary}"
                isUpcoming -> "📅 Upcoming ${mTag.label} • Tap to Edit or Toss"
                !isCompleted && match.currentInnings == 2 -> {
                    val target = match.teamARuns + 1
                    val needed = (target - match.teamBRuns).coerceAtLeast(0)
                    val totalBalls = match.totalOvers * 6
                    val fullOvers = match.teamBOversBatted.toInt()
                    val partialBalls = ((match.teamBOversBatted * 10).toInt() % 10)
                    val ballsBowled = (fullOvers * 6) + partialBalls
                    val ballsLeft = (totalBalls - ballsBowled).coerceAtLeast(0)
                    "🎯 ${teamB?.name ?: "TBD"} need $needed runs in $ballsLeft balls"
                }
                !isCompleted -> "⚡ Innings 1: ${teamA?.name ?: "TBD"} batting (${match.teamAOversBatted} ov)"
                else -> "🏆 Match Completed"
            }

            Text(
                text = statusMessage,
                color = if (isCompleted) BidGreen else themeAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Card Action Buttons (Enter Live Scorer, Scorecard, Share)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onEnterLiveClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isCompleted) BidGreen else themeAccent,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(imageVector = Icons.Default.SportsCricket, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (!isCompleted) "LIVE SCORER 🏏" else "VIEW MATCH 🏏",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                OutlinedButton(
                    onClick = onScorecardClick,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent)
                ) {
                    Icon(imageVector = Icons.Default.Assessment, contentDescription = null, tint = themeAccent, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Scorecard",
                        color = themeAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (onShareClick != null) {
                    OutlinedButton(
                        onClick = onShareClick,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.5f))
                    ) {
                        Icon(imageVector = Icons.Default.Share, contentDescription = "Share", tint = if (isDarkTheme) NeonBlue else LightPitchPrimary, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

// --- Coin Flip & Captain Decision Component ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoinTossModal(
    teamA: Team,
    teamB: Team,
    isDarkTheme: Boolean = true,
    onDismiss: () -> Unit,
    onTossCompleted: (tossWinnerTeam: Team, decision: String) -> Unit
) {
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    var callSelection by remember { mutableStateOf("HEADS") }
    var isFlipping by remember { mutableStateOf(false) }
    var flipResult by remember { mutableStateOf<String?>(null) }
    var tossWinner by remember { mutableStateOf<Team?>(null) }
    var captainDecision by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!isFlipping) onDismiss() },
        title = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🪙 COIN TOSS ARENA", color = themeAccent, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text("Flip the coin to determine Batting or Bowling choice", color = textSub, fontSize = 12.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "${teamA.name}  VS  ${teamB.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )

                if (flipResult == null) {
                    Text("Select Toss Call for ${teamA.shortCode}:", color = Color.LightGray, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilterChip(
                            selected = callSelection == "HEADS",
                            onClick = { callSelection = "HEADS" },
                            label = { Text("🪙 HEADS", fontWeight = FontWeight.Bold, fontSize = 13.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IplGold,
                                selectedLabelColor = Color.Black,
                                containerColor = StadiumSurface,
                                labelColor = Color.White
                            )
                        )

                        FilterChip(
                            selected = callSelection == "TAILS",
                            onClick = { callSelection = "TAILS" },
                            label = { Text("🪙 TAILS", fontWeight = FontWeight.Bold, fontSize = 13.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IplGold,
                                selectedLabelColor = Color.Black,
                                containerColor = StadiumSurface,
                                labelColor = Color.White
                            )
                        )
                    }
                }

                // Coin Graphic
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .clip(CircleShape)
                        .border(3.5.dp, IplGold, CircleShape)
                        .background(StadiumSurface),
                    contentAlignment = Alignment.Center
                ) {
                    val currentDisplay = flipResult ?: callSelection
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = if (currentDisplay == "HEADS") "👑" else "🦁", fontSize = 28.sp)
                        Text(
                            text = currentDisplay,
                            color = IplGold,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }
                }

                if (tossWinner != null) {
                    Surface(
                        color = BidGreen.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "🎉 ${tossWinner?.name ?: ""} WON THE TOSS!",
                                color = if (isDarkTheme) BidGreen else Color(0xFF15803D),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = "Captain, choose to Bat or Bowl first:", color = textMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { captainDecision = "BAT" },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (captainDecision == "BAT") IplGold else StadiumDark,
                                        contentColor = if (captainDecision == "BAT") Color.Black else Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("🏏 ELECT TO BAT", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                }

                                Button(
                                    onClick = { captainDecision = "BOWL" },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (captainDecision == "BOWL") NeonBlue else StadiumDark,
                                        contentColor = if (captainDecision == "BOWL") Color.Black else Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("⚡ ELECT TO BOWL", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (flipResult == null) {
                Button(
                    onClick = {
                        if (!isFlipping) {
                            isFlipping = true
                            scope.launch {
                                delay(1200)
                                val outcomes = listOf("HEADS", "TAILS")
                                val landed = outcomes.random()
                                flipResult = landed
                                tossWinner = if (landed == callSelection) teamA else teamB
                                isFlipping = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black),
                    enabled = !isFlipping
                ) {
                    Text(if (isFlipping) "FLIPPING..." else "FLIP COIN NOW 🪙", fontWeight = FontWeight.ExtraBold)
                }
            } else {
                Button(
                    onClick = {
                        val w = tossWinner
                        val d = captainDecision
                        if (w != null && d != null) {
                            onTossCompleted(w, d)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BidGreen, contentColor = Color.Black),
                    enabled = tossWinner != null && captainDecision != null
                ) {
                    Text("START MATCH 🚀", fontWeight = FontWeight.ExtraBold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onDismiss() },
                enabled = !isFlipping
            ) {
                Text("Cancel", color = textSub)
            }
        },
        containerColor = cardBg
    )
}

@Composable
fun DropdownPlayerPicker(
    selectedPlayer: Player?,
    players: List<Player>,
    title: String = "Select Player",
    isCompact: Boolean = false,
    isDarkTheme: Boolean = true,
    allowNone: Boolean = false,
    noneLabel: String = "No Non-Striker (Last Man)",
    onNoneSelected: (() -> Unit)? = null,
    onPlayerSelected: (Player) -> Unit
) {
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val surfaceBg = if (isDarkTheme) StadiumSurface else LightPitchSurface
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    var showDialog by remember { mutableStateOf(false) }

    if (isCompact) {
        Surface(
            onClick = { showDialog = true },
            color = surfaceBg,
            shape = RoundedCornerShape(4.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Change", color = themeAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, tint = themeAccent, modifier = Modifier.size(12.dp))
            }
        }
    } else {
    Surface(
        onClick = { showDialog = true },
        color = surfaceBg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedPlayer != null) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .border(1.dp, themeAccent, CircleShape)
                        .background(if (isDarkTheme) StadiumDark else LightPitchSurface)
                ) {
                    DriveImage(
                        url = selectedPlayer.imageUrl,
                        contentDescription = selectedPlayer.name,
                        modifier = Modifier.fillMaxSize(),
                        fallbackIcon = getPlayerPlaceholderIcon(selectedPlayer.id, selectedPlayer.name)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            Text(
                text = selectedPlayer?.name ?: "Select Player",
                color = textMain,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, tint = themeAccent, modifier = Modifier.size(14.dp))
        }
    }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(title, color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                if (players.isEmpty()) {
                    Text("No players available for selection.", color = textSub, fontSize = 13.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (allowNone && onNoneSelected != null) {
                            item {
                                Surface(
                                    onClick = {
                                        onNoneSelected()
                                        showDialog = false
                                    },
                                    color = if (selectedPlayer == null) NeonBlue.copy(alpha = 0.2f) else surfaceBg,
                                    shape = RoundedCornerShape(8.dp),
                                    border = if (selectedPlayer == null) androidx.compose.foundation.BorderStroke(1.dp, NeonBlue) else null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("⚡ $noneLabel", color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        items(players) { player ->
                            val isSelected = player.id == selectedPlayer?.id
                            Surface(
                                onClick = {
                                    onPlayerSelected(player)
                                    showDialog = false
                                },
                                color = if (isSelected) themeAccent.copy(alpha = 0.2f) else surfaceBg,
                                shape = RoundedCornerShape(8.dp),
                                border = if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, themeAccent) else null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(if (isDarkTheme) StadiumDark else LightPitchCard)
                                    ) {
                                        DriveImage(
                                            url = player.imageUrl,
                                            contentDescription = player.name,
                                            modifier = Modifier.fillMaxSize(),
                                            fallbackIcon = getPlayerPlaceholderIcon(player.id, player.name)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(player.name, color = textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(player.role.label, color = textSub, fontSize = 10.sp)
                                    }
                                    if (isSelected) {
                                        Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = themeAccent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Close", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }
}

@Composable
fun DropdownTeamPicker(
    selectedTeamId: String,
    teams: List<Team>,
    isDarkTheme: Boolean = true,
    onTeamSelected: (Team) -> Unit
) {
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val surfaceBg = if (isDarkTheme) StadiumSurface else LightPitchSurface
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    var expanded by remember { mutableStateOf(false) }
    val selectedTeam = teams.find { it.id == selectedTeamId }

    Box {
        Surface(
            onClick = { expanded = true },
            color = surfaceBg,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedTeam?.name ?: "Tap to choose team",
                    color = textMain,
                    fontWeight = FontWeight.Bold
                )
                Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, tint = themeAccent)
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(cardBg)
        ) {
            teams.forEach { team ->
                DropdownMenuItem(
                    text = { Text(team.name, color = textMain) },
                    onClick = {
                        onTeamSelected(team)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun AdaptiveScoreDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    containerColor: Color,
    dismissOnClickOutside: Boolean = true
) {
    val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    if (!isLandscape) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = dismissOnClickOutside),
            title = title,
            text = text,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            containerColor = containerColor
        )
    } else {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = dismissOnClickOutside
            )
        ) {
            Surface(
                color = containerColor,
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 720.dp)
                    .heightIn(max = 335.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    title()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    ) {
                        text()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (dismissButton != null) {
                            dismissButton()
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        confirmButton()
                    }
                }
            }
        }
    }
}
