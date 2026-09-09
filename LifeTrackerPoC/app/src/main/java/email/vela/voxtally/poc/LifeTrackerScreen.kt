package email.vela.voxtally.poc

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeTrackerScreen(viewModel: GameViewModel) {
    val state by viewModel.state.collectAsState()
    var showSettingsDialog by remember { mutableStateOf(false) }

    if (state.showStartupDownloadPrompt) {
        StartupDownloadPromptDialog(
            onDownload = { viewModel.processIntent(GameIntent.TriggerAiModelDownload) },
            onDismiss = { viewModel.processIntent(GameIntent.DismissStartupDownloadPrompt) }
        )
    }

    if (state.showDownloadCompletePrompt) {
        DownloadCompleteDialog(
            onSwitchToAi = {
                viewModel.processIntent(GameIntent.SetDeterministicMode(false))
                viewModel.processIntent(GameIntent.DismissDownloadCompletePrompt)
            },
            onDismiss = { viewModel.processIntent(GameIntent.DismissDownloadCompletePrompt) }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            state = state,
            onDismiss = { showSettingsDialog = false },
            onSetDeterministicMode = { enabled -> viewModel.processIntent(GameIntent.SetDeterministicMode(enabled)) },
            onTriggerDownload = { viewModel.processIntent(GameIntent.TriggerAiModelDownload) }
        )
    }

    val toggleMode = {
        if (state.aiCapability.status == AiModelStatus.AVAILABLE) {
            viewModel.processIntent(GameIntent.SetDeterministicMode(!state.isDeterministicMode))
        } else {
            showSettingsDialog = true
        }
    }

    if (state.isSetupPhase) {
        SetupScreen(
            state = state,
            onOpenSettings = { showSettingsDialog = true },
            onToggleMode = toggleMode,
            onStartGame = { names, life ->
                viewModel.processIntent(GameIntent.StartGame(names, life))
            }
        )
    } else {
        TrackerScreen(
            state = state,
            viewModel = viewModel,
            onOpenSettings = { showSettingsDialog = true },
            onToggleMode = toggleMode
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun TrackerScreen(
    state: GameState,
    viewModel: GameViewModel,
    onOpenSettings: () -> Unit = {},
    onToggleMode: () -> Unit = {}
) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSpeaker by remember { mutableStateOf(state.players.firstOrNull()?.name ?: "Player 1") }
    var selectedPlayerForCmdrBreakdown by remember { mutableStateOf<Player?>(null) }

    val speechEngine = remember { SpeechEngineProvider.create(context.applicationContext) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, speechEngine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                speechEngine.stopListening()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            speechEngine.destroy()
        }
    }

    val isListening by speechEngine.isListening.collectAsState()
    val partialText by speechEngine.partialText.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            speechEngine.startListening(
                onFinalResult = { text ->
                    viewModel.processIntent(GameIntent.SubmitTextCommand(text, activeSpeaker))
                },
                onError = { error ->
                    viewModel.processIntent(GameIntent.ShowError(error))
                }
            )
        } else {
            viewModel.processIntent(GameIntent.ShowError("Microphone permission is required for voice commands."))
        }
    }

    val toggleMic = {
        if (isListening) {
            speechEngine.stopListening()
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                speechEngine.startListening(
                    onFinalResult = { text ->
                        viewModel.processIntent(GameIntent.SubmitTextCommand(text, activeSpeaker))
                    },
                    onError = { error ->
                        viewModel.processIntent(GameIntent.ShowError(error))
                    }
                )
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { errorMsg ->
            val result = snackbarHostState.showSnackbar(
                message = errorMsg,
                actionLabel = "Copy",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                clipboardManager.setText(AnnotatedString(errorMsg))
            }
            viewModel.processIntent(GameIntent.ClearError)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Voxtally") },
                actions = {
                    AiModeChip(
                        state = state,
                        onChipClick = onToggleMode
                    )
                    IconButton(
                        onClick = onOpenSettings
                    ) {
                        Text("⚙️", fontSize = 18.sp)
                    }
                    IconButton(
                        onClick = { viewModel.processIntent(GameIntent.UndoLastAction) },
                        enabled = !state.isLoading
                    ) {
                        Text("Undo")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(state.players) { player ->
                    val isSelected = activeSpeaker == player.name
                    val isThisPlayerListening = isListening && isSelected

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .combinedClickable(
                                enabled = !state.isLoading,
                                onClick = {
                                    if (isListening && isSelected) {
                                        speechEngine.stopListening()
                                    } else {
                                        if (isListening) {
                                            speechEngine.stopListening()
                                        }
                                        activeSpeaker = player.name
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            speechEngine.startListening(
                                                onFinalResult = { text ->
                                                    viewModel.processIntent(GameIntent.SubmitTextCommand(text, activeSpeaker))
                                                },
                                                onError = { error ->
                                                    viewModel.processIntent(GameIntent.ShowError(error))
                                                }
                                            )
                                        } else {
                                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                onLongClick = {
                                    selectedPlayerForCmdrBreakdown = player
                                }
                            ),
                        border = if (isSelected) BorderStroke(2.5.dp, if (isThisPlayerListening) Color(0xFFBA1A1A) else MaterialTheme.colorScheme.primary) else null,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(Color(player.colorArgb), CircleShape)
                                )
                                Text(
                                    text = player.name,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = "${player.life}",
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )

                            val hasPoison = player.poison > 0
                            val activeCmdrEntries = player.commanderDamage.filter { it.value > 0 }
                            val hasCmdrDmg = activeCmdrEntries.isNotEmpty()

                            if (hasPoison || hasCmdrDmg) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    maxItemsInEachRow = 3
                                ) {
                                    if (hasPoison) {
                                        Surface(
                                            color = Color(0xFFD7F5DC), // Dedicated Toxic Green (distinct from all player colors)
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "☠ ${player.poison}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF1B5E20),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    activeCmdrEntries.forEach { (sourceId, dmg) ->
                                        val sourcePlayer = state.players.firstOrNull { it.id == sourceId }
                                        val sourceName = sourcePlayer?.name ?: "Cmdr"
                                        val theme = AVAILABLE_PLAYER_COLORS.firstOrNull { it.primary == sourcePlayer?.colorArgb }
                                        val chipBg = theme?.let { Color(it.container) } ?: Color(0xFFCCE8EA)
                                        val chipText = theme?.let { Color(it.onContainer) } ?: Color(0xFF004F58)

                                        Surface(
                                            color = chipBg,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "⚔ $sourceName: $dmg",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = chipText,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            val statusText = if (isThisPlayerListening) "🔴 Listening..." else if (hasCmdrDmg) "Tap: speak • Hold: details" else "Tap to speak"
                            val statusColor = when {
                                isThisPlayerListening -> Color(0xFFBA1A1A)
                                isSelected -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Text(
                                text = statusText,
                                fontSize = 11.sp,
                                color = statusColor,
                                fontWeight = if (isThisPlayerListening || isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            if (isListening) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🔴", fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (!partialText.isNullOrBlank()) "$activeSpeaker: \"$partialText\"" else "Listening to $activeSpeaker...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (state.lastLog != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    Text(
                        text = state.lastLog ?: "",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { toggleMic() },
                    enabled = !state.isLoading
                ) {
                    Text(if (isListening) "⏹" else "🎤", fontSize = 24.sp)
                }

                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Or type as $activeSpeaker...") },
                    singleLine = true,
                    enabled = !state.isLoading
                )
                
                Spacer(modifier = Modifier.width(8.dp))
                
                Button(
                    enabled = !state.isLoading && inputText.isNotBlank(),
                    onClick = { 
                        keyboardController?.hide()
                        viewModel.processIntent(GameIntent.SubmitTextCommand(inputText, activeSpeaker))
                        inputText = ""
                    }
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    } else {
                        Text("Send")
                    }
                }
            }
        }
    }

    selectedPlayerForCmdrBreakdown?.let { targetPlayer ->
        val currentPlayer = state.players.firstOrNull { it.id == targetPlayer.id } ?: targetPlayer
        val activeEntries = currentPlayer.commanderDamage.filter { it.value > 0 }

        AlertDialog(
            onDismissRequest = { selectedPlayerForCmdrBreakdown = null },
            title = {
                Text(
                    text = "Commander Damage: ${currentPlayer.name}",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeEntries.isEmpty()) {
                        Text(
                            text = "No commander damage taken yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        activeEntries.forEach { (sourceId, amount) ->
                            val sourcePlayer = state.players.firstOrNull { it.id == sourceId }
                            val sourceName = sourcePlayer?.name ?: "Unknown Commander"
                            val theme = AVAILABLE_PLAYER_COLORS.firstOrNull { it.primary == sourcePlayer?.colorArgb }
                            val chipBg = theme?.let { Color(it.container) } ?: Color(0xFFCCE8EA)
                            val chipText = theme?.let { Color(it.onContainer) } ?: Color(0xFF004F58)
                            val dotColor = sourcePlayer?.let { Color(it.colorArgb) } ?: Color(0xFF004F58)

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .background(dotColor, CircleShape)
                                        )
                                        Text("⚔", fontSize = 16.sp)
                                        Text(
                                            text = sourceName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Surface(
                                        color = chipBg,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "$amount / 21",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = chipText,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedPlayerForCmdrBreakdown = null }) {
                    Text("Done")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    state: GameState,
    onOpenSettings: () -> Unit = {},
    onToggleMode: () -> Unit = {},
    onStartGame: (List<String>, Int) -> Unit
) {
    var playerCount by remember { mutableStateOf(4) }
    var startingLife by remember { mutableStateOf(40) }
    
    // Remember list of names. Default names can be customized.
    val defaultNames = listOf("Chris", "Sarah", "Mike", "John", "Alex", "Sam")
    val playerNames = remember { mutableStateListOf(*defaultNames.take(4).toTypedArray()) }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Game Setup") },
                actions = {
                    AiModeChip(
                        state = state,
                        onChipClick = onToggleMode
                    )
                    IconButton(onClick = onOpenSettings) {
                        Text("⚙️", fontSize = 18.sp)
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(24.dp)
        ) {
            Text("Starting Life", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FilterChip(
                    selected = startingLife == 20,
                    onClick = { startingLife = 20 },
                    label = { Text("20 (Standard)") }
                )
                FilterChip(
                    selected = startingLife == 40,
                    onClick = { startingLife = 40 },
                    label = { Text("40 (Commander)") }
                )
            }
            
            Spacer(modifier = Modifier.height(24.dp))
            
            Text("Number of Players: $playerCount", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), 
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { 
                        if (playerCount > 2) {
                            playerCount--
                            playerNames.removeLast()
                        }
                    },
                    enabled = playerCount > 2
                ) {
                    Text("-")
                }
                Spacer(modifier = Modifier.width(16.dp))
                Button(
                    onClick = { 
                        if (playerCount < 6) {
                            playerCount++
                            playerNames.add(defaultNames.getOrElse(playerCount - 1) { "Player $playerCount" })
                        }
                    },
                    enabled = playerCount < 6
                ) {
                    Text("+")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Scrollable list of names
            Column(modifier = Modifier.weight(1f)) {
                for (i in 0 until playerCount) {
                    TextField(
                        value = playerNames.getOrElse(i) { "" },
                        onValueChange = { newName -> playerNames[i] = newName },
                        label = { Text("Player ${i + 1}") },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        singleLine = true
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            
            val canStart = playerNames.all { it.isNotBlank() } && playerNames.size == playerNames.toSet().size
            
            Button(
                onClick = { onStartGame(playerNames.toList(), startingLife) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                enabled = canStart
            ) {
                Text(if (canStart) "Start Game" else "Ensure names are unique and not empty", fontSize = 18.sp)
            }
        }
    }
}

@Composable
fun AiModeChip(
    state: GameState,
    onChipClick: () -> Unit
) {
    val (label, containerColor, contentColor) = when {
        state.aiCapability.status == AiModelStatus.DOWNLOADING -> {
            val progressText = if (state.aiCapability.downloadProgressBytes > 0) {
                "${state.aiCapability.downloadProgressBytes / (1024 * 1024)} MB"
            } else ""
            Triple(
                "⬇️ Downloading AI $progressText".trim(),
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
        state.aiCapability.status == AiModelStatus.DOWNLOADABLE -> {
            Triple(
                "⬇️ AI Available",
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        state.isDeterministicMode || state.aiCapability.status != AiModelStatus.AVAILABLE -> {
            Triple(
                "⚡ No AI",
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        else -> {
            Triple(
                "🤖 With AI",
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }

    Surface(
        onClick = onChipClick,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun SettingsDialog(
    state: GameState,
    onDismiss: () -> Unit,
    onSetDeterministicMode: (Boolean) -> Unit,
    onTriggerDownload: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & AI Mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Hardware Status Section
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Hardware AI Status",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = when (state.aiCapability.status) {
                                AiModelStatus.AVAILABLE -> "🟢 Gemini Nano Ready (On-Device AI Active)"
                                AiModelStatus.DOWNLOADABLE -> "🟡 Gemini Nano Supported (Model ready to download)"
                                AiModelStatus.DOWNLOADING -> "🔵 Gemini Nano is Downloading (${state.aiCapability.downloadProgressBytes / (1024 * 1024)} MB)"
                                AiModelStatus.UNAVAILABLE -> "⚪ On-Device AI Unavailable (AICore not supported on this device)"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Download Button if Downloadable
                if (state.aiCapability.status == AiModelStatus.DOWNLOADABLE) {
                    Button(
                        onClick = onTriggerDownload,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Download On-Device AI (~1.5 GB)")
                    }
                }

                // Progress if Downloading
                if (state.aiCapability.status == AiModelStatus.DOWNLOADING) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Downloading Gemini Nano in background...", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                // Mode Selection
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Voice Command Mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    val isAiAvailable = state.aiCapability.status == AiModelStatus.AVAILABLE

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (!state.isDeterministicMode && isAiAvailable) "With AI" else "No AI",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (!state.isDeterministicMode && isAiAvailable)
                                    "Natural language understanding powered by on-device Gemini Nano."
                                else
                                    "Fast, template-based commands (e.g. \"I take 3 damage\").",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = !state.isDeterministicMode && isAiAvailable,
                            onCheckedChange = { withAi ->
                                onSetDeterministicMode(!withAi)
                            },
                            enabled = isAiAvailable
                        )
                    }

                    if (!isAiAvailable) {
                        Text(
                            text = when (state.aiCapability.status) {
                                AiModelStatus.DOWNLOADABLE -> "Download the AI model above to enable 'With AI' mode."
                                AiModelStatus.DOWNLOADING -> "Currently downloading in background. Playing with 'No AI' in the meantime."
                                else -> "Your device does not support on-device AI. 'No AI' mode is active."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun StartupDownloadPromptDialog(
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("✨ On-Device AI Available") },
        text = {
            Text(
                "Your device supports on-device Gemini Nano AI!\n\n" +
                "Would you like to download the AI model (~1.5 GB) in the background? " +
                "This enables natural language voice tracking.\n\n" +
                "You can play right away using 'No AI' (fast commands) while it downloads."
            )
        },
        confirmButton = {
            Button(onClick = onDownload) {
                Text("Download in Background")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not Now (Use No AI)")
            }
        }
    )
}

@Composable
fun DownloadCompleteDialog(
    onSwitchToAi: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎉 AI Model Ready!") },
        text = {
            Text(
                "Gemini Nano has finished downloading and is ready for real-time voice commands.\n\n" +
                "Would you like to switch to 'With AI' mode now?"
            )
        },
        confirmButton = {
            Button(onClick = onSwitchToAi) {
                Text("Switch to 'With AI'")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Keep 'No AI'")
            }
        }
    )
}

