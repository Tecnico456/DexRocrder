package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.diagnostics.CrashDiagnosticReport
import com.example.model.FacecamDisplayTarget
import com.example.model.FacecamShape
import com.example.model.FacecamSourceType
import com.example.model.RecordingSettings
import com.example.model.SettingsPreferences
import com.example.model.UsbCameraDeviceInfo
import com.example.model.UvcResolutionOption
import com.example.model.UvcResolutionSelector
import com.example.service.ScreenRecordingService
import com.example.ui.components.CrashDiagnosticsCard
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.RedDark
import com.example.ui.theme.RedPrimary
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.WarningAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FacecamSettingsSheet(
    settings: RecordingSettings,
    isFacecamActive: Boolean,
    usbDevices: List<UsbCameraDeviceInfo>,
    supportedUvcResolutions: List<UvcResolutionOption>,
    facecamLastError: String?,
    onDismissError: () -> Unit,
    latestCrashReport: CrashDiagnosticReport? = null,
    onClearCrashReport: () -> Unit = {},
    onDismiss: () -> Unit,
    onRefreshUsb: () -> Unit,
    onSelectSource: (FacecamSourceType) -> Unit,
    onSelectUsbDevice: (String) -> Unit,
    onRequestUsbPermission: () -> Unit,
    onSelectUvcResolution: (UvcResolutionOption) -> Unit,
    onSelectDisplayTarget: (FacecamDisplayTarget) -> Unit,
    onSelectShape: (FacecamShape) -> Unit,
    onSizePercentChange: (Int) -> Unit,
    onOpacityPercentChange: (Int) -> Unit,
    onMirrorChange: (Boolean) -> Unit,
    onRotationChange: (Int) -> Unit,
    onResetStyle: () -> Unit,
    onToggleFacecam: () -> Unit
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val useCenteredDialog = remember(config.screenWidthDp) {
        ScreenRecordingService.isDeXMode(context) || config.screenWidthDp >= 600
    }

    if (useCenteredDialog) {
        // No Samsung DeX / telas largas: Dialog centralizado imune a conflito de gesto ao arrastar sliders com mouse
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 560.dp)
                    .heightIn(max = 760.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(20.dp)
                    )
                    .testTag("facecam_settings_dialog")
            ) {
                FacecamSettingsContent(
                    settings = settings,
                    isFacecamActive = isFacecamActive,
                    usbDevices = usbDevices,
                    supportedUvcResolutions = supportedUvcResolutions,
                    facecamLastError = facecamLastError,
                    onDismissError = onDismissError,
                    latestCrashReport = latestCrashReport,
                    onClearCrashReport = onClearCrashReport,
                    onDismiss = onDismiss,
                    onRefreshUsb = onRefreshUsb,
                    onSelectSource = onSelectSource,
                    onSelectUsbDevice = onSelectUsbDevice,
                    onRequestUsbPermission = onRequestUsbPermission,
                    onSelectUvcResolution = onSelectUvcResolution,
                    onSelectDisplayTarget = onSelectDisplayTarget,
                    onSelectShape = onSelectShape,
                    onSizePercentChange = onSizePercentChange,
                    onOpacityPercentChange = onOpacityPercentChange,
                    onMirrorChange = onMirrorChange,
                    onRotationChange = onRotationChange,
                    onResetStyle = onResetStyle,
                    onToggleFacecam = onToggleFacecam
                )
            }
        }
    } else {
        // No celular: ModalBottomSheet travado contra swipe acidental durante interação com sliders
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { targetValue -> targetValue != SheetValue.Hidden }
        )
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            dragHandle = null,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            FacecamSettingsContent(
                settings = settings,
                isFacecamActive = isFacecamActive,
                usbDevices = usbDevices,
                supportedUvcResolutions = supportedUvcResolutions,
                facecamLastError = facecamLastError,
                onDismissError = onDismissError,
                latestCrashReport = latestCrashReport,
                onClearCrashReport = onClearCrashReport,
                onDismiss = onDismiss,
                onRefreshUsb = onRefreshUsb,
                onSelectSource = onSelectSource,
                onSelectUsbDevice = onSelectUsbDevice,
                onRequestUsbPermission = onRequestUsbPermission,
                onSelectUvcResolution = onSelectUvcResolution,
                onSelectDisplayTarget = onSelectDisplayTarget,
                onSelectShape = onSelectShape,
                onSizePercentChange = onSizePercentChange,
                onOpacityPercentChange = onOpacityPercentChange,
                onMirrorChange = onMirrorChange,
                onRotationChange = onRotationChange,
                onResetStyle = onResetStyle,
                onToggleFacecam = onToggleFacecam
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FacecamSettingsContent(
    settings: RecordingSettings,
    isFacecamActive: Boolean,
    usbDevices: List<UsbCameraDeviceInfo>,
    supportedUvcResolutions: List<UvcResolutionOption>,
    facecamLastError: String?,
    onDismissError: () -> Unit,
    latestCrashReport: CrashDiagnosticReport?,
    onClearCrashReport: () -> Unit,
    onDismiss: () -> Unit,
    onRefreshUsb: () -> Unit,
    onSelectSource: (FacecamSourceType) -> Unit,
    onSelectUsbDevice: (String) -> Unit,
    onRequestUsbPermission: () -> Unit,
    onSelectUvcResolution: (UvcResolutionOption) -> Unit,
    onSelectDisplayTarget: (FacecamDisplayTarget) -> Unit,
    onSelectShape: (FacecamShape) -> Unit,
    onSizePercentChange: (Int) -> Unit,
    onOpacityPercentChange: (Int) -> Unit,
    onMirrorChange: (Boolean) -> Unit,
    onRotationChange: (Int) -> Unit,
    onResetStyle: () -> Unit,
    onToggleFacecam: () -> Unit
) {
    val selectedUsbDevice = remember(usbDevices, settings.facecamPreferredUsbDeviceKey) {
        usbDevices.firstOrNull { it.deviceKey == settings.facecamPreferredUsbDeviceKey }
            ?: usbDevices.firstOrNull()
    }
    val resolutionOptions = remember(supportedUvcResolutions) {
        UvcResolutionSelector.normalizeForUi(supportedUvcResolutions)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Cabeçalho
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Webcam & Câmera USB",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("btn_close_facecam_sheet")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Fechar painel Webcam"
                )
            }
        }

        // TAREFA 2: Card de último travamento (Java/Kotlin ou Nativo C/C++) somente quando não limpo
        AnimatedVisibility(visible = latestCrashReport != null) {
            latestCrashReport?.let { report ->
                CrashDiagnosticsCard(
                    report = report,
                    onClear = onClearCrashReport
                )
            }
        }

        // TAREFA 1.5: Banner de diagnóstico de erro visível (ZERO falha silenciosa)
        if (!facecamLastError.isNullOrBlank()) {
            FacecamErrorBanner(
                errorMessage = facecamLastError,
                onDismissError = onDismissError
            )
        }

        // Banner de status USB em tempo real
        UsbStatusBanner(selectedUsbDevice = selectedUsbDevice, totalDevices = usbDevices.size)

        // Seletor de Fonte (Frontal | Traseira | Câmera USB)
        SectionHeader(title = "Fonte de Vídeo")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FacecamSourceType.entries.forEach { source ->
                val isSelected = settings.facecamSource == source
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectSource(source) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(source.shortLabel)
                            if (source == FacecamSourceType.USB_UVC && usbDevices.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(SuccessGreen)
                                )
                            }
                        }
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RedPrimary,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("chip_facecam_source_${source.name}")
                )
            }
        }

        // Seção específica para Câmera USB (UVC)
        if (settings.facecamSource == FacecamSourceType.USB_UVC) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // TAREFA 2.3: Botão discreto "Atualizar" ao lado do título Dispositivos USB (UVC)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Dispositivos USB (UVC)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRefreshUsb() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("btn_refresh_usb_cameras")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Atualizar lista de câmeras USB",
                            tint = CyanAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Atualizar",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (usbDevices.isEmpty()) {
                    Text(
                        text = "Conecte uma webcam USB ou placa de captura HDMI-USB via adaptador OTG ou hub USB-C. O status é atualizado ao vivo diretamente do barramento USB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    usbDevices.forEach { device ->
                        val isSelected = selectedUsbDevice?.deviceKey == device.deviceKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) RedPrimary.copy(alpha = 0.18f)
                                    else Color.Transparent
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) RedPrimary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectUsbDevice(device.deviceKey) }
                                .padding(10.dp)
                                .testTag("usb_device_row_${device.deviceId}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Usb,
                                contentDescription = null,
                                tint = if (device.hasPermission) SuccessGreen else WarningAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "ID ${device.vidPidLabel} • " +
                                        if (device.hasPermission) "Permissão USB ativa" else "Permissão USB pendente",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (device.hasPermission) SuccessGreen else WarningAmber
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = RedPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (selectedUsbDevice != null && !selectedUsbDevice.hasPermission) {
                        Button(
                            onClick = onRequestUsbPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_grant_usb_permission")
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Conceder Permissão USB", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // TAREFA 3.1: Resoluções UVC em FlowRow sem corte de texto + badge MJPEG/YUY2
                Text(
                    text = "Resolução & FPS (MJPEG priorizado)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    resolutionOptions.forEach { option ->
                        val isSelected = option.width == settings.facecamUsbWidth &&
                            option.height == settings.facecamUsbHeight &&
                            option.fps == settings.facecamUsbFps
                        val formatBadge = if (option.isMjpeg) "MJPEG" else "YUY2"
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectUvcResolution(option) },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.wrapContentWidth()
                                ) {
                                    Text(
                                        text = "${option.width}×${option.height} • ${option.fps}fps",
                                        softWrap = false,
                                        maxLines = 1
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (isSelected) Color.White.copy(alpha = 0.22f)
                                                else CyanAccent.copy(alpha = 0.16f)
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = formatBadge,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) Color.White else CyanAccent,
                                            softWrap = false,
                                            maxLines = 1
                                        )
                                    }
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RedPrimary,
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier
                                .wrapContentWidth()
                                .testTag("chip_uvc_res_${option.width}x${option.height}_${option.fps}")
                        )
                    }
                }
                Text(
                    text = "Padrão 1280×720 • 30fps MJPEG para evitar saturação de banda em hubs USB-C no Samsung DeX.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        // Display Alvo no Samsung DeX
        SectionHeader(title = "Tela da Webcam (Samsung DeX)")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FacecamDisplayTarget.entries.forEach { target ->
                val isSelected = settings.facecamDisplayTarget == target
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectDisplayTarget(target) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.DesktopWindows,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(target.shortLabel) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RedPrimary,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("chip_facecam_display_${target.name}")
                )
            }
        }
        Text(
            text = settings.facecamDisplayTarget.description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Formato da janela
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader(title = "Formato da Janela")
            val hasCustomVisual = settings.facecamShape != FacecamShape.RECTANGLE_16_9 ||
                settings.facecamSizePercent != SettingsPreferences.DEFAULT_FACECAM_SIZE_PERCENT ||
                settings.facecamOpacityPercent != SettingsPreferences.DEFAULT_FACECAM_OPACITY_PERCENT ||
                settings.facecamMirrorHorizontal ||
                settings.facecamRotationDegrees != 0
            if (hasCustomVisual) {
                Text(
                    text = "Restaurar padrão",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanAccent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onResetStyle() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("btn_reset_facecam_style")
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FacecamShape.entries.forEach { shape ->
                val isSelected = settings.facecamShape == shape
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectShape(shape) },
                    label = { Text(shape.shortLabel) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RedPrimary,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("chip_facecam_shape_${shape.name}")
                )
            }
        }

        // TAREFA 3.3: Tamanho independente (60%..300%, padrão 120%) com botões rápidos − e +
        Column {
            Text(
                text = "Tamanho da Webcam: ${settings.facecamSizePercent}%",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = (settings.facecamSizePercent - SettingsPreferences.FACECAM_SIZE_STEP_PERCENT)
                            .coerceAtLeast(SettingsPreferences.MIN_FACECAM_SIZE_PERCENT)
                        onSizePercentChange(next)
                    },
                    enabled = settings.facecamSizePercent > SettingsPreferences.MIN_FACECAM_SIZE_PERCENT,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_facecam_size_minus")
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "Diminuir tamanho da webcam em 10%"
                    )
                }
                Slider(
                    value = settings.facecamSizePercent.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 10f).roundToInt() * 10).coerceIn(
                            SettingsPreferences.MIN_FACECAM_SIZE_PERCENT,
                            SettingsPreferences.MAX_FACECAM_SIZE_PERCENT
                        )
                        if (snapped != settings.facecamSizePercent) {
                            onSizePercentChange(snapped)
                        }
                    },
                    valueRange = SettingsPreferences.MIN_FACECAM_SIZE_PERCENT.toFloat()..SettingsPreferences.MAX_FACECAM_SIZE_PERCENT.toFloat(),
                    steps = 23,
                    colors = SliderDefaults.colors(thumbColor = RedPrimary, activeTrackColor = RedPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slider_facecam_size")
                )
                IconButton(
                    onClick = {
                        val next = (settings.facecamSizePercent + SettingsPreferences.FACECAM_SIZE_STEP_PERCENT)
                            .coerceAtMost(SettingsPreferences.MAX_FACECAM_SIZE_PERCENT)
                        onSizePercentChange(next)
                    },
                    enabled = settings.facecamSizePercent < SettingsPreferences.MAX_FACECAM_SIZE_PERCENT,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_facecam_size_plus")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Aumentar tamanho da webcam em 10%"
                    )
                }
            }
            Text(
                text = "Dica: você também pode tocar na webcam na tela e arrastar o canto inferior direito (⤢) para redimensionar.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Opacidade independente (30%..100%)
        Column {
            Text(
                text = "Opacidade da Webcam: ${settings.facecamOpacityPercent}%",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = settings.facecamOpacityPercent.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                        SettingsPreferences.MIN_FACECAM_OPACITY_PERCENT,
                        SettingsPreferences.MAX_FACECAM_OPACITY_PERCENT
                    )
                    if (snapped != settings.facecamOpacityPercent) {
                        onOpacityPercentChange(snapped)
                    }
                },
                valueRange = SettingsPreferences.MIN_FACECAM_OPACITY_PERCENT.toFloat()..SettingsPreferences.MAX_FACECAM_OPACITY_PERCENT.toFloat(),
                steps = 13,
                colors = SliderDefaults.colors(thumbColor = RedPrimary, activeTrackColor = RedPrimary),
                modifier = Modifier.testTag("slider_facecam_opacity")
            )
        }

        // Espelhamento Horizontal
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Espelhar Horizontalmente",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Inverte esquerda e direita no vídeo flutuante.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.facecamMirrorHorizontal,
                onCheckedChange = onMirrorChange,
                colors = SwitchDefaults.colors(checkedThumbColor = RedPrimary, checkedTrackColor = RedDark),
                modifier = Modifier.testTag("switch_facecam_mirror")
            )
        }

        // Rotação (0°, 90°, 180°, 270°)
        SectionHeader(title = "Rotação do Vídeo")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0, 90, 180, 270).forEach { deg ->
                val isSelected = settings.facecamRotationDegrees == deg
                FilterChip(
                    selected = isSelected,
                    onClick = { onRotationChange(deg) },
                    label = { Text("${deg}°") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RedPrimary,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("chip_facecam_rot_$deg")
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Ação principal (Ativar / Desativar Webcam Flutuante)
        if (isFacecamActive) {
            OutlinedButton(
                onClick = onToggleFacecam,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_sheet_toggle_facecam")
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = RedPrimary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Desativar Webcam Flutuante", fontWeight = FontWeight.Bold, color = RedPrimary)
            }
        } else {
            Button(
                onClick = onToggleFacecam,
                colors = ButtonDefaults.buttonColors(containerColor = RedPrimary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_sheet_toggle_facecam")
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ativar Webcam Flutuante", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun FacecamErrorBanner(
    errorMessage: String,
    onDismissError: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(RedPrimary.copy(alpha = 0.16f))
            .border(1.dp, WarningAmber.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("facecam_error_banner"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = "Erro ao abrir Webcam",
            tint = WarningAmber,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Diagnóstico da Webcam",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = WarningAmber
            )
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White
            )
        }
        IconButton(
            onClick = onDismissError,
            modifier = Modifier
                .size(36.dp)
                .testTag("btn_dismiss_facecam_error")
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Dispensar aviso de erro",
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun UsbStatusBanner(
    selectedUsbDevice: UsbCameraDeviceInfo?,
    totalDevices: Int
) {
    val connected = selectedUsbDevice != null
    val bgColor = if (connected) SuccessGreen.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant
    val borderColor = if (connected) SuccessGreen.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("usb_camera_status_banner"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (connected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (connected) {
                    "USB Conectada: ${selectedUsbDevice!!.displayName}"
                } else {
                    "Nenhuma câmera USB detectada"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (connected) SuccessGreen else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (connected) {
                    val extra = if (totalDevices > 1) " (+${totalDevices - 1} outro dispositivo)" else ""
                    if (selectedUsbDevice!!.hasPermission) {
                        "Pronta para uso em MJPEG$extra"
                    } else {
                        "Toque em Conceder Permissão USB abaixo$extra"
                    }
                } else {
                    "Câmeras Frontal e Traseira internas prontas para uso imediato."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}
