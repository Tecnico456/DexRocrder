package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DexRecorderApplication
import com.example.camera.UsbCameraDeviceManager
import com.example.camera.UsbPermissionRequestResult
import com.example.diagnostics.CrashDiagnosticReport
import com.example.diagnostics.CrashDiagnosticsStore
import com.example.editor.VideoEditorManager
import com.example.model.AudioCaptureMode
import com.example.model.BitrateOption
import com.example.model.DexMiniBarMode
import com.example.model.FacecamDisplayTarget
import com.example.model.FacecamShape
import com.example.model.FacecamSourceType
import com.example.model.FpsOption
import com.example.model.MiniBarCollapseBehavior
import com.example.model.NotificationControlStyle
import com.example.model.RecordedVideo
import com.example.model.RecordingSettings
import com.example.model.RecordingStatus
import com.example.model.ResolutionOption
import com.example.model.ScreenCaptureMode
import com.example.model.SettingsPreferences
import com.example.model.UsbCameraDeviceInfo
import com.example.model.UvcResolutionOption
import com.example.overlay.OverlayDisplayMetrics
import com.example.service.FloatingOverlayService
import com.example.service.ScreenRecordingService
import com.example.ui.KeyboardShortcutDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as DexRecorderApplication).videoRepository

    val activeVideos: StateFlow<List<RecordedVideo>> = repository.activeVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trashVideos: StateFlow<List<RecordedVideo>> = repository.trashVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recordingStatus: StateFlow<RecordingStatus> = ScreenRecordingService.recordingStatus
    val isFacecamActive: StateFlow<Boolean> = FloatingOverlayService.facecamActiveFlow
    val usbCameraDevices: StateFlow<List<UsbCameraDeviceInfo>> = UsbCameraDeviceManager.connectedDevices
    val supportedUvcResolutions: StateFlow<List<UvcResolutionOption>> = FloatingOverlayService.supportedUvcResolutionsFlow
    val facecamNotice: StateFlow<String?> = FloatingOverlayService.facecamNoticeFlow
    val facecamLastError: StateFlow<String?> = FloatingOverlayService.facecamLastErrorFlow
    val latestCrashReport: StateFlow<CrashDiagnosticReport?> = CrashDiagnosticsStore.latestCrash

    private val _settings = MutableStateFlow(
        SettingsPreferences.load(application).also {
            ScreenRecordingService.currentSettings = it
        }
    )
    val settings: StateFlow<RecordingSettings> = _settings.asStateFlow()

    private val _selectedVideoForEdit = MutableStateFlow<RecordedVideo?>(null)
    val selectedVideoForEdit: StateFlow<RecordedVideo?> = _selectedVideoForEdit.asStateFlow()

    private val _editingStatusMessage = MutableStateFlow<String?>(null)
    val editingStatusMessage: StateFlow<String?> = _editingStatusMessage.asStateFlow()

    private val _isHelpSheetOpen = MutableStateFlow(false)
    val isHelpSheetOpen: StateFlow<Boolean> = _isHelpSheetOpen.asStateFlow()

    fun toggleHelpSheet() {
        _isHelpSheetOpen.value = !_isHelpSheetOpen.value
    }

    fun setHelpSheetOpen(open: Boolean) {
        _isHelpSheetOpen.value = open
    }

    init {
        UsbCameraDeviceManager.ensureRegistered(application)

        // Sincroniza em tempo real o Switch da tela principal quando a bola é fechada pelo botão "X" ou arrastada para a lixeira
        viewModelScope.launch {
            FloatingOverlayService.switchSyncFlow.collect { enabled ->
                if (enabled != null && _settings.value.showFloatingBall != enabled) {
                    val synced = _settings.value.copy(showFloatingBall = enabled)
                    _settings.value = synced
                    ScreenRecordingService.currentSettings = synced
                    SettingsPreferences.save(getApplication(), synced)
                }
            }
        }

        // Sincroniza ao vivo alterações rápidas feitas direto na janela flutuante da Webcam (formato / rotação / tamanho)
        viewModelScope.launch {
            FloatingOverlayService.facecamSettingsSyncFlow.collect { synced ->
                if (synced != _settings.value) {
                    _settings.value = synced
                    ScreenRecordingService.currentSettings = synced
                }
            }
        }
    }

    fun updateSettings(transform: (RecordingSettings) -> RecordingSettings) {
        val newSettings = transform(_settings.value)
        _settings.value = newSettings
        ScreenRecordingService.currentSettings = newSettings
        // TAREFA 4: Salva automaticamente (apply()) qualquer alteração feita pelo usuário no SharedPreferences
        SettingsPreferences.save(getApplication(), newSettings)
    }

    fun setCaptureMode(mode: ScreenCaptureMode) {
        updateSettings { it.copy(captureMode = mode) }
    }

    fun setAudioMode(mode: AudioCaptureMode) {
        updateSettings { it.copy(audioMode = mode) }
    }

    fun setResolution(res: ResolutionOption) {
        updateSettings { it.copy(resolution = res) }
    }

    fun setFps(fps: FpsOption) {
        updateSettings { it.copy(fps = fps) }
    }

    fun setBitrate(bitrate: BitrateOption) {
        updateSettings { it.copy(bitrate = bitrate) }
    }

    fun setVolumes(internalVol: Float, micVol: Float) {
        updateSettings { it.copy(internalAudioVolume = internalVol, micAudioVolume = micVol) }
    }

    fun setCountdown(seconds: Int) {
        updateSettings { it.copy(countdownSeconds = seconds) }
    }

    /**
     * TAREFA 4: Sincronização Imediata com o Switch do Aplicativo
     * Envia ACTION_HIDE_BALL para remover apenas a Bola Flutuante sem derrubar
     * a Mini Barra DeX, Mini Menu da Notificação, Pincel ou Facecam se estiverem ativos.
     */
    fun toggleFloatingBall(context: Context, enabled: Boolean) {
        if (enabled && !Settings.canDrawOverlays(context)) {
            updateSettings { it.copy(showFloatingBall = true) }
            FloatingOverlayService.notifySwitchStateChanged(true)
            return
        }
        updateSettings { it.copy(showFloatingBall = enabled) }
        FloatingOverlayService.notifySwitchStateChanged(enabled)
        if (enabled) {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_SHOW_BALL
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            }
            context.startService(intent)
        } else {
            val hideIntent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_HIDE_BALL
            }
            context.startService(hideIntent)
        }
    }

    fun setDexMiniBarMode(context: Context, mode: DexMiniBarMode) {
        updateSettings { it.copy(dexMiniBarMode = mode) }
        syncDexMiniBar(context)
    }

    fun setMiniBarCollapseBehavior(context: Context, behavior: MiniBarCollapseBehavior) {
        updateSettings { it.copy(miniBarCollapseBehavior = behavior) }
        syncDexMiniBar(context)
    }

    fun setAutoShowDexMiniBarOnLaunch(context: Context, enabled: Boolean) {
        updateSettings { it.copy(autoShowDexMiniBarOnLaunch = enabled) }
        syncDexMiniBar(context)
    }

    fun setAutoCollapseDexMiniBarOnRecord(context: Context, enabled: Boolean) {
        updateSettings { it.copy(autoCollapseDexMiniBarOnRecord = enabled) }
    }

    fun setNotificationStyle(context: Context, style: NotificationControlStyle) {
        updateSettings { it.copy(notificationStyle = style) }
        // Atualiza imediatamente a notificação ativa para o usuário ver a mudança na hora
        ScreenRecordingService.showOrUpdateControlNotification(context, forceUpdate = true)
    }

    fun setNotificationTapOpensMiniControl(context: Context, enabled: Boolean) {
        updateSettings { it.copy(notificationTapOpensMiniControl = enabled) }
        // Reemite a notificação ativa para atualizar o PendingIntent do toque imediatamente
        ScreenRecordingService.showOrUpdateControlNotification(context, forceUpdate = true)
    }

    fun syncDexMiniBar(context: Context) {
        val status = ScreenRecordingService.recordingStatus.value
        val activeRecording = ScreenRecordingService.isStartingOrRecording ||
            status is RecordingStatus.Recording ||
            status is RecordingStatus.Paused
        val shouldShow = if (activeRecording) {
            FloatingOverlayService.shouldShowDexMiniBar(context)
        } else {
            FloatingOverlayService.shouldShowDexMiniBarInStandby(context)
        }
        if (shouldShow && Settings.canDrawOverlays(context)) {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
            val syncIntent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_SYNC_MINI_BAR
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            }
            context.startService(syncIntent)
        } else if (!shouldShow && FloatingOverlayService.isDexMiniBarVisible) {
            val hideIntent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_HIDE_MINI_BAR
            }
            context.startService(hideIntent)
        }
    }

    fun toggleMiniBarCollapse(context: Context) {
        if (!Settings.canDrawOverlays(context)) return
        val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_TOGGLE_MINI_BAR_COLLAPSE
            putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
        }
        context.startService(intent)
    }

    fun toggleBrushOverlay(context: Context) {
        if (!Settings.canDrawOverlays(context)) return
        val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_TOGGLE_BRUSH
            putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
        }
        context.startService(intent)
    }

    fun switchFacecamSourceQuick(context: Context): FacecamSourceType {
        val nextSource = FloatingOverlayService.computeNextFacecamSource(
            context = context,
            current = _settings.value.facecamSource
        )
        updateSettings { it.copy(facecamSource = nextSource) }
        syncFacecamIfActive(context)
        return nextSource
    }

    /**
     * Atalho Ctrl + M:
     * - Durante gravação ativa: silencia/reativa o microfone em tempo real no Mixer PCM sem interromper a gravação
     *   (ou avisa se a gravação começou sem microfone).
     * - Em modo Pronto (ocioso): alterna o microfone preservando o áudio interno (MIXED <-> INTERNAL_ONLY, MIC <-> MUTE).
     */
    fun toggleMicrophoneShortcut(): String {
        return when (ScreenRecordingService.toggleLiveMicrophoneMute()) {
            ScreenRecordingService.LiveMicToggleResult.MUTED ->
                "Microfone silenciado ao vivo (áudio interno mantido)"
            ScreenRecordingService.LiveMicToggleResult.UNMUTED ->
                "Microfone reativado ao vivo"
            ScreenRecordingService.LiveMicToggleResult.RECORDING_WITHOUT_MIC ->
                "Gravação atual iniciada sem microfone"
            ScreenRecordingService.LiveMicToggleResult.NOT_RECORDING -> {
                val nextMode = KeyboardShortcutDispatcher.toggleMicrophoneMode(_settings.value.audioMode)
                setAudioMode(nextMode)
                "Áudio: ${nextMode.title}"
            }
        }
    }

    fun updateFloatingOpacity(context: Context, opacity: Float) {
        updateSettings { it.copy(floatingBallOpacity = opacity) }
        if (Settings.canDrawOverlays(context) && FloatingOverlayService.isFloatingBallVisible) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_UPDATE_OPACITY
                putExtra(FloatingOverlayService.EXTRA_OPACITY, opacity)
            }
            context.startService(intent)
        }
    }

    fun updateFloatingBubbleSize(context: Context, sizePercent: Int) {
        val sanitized = SettingsPreferences.sanitizeSizePercent(sizePercent)
        updateSettings { it.copy(floatingBubbleSizePercent = sanitized) }
        if (Settings.canDrawOverlays(context) && FloatingOverlayService.isFloatingBallVisible) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_UPDATE_BUBBLE_SIZE
                putExtra(FloatingOverlayService.EXTRA_BUBBLE_SIZE_PERCENT, sanitized)
            }
            context.startService(intent)
        }
    }

    fun resetFloatingBubbleSize(context: Context) {
        updateFloatingBubbleSize(context, SettingsPreferences.DEFAULT_BUBBLE_SIZE_PERCENT)
    }

    fun updateDexMiniBarSize(context: Context, sizePercent: Int) {
        val sanitizedSize = SettingsPreferences.sanitizeSizePercent(sizePercent)
        val currentOpacity = _settings.value.dexMiniBarOpacityPercent
        updateSettings { it.copy(dexMiniBarSizePercent = sanitizedSize) }
        syncMiniBarStyleIfVisible(context, sanitizedSize, currentOpacity)
    }

    fun updateDexMiniBarOpacity(context: Context, opacityPercent: Int) {
        val sanitizedOpacity = SettingsPreferences.sanitizeMiniBarOpacityPercent(opacityPercent)
        val currentSize = _settings.value.dexMiniBarSizePercent
        updateSettings { it.copy(dexMiniBarOpacityPercent = sanitizedOpacity) }
        syncMiniBarStyleIfVisible(context, currentSize, sanitizedOpacity)
    }

    fun resetDexMiniBarStyle(context: Context) {
        val defaultSize = SettingsPreferences.DEFAULT_MINI_BAR_SIZE_PERCENT
        val defaultOpacity = SettingsPreferences.DEFAULT_MINI_BAR_OPACITY_PERCENT
        updateSettings {
            it.copy(
                dexMiniBarSizePercent = defaultSize,
                dexMiniBarOpacityPercent = defaultOpacity
            )
        }
        syncMiniBarStyleIfVisible(context, defaultSize, defaultOpacity)
    }

    private fun syncMiniBarStyleIfVisible(context: Context, sizePercent: Int, opacityPercent: Int) {
        if (Settings.canDrawOverlays(context) &&
            (FloatingOverlayService.isDexMiniBarVisible || FloatingOverlayService.isMiniControlVisible)
        ) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_UPDATE_MINI_BAR_STYLE
                putExtra(FloatingOverlayService.EXTRA_MINI_BAR_SIZE_PERCENT, sizePercent)
                putExtra(FloatingOverlayService.EXTRA_MINI_BAR_OPACITY_PERCENT, opacityPercent)
            }
            context.startService(intent)
        }
    }

    // --- Controles Webcam Pro & Câmera USB (UVC) ---

    fun refreshUsbCameras(context: Context) {
        UsbCameraDeviceManager.ensureRegistered(context)
        UsbCameraDeviceManager.refreshDevices(context)
    }

    fun setFacecamSource(context: Context, source: FacecamSourceType) {
        updateSettings { it.copy(facecamSource = source) }
        syncFacecamIfActive(context)
    }

    fun setFacecamShape(context: Context, shape: FacecamShape) {
        updateSettings { it.copy(facecamShape = shape) }
        syncFacecamIfActive(context)
    }

    fun setFacecamSizePercent(context: Context, sizePercent: Int) {
        val sanitized = SettingsPreferences.sanitizeFacecamSizePercent(sizePercent)
        updateSettings { it.copy(facecamSizePercent = sanitized) }
        syncFacecamIfActive(context)
    }

    fun setFacecamOpacityPercent(context: Context, opacityPercent: Int) {
        val sanitized = SettingsPreferences.sanitizeFacecamOpacityPercent(opacityPercent)
        updateSettings { it.copy(facecamOpacityPercent = sanitized) }
        syncFacecamIfActive(context)
    }

    fun setFacecamMirrorHorizontal(context: Context, mirror: Boolean) {
        updateSettings { it.copy(facecamMirrorHorizontal = mirror) }
        syncFacecamIfActive(context)
    }

    fun setFacecamRotationDegrees(context: Context, degrees: Int) {
        val sanitized = SettingsPreferences.sanitizeFacecamRotation(degrees)
        updateSettings { it.copy(facecamRotationDegrees = sanitized) }
        syncFacecamIfActive(context)
    }

    fun setFacecamDisplayTarget(context: Context, target: FacecamDisplayTarget) {
        updateSettings { it.copy(facecamDisplayTarget = target) }
        syncFacecamIfActive(context)
    }

    fun setPreferredUsbDevice(context: Context, deviceKey: String) {
        updateSettings { it.copy(facecamPreferredUsbDeviceKey = deviceKey) }
        syncFacecamIfActive(context)
    }

    fun setFacecamUsbResolution(context: Context, option: UvcResolutionOption) {
        updateSettings {
            it.copy(
                facecamUsbWidth = option.width,
                facecamUsbHeight = option.height,
                facecamUsbFps = option.fps
            )
        }
        syncFacecamIfActive(context)
    }

    fun resetFacecamStyle(context: Context) {
        updateSettings {
            it.copy(
                facecamShape = FacecamShape.RECTANGLE_16_9,
                facecamSizePercent = SettingsPreferences.DEFAULT_FACECAM_SIZE_PERCENT,
                facecamOpacityPercent = SettingsPreferences.DEFAULT_FACECAM_OPACITY_PERCENT,
                facecamMirrorHorizontal = false,
                facecamRotationDegrees = 0
            )
        }
        syncFacecamIfActive(context)
    }

    fun requestUsbCameraPermission(context: Context): UsbPermissionRequestResult {
        return UsbCameraDeviceManager.requestUsbPermissionIfCameraGranted(
            context = context,
            preferredKey = _settings.value.facecamPreferredUsbDeviceKey
        )
    }

    fun toggleFacecamOverlay(context: Context) {
        if (!Settings.canDrawOverlays(context)) {
            FloatingOverlayService.reportFacecamError(
                "Permissão de sobreposição (Exibir sobre outros apps) não concedida."
            )
            return
        }
        if (FloatingOverlayService.isFacecamActive) {
            closeFacecamOverlay(context)
            return
        }
        startFacecamServiceSafely(context, FloatingOverlayService.ACTION_TOGGLE_FACECAM)
    }

    fun openFacecamOverlay(context: Context) {
        if (!Settings.canDrawOverlays(context)) {
            FloatingOverlayService.reportFacecamError(
                "Permissão de sobreposição (Exibir sobre outros apps) não concedida."
            )
            return
        }
        startFacecamServiceSafely(context, FloatingOverlayService.ACTION_OPEN_FACECAM)
    }

    private fun startFacecamServiceSafely(context: Context, actionName: String) {
        FloatingOverlayService.clearFacecamLastError()
        val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = actionName
            putExtra(FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND, false)
            putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
        }
        // Acionado a partir da Activity/UI visível: usa startService() normal (evita ForegroundServiceDidNotStartInTimeException)
        try {
            context.startService(intent)
        } catch (err: Throwable) {
            FloatingOverlayService.reportFacecamError(
                "Falha ao iniciar serviço da Webcam (${err.javaClass.simpleName}: ${err.message ?: "erro"})"
            )
        }
    }

    fun closeFacecamOverlay(context: Context) {
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_CLOSE_FACECAM
        }
        context.startService(intent)
    }

    fun clearFacecamNotice() {
        FloatingOverlayService.clearFacecamNotice()
    }

    fun clearFacecamLastError() {
        FloatingOverlayService.clearFacecamLastError()
    }

    fun reportFacecamError(message: String) {
        FloatingOverlayService.reportFacecamError(message)
    }

    fun clearCrashDiagnostics(context: Context) {
        CrashDiagnosticsStore.clear(context)
    }

    fun refreshCrashDiagnostics(context: Context) {
        CrashDiagnosticsStore.refreshFromDiskAndSystem(context)
    }

    private fun syncFacecamIfActive(context: Context) {
        if (Settings.canDrawOverlays(context) && FloatingOverlayService.isFacecamActive) {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(context)
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_UPDATE_FACECAM_CONFIG
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            }
            context.startService(intent)
        }
    }

    fun moveToTrash(id: Long) {
        viewModelScope.launch {
            repository.moveToTrash(id)
        }
    }

    fun restoreFromTrash(id: Long) {
        viewModelScope.launch {
            repository.restoreFromTrash(id)
        }
    }

    fun deletePermanently(video: RecordedVideo) {
        viewModelScope.launch {
            repository.deletePermanently(video)
        }
    }

    fun clearAllTrash() {
        viewModelScope.launch {
            val trashList = trashVideos.value
            for (video in trashList) {
                repository.deletePermanently(video)
            }
        }
    }

    fun selectVideoForEdit(video: RecordedVideo?) {
        _selectedVideoForEdit.value = video
        _editingStatusMessage.value = null
    }

    fun trimSelectedVideo(context: Context, startMs: Long, endMs: Long, speed: Float) {
        val video = _selectedVideoForEdit.value ?: return
        viewModelScope.launch {
            _editingStatusMessage.value = "Processando vídeo com aceleração por hardware..."
            when (val result = VideoEditorManager.trimVideo(context, video, startMs, endMs, speed)) {
                is VideoEditorManager.EditResult.Success -> {
                    _editingStatusMessage.value = "Vídeo salvo com sucesso! Novo clipe disponível."
                    _selectedVideoForEdit.value = result.newVideo
                }
                is VideoEditorManager.EditResult.Error -> {
                    _editingStatusMessage.value = "Erro: ${result.message}"
                }
            }
        }
    }

    fun pauseRecording(context: Context) {
        val intent = Intent(context, ScreenRecordingService::class.java).apply {
            action = ScreenRecordingService.ACTION_PAUSE
        }
        context.startService(intent)
    }

    fun resumeRecording(context: Context) {
        val intent = Intent(context, ScreenRecordingService::class.java).apply {
            action = ScreenRecordingService.ACTION_RESUME
        }
        context.startService(intent)
    }

    fun stopRecording(context: Context) {
        val intent = Intent(context, ScreenRecordingService::class.java).apply {
            action = ScreenRecordingService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun refreshVideos() {
        repository.refreshVideos()
    }
}
