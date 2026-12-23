package cricket.player.auction.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cricket.player.auction.model.Tournament
import cricket.player.auction.model.formatIplCurrency
import cricket.player.auction.ui.components.StatChip
import cricket.player.auction.ui.theme.*
import cricket.player.auction.ui.components.*
import cricket.player.auction.viewmodel.AuctionViewModel

import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentScreen(
    viewModel: AuctionViewModel,
    onTournamentClick: (Tournament) -> Unit,
    onNavigateToAuction: () -> Unit = {},
    onNavigateToScorer: () -> Unit = {},
    onOpenIplArchive: () -> Unit = {},
    exportTrigger: Int = 0,
    importTrigger: Int = 0
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val tournaments by viewModel.tournaments.collectAsState()
    val isMasterAdmin by viewModel.isMasterAdminMode.collectAsState()
    val activeTournamentId by viewModel.activeTournamentId.collectAsState()
    val teams by viewModel.allTeams.collectAsState()
    val players by viewModel.allPlayers.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var showInviteCodeDialog by remember { mutableStateOf(false) }
    var editingTournament by remember { mutableStateOf<Tournament?>(null) }
    var deletingTournament by remember { mutableStateOf<Tournament?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val pinnedTournamentIds by viewModel.pinnedTournamentIds.collectAsState()

    val teamCountsByTourney = remember(teams) { teams.groupingBy { it.tournamentId }.eachCount() }
    val playerCountsByTourney = remember(players) { players.groupingBy { it.tournamentId }.eachCount() }

    val (regularTournaments, iplArchivedTournaments) = remember(
        tournaments,
        searchQuery,
        pinnedTournamentIds,
        teamCountsByTourney,
        playerCountsByTourney,
        isMasterAdmin
    ) {
        val q = searchQuery.trim()
        val filtered = if (q.isEmpty()) {
            tournaments
        } else {
            tournaments.filter { t ->
                t.name.contains(q, ignoreCase = true) ||
                    t.adminCode.contains(q, ignoreCase = true) ||
                    t.scorerInviteCode.contains(q, ignoreCase = true) ||
                    t.spectatorInviteCode.contains(q, ignoreCase = true)
            }
        }
        val comparator = compareByDescending<Tournament> { it.id in pinnedTournamentIds }
            .thenByDescending { t ->
                val tc = teamCountsByTourney[t.id] ?: 0
                val pc = playerCountsByTourney[t.id] ?: 0
                tc > 0 || pc > 0
            }
            .thenByDescending { it.createdAt }

        val sorted = filtered.sortedWith(comparator)
        if (isMasterAdmin) {
            val archived = sorted.filter { it.name.contains("ipl", ignoreCase = true) && it.id !in pinnedTournamentIds }
            val main = sorted.filterNot { it.name.contains("ipl", ignoreCase = true) && it.id !in pinnedTournamentIds }
            main to archived
        } else {
            sorted to emptyList()
        }
    }

    val currentUser by viewModel.currentUser.collectAsState()
    val isSpectator = currentUser?.role == cricket.player.auction.model.UserRole.SPECTATOR
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val surfaceBg = if (isDarkTheme) StadiumSurface else LightPitchSurface
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val screenBg = if (isDarkTheme) StadiumDark else LightPitchBackground

    // Export Backup File Launcher
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val json = viewModel.exportDatabaseJson()
                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(json.toByteArray())
                }
                Toast.makeText(context, "Database exported & saved to file!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(context, "Failed to export: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Import Backup File Launcher
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val json = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    inputStream.bufferedReader().use { it.readText() }
                }
                if (json != null && viewModel.importDatabaseJson(json)) {
                    Toast.makeText(context, "Database restored successfully!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "Invalid JSON database backup file", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(context, "Failed to import: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(exportTrigger) {
        if (exportTrigger > 0) {
            val fileName = "cricket_backup_${System.currentTimeMillis()}.json"
            exportLauncher.launch(fileName)
        }
    }

    LaunchedEffect(importTrigger) {
        if (importTrigger > 0) {
            importLauncher.launch("*/*")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = IplGold,
                contentColor = Color.Black
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "New Tournament")
            }
        },
        containerColor = screenBg
    ) { innerPadding ->
        val emptyScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(
                    if (tournaments.isEmpty()) {
                        Modifier
                            .verticalScroll(emptyScrollState)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .padding(bottom = 88.dp)
                    } else {
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "CRICKET TOURNAMENT HUB",
                        color = themeAccent,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Click a tournament card to enter its workspace dashboard",
                        color = textSub,
                        fontSize = 12.sp
                    )
                }
            }

            // --- Admin & Team Join Code Banner ---
            Card(
                colors = CardDefaults.cardColors(containerColor = if (isDarkTheme) StadiumCardDark else LightPitchSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, IplGold.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = IplGold.copy(alpha = 0.2f),
                            shape = CircleShape,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.VpnKey,
                                    contentDescription = null,
                                    tint = IplGold,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "JOIN AS ADMIN / USER",
                                color = if (isDarkTheme) Color.White else LightPitchText,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                            Text(
                                text = "Enter Admin Code or invite code",
                                color = if (isDarkTheme) Color.Gray else LightPitchSecondary,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = { showInviteCodeDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = IplGold, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text(
                            text = "ENTER CODE 🔑",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (tournaments.isEmpty()) {
                EmptyStateGuideCard(
                    mainIcon = Icons.Default.EmojiEvents,
                    badgeText = "START YOUR TOURNAMENT",
                    title = "No Tournaments Joined Yet 🏆",
                    description = "Welcome to Cricket Auction Arena! Create your custom tournament or join an existing league using an Admin, Scorer, or Captain invite code.",
                    steps = listOf(
                        GuideStep(
                            stepNumber = 1,
                            title = "Create Tournament or Join Code",
                            description = "Tap '+ Create New' to setup name and purse budget, or enter an invite code to join.",
                            icon = Icons.Default.EmojiEvents
                        ),
                        GuideStep(
                            stepNumber = 2,
                            title = "Add Teams & Player Pool",
                            description = "Configure franchise short codes, purse values, and player base prices with photos.",
                            icon = Icons.Default.Shield
                        ),
                        GuideStep(
                            stepNumber = 3,
                            title = "Live Auction & Cricbuzz Scorer",
                            description = "Draft players in real-time, spin wheel, schedule matches, and calculate live MVP stats!",
                            icon = Icons.Default.SportsCricket
                        )
                    ),
                    primaryButtonText = "+ CREATE NEW 🏆",
                    onPrimaryClick = { showCreateDialog = true },
                    secondaryButtonText = "🔑 JOIN CODE",
                    onSecondaryClick = { showInviteCodeDialog = true },
                    isDarkTheme = isDarkTheme,
                    accentColor = themeAccent
                )
            } else {

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search tournament by name or code...", color = textSub, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = themeAccent, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = textSub, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = themeAccent,
                        unfocusedBorderColor = textSub.copy(alpha = 0.35f),
                        focusedTextColor = textMain,
                        unfocusedTextColor = textMain
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                )

                Text(
                    text = "SELECT TOURNAMENT WORKSPACE (${regularTournaments.size + iplArchivedTournaments.size})",
                    color = textSub,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                val renderTournamentCard: @Composable (Tournament) -> Unit = { tourney ->
                    val isActive = tourney.id == activeTournamentId
                    val isPinned = tourney.id in pinnedTournamentIds
                    val tCount = teamCountsByTourney[tourney.id] ?: 0
                    val pCount = playerCountsByTourney[tourney.id] ?: 0

                        Card(
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectTournament(tourney.id)
                                    onTournamentClick(tourney)
                                },
                            border = if (isActive) androidx.compose.foundation.BorderStroke(1.5.dp, themeAccent) else androidx.compose.foundation.BorderStroke(1.dp, surfaceBg)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(imageVector = Icons.Default.EmojiEvents, contentDescription = null, tint = themeAccent)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = tourney.name,
                                            color = textMain,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 17.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            softWrap = true
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (tourney.isOfflineOnly || tourney.id.startsWith("demo_")) {
                                            StatChip(text = "OFFLINE DEMO", backgroundColor = themeAccent.copy(alpha = 0.2f), textColor = themeAccent)
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }

                                        if (isActive) {
                                            StatChip(text = "ACTIVE", backgroundColor = BidGreen.copy(alpha = 0.2f), textColor = if (isDarkTheme) BidGreen else LightPitchText)
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }

                                        // Pin / Unpin to top
                                        IconButton(onClick = {
                                            viewModel.togglePinTournament(tourney.id)
                                            Toast.makeText(
                                                context,
                                                if (!isPinned) "📌 Pinned '${tourney.name}' to top" else "Unpinned '${tourney.name}'",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.PushPin,
                                                contentDescription = if (isPinned) "Unpin Tournament" else "Pin Tournament to Top",
                                                tint = if (isPinned) IplGold else textSub.copy(alpha = 0.55f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }

                                        // Edit Button
                                        if (isMasterAdmin || !isSpectator) {
                                            IconButton(onClick = { editingTournament = tourney }) {
                                                Icon(imageVector = Icons.Default.Edit, contentDescription = "Edit Tournament", tint = themeAccent, modifier = Modifier.size(18.dp))
                                            }

                                            // Delete Button
                                            IconButton(onClick = { deletingTournament = tourney }) {
                                                Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete Tournament", tint = UnsoldRed, modifier = Modifier.size(18.dp))
                                            }
                                        }

                                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp))
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    StatChip(text = "Purse: ${tourney.defaultPurse.formatIplCurrency()}", backgroundColor = surfaceBg, textColor = textSub)
                                    StatChip(text = "Teams: $tCount", backgroundColor = surfaceBg, textColor = textMain)
                                    StatChip(text = "Players: $pCount", backgroundColor = surfaceBg, textColor = textMain)
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (tourney.adminCode.isNotBlank()) {
                                        Surface(
                                            color = if (isDarkTheme) IplGold.copy(alpha = 0.15f) else LightPitchSurface,
                                            shape = RoundedCornerShape(8.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 40.dp)
                                                .clickable {
                                                    clipboardManager.setText(AnnotatedString(tourney.adminCode))
                                                    Toast.makeText(context, "🔑 Admin Code ${tourney.adminCode} copied!", Toast.LENGTH_SHORT).show()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(imageVector = Icons.Default.VpnKey, contentDescription = null, tint = themeAccent, modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "ADMIN: ${tourney.adminCode}",
                                                    color = textMain,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Spacer(modifier = Modifier.weight(1f))
                                                Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = themeAccent, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }

                                    if (tourney.scorerInviteCode.isNotBlank()) {
                                        Surface(
                                            color = if (isDarkTheme) NeonBlue.copy(alpha = 0.15f) else LightPitchSurface,
                                            shape = RoundedCornerShape(8.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 40.dp)
                                                .clickable {
                                                    clipboardManager.setText(AnnotatedString(tourney.scorerInviteCode))
                                                    Toast.makeText(context, "🔑 Scorer Code ${tourney.scorerInviteCode} copied!", Toast.LENGTH_SHORT).show()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(imageVector = Icons.Default.VpnKey, contentDescription = null, tint = if (isDarkTheme) NeonBlue else LightPitchPrimary, modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "SCORER: ${tourney.scorerInviteCode}",
                                                    color = textMain,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Spacer(modifier = Modifier.weight(1f))
                                                Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = if (isDarkTheme) NeonBlue else LightPitchPrimary, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Button(
                                    onClick = {
                                        viewModel.selectTournament(tourney.id)
                                        onTournamentClick(tourney)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isActive) (if (isDarkTheme) IplGold else LightPitchPrimary) else (if (isDarkTheme) StadiumSurface else LightPitchSurface),
                                        contentColor = if (isActive) (if (isDarkTheme) Color.Black else Color.White) else textMain
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GridView,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isActive) "OPEN ACTIVE WORKSPACE ⚡" else "ENTER WORKSPACE 🏆",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                }

                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(regularTournaments, key = { it.id }) { tourney ->
                        renderTournamentCard(tourney)
                    }

                    if (isMasterAdmin && iplArchivedTournaments.isNotEmpty()) {
                        item(key = "ipl_archive_folder") {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = if (isDarkTheme) StadiumSurface else LightPitchContainer),
                                shape = RoundedCornerShape(14.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenIplArchive() }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(imageVector = Icons.Default.Folder, contentDescription = null, tint = themeAccent, modifier = Modifier.size(22.dp))
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = "📦 IPL Archive Folder",
                                                color = textMain,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.sp
                                            )
                                            Text(
                                                text = "Tap to open ${iplArchivedTournaments.size} IPL tournaments in separate page",
                                                color = textSub,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Open IPL Archive",
                                        tint = themeAccent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Create Tournament Dialog ---
    if (showCreateDialog) {
        var tourneyName by remember { mutableStateOf("") }
        var purseStr by remember { mutableStateOf("100.0") }
        var maxSlotsStr by remember { mutableStateOf("25") }
        var maxOverseasStr by remember { mutableStateOf("8") }
        var autoAssignLastAtAvg by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create New Tournament", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = tourneyName,
                        onValueChange = { tourneyName = it },
                        label = { Text("Tournament Name") },
                        placeholder = { Text("e.g. IPL 2026 Mega Auction") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = purseStr,
                        onValueChange = { purseStr = it },
                        label = { Text("Team Purse Budget (in ₹ Cr)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = maxSlotsStr,
                        onValueChange = { maxSlotsStr = it },
                        label = { Text("Max Squad Slots per Team") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = maxOverseasStr,
                        onValueChange = { maxOverseasStr = it },
                        label = { Text("Max Overseas Slots per Team") },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { autoAssignLastAtAvg = !autoAssignLastAtAvg }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = autoAssignLastAtAvg,
                            onCheckedChange = { autoAssignLastAtAvg = it },
                            colors = CheckboxDefaults.colors(checkedColor = themeAccent)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Last Player Auto-Assign at Average Price",
                                color = textMain,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Equal distribution per set; last 2 captains play a 5-Q math quiz (+,-,×,÷) for 2nd-last spin.",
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
                        val purse = purseStr.toDoubleOrNull() ?: 100.0
                        val slots = maxSlotsStr.toIntOrNull() ?: 25
                        val overseas = maxOverseasStr.toIntOrNull() ?: 8

                        val tourney = viewModel.createTournament(tourneyName, purse, slots, overseas, autoAssignLastAtAvg)
                        showCreateDialog = false
                        onTournamentClick(tourney)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                    enabled = tourneyName.isNotBlank()
                ) {
                    Text("CREATE & ENTER DASHBOARD", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Edit Tournament Dialog ---
    if (editingTournament != null) {
        val target = editingTournament!!
        var editName by remember(target) { mutableStateOf(target.name) }
        var editPurseStr by remember(target) { mutableStateOf(target.defaultPurse.toString()) }
        var editSlotsStr by remember(target) { mutableStateOf(target.maxSlots.toString()) }
        var editOverseasStr by remember(target) { mutableStateOf(target.maxOverseas.toString()) }

        AlertDialog(
            onDismissRequest = { editingTournament = null },
            title = { Text("Edit Tournament", color = textMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Tournament Name") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = editPurseStr,
                        onValueChange = { editPurseStr = it },
                        label = { Text("Team Purse Budget (in ₹ Cr)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = editSlotsStr,
                        onValueChange = { editSlotsStr = it },
                        label = { Text("Max Squad Slots per Team") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = editOverseasStr,
                        onValueChange = { editOverseasStr = it },
                        label = { Text("Max Overseas Slots per Team") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val purse = editPurseStr.toDoubleOrNull() ?: target.defaultPurse
                        val slots = editSlotsStr.toIntOrNull() ?: target.maxSlots
                        val overseas = editOverseasStr.toIntOrNull() ?: target.maxOverseas

                        val updated = target.copy(
                            name = editName,
                            defaultPurse = purse,
                            maxSlots = slots,
                            maxOverseas = overseas
                        )
                        viewModel.updateTournament(updated)
                        editingTournament = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                    enabled = editName.isNotBlank()
                ) {
                    Text("SAVE CHANGES", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTournament = null }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Delete Confirmation Dialog ---
    if (deletingTournament != null) {
        val target = deletingTournament!!
        AlertDialog(
            onDismissRequest = { deletingTournament = null },
            title = { Text("Delete Tournament?", color = UnsoldRed, fontWeight = FontWeight.Bold) },
            text = {
                Text("Are you sure you want to delete '${target.name}' and all associated teams and players?", color = textSub)
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteTournament(target.id)
                        deletingTournament = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White)
                ) {
                    Text("DELETE TOURNAMENT", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTournament = null }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }

    // --- Admin / Team / Scorer Invite Code Dialog ---
    if (showInviteCodeDialog) {
        var inviteCodeInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showInviteCodeDialog = false },
            title = { Text("Enter Admin Code or Invite Code 🔑", color = textMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the autogenerated Admin joining code (e.g. ADM1234), Team Captain code, or Scorer code to claim your access and sync live.",
                        color = textSub,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = inviteCodeInput,
                        onValueChange = { if (it.length <= 12) inviteCodeInput = it.uppercase() },
                        label = { Text("Joining / Admin Code") },
                        placeholder = { Text("e.g. ADM84K or SC1234") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val input = inviteCodeInput.trim()
                        viewModel.joinWithCodeAsync(input) { success, message ->
                            if (success) {
                                showInviteCodeDialog = false
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                if (message.contains("Scorer")) {
                                    onNavigateToScorer()
                                } else if (message.contains("Captain") || message.contains("Admin")) {
                                    onNavigateToAuction()
                                }
                            } else {
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = if (isDarkTheme) Color.Black else Color.White),
                    enabled = inviteCodeInput.trim().length >= 3
                ) {
                    Text("JOIN / CLAIM ACCESS 🚀", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showInviteCodeDialog = false }) {
                    Text("Cancel", color = textSub)
                }
            },
            containerColor = cardBg
        )
    }
}

@Composable
fun IplArchiveScreen(
    viewModel: AuctionViewModel,
    onTournamentClick: (Tournament) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val tournaments by viewModel.tournaments.collectAsState()
    val activeTournamentId by viewModel.activeTournamentId.collectAsState()
    val teams by viewModel.allTeams.collectAsState()
    val players by viewModel.allPlayers.collectAsState()
    val pinnedTournamentIds by viewModel.pinnedTournamentIds.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()

    val themeAccent = if (isDarkTheme) IplGold else LightPitchPrimary
    val cardBg = if (isDarkTheme) StadiumCardDark else LightPitchCard
    val surfaceBg = if (isDarkTheme) StadiumSurface else LightPitchSurface
    val textMain = if (isDarkTheme) Color.White else LightPitchText
    val textSub = if (isDarkTheme) Color.Gray else LightPitchSecondary
    val screenBg = if (isDarkTheme) StadiumDark else LightPitchBackground

    var searchQuery by remember { mutableStateOf("") }
    var editingTournament by remember { mutableStateOf<Tournament?>(null) }
    var deletingTournament by remember { mutableStateOf<Tournament?>(null) }

    val teamCountsByTourney = remember(teams) { teams.groupingBy { it.tournamentId }.eachCount() }
    val playerCountsByTourney = remember(players) { players.groupingBy { it.tournamentId }.eachCount() }

    val archivedIplList = remember(tournaments, searchQuery, pinnedTournamentIds, teamCountsByTourney, playerCountsByTourney) {
        val q = searchQuery.trim()
        tournaments
            .filter { it.name.contains("ipl", ignoreCase = true) }
            .filter { t ->
                q.isEmpty() ||
                    t.name.contains(q, ignoreCase = true) ||
                    t.adminCode.contains(q, ignoreCase = true) ||
                    t.scorerInviteCode.contains(q, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<Tournament> { it.id in pinnedTournamentIds }
                    .thenByDescending { t -> (teamCountsByTourney[t.id] ?: 0) > 0 || (playerCountsByTourney[t.id] ?: 0) > 0 }
                    .thenByDescending { it.createdAt }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBg)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = "📦 IPL ARCHIVE (${archivedIplList.size})",
            color = themeAccent,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Click any IPL tournament to open its workspace",
            color = textSub,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search IPL tournaments...", color = textSub, fontSize = 12.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = themeAccent, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = textSub, modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = themeAccent,
                unfocusedBorderColor = textSub.copy(alpha = 0.35f),
                focusedTextColor = textMain,
                unfocusedTextColor = textMain
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(archivedIplList, key = { it.id }) { tourney ->
                val isActive = tourney.id == activeTournamentId
                val isPinned = tourney.id in pinnedTournamentIds
                val tCount = teamCountsByTourney[tourney.id] ?: 0
                val pCount = playerCountsByTourney[tourney.id] ?: 0

                Card(
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.selectTournament(tourney.id)
                            onTournamentClick(tourney)
                        },
                    border = if (isActive) androidx.compose.foundation.BorderStroke(1.5.dp, themeAccent) else androidx.compose.foundation.BorderStroke(1.dp, surfaceBg)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.EmojiEvents, contentDescription = null, tint = themeAccent)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = tourney.name,
                                    color = textMain,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { viewModel.togglePinTournament(tourney.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.PushPin,
                                        contentDescription = "Pin",
                                        tint = if (isPinned) IplGold else textSub.copy(alpha = 0.55f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { editingTournament = tourney }) {
                                    Icon(imageVector = Icons.Default.Edit, contentDescription = "Edit", tint = themeAccent, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { deletingTournament = tourney }) {
                                    Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete", tint = UnsoldRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatChip(text = "Purse: ${tourney.defaultPurse.formatIplCurrency()}", backgroundColor = surfaceBg, textColor = textSub)
                            StatChip(text = "Teams: $tCount", backgroundColor = surfaceBg, textColor = textMain)
                            StatChip(text = "Players: $pCount", backgroundColor = surfaceBg, textColor = textMain)
                        }

                        if (tourney.adminCode.isNotBlank() || tourney.scorerInviteCode.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (tourney.adminCode.isNotBlank()) {
                                    Surface(
                                        color = if (isDarkTheme) IplGold.copy(alpha = 0.15f) else LightPitchSurface,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, themeAccent.copy(alpha = 0.4f)),
                                        modifier = Modifier.weight(1f).clickable {
                                            clipboardManager.setText(AnnotatedString(tourney.adminCode))
                                            Toast.makeText(context, "🔑 Admin Code ${tourney.adminCode} copied!", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("ADMIN: ${tourney.adminCode}", color = textMain, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                if (tourney.scorerInviteCode.isNotBlank()) {
                                    Surface(
                                        color = if (isDarkTheme) NeonBlue.copy(alpha = 0.15f) else LightPitchSurface,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, (if (isDarkTheme) NeonBlue else LightPitchPrimary).copy(alpha = 0.4f)),
                                        modifier = Modifier.weight(1f).clickable {
                                            clipboardManager.setText(AnnotatedString(tourney.scorerInviteCode))
                                            Toast.makeText(context, "🔑 Scorer Code ${tourney.scorerInviteCode} copied!", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("SCORER: ${tourney.scorerInviteCode}", color = textMain, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                viewModel.selectTournament(tourney.id)
                                onTournamentClick(tourney)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isActive) themeAccent else surfaceBg,
                                contentColor = if (isActive) (if (isDarkTheme) Color.Black else Color.White) else textMain
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(
                                text = if (isActive) "OPEN ACTIVE WORKSPACE ⚡" else "ENTER WORKSPACE 🏆",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    if (editingTournament != null) {
        val t = editingTournament!!
        var editName by remember(t.id) { mutableStateOf(t.name) }
        var editPurse by remember(t.id) { mutableStateOf(t.defaultPurse.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { editingTournament = null },
            title = { Text("Edit Tournament", color = textMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = editName, onValueChange = { editName = it }, label = { Text("Tournament Name") }, singleLine = true)
                    OutlinedTextField(value = editPurse, onValueChange = { if (it.all { c -> c.isDigit() }) editPurse = it }, label = { Text("Default Purse (Crores)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateTournament(
                            t.copy(
                                name = editName.trim(),
                                defaultPurse = editPurse.toDoubleOrNull() ?: t.defaultPurse
                            )
                        )
                        editingTournament = null
                    },
                    enabled = editName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = Color.Black)
                ) { Text("SAVE CHANGES", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { editingTournament = null }) { Text("Cancel", color = textSub) } },
            containerColor = cardBg
        )
    }

    if (deletingTournament != null) {
        val t = deletingTournament!!
        AlertDialog(
            onDismissRequest = { deletingTournament = null },
            title = { Text("Delete Tournament?", color = UnsoldRed, fontWeight = FontWeight.Bold) },
            text = { Text("Delete '${t.name}' and all its teams & players?", color = textMain) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteTournament(t.id)
                        deletingTournament = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UnsoldRed, contentColor = Color.White)
                ) { Text("DELETE", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { deletingTournament = null }) { Text("Cancel", color = textSub) } },
            containerColor = cardBg
        )
    }
}

