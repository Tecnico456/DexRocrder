package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AppShortcut
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.camera.UsbPermissionRequestResult
import com.example.model.AudioCaptureMode
import com.example.model.FacecamSourceType
import com.example.model.FpsOption
import com.example.model.RecordingSettings
import com.example.model.RecordingStatus
import com.example.model.ResolutionOption
import com.example.model.ScreenCaptureMode
import com.example.model.SettingsPreferences
import com.example.model.UsbCameraDeviceInfo
import com.example.overlay.OverlayDisplayMetrics
import com.example.service.FloatingOverlayService
import com.example.service.ScreenRecordingService
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.RedDark
import com.example.ui.theme.RedPrimary
import com.example.ui.theme.RedSecondary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.MainViewModel
import kotlin.math.roundToInt

@Composable
fun RecordDashboardScreen(
    viewModel: MainViewModel,
    onStartRecordingClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val status by viewModel.recordingStatus.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isFacecamActive by viewModel.isFacecamActive.collectAsStateWithLifecycle()
    val usbCameraDevices by viewModel.usbCameraDevices.collectAsStateWithLifecycle()
    val supportedUvcResolutions by viewModel.supportedUvcResolutions.collectAsStateWithLifecycle()
    val facecamLastError by viewModel.facecamLastError.collectAsStateWithLifecycle()
    val latestCrashReport by viewModel.latestCrashReport.collectAsStateWithLifecycle()

    var showFacecamSheet by remember { mutableStateOf(false) }
    var pendingCameraAction by remember { mutableStateOf<String?>(null) }

    // Ordem obrigatória Android 14/15/16: solicita CAMERA antes de abrir Facecam ou chamar UsbManager.requestPermission()
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCameraAction
        pendingCameraAction = null
        if (!granted) {
            val errMsg = "Permissão de Câmera obrigatória para usar Facecam ou Câmera USB."
            viewModel.reportFacecamError(errMsg)
            Toast.makeText(context, errMsg, Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        when (action) {
            "usb_permission" -> {
                val res = viewModel.requestUsbCameraPermission(context)
                if (res == UsbPermissionRequestResult.ALREADY_GRANTED) {
                    Toast.makeText(context, "Permissão USB já está concedida.", Toast.LENGTH_SHORT).show()
                } else if (res == UsbPermissionRequestResult.NO_DEVICE_FOUND) {
                    val msg = "Nenhuma câmera USB conectada."
                    viewModel.reportFacecamError(msg)
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
            "toggle_facecam" -> {
                if (settings.facecamSource == FacecamSourceType.USB_UVC) {
                    val res = viewModel.requestUsbCameraPermission(context)
                    if (res == UsbPermissionRequestResult.ALREADY_GRANTED) {
                        viewModel.toggleFacecamOverlay(context)
                    } else if (res == UsbPermissionRequestResult.REQUESTED) {
                        Toast.makeText(context, "Autorize o acesso USB para abrir a Webcam.", Toast.LENGTH_SHORT).show()
                    } else {
                        val msg = "Nenhuma câmera USB conectada."
                        viewModel.reportFacecamError(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } else {
                    viewModel.toggleFacecamOverlay(context)
                }
            }
        }
    }

    fun triggerSafeFacecamToggle() {
        if (!Settings.canDrawOverlays(context)) {
            val msg = "Ative a permissão 'Exibir sobre outros apps' para abrir a Webcam flutuante."
            viewModel.reportFacecamError(msg)
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { context.startActivity(intent) }
            return
        }
        if (isFacecamActive) {
            viewModel.closeFacecamOverlay(context)
            return
        }
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            pendingCameraAction = "toggle_facecam"
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        if (settings.facecamSource == FacecamSourceType.USB_UVC) {
            viewModel.refreshUsbCameras(context)
            val res = viewModel.requestUsbCameraPermission(context)
            when (res) {
                UsbPermissionRequestResult.ALREADY_GRANTED -> viewModel.toggleFacecamOverlay(context)
                UsbPermissionRequestResult.REQUESTED ->
                    Toast.makeText(context, "Autorize a câmera USB no diálogo do sistema.", Toast.LENGTH_SHORT).show()
                UsbPermissionRequestResult.NO_DEVICE_FOUND -> {
                    val msg = "Nenhuma câmera USB detectada no barramento USB."
                    viewModel.reportFacecamError(msg)
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                UsbPermissionRequestResult.CAMERA_PERMISSION_REQUIRED -> {
                    pendingCameraAction = "toggle_facecam"
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }
        } else {
            viewModel.toggleFacecamOverlay(context)
        }
    }

    fun triggerSafeUsbPermissionRequest() {
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            pendingCameraAction = "usb_permission"
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        val res = viewModel.requestUsbCameraPermission(context)
        if (res == UsbPermissionRequestResult.ALREADY_GRANTED) {
            Toast.makeText(context, "Permissão USB já está concedida.", Toast.LENGTH_SHORT).show()
        } else if (res == UsbPermissionRequestResult.NO_DEVICE_FOUND) {
            Toast.makeText(context, "Nenhuma câmera USB detectada.", Toast.LENGTH_SHORT).show()
        }
    }

    // TAREFA 3 & 4: Sincroniza apenas a Bola Flutuante com settings.showFloatingBall no display ativo (incluindo DeX)
    LaunchedEffect(settings.showFloatingBall) {
        if (settings.showFloatingBall) {
            if (Settings.canDrawOverlays(context)) {
                val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
                val intent = Intent(context, FloatingOverlayService::class.java).apply {
                    action = FloatingOverlayService.ACTION_SHOW_BALL
                    putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
                }
                context.startService(intent)
            }
        } else if (FloatingOverlayService.isFloatingBallVisible) {
            val hideIntent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_HIDE_BALL
            }
            context.startService(hideIntent)
        }
    }

    LaunchedEffect(showFacecamSheet) {
        if (showFacecamSheet) {
            viewModel.refreshUsbCameras(context)
        }
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Samsung DeX Badge
        DeXStatusHeader()

        // Hero Recording Status Card
        HeroRecordingStatusCard(
            status = status,
            settings = settings,
            onStartClick = onStartRecordingClick,
            onPauseClick = { viewModel.pauseRecording(context) },
            onResumeClick = { viewModel.resumeRecording(context) },
            onStopClick = { viewModel.stopRecording(context) }
        )

        // TAREFA 1: Seletor de Modo de Captura ("Tela cheia" no topo e padrão, "Um único aplicativo" logo abaixo)
        CaptureModeSelectorCard(
            selectedCaptureMode = settings.captureMode,
            onSelectCaptureMode = { viewModel.setCaptureMode(it) }
        )

        // Audio Source Selection (Critical Req 1)
        AudioCaptureModeCard(
            selectedMode = settings.audioMode,
            onSelectMode = { viewModel.setAudioMode(it) }
        )

        // Video Quality Presets (TAREFA 2: 720p, 1080p, 4K, Nativo e FPS crescente)
        VideoQualitySelectorCard(
            settings = settings,
            onResolutionChange = { viewModel.setResolution(it) },
            onFpsChange = { viewModel.setFps(it) }
        )

        // Floating Ball & Screen Tools (SYSTEM_ALERT_WINDOW + Webcam Pro / USB UVC)
        FloatingToolsCard(
            context = context,
            settings = settings,
            isFacecamActive = isFacecamActive,
            usbCameraDevices = usbCameraDevices,
            onToggleBall = { viewModel.toggleFloatingBall(context, it) },
            onOpacityChange = { viewModel.updateFloatingOpacity(context, it) },
            onBubbleSizeChange = { viewModel.updateFloatingBubbleSize(context, it) },
            onResetBubbleSize = { viewModel.resetFloatingBubbleSize(context) },
            onToggleFacecam = { triggerSafeFacecamToggle() },
            onOpenFacecamSettings = {
                viewModel.refreshUsbCameras(context)
                showFacecamSheet = true
            }
        )
    }

    if (showFacecamSheet) {
        FacecamSettingsSheet(
            settings = settings,
            isFacecamActive = isFacecamActive,
            usbDevices = usbCameraDevices,
            supportedUvcResolutions = supportedUvcResolutions,
            facecamLastError = facecamLastError,
            onDismissError = { viewModel.clearFacecamLastError() },
            latestCrashReport = latestCrashReport,
            onClearCrashReport = { viewModel.clearCrashDiagnostics(context) },
            onDismiss = { showFacecamSheet = false },
            onRefreshUsb = { viewModel.refreshUsbCameras(context) },
            onSelectSource = { viewModel.setFacecamSource(context, it) },
            onSelectUsbDevice = { viewModel.setPreferredUsbDevice(context, it) },
            onRequestUsbPermission = { triggerSafeUsbPermissionRequest() },
            onSelectUvcResolution = { viewModel.setFacecamUsbResolution(context, it) },
            onSelectDisplayTarget = { viewModel.setFacecamDisplayTarget(context, it) },
            onSelectShape = { viewModel.setFacecamShape(context, it) },
            onSizePercentChange = { viewModel.setFacecamSizePercent(context, it) },
            onOpacityPercentChange = { viewModel.setFacecamOpacityPercent(context, it) },
            onMirrorChange = { viewModel.setFacecamMirrorHorizontal(context, it) },
            onRotationChange = { viewModel.setFacecamRotationDegrees(context, it) },
            onResetStyle = { viewModel.resetFacecamStyle(context) },
            onToggleFacecam = { triggerSafeFacecamToggle() }
        )
    }
}

@Composable
private fun DeXStatusHeader() {
    val context = LocalContext.current
    val isDeX = ScreenRecordingService.isDeXMode(context)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isDeX) CyanAccent.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.DesktopWindows,
                contentDescription = "Samsung DeX",
                tint = if (isDeX) SuccessGreen else CyanAccent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = if (isDeX) "Modo Samsung DeX Ativo (Monitor Externo)" else "Samsung DeX & Multi-Window Ready",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isDeX) SuccessGreen else CyanAccent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isDeX)
                        "Resolução 16:9 e densidade nativas do monitor externo detectadas (sem windowboxing)."
                    else
                        "Detecção automática de monitores externos e orientação para jogos em tela cheia.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HeroRecordingStatusCard(
    status: RecordingStatus,
    settings: RecordingSettings,
    onStartClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit
) {
    val gradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surface
        )
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(modifier = Modifier.background(gradient).padding(20.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                when (status) {
                    is RecordingStatus.Idle -> {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(RedDark.copy(alpha = 0.4f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Videocam,
                                contentDescription = null,
                                tint = RedPrimary,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Pronto para Gravar",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sem marca d'água • Sem limite de tempo • Sem root",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = onStartClick,
                            colors = ButtonDefaults.buttonColors(containerColor = RedPrimary),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("start_recording_button")
                        ) {
                            Icon(Icons.Default.FiberManualRecord, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("INICIAR GRAVAÇÃO", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }

                    is RecordingStatus.Countdown -> {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(RedPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${status.secondsLeft}",
                                style = MaterialTheme.typography.displayMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Iniciando captura da tela...",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    is RecordingStatus.Recording -> {
                        val seconds = (status.durationMs / 1000) % 60
                        val minutes = (status.durationMs / (1000 * 60)) % 60
                        val hours = status.durationMs / (1000 * 60 * 60)
                        val timeStr = if (hours > 0) {
                            String.format("%02d:%02d:%02d", hours, minutes, seconds)
                        } else {
                            String.format("%02d:%02d", minutes, seconds)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(RedPrimary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "GRAVANDO EM ANDAMENTO",
                                color = RedPrimary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = timeStr,
                            style = MaterialTheme.typography.displayLarge,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPauseClick,
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Pause, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pausar")
                            }

                            Button(
                                onClick = onStopClick,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("stop_recording_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = RedPrimary),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Finalizar")
                            }
                        }
                    }

                    is RecordingStatus.Paused -> {
                        Text(
                            text = "PAUSADO",
                            color = WarningAmber,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = onResumeClick,
                                modifier = Modifier.weight(1f).height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Continuar")
                            }

                            Button(
                                onClick = onStopClick,
                                modifier = Modifier.weight(1f).height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RedPrimary),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Finalizar")
                            }
                        }
                    }

                    is RecordingStatus.Stopping -> {
                        Text("Salvando gravação no MediaStore...", style = MaterialTheme.typography.titleMedium)
                    }

                    is RecordingStatus.Error -> {
                        Text(
                            text = status.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptureModeSelectorCard(
    selectedCaptureMode: ScreenCaptureMode,
    onSelectCaptureMode: (ScreenCaptureMode) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Fullscreen, contentDescription = null, tint = CyanAccent)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Modo de Captura da Tela",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Escolha entre gravar a tela inteira (padrão) ou apenas uma janela específica.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            // TAREFA 1: "Tela cheia" em primeiro lugar (no topo da lista e selecionada por padrão),
            // e "Um único aplicativo" logo abaixo dela.
            listOf(
                ScreenCaptureMode.FULL_SCREEN,
                ScreenCaptureMode.SINGLE_APP
            ).forEach { mode ->
                val isSelected = mode == selectedCaptureMode
                val tag = if (mode == ScreenCaptureMode.FULL_SCREEN) {
                    "capture_mode_full_screen"
                } else {
                    "capture_mode_single_app"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            else Color.Transparent
                        )
                        .border(
                            1.dp,
                            if (isSelected) RedPrimary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectCaptureMode(mode) }
                        .padding(12.dp)
                        .testTag(tag),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val icon = when (mode) {
                        ScreenCaptureMode.FULL_SCREEN -> Icons.Default.Fullscreen
                        ScreenCaptureMode.SINGLE_APP -> Icons.Default.AppShortcut
                    }

                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (isSelected) RedPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = RedPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioCaptureModeCard(
    selectedMode: AudioCaptureMode,
    onSelectMode: (AudioCaptureMode) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Headphones, contentDescription = null, tint = CyanAccent)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Fonte de Áudio (Android 10+ Infalível)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Captura de áudio interno com proteção para fones de ouvido e mixagem de microfone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            AudioCaptureMode.values().forEach { mode ->
                val isSelected = mode == selectedMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            else Color.Transparent
                        )
                        .border(
                            1.dp,
                            if (isSelected) RedPrimary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectMode(mode) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val icon = when (mode) {
                        AudioCaptureMode.INTERNAL_ONLY -> Icons.Default.Headphones
                        AudioCaptureMode.MIXED_INTERNAL_MIC -> Icons.Default.Radio
                        AudioCaptureMode.MIC_ONLY -> Icons.Default.Mic
                        AudioCaptureMode.MUTE -> Icons.AutoMirrored.Filled.VolumeOff
                    }

                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (isSelected) RedPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = RedPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoQualitySelectorCard(
    settings: RecordingSettings,
    onResolutionChange: (ResolutionOption) -> Unit,
    onFpsChange: (FpsOption) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Resolução & Taxa de Quadros (FPS)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            // TAREFA 2: Ordem estritamente crescente de Resoluções: 720p, 1080p, 2K, 4K, Nativo
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    ResolutionOption.RES_720P,
                    ResolutionOption.RES_1080P,
                    ResolutionOption.RES_2K,
                    ResolutionOption.RES_4K,
                    ResolutionOption.NATIVE
                ).forEach { res ->
                    val isSelected = res == settings.resolution
                    FilterChip(
                        selected = isSelected,
                        onClick = { onResolutionChange(res) },
                        label = { Text(res.shortLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RedPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // TAREFA 3: Taxa de Quadros (FPS) ordenada estritamente: 30 FPS, 60 FPS, 90 FPS, 120 FPS
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    FpsOption.FPS_30,
                    FpsOption.FPS_60,
                    FpsOption.FPS_90,
                    FpsOption.FPS_120
                ).forEach { fps ->
                    val isSelected = fps == settings.fps
                    FilterChip(
                        selected = isSelected,
                        onClick = { onFpsChange(fps) },
                        label = { Text("${fps.fps} FPS") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RedPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingToolsCard(
    context: Context,
    settings: RecordingSettings,
    isFacecamActive: Boolean,
    usbCameraDevices: List<UsbCameraDeviceInfo>,
    onToggleBall: (Boolean) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onBubbleSizeChange: (Int) -> Unit,
    onResetBubbleSize: () -> Unit,
    onToggleFacecam: () -> Unit,
    onOpenFacecamSettings: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val hasUsbConnected = usbCameraDevices.isNotEmpty()

    // TAREFA 3 & 4: Observa retorno da tela de permissões (ON_RESUME) e inicia a Bola Flutuante no display ativo (DeX/Celular)
    DisposableEffect(lifecycleOwner, settings.showFloatingBall) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = Settings.canDrawOverlays(context)
                hasOverlayPermission = granted
                if (settings.showFloatingBall && granted) {
                    val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
                    val intent = Intent(context, FloatingOverlayService::class.java).apply {
                        action = FloatingOverlayService.ACTION_SHOW_BALL
                        putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
                    }
                    context.startService(intent)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bola Flutuante (Floating Bubble)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Controle a gravação de qualquer aplicativo ou jogo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showFloatingBall,
                    onCheckedChange = { enable ->
                        onToggleBall(enable)
                        if (enable && !Settings.canDrawOverlays(context)) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier.testTag("floating_ball_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = RedPrimary, checkedTrackColor = RedDark)
                )
            }

            AnimatedVisibility(visible = settings.showFloatingBall && hasOverlayPermission) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Text(
                        text = "Opacidade da Bola: ${(settings.floatingBallOpacity * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = settings.floatingBallOpacity,
                        onValueChange = onOpacityChange,
                        valueRange = 0.2f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = RedPrimary, activeTrackColor = RedPrimary),
                        modifier = Modifier.testTag("slider_floating_bubble_opacity")
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Tamanho da Bola: ${settings.floatingBubbleSizePercent}%",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (settings.floatingBubbleSizePercent != SettingsPreferences.DEFAULT_BUBBLE_SIZE_PERCENT) {
                            Text(
                                text = "Restaurar padrão (${SettingsPreferences.DEFAULT_BUBBLE_SIZE_PERCENT}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanAccent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onResetBubbleSize() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .testTag("btn_reset_bubble_size")
                            )
                        }
                    }
                    Slider(
                        value = settings.floatingBubbleSizePercent.toFloat(),
                        onValueChange = { raw ->
                            val snapped = SettingsPreferences.sanitizeSizePercent(raw.roundToInt())
                            if (snapped != settings.floatingBubbleSizePercent) {
                                onBubbleSizeChange(snapped)
                            }
                        },
                        valueRange = SettingsPreferences.MIN_SIZE_PERCENT.toFloat()..SettingsPreferences.MAX_SIZE_PERCENT.toFloat(),
                        steps = 21,
                        colors = SliderDefaults.colors(thumbColor = RedPrimary, activeTrackColor = RedPrimary),
                        modifier = Modifier.testTag("slider_floating_bubble_size")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Ferramentas rápidas: Facecam (com ponto discreto USB conectada) + Engrenagem de ajustes + Pincel
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onToggleFacecam,
                    colors = if (isFacecamActive) {
                        ButtonDefaults.outlinedButtonColors(
                            containerColor = RedPrimary.copy(alpha = 0.22f),
                            contentColor = Color.White
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_toggle_facecam")
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = if (isFacecamActive) RedPrimary else CyanAccent
                        )
                        if (hasUsbConnected) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    .testTag("facecam_usb_indicator_dot")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isFacecamActive) "Facecam ON" else "Facecam",
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onOpenFacecamSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                        .border(
                            1.dp,
                            if (hasUsbConnected) SuccessGreen.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            RoundedCornerShape(12.dp)
                        )
                        .testTag("btn_facecam_settings")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Configurações de Webcam e Câmera USB",
                        tint = if (hasUsbConnected) SuccessGreen else CyanAccent
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!Settings.canDrawOverlays(context)) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            context.startActivity(intent)
                        } else {
                            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
                            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                action = FloatingOverlayService.ACTION_TOGGLE_BRUSH
                                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
                            }
                            context.startService(intent)
                        }
                    },
                    modifier = Modifier
                        .weight(0.85f)
                        .height(48.dp)
                        .testTag("btn_toggle_brush")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = CyanAccent)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pincel", maxLines = 1)
                }
            }

            if (hasUsbConnected) {
                val activeName = usbCameraDevices.firstOrNull {
                    it.deviceKey == settings.facecamPreferredUsbDeviceKey
                }?.displayName ?: usbCameraDevices.first().displayName
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "USB Conectada: $activeName • Toque na engrenagem para configurar.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SuccessGreen,
                    modifier = Modifier.testTag("facecam_usb_connected_hint")
                )
            }
        }
    }
}
