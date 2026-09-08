package com.example.lifetrackerpoc.poc

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeTrackerScreen(viewModel: GameViewModel) {
    val state by viewModel.state.collectAsState()
    
    if (state.isSetupPhase) {
        SetupScreen(
            onStartGame = { names, life ->
                viewModel.processIntent(GameIntent.StartGame(names, life))
            }
        )
    } else {
        TrackerScreen(state, viewModel)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerScreen(state: GameState, viewModel: GameViewModel) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSpeaker by remember { mutableStateOf(state.players.firstOrNull()?.name ?: "Player 1") }

    val speechEngine = remember { SpeechEngineProvider.create(context.applicationContext) }
    DisposableEffect(speechEngine) {
        onDispose {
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
                title = { Text("MTG AI Tracker") },
                actions = {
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
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clickable(enabled = !state.isLoading) {
                                if (isListening && activeSpeaker == player.name) {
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
                        colors = CardDefaults.cardColors(
                            containerColor = if (activeSpeaker == player.name) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(player.name, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${player.life}", fontSize = 48.sp, fontWeight = FontWeight.Bold)
                            if (player.poison > 0) {
                                Text("☠ ${player.poison} Poison", fontSize = 14.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                            }
                            if (player.commanderDamage.isNotEmpty()) {
                                val totalCmdrDmg = player.commanderDamage.values.sum()
                                Text("⚔ $totalCmdrDmg Cmdr Dmg", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val isThisPlayerListening = isListening && activeSpeaker == player.name
                            Text(
                                text = if (isThisPlayerListening) "🔴 Listening..." else "Tap to speak",
                                fontSize = 12.sp,
                                color = if (isThisPlayerListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                fontWeight = if (isThisPlayerListening) FontWeight.Bold else FontWeight.Normal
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onStartGame: (List<String>, Int) -> Unit) {
    var playerCount by remember { mutableStateOf(4) }
    var startingLife by remember { mutableStateOf(40) }
    
    // Remember list of names. Default names can be customized.
    val defaultNames = listOf("Chris", "Sarah", "Mike", "John", "Alex", "Sam")
    val playerNames = remember { mutableStateListOf(*defaultNames.take(4).toTypedArray()) }
    
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Game Setup") })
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
