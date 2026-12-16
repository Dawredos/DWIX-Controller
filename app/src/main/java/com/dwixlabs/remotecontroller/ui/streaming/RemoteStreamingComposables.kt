package com.dwixlabs.remotecontroller.ui.streaming

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixStatusBadge
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixAmber
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixEmerald
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixRed
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSky
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixSlateMuted
import com.dwixlabs.remotecontroller.core.webrtc.DwixWebRtcClient
import com.dwixlabs.remotecontroller.domain.model.CameraLens
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSession
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSessionType
import com.dwixlabs.remotecontroller.domain.model.StreamQualityProfile
import com.dwixlabs.remotecontroller.domain.model.WebRtcSessionStatus
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable
fun ScreenMirroringTab(
    deviceId: String,
    session: RemoteMediaSession,
    webRtcClient: DwixWebRtcClient,
    onStartMirroring: (StreamQualityProfile) -> Unit,
    onUpdateQuality: (StreamQualityProfile) -> Unit,
    onEndSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isThisScreenSession = session.deviceId == deviceId && session.sessionType == RemoteMediaSessionType.SCREEN
    var selectedQuality by remember { mutableStateOf(session.qualityProfile) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SessionStatusCard(
                title = "WebRTC Screen Mirroring",
                subtitle = "Requires authorized MediaProjection session & foreground service notification on DWIX Remote Agent.",
                status = if (isThisScreenSession) session.status else WebRtcSessionStatus.IDLE,
                statusMessage = if (isThisScreenSession) session.statusMessage else null,
            )
        }

        item {
            WebRtcVideoViewport(
                hasVideo = isThisScreenSession && session.hasRemoteVideoTrack,
                emptyLabel = "Remote screen stream inactive",
                webRtcClient = webRtcClient,
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Adaptive Video Quality", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StreamQualityProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = selectedQuality == profile,
                                onClick = {
                                    selectedQuality = profile
                                    if (isThisScreenSession) onUpdateQuality(profile)
                                },
                                label = { Text(profile.name) },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onStartMirroring(selectedQuality) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Cast, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Start Mirroring")
                        }
                        if (isThisScreenSession && session.status != WebRtcSessionStatus.ENDED && session.status != WebRtcSessionStatus.IDLE) {
                            OutlinedButton(
                                onClick = onEndSession,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Outlined.StopCircle, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                                Text("End")
                            }
                        }
                    }
                }
            }
        }

        item {
            StreamingStatsCard(session = if (isThisScreenSession) session else RemoteMediaSession())
        }
    }
}

@Composable
fun RemoteCameraTab(
    deviceId: String,
    session: RemoteMediaSession,
    webRtcClient: DwixWebRtcClient,
    onStartCamera: (CameraLens, StreamQualityProfile) -> Unit,
    onSwitchLens: (CameraLens) -> Unit,
    onEndSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isThisCameraSession = session.deviceId == deviceId && session.sessionType == RemoteMediaSessionType.CAMERA
    var selectedLens by remember { mutableStateOf(CameraLens.REAR) }
    var durationSeconds by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isThisCameraSession, session.status, session.startedAtMillis) {
        if (isThisCameraSession && session.status == WebRtcSessionStatus.CONNECTED && session.startedAtMillis != null) {
            while (true) {
                durationSeconds = ((System.currentTimeMillis() - session.startedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(1_000L)
            }
        } else {
            durationSeconds = 0L
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SessionStatusCard(
                title = "Authorized Remote Camera",
                subtitle = "Camera sessions require explicit owner authorization and display an active foreground privacy indicator on the Agent.",
                status = if (isThisCameraSession) session.status else WebRtcSessionStatus.IDLE,
                statusMessage = if (isThisCameraSession) session.statusMessage else null,
            )
        }

        item {
            WebRtcVideoViewport(
                hasVideo = isThisCameraSession && session.hasRemoteVideoTrack,
                emptyLabel = "Remote camera stream inactive",
                webRtcClient = webRtcClient,
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Camera Controls", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = String.format("Duration %02d:%02d", durationSeconds / 60, durationSeconds % 60),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CameraLens.entries.forEach { lens ->
                            FilterChip(
                                selected = selectedLens == lens,
                                onClick = {
                                    selectedLens = lens
                                    if (isThisCameraSession && session.status == WebRtcSessionStatus.CONNECTED) {
                                        onSwitchLens(lens)
                                    }
                                },
                                label = { Text(lens.label) },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onStartCamera(selectedLens, StreamQualityProfile.AUTO) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Start Camera")
                        }
                        if (isThisCameraSession && session.status == WebRtcSessionStatus.CONNECTED) {
                            OutlinedButton(
                                onClick = {
                                    val next = if (selectedLens == CameraLens.REAR) CameraLens.FRONT else CameraLens.REAR
                                    selectedLens = next
                                    onSwitchLens(next)
                                },
                            ) {
                                Icon(Icons.Outlined.Cameraswitch, contentDescription = "Switch camera lens")
                            }
                        }
                        if (isThisCameraSession && session.status != WebRtcSessionStatus.ENDED && session.status != WebRtcSessionStatus.IDLE) {
                            OutlinedButton(
                                onClick = onEndSession,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Outlined.StopCircle, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }

        item {
            StreamingStatsCard(session = if (isThisCameraSession) session else RemoteMediaSession())
        }
    }
}

@Composable
fun LiveAudioTab(
    deviceId: String,
    session: RemoteMediaSession,
    onStartAudio: () -> Unit,
    onSetMuted: (Boolean) -> Unit,
    onEndSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isThisAudioSession = session.deviceId == deviceId && session.sessionType == RemoteMediaSessionType.MICROPHONE
    val isLive = isThisAudioSession && session.status == WebRtcSessionStatus.CONNECTED && session.hasRemoteAudioTrack
    var durationSeconds by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isThisAudioSession, session.status, session.startedAtMillis) {
        if (isThisAudioSession && session.status == WebRtcSessionStatus.CONNECTED && session.startedAtMillis != null) {
            while (true) {
                durationSeconds = ((System.currentTimeMillis() - session.startedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(1_000L)
            }
        } else {
            durationSeconds = 0L
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SessionStatusCard(
                title = "Live Audio dari DWIX Camera",
                subtitle = "Mikrofon hanya aktif saat owner membuka DWIX Camera; ada notifikasi \"Live Audio Streaming Active\" selama berlangsung.",
                status = if (isThisAudioSession) session.status else WebRtcSessionStatus.IDLE,
                statusMessage = if (isThisAudioSession) session.statusMessage else null,
            )
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = Color(0xFF0A0F1A),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = if (isLive) DwixEmerald else Color(0xFF94A3B8),
                        modifier = Modifier.height(48.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isLive) formatDuration(durationSeconds) else "Audio live tidak aktif",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isLive) Color.White else Color(0xFF94A3B8),
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onStartAudio,
                            modifier = Modifier.weight(1f),
                            enabled = !isThisAudioSession || session.status == WebRtcSessionStatus.ENDED || session.status == WebRtcSessionStatus.IDLE || session.status == WebRtcSessionStatus.FAILED,
                        ) {
                            Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Dengar Live Audio")
                        }
                        if (isLive) {
                            OutlinedButton(onClick = { onSetMuted(!session.isRemoteAudioMuted) }) {
                                Icon(
                                    imageVector = if (session.isRemoteAudioMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                    contentDescription = "Mute speaker",
                                )
                            }
                        }
                        if (isThisAudioSession && session.status != WebRtcSessionStatus.ENDED && session.status != WebRtcSessionStatus.IDLE) {
                            OutlinedButton(
                                onClick = onEndSession,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Outlined.StopCircle, contentDescription = "Stop")
                            }
                        }
                    }
                }
            }
        }

        item {
            StreamingStatsCard(session = if (isThisAudioSession) session else RemoteMediaSession())
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "LIVE • %02d:%02d".format(minutes, seconds)
}

@Composable
private fun WebRtcVideoViewport(
    hasVideo: Boolean,
    emptyLabel: String,
    webRtcClient: DwixWebRtcClient,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = Color(0xFF0A0F1A),
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp),
    ) {
        if (hasVideo) {
            var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
            DisposableEffect(webRtcClient) {
                onDispose {
                    rendererRef?.let { renderer ->
                        webRtcClient.detachRenderer(renderer)
                        renderer.release()
                    }
                }
            }
            AndroidView(
                factory = { context ->
                    SurfaceViewRenderer(context).apply {
                        init(webRtcClient.eglContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                        setEnableHardwareScaler(true)
                        rendererRef = this
                        webRtcClient.attachRenderer(this)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0F1A)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF94A3B8),
                )
            }
        }
    }
}

@Composable
private fun SessionStatusCard(
    title: String,
    subtitle: String,
    status: WebRtcSessionStatus,
    statusMessage: String?,
) {
    val badgeColor = when (status) {
        WebRtcSessionStatus.CONNECTED -> DwixEmerald
        WebRtcSessionStatus.REQUESTING_AUTHORIZATION, WebRtcSessionStatus.NEGOTIATING -> DwixSky
        WebRtcSessionStatus.RECONNECTING, WebRtcSessionStatus.INTERRUPTED -> DwixAmber
        WebRtcSessionStatus.FAILED -> DwixRed
        WebRtcSessionStatus.IDLE, WebRtcSessionStatus.ENDED -> DwixSlateMuted
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                DwixStatusBadge(label = status.name.replace('_', ' '), color = badgeColor)
            }
            Text(
                text = statusMessage ?: subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StreamingStatsCard(session: RemoteMediaSession) {
    val stats = session.stats
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Stream Telemetry", style = MaterialTheme.typography.titleMedium)
            StatRow("Connection Quality", stats.connectionQuality)
            StatRow("Resolution", stats.resolution)
            StatRow("Bitrate", "${stats.bitrateKbps} kbps")
            StatRow("Framerate", "${stats.fps} fps")
            StatRow("Round-Trip Time", "${stats.rttMs} ms")
            StatRow("Packet Loss", String.format("%.1f%%", stats.packetLossPercent))
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}
