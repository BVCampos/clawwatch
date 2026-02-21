package com.clawwatch.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import com.clawwatch.R
import com.clawwatch.data.ConnectionState
import com.clawwatch.ui.components.AnimatedConnectionDot
import com.clawwatch.ui.components.AnimatedMicButton
import com.clawwatch.ui.components.ThinkingIndicator
import com.clawwatch.viewmodel.MainViewModel
import com.clawwatch.viewmodel.UiPhase
import com.clawwatch.voice.ListeningState

@Composable
fun MainScreen(
    onNavigateToSettings: () -> Unit,
    viewModel: MainViewModel,
) {
    val connectionState by viewModel.connectionState.collectAsState()
    val uiPhase by viewModel.uiPhase.collectAsState()
    val responseText by viewModel.responseText.collectAsState()
    val listeningState by viewModel.listeningState.collectAsState()
    val voiceMuted by viewModel.voiceMuted.collectAsState()
    val context = LocalContext.current

    // Keep screen on while listening, thinking, or speaking
    val view = LocalView.current
    LaunchedEffect(uiPhase) {
        view.keepScreenOn = uiPhase != UiPhase.IDLE
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) viewModel.onMicTapped()
    }

    Scaffold(
        timeText = { TimeText() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            // Connection status dot — top center
            AnimatedConnectionDot(
                connectionState = connectionState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 26.dp),
            )

            // Center content — crossfade between phases
            Crossfade(
                targetState = uiPhase,
                animationSpec = tween(durationMillis = 300),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 28.dp),
                label = "phaseCrossfade",
            ) { phase ->
                when (phase) {
                    UiPhase.IDLE -> {
                        if (responseText.isNotBlank()) {
                            Text(
                                text = responseText,
                                style = MaterialTheme.typography.body1,
                                color = MaterialTheme.colors.onBackground,
                                textAlign = TextAlign.Center,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            val hintText = when (connectionState) {
                                ConnectionState.CONNECTED ->
                                    stringResource(R.string.mic_button_description)
                                ConnectionState.DISCONNECTED ->
                                    stringResource(R.string.no_gateway_configured)
                                else -> stringResource(R.string.connecting)
                            }
                            Text(
                                text = hintText,
                                style = MaterialTheme.typography.body2,
                                color = Color(0xFFB0B0B0),
                                textAlign = TextAlign.Center,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    UiPhase.LISTENING -> {
                        Text(
                            text = stringResource(R.string.listening),
                            style = MaterialTheme.typography.body2,
                            color = MaterialTheme.colors.secondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    UiPhase.THINKING -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.thinking),
                                style = MaterialTheme.typography.body2,
                                color = MaterialTheme.colors.secondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ThinkingIndicator()
                        }
                    }

                    UiPhase.SPEAKING -> {
                        val paragraphs = remember(responseText) {
                            responseText.split("\n\n").filter { it.isNotBlank() }
                        }
                        val listState = rememberScalingLazyListState()

                        LaunchedEffect(responseText) {
                            if (paragraphs.isNotEmpty()) {
                                listState.animateScrollToItem(paragraphs.lastIndex)
                            }
                        }

                        ScalingLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            items(paragraphs.size) { index ->
                                Text(
                                    text = paragraphs[index],
                                    style = MaterialTheme.typography.body1,
                                    color = MaterialTheme.colors.onBackground,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // Mic button — bottom center
            AnimatedMicButton(
                listeningState = listeningState,
                onClick = {
                    if (!hasAudioPermission) {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.onMicTapped()
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
                    .size(52.dp),
            )

            // Mute toggle — top-left area
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 28.dp, start = 8.dp)
                    .size(24.dp)
                    .clickable { viewModel.toggleMute() },
                contentAlignment = Alignment.Center,
            ) {
                val iconColor = if (voiceMuted) Color(0xFFB0B0B0) else Color.White
                Canvas(modifier = Modifier.size(12.dp)) {
                    val w = size.width
                    val h = size.height
                    // Speaker body (rectangle)
                    drawRect(
                        color = iconColor,
                        topLeft = Offset(w * 0.05f, h * 0.3f),
                        size = Size(w * 0.2f, h * 0.4f),
                    )
                    // Speaker cone (triangle)
                    val conePath = Path().apply {
                        moveTo(w * 0.25f, h * 0.3f)
                        lineTo(w * 0.5f, h * 0.1f)
                        lineTo(w * 0.5f, h * 0.9f)
                        lineTo(w * 0.25f, h * 0.7f)
                        close()
                    }
                    drawPath(conePath, color = iconColor)
                    if (!voiceMuted) {
                        // Sound waves
                        drawArc(
                            color = iconColor,
                            startAngle = -40f,
                            sweepAngle = 80f,
                            useCenter = false,
                            topLeft = Offset(w * 0.5f, h * 0.2f),
                            size = Size(w * 0.25f, h * 0.6f),
                            style = Stroke(width = w * 0.06f),
                        )
                        drawArc(
                            color = iconColor,
                            startAngle = -40f,
                            sweepAngle = 80f,
                            useCenter = false,
                            topLeft = Offset(w * 0.6f, h * 0.1f),
                            size = Size(w * 0.35f, h * 0.8f),
                            style = Stroke(width = w * 0.06f),
                        )
                    } else {
                        // Strike-through diagonal line
                        drawLine(
                            color = iconColor,
                            start = Offset(w * 0.1f, h * 0.1f),
                            end = Offset(w * 0.9f, h * 0.9f),
                            strokeWidth = w * 0.08f,
                        )
                    }
                }
            }

            // Settings chip — small, top-right area
            CompactChip(
                onClick = onNavigateToSettings,
                label = { Text(stringResource(R.string.settings_label), style = MaterialTheme.typography.caption2) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 28.dp, end = 8.dp),
            )
        }
    }
}
