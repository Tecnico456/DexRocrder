package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.usb.UsbDevice
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.MainActivity
import com.example.camera.UsbCameraDeviceManager
import com.example.model.DexMiniBarMode
import com.example.model.FacecamDisplayTarget
import com.example.model.FacecamSourceType
import com.example.model.RecordingSettings
import com.example.model.RecordingStatus
import com.example.model.SettingsPreferences
import com.example.model.UvcResolutionOption
import com.example.overlay.BrushOverlayView
import com.example.overlay.DexMiniBarView
import com.example.overlay.FacecamOverlayView
import com.example.overlay.FloatingBallView
import com.example.overlay.NotificationMiniControlView
import com.example.overlay.OverlayDisplayMetrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FloatingOverlayService : Service(), LifecycleOwner {

    companion object {
        const val ACTION_SHOW_BALL = "com.example.action.SHOW_BALL"
        const val ACTION_HIDE_BALL = "com.example.action.HIDE_BALL"
        const val ACTION_TOGGLE_BRUSH = "com.example.action.TOGGLE_BRUSH"
        const val ACTION_TOGGLE_FACECAM = "com.example.action.TOGGLE_FACECAM"
        const val ACTION_OPEN_FACECAM = "com.example.action.OPEN_FACECAM"
        const val ACTION_CLOSE_FACECAM = "com.example.action.CLOSE_FACECAM"
        const val ACTION_UPDATE_FACECAM_CONFIG = "com.example.action.UPDATE_FACECAM_CONFIG"
        const val ACTION_SWITCH_FACECAM_SOURCE = "com.example.action.SWITCH_FACECAM_SOURCE"
        const val ACTION_UPDATE_OPACITY = "com.example.action.UPDATE_OPACITY"
        const val ACTION_UPDATE_BUBBLE_SIZE = "com.example.action.UPDATE_BUBBLE_SIZE"
        const val ACTION_UPDATE_MINI_BAR_STYLE = "com.example.action.UPDATE_MINI_BAR_STYLE"
        const val ACTION_CLOSE_ALL = "com.example.action.CLOSE_ALL_OVERLAYS"
        const val ACTION_SYNC_MINI_BAR = "com.example.action.SYNC_MINI_BAR"
        const val ACTION_TOGGLE_MINI_BAR_COLLAPSE = "com.example.action.TOGGLE_MINI_BAR_COLLAPSE"
        const val ACTION_HIDE_MINI_BAR = "com.example.action.HIDE_MINI_BAR"
        const val ACTION_SHOW_MINI_CONTROL = "com.example.action.SHOW_MINI_CONTROL"
        const val ACTION_HIDE_MINI_CONTROL = "com.example.action.HIDE_MINI_CONTROL"

        const val EXTRA_OPACITY = "extra_opacity"
        const val EXTRA_BUBBLE_SIZE_PERCENT = "extra_bubble_size_percent"
        const val EXTRA_MINI_BAR_SIZE_PERCENT = "extra_mini_bar_size_percent"
        const val EXTRA_MINI_BAR_OPACITY_PERCENT = "extra_mini_bar_opacity_percent"
        const val EXTRA_TARGET_DISPLAY_ID = "extra_target_display_id"
        const val EXTRA_STARTED_AS_FOREGROUND = "extra_started_as_foreground"

        private const val FACECAM_CHANNEL_ID = "dex_recorder_facecam_channel"
        private const val FACECAM_FG_NOTIF_ID = 1099

        private val _floatingBallVisibleFlow = MutableStateFlow(false)
        val floatingBallVisibleFlow: StateFlow<Boolean> = _floatingBallVisibleFlow.asStateFlow()

        private val _brushActiveFlow = MutableStateFlow(false)
        val brushActiveFlow: StateFlow<Boolean> = _brushActiveFlow.asStateFlow()

        private val _facecamActiveFlow = MutableStateFlow(false)
        val facecamActiveFlow: StateFlow<Boolean> = _facecamActiveFlow.asStateFlow()

        private val _supportedUvcResolutionsFlow = MutableStateFlow<List<UvcResolutionOption>>(emptyList())
        val supportedUvcResolutionsFlow: StateFlow<List<UvcResolutionOption>> = _supportedUvcResolutionsFlow.asStateFlow()

        private val _facecamNoticeFlow = MutableStateFlow<String?>(null)
        val facecamNoticeFlow: StateFlow<String?> = _facecamNoticeFlow.asStateFlow()

        private val _facecamLastErrorFlow = MutableStateFlow<String?>(null)
        val facecamLastErrorFlow: StateFlow<String?> = _facecamLastErrorFlow.asStateFlow()

        private val _facecamSettingsSyncFlow = MutableSharedFlow<RecordingSettings>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val facecamSettingsSyncFlow: SharedFlow<RecordingSettings> = _facecamSettingsSyncFlow.asSharedFlow()

        fun emitFacecamSettingsSync(updated: RecordingSettings) {
            _facecamSettingsSyncFlow.tryEmit(updated)
        }

        private val _dexMiniBarVisibleFlow = MutableStateFlow(false)
        val dexMiniBarVisibleFlow: StateFlow<Boolean> = _dexMiniBarVisibleFlow.asStateFlow()

        private val _miniControlVisibleFlow = MutableStateFlow(false)
        val miniControlVisibleFlow: StateFlow<Boolean> = _miniControlVisibleFlow.asStateFlow()

        // Fluxo reativo para sincronizar o Switch da tela principal quando a bola é fechada pelo "X" ou arrastada
        private val _switchSyncFlow = MutableStateFlow<Boolean?>(null)
        val switchSyncFlow: StateFlow<Boolean?> = _switchSyncFlow.asStateFlow()

        @Volatile
        var isFloatingBallVisible = false
            private set

        @Volatile
        var isBrushActive = false
            private set

        @Volatile
        var isFacecamActive = false
            private set

        @Volatile
        var isDexMiniBarVisible = false
            private set

        @Volatile
        var isMiniControlVisible = false
            private set

        fun notifySwitchStateChanged(enabled: Boolean) {
            _switchSyncFlow.value = enabled
        }

        fun clearFacecamNotice() {
            _facecamNoticeFlow.value = null
        }

        fun clearFacecamLastError() {
            _facecamLastErrorFlow.value = null
        }

        fun reportFacecamError(message: String) {
            _facecamLastErrorFlow.value = message
        }

        /**
         * TAREFA 1.2: Seleção estritamente segura de foregroundServiceType para Android 14/15/16:
         * - Câmeras internas (INTERNAL_FRONT / INTERNAL_BACK): NUNCA incluem CONNECTED_DEVICE! Usam apenas CAMERA.
         * - Câmera USB (USB_UVC): usa CAMERA como base segura (ou CAMERA | CONNECTED_DEVICE somente quando
         *   a permissão USB está confirmada, sempre com fallback para CAMERA caso o sistema lance SecurityException).
         */
        fun resolveFacecamForegroundServiceType(
            sdkInt: Int,
            isUsbCamera: Boolean,
            hasUsbPermission: Boolean
        ): Int {
            if (sdkInt < Build.VERSION_CODES.R) return 0
            if (!isUsbCamera) {
                return ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            return if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasUsbPermission) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
        }

        fun resolveEmergencyForegroundServiceType(sdkInt: Int): Int {
            return if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            } else {
                0
            }
        }

        fun shouldShowDexMiniBar(context: Context): Boolean {
            return when (ScreenRecordingService.currentSettings.dexMiniBarMode) {
                DexMiniBarMode.OFF -> false
                DexMiniBarMode.DEX_ONLY -> ScreenRecordingService.isDeXMode(context)
                DexMiniBarMode.ALWAYS -> true
            }
        }

        fun shouldShowDexMiniBarInStandby(context: Context): Boolean {
            return shouldShowDexMiniBar(context) &&
                ScreenRecordingService.currentSettings.autoShowDexMiniBarOnLaunch
        }

        /**
         * Calcula a próxima fonte de câmera no ciclo rápido (Frontal <-> Traseira, incluindo USB UVC
         * apenas quando há uma câmera USB conectada e já autorizada pelo sistema).
         */
        fun computeNextFacecamSource(
            context: Context,
            current: FacecamSourceType
        ): FacecamSourceType {
            val preferredKey = ScreenRecordingService.currentSettings.facecamPreferredUsbDeviceKey
            val usbDev = runCatching {
                UsbCameraDeviceManager.findTargetUsbDevice(context, preferredKey)
            }.getOrNull()
            val hasReadyUsb = usbDev != null && runCatching {
                UsbCameraDeviceManager.hasUsbPermission(context, usbDev)
            }.getOrDefault(false)

            return if (hasReadyUsb) {
                when (current) {
                    FacecamSourceType.INTERNAL_FRONT -> FacecamSourceType.INTERNAL_BACK
                    FacecamSourceType.INTERNAL_BACK -> FacecamSourceType.USB_UVC
                    FacecamSourceType.USB_UVC -> FacecamSourceType.INTERNAL_FRONT
                }
            } else {
                when (current) {
                    FacecamSourceType.INTERNAL_FRONT -> FacecamSourceType.INTERNAL_BACK
                    FacecamSourceType.INTERNAL_BACK, FacecamSourceType.USB_UVC -> FacecamSourceType.INTERNAL_FRONT
                }
            }
        }
    }

    private val tag = "FloatingOverlayService"
    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var overlayContext: Context? = null
    private var lastKnownActiveDisplayId: Int? = null
    private var floatingBallView: FloatingBallView? = null
    private var floatingBallWindowManager: WindowManager? = null
    private var floatingBallDisplayId: Int? = null
    private var dexMiniBarView: DexMiniBarView? = null
    private var dexMiniBarWindowManager: WindowManager? = null
    private var dexMiniBarDisplayId: Int? = null
    private var miniControlView: NotificationMiniControlView? = null
    private var miniControlWindowManager: WindowManager? = null
    private var miniControlDisplayId: Int? = null
    private var brushOverlayView: BrushOverlayView? = null
    private var facecamOverlayView: FacecamOverlayView? = null
    private var facecamWindowManager: WindowManager? = null
    private var facecamDisplayId: Int? = null
    private var activeFacecamDisplayTarget: FacecamDisplayTarget? = null
    private var activeFacecamSource: FacecamSourceType? = null
    private var activeFacecamUsbDeviceKey: String? = null
    private var isFacecamForegroundActive: Boolean = false
    private var dexMiniBarHiddenByUser: Boolean = false
    private var hasHandledStartCommand: Boolean = false
    private var lastStartId: Int = -1
    private var isOpeningFacecam: Boolean = false

    internal var stopSelfCallCount: Int = 0
        private set
    internal val currentFacecamOverlayView: FacecamOverlayView?
        get() = facecamOverlayView
    internal val currentFacecamDisplayId: Int?
        get() = facecamDisplayId
    internal val currentDexMiniBarView: DexMiniBarView?
        get() = dexMiniBarView

    internal var facecamAttachOverride: ((Context, WindowManager, RecordingSettings, UsbDevice?, Int) -> Result<Unit>)? = null

    private val usbDetachListener: (UsbDevice) -> Unit = { detachedDevice ->
        mainHandler.post {
            handleUsbDeviceDetached(detachedDevice.deviceId, detachedDevice.deviceName)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun refreshOverlayDisplayContext(preferredDisplayId: Int? = null): Pair<Context, WindowManager?> {
        val baseWm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val displayCtx = OverlayDisplayMetrics.resolveOverlayDisplayContext(this, baseWm, preferredDisplayId)
        val displayWm = (displayCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: baseWm
        overlayContext = displayCtx
        windowManager = displayWm
        return Pair(displayCtx, displayWm)
    }

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        refreshOverlayDisplayContext()
        // Carrega preferências persistidas com limites seguros (coerceIn) logo na inicialização do serviço
        ScreenRecordingService.currentSettings = SettingsPreferences.load(this)
        UsbCameraDeviceManager.ensureRegistered(this)
        UsbCameraDeviceManager.addDetachListener(usbDetachListener)
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED

        // Observa em tempo real os estados isRecording, isPaused e o tempo gravado do serviço de gravação
        overlayScope.launch {
            var wasRecordingActive = false
            ScreenRecordingService.recordingStatus.collect { status ->
                floatingBallView?.updateRecordingState(status)
                dexMiniBarView?.updateRecordingState(status)
                miniControlView?.updateRecordingState(status)

                val isRecordingNow = status is RecordingStatus.Recording ||
                    status is RecordingStatus.Paused
                if (isRecordingNow) {
                    val enteredRecording = !wasRecordingActive && status is RecordingStatus.Recording
                    wasRecordingActive = true
                    if (shouldShowDexMiniBar(this@FloatingOverlayService) &&
                        !dexMiniBarHiddenByUser &&
                        Settings.canDrawOverlays(this@FloatingOverlayService)
                    ) {
                        showDexMiniBar(lastKnownActiveDisplayId ?: floatingBallDisplayId)
                        if (enteredRecording && ScreenRecordingService.currentSettings.autoCollapseDexMiniBarOnRecord) {
                            dexMiniBarView?.collapseToEdgeTab()
                        }
                    }
                } else if (status is RecordingStatus.Idle || status is RecordingStatus.Error) {
                    val exitedRecording = wasRecordingActive
                    wasRecordingActive = false
                    dexMiniBarHiddenByUser = false
                    val hadMiniControl = miniControlView != null
                    val hadDexBar = dexMiniBarView != null
                    removeMiniControlOverlay()

                    if (shouldShowDexMiniBarInStandby(this@FloatingOverlayService) &&
                        Settings.canDrawOverlays(this@FloatingOverlayService)
                    ) {
                        if (dexMiniBarView == null && exitedRecording) {
                            showDexMiniBar(lastKnownActiveDisplayId ?: floatingBallDisplayId)
                        }
                        dexMiniBarView?.updateRecordingState(status)
                        dexMiniBarView?.updateFacecamState(isFacecamActive)
                        if (exitedRecording) {
                            // Ao terminar a gravação, reexpande automaticamente a Pílula para o modo Pronto
                            dexMiniBarView?.expandFromEdgeTab()
                        }
                    } else {
                        removeDexMiniBarOverlay()
                        // Na partida a frio (onCreate antes de onStartCommand), recordingStatus começa em Idle:
                        // nunca chamar stopSelfIfIdle() antes do primeiro onStartCommand() ou quando nenhum overlay de
                        // gravação estava ativo, evitando destruir o serviço logo após anexar a Facecam.
                        if (hasHandledStartCommand && (hadMiniControl || hadDexBar)) {
                            stopSelfIfIdle()
                        }
                    }
                }
            }
        }
    }

    private fun ensureLifecycleResumed() {
        val current = lifecycleRegistry.currentState
        if (current != Lifecycle.State.DESTROYED && current != Lifecycle.State.RESUMED) {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        hasHandledStartCommand = true
        lastStartId = startId
        ensureLifecycleResumed()
        val startedAsForeground = intent?.getBooleanExtra(EXTRA_STARTED_AS_FOREGROUND, false) == true
        val targetDisplayId = intent?.takeIf { it.hasExtra(EXTRA_TARGET_DISPLAY_ID) }
            ?.getIntExtra(EXTRA_TARGET_DISPLAY_ID, -1)
            ?.takeIf { it >= 0 }
        if (targetDisplayId != null) {
            lastKnownActiveDisplayId = targetDisplayId
            OverlayDisplayMetrics.rememberActiveDisplayId(targetDisplayId)
        }

        // Proteção crítica Android 14/15/16: sempre que iniciado via startForegroundService(),
        // chama startForeground() ANTES de qualquer return antecipado (com fallback shortService se necessário)
        // para jamais estourar ForegroundServiceDidNotStartInTimeException.
        var initialFgOutcome: ForegroundPromotionOutcome? = null
        if (startedAsForeground) {
            val isUsb = ScreenRecordingService.currentSettings.facecamSource == FacecamSourceType.USB_UVC
            val usbDev = if (isUsb) {
                UsbCameraDeviceManager.findTargetUsbDevice(
                    this,
                    ScreenRecordingService.currentSettings.facecamPreferredUsbDeviceKey
                )
            } else {
                null
            }
            val hasUsbPerm = usbDev != null && UsbCameraDeviceManager.hasUsbPermission(this, usbDev)
            initialFgOutcome = startFacecamForegroundIfAllowed(
                isUsbCamera = isUsb,
                hasUsbPermission = hasUsbPerm,
                requireImmediateForeground = true
            )
        }

        when (intent?.action) {
            ACTION_HIDE_BALL -> {
                removeFloatingBallOverlay()
                if (startedAsForeground && facecamOverlayView == null) stopFacecamForeground()
                stopSelfIfIdle()
                return START_NOT_STICKY
            }
            ACTION_HIDE_MINI_BAR -> {
                removeDexMiniBarOverlay()
                if (startedAsForeground && facecamOverlayView == null) stopFacecamForeground()
                stopSelfIfIdle()
                return START_NOT_STICKY
            }
            ACTION_HIDE_MINI_CONTROL -> {
                removeMiniControlOverlay()
                if (startedAsForeground && facecamOverlayView == null) stopFacecamForeground()
                stopSelfIfIdle()
                return START_NOT_STICKY
            }
            ACTION_CLOSE_FACECAM -> {
                removeFacecamOverlay()
                floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
                ScreenRecordingService.showOrUpdateControlNotification(this)
                stopSelfIfIdle()
                return START_NOT_STICKY
            }
            ACTION_CLOSE_ALL -> {
                closeAllOverlaysAndStop()
                return START_NOT_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            val msg = "Permissão de sobreposição (Exibir sobre outros apps) não concedida."
            Log.w(tag, msg)
            if (intent?.action == ACTION_TOGGLE_FACECAM || intent?.action == ACTION_OPEN_FACECAM) {
                emitFacecamError(msg)
            }
            when (intent?.action) {
                ACTION_TOGGLE_BRUSH, ACTION_TOGGLE_FACECAM, ACTION_OPEN_FACECAM -> {
                    val actIntent = Intent(this, MainActivity::class.java).apply {
                        action = intent.action
                        this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    startActivity(actIntent)
                }
                ACTION_SHOW_MINI_CONTROL -> {
                    val mainIntent = Intent(this, MainActivity::class.java).apply {
                        this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    startActivity(mainIntent)
                }
            }
            removeFloatingBallOverlay()
            removeDexMiniBarOverlay()
            removeMiniControlOverlay()
            stopFacecamForeground()
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_SHOW_BALL -> showFloatingBall(targetDisplayId)
            ACTION_TOGGLE_BRUSH -> toggleBrush()
            ACTION_TOGGLE_FACECAM -> toggleFacecam(targetDisplayId, initialFgOutcome)
            ACTION_OPEN_FACECAM -> openOrRefreshFacecam(targetDisplayId, initialFgOutcome)
            ACTION_UPDATE_FACECAM_CONFIG -> updateActiveFacecamConfig(targetDisplayId)
            ACTION_SWITCH_FACECAM_SOURCE -> switchFacecamSourceQuick(targetDisplayId)
            ACTION_UPDATE_OPACITY -> {
                val opacity = intent.getFloatExtra(EXTRA_OPACITY, 0.85f)
                floatingBallView?.setBallAlpha(opacity)
            }
            ACTION_UPDATE_BUBBLE_SIZE -> {
                val sizePercent = SettingsPreferences.sanitizeSizePercent(
                    intent.getIntExtra(
                        EXTRA_BUBBLE_SIZE_PERCENT,
                        ScreenRecordingService.currentSettings.floatingBubbleSizePercent
                    )
                )
                floatingBallView?.applySizePercent(sizePercent)
            }
            ACTION_UPDATE_MINI_BAR_STYLE -> {
                val sizePercent = SettingsPreferences.sanitizeSizePercent(
                    intent.getIntExtra(
                        EXTRA_MINI_BAR_SIZE_PERCENT,
                        ScreenRecordingService.currentSettings.dexMiniBarSizePercent
                    )
                )
                val opacityPercent = SettingsPreferences.sanitizeMiniBarOpacityPercent(
                    intent.getIntExtra(
                        EXTRA_MINI_BAR_OPACITY_PERCENT,
                        ScreenRecordingService.currentSettings.dexMiniBarOpacityPercent
                    )
                )
                dexMiniBarView?.applyStyle(sizePercent, opacityPercent)
                miniControlView?.applyStyle(sizePercent, opacityPercent)
            }
            ACTION_SYNC_MINI_BAR -> syncDexMiniBar(targetDisplayId)
            ACTION_TOGGLE_MINI_BAR_COLLAPSE -> {
                val bar = dexMiniBarView
                if (bar != null) {
                    bar.toggleCollapseEdgeTab()
                } else if (shouldShowDexMiniBar(this) && Settings.canDrawOverlays(this)) {
                    dexMiniBarHiddenByUser = false
                    showDexMiniBar(targetDisplayId)
                }
            }
            ACTION_SHOW_MINI_CONTROL -> showNotificationMiniControl(targetDisplayId)
            else -> showFloatingBall(targetDisplayId)
        }

        if (startedAsForeground &&
            (facecamOverlayView == null || initialFgOutcome?.usedEmergencyFallback == true)
        ) {
            val fgErr = initialFgOutcome?.errorMessage
            if (fgErr != null && _facecamLastErrorFlow.value == null &&
                (intent?.action == ACTION_TOGGLE_FACECAM || intent?.action == ACTION_OPEN_FACECAM)
            ) {
                emitFacecamError(fgErr)
            }
            stopFacecamForeground()
        }

        return START_NOT_STICKY
    }

    private fun isRecordingActive(): Boolean {
        val status = ScreenRecordingService.recordingStatus.value
        return ScreenRecordingService.isStartingOrRecording ||
            status is RecordingStatus.Recording ||
            status is RecordingStatus.Paused
    }

    private fun syncDexMiniBar(preferredDisplayId: Int? = null) {
        val behavior = ScreenRecordingService.currentSettings.miniBarCollapseBehavior
        val recordingNow = isRecordingActive()
        val shouldShowNow = if (recordingNow) {
            shouldShowDexMiniBar(this)
        } else {
            shouldShowDexMiniBarInStandby(this)
        }
        if (shouldShowNow && Settings.canDrawOverlays(this)) {
            val wasVisibleBefore = dexMiniBarView != null
            dexMiniBarHiddenByUser = false
            showDexMiniBar(preferredDisplayId)
            dexMiniBarView?.updateCollapseBehavior(behavior)
            dexMiniBarView?.updateFacecamState(isFacecamActive)
            if (!wasVisibleBefore &&
                ScreenRecordingService.recordingStatus.value is RecordingStatus.Recording &&
                ScreenRecordingService.currentSettings.autoCollapseDexMiniBarOnRecord
            ) {
                dexMiniBarView?.collapseToEdgeTab()
            }
        } else {
            removeDexMiniBarOverlay()
            stopSelfIfIdle()
        }
    }

    private fun showDexMiniBar(preferredDisplayId: Int? = null) {
        val effectiveDisplayId = preferredDisplayId
            ?: lastKnownActiveDisplayId
            ?: floatingBallDisplayId
            ?: OverlayDisplayMetrics.getLastKnownExternalDisplayId()
        val preferDeX = ScreenRecordingService.isDeXMode(this) ||
            OverlayDisplayMetrics.hasExternalDeXDisplay(this) ||
            (effectiveDisplayId != null && effectiveDisplayId != android.view.Display.DEFAULT_DISPLAY)

        val resolved = OverlayDisplayMetrics.resolveDexMiniBarDisplayContext(
            baseContext = this,
            preferredActiveDisplayId = effectiveDisplayId,
            preferDeXMonitor = preferDeX
        )
        val settings = ScreenRecordingService.currentSettings
        val existing = dexMiniBarView
        if (existing != null && dexMiniBarDisplayId == resolved.displayId) {
            existing.updateCollapseBehavior(settings.miniBarCollapseBehavior)
            existing.applyStyle(settings.dexMiniBarSizePercent, settings.dexMiniBarOpacityPercent)
            existing.updateRecordingState(ScreenRecordingService.recordingStatus.value)
            existing.updateFacecamState(isFacecamActive)
            isDexMiniBarVisible = true
            _dexMiniBarVisibleFlow.value = true
            return
        }
        if (existing != null) {
            removeDexMiniBarOverlay()
        }

        val attachedPrimary = attachDexMiniBarOnContext(resolved, settings)
        if (!attachedPrimary && resolved.displayId != android.view.Display.DEFAULT_DISPLAY) {
            val fallback = OverlayDisplayMetrics.resolveDefaultDisplayContextWithInfo(this)
            attachDexMiniBarOnContext(fallback, settings)
        }
    }

    private fun attachDexMiniBarOnContext(
        resolved: com.example.overlay.ResolvedOverlayContext,
        settings: RecordingSettings
    ): Boolean {
        val wm = resolved.windowManager ?: return false
        return try {
            val miniBar = DexMiniBarView(
                context = resolved.context,
                windowManager = wm,
                initialCollapseBehavior = settings.miniBarCollapseBehavior,
                onTogglePauseResume = { sendPauseOrResumeToRecordingService() },
                onStopRecording = { sendStopToRecordingService() },
                onHideUntilNotificationTap = {
                    dexMiniBarHiddenByUser = true
                    removeDexMiniBarOverlay()
                    stopSelfIfIdle()
                },
                initialSizePercent = settings.dexMiniBarSizePercent,
                initialOpacityPercent = settings.dexMiniBarOpacityPercent,
                onStartRecording = { startRecordingFromOverlay() },
                onToggleFacecam = { toggleFacecam(dexMiniBarDisplayId) }
            )
            miniBar.updateRecordingState(ScreenRecordingService.recordingStatus.value)
            miniBar.updateFacecamState(isFacecamActive)
            wm.addView(miniBar, miniBar.layoutParams)
            dexMiniBarView = miniBar
            dexMiniBarWindowManager = wm
            dexMiniBarDisplayId = resolved.displayId
            isDexMiniBarVisible = true
            _dexMiniBarVisibleFlow.value = true
            Log.d(tag, "DeX Mini Bar attached to displayId=${resolved.displayId}")
            true
        } catch (t: Throwable) {
            Log.e(tag, "Error adding DeX Mini Bar view on displayId=${resolved.displayId}", t)
            false
        }
    }

    private fun removeDexMiniBarOverlay() {
        dexMiniBarView?.let { bar ->
            try {
                (dexMiniBarWindowManager ?: windowManager)?.removeView(bar)
            } catch (e: Exception) {
                Log.w(tag, "Error removing DeX Mini Bar", e)
            }
        }
        dexMiniBarView = null
        dexMiniBarWindowManager = null
        dexMiniBarDisplayId = null
        isDexMiniBarVisible = false
        _dexMiniBarVisibleFlow.value = false
    }

    private fun showNotificationMiniControl(preferredDisplayId: Int? = null) {
        if (!isRecordingActive()) {
            removeMiniControlOverlay()
            stopSelfIfIdle()
            return
        }

        // Se a Mini Barra DeX estava oculta pelo usuário ("Ocultar até tocar na notificação")
        // ou recolhida em aba lateral, restaura-a de forma conveniente.
        if (dexMiniBarHiddenByUser && shouldShowDexMiniBar(this)) {
            dexMiniBarHiddenByUser = false
            showDexMiniBar(preferredDisplayId)
        } else {
            dexMiniBarView?.expandFromEdgeTab()
        }

        // Remove e readiciona se já existir para garantir que venha para a frente (z-order superior)
        removeMiniControlOverlay()

        val effectiveDisplayId = preferredDisplayId
            ?: lastKnownActiveDisplayId
            ?: dexMiniBarDisplayId
            ?: floatingBallDisplayId
            ?: OverlayDisplayMetrics.getLastKnownExternalDisplayId()
        val preferDeX = ScreenRecordingService.isDeXMode(this) ||
            OverlayDisplayMetrics.hasExternalDeXDisplay(this) ||
            (effectiveDisplayId != null && effectiveDisplayId != android.view.Display.DEFAULT_DISPLAY)

        val resolved = OverlayDisplayMetrics.resolveDexMiniBarDisplayContext(
            baseContext = this,
            preferredActiveDisplayId = effectiveDisplayId,
            preferDeXMonitor = preferDeX
        )
        val settings = ScreenRecordingService.currentSettings
        val attached = attachMiniControlOnContext(resolved, settings)
        if (!attached && resolved.displayId != android.view.Display.DEFAULT_DISPLAY) {
            val fallback = OverlayDisplayMetrics.resolveDefaultDisplayContextWithInfo(this)
            attachMiniControlOnContext(fallback, settings)
        }
    }

    private fun attachMiniControlOnContext(
        resolved: com.example.overlay.ResolvedOverlayContext,
        settings: RecordingSettings
    ): Boolean {
        val wm = resolved.windowManager ?: return false
        return try {
            val menu = NotificationMiniControlView(
                context = resolved.context,
                windowManager = wm,
                onTogglePauseResume = { sendPauseOrResumeToRecordingService() },
                onStopRecording = {
                    removeMiniControlOverlay()
                    sendStopToRecordingService()
                },
                onDismissMenu = {
                    removeMiniControlOverlay()
                    stopSelfIfIdle()
                },
                initialSizePercent = settings.dexMiniBarSizePercent,
                initialOpacityPercent = settings.dexMiniBarOpacityPercent
            )
            menu.updateRecordingState(ScreenRecordingService.recordingStatus.value)
            wm.addView(menu, menu.layoutParams)
            miniControlView = menu
            miniControlWindowManager = wm
            miniControlDisplayId = resolved.displayId
            isMiniControlVisible = true
            _miniControlVisibleFlow.value = true
            Log.d(tag, "Notification Mini Control Menu attached to displayId=${resolved.displayId}")
            true
        } catch (t: Throwable) {
            Log.e(tag, "Error adding Notification Mini Control Menu on displayId=${resolved.displayId}", t)
            false
        }
    }

    private fun removeMiniControlOverlay() {
        miniControlView?.let { menu ->
            try {
                (miniControlWindowManager ?: windowManager)?.removeView(menu)
            } catch (e: Exception) {
                Log.w(tag, "Error removing Notification Mini Control Menu", e)
            }
        }
        miniControlView = null
        miniControlWindowManager = null
        miniControlDisplayId = null
        isMiniControlVisible = false
        _miniControlVisibleFlow.value = false
    }

    private fun sendPauseOrResumeToRecordingService() {
        val status = ScreenRecordingService.recordingStatus.value
        val action = if (status is RecordingStatus.Paused) {
            ScreenRecordingService.ACTION_RESUME
        } else {
            ScreenRecordingService.ACTION_PAUSE
        }
        try {
            startService(Intent(this, ScreenRecordingService::class.java).apply {
                this.action = action
            })
        } catch (e: Exception) {
            Log.e(tag, "Error sending $action to ScreenRecordingService", e)
        }
    }

    private fun sendStopToRecordingService() {
        try {
            startService(Intent(this, ScreenRecordingService::class.java).apply {
                action = ScreenRecordingService.ACTION_STOP
            })
        } catch (e: Exception) {
            Log.e(tag, "Error sending ACTION_STOP to ScreenRecordingService", e)
        }
    }

    private fun stopSelfIfIdle() {
        if (!hasHandledStartCommand || isOpeningFacecam) {
            return
        }
        if (floatingBallView == null &&
            dexMiniBarView == null &&
            miniControlView == null &&
            brushOverlayView == null &&
            facecamOverlayView == null
        ) {
            stopSelfCallCount++
            if (lastStartId >= 0) {
                stopSelfResult(lastStartId)
            } else {
                stopSelf()
            }
        }
    }

    private fun showFloatingBall(preferredDisplayId: Int? = null) {
        val targetDisplayId = preferredDisplayId ?: floatingBallDisplayId
        val (displayCtx, wm) = refreshOverlayDisplayContext(targetDisplayId)
        val settings = ScreenRecordingService.currentSettings
        val resolvedDisplayId = OverlayDisplayMetrics.resolveTargetDisplay(displayCtx, wm)?.displayId

        // Se a Bola já estava em outra tela (ex.: celular) e o usuário ativou no monitor DeX, recria no display ativo
        if (floatingBallView != null &&
            targetDisplayId != null &&
            floatingBallDisplayId != null &&
            floatingBallDisplayId != resolvedDisplayId
        ) {
            removeFloatingBallOverlay()
        }

        if (floatingBallView == null && wm != null) {
            val attached = attachFloatingBallOnContext(displayCtx, wm, settings, resolvedDisplayId)
            if (!attached) {
                // Fallback seguro para o display principal caso addView falhe no display secundário DeX
                val fallbackCtx = OverlayDisplayMetrics.resolveDefaultDisplayWindowContext(this)
                val fallbackWm = (fallbackCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                if (fallbackWm != null) {
                    val fallbackAttached = attachFloatingBallOnContext(
                        fallbackCtx,
                        fallbackWm,
                        settings,
                        android.view.Display.DEFAULT_DISPLAY
                    )
                    if (fallbackAttached) {
                        runCatching {
                            Toast.makeText(
                                this,
                                "Bola Flutuante exibida na tela principal.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        } else {
            floatingBallView?.applySizePercent(settings.floatingBubbleSizePercent)
            floatingBallView?.updateRecordingState(ScreenRecordingService.recordingStatus.value)
            floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
            isFloatingBallVisible = floatingBallView != null
            _floatingBallVisibleFlow.value = isFloatingBallVisible
        }
    }

    private fun attachFloatingBallOnContext(
        displayCtx: Context,
        wm: WindowManager,
        settings: RecordingSettings,
        resolvedDisplayId: Int?
    ): Boolean {
        val ball = FloatingBallView(
            context = displayCtx,
            windowManager = wm,
            onStartRecording = { startRecordingFromOverlay() },
            onToggleBrush = { toggleBrush() },
            onToggleFacecam = { toggleFacecam() },
            onCloseBall = { closeFloatingBallFromOverlay() },
            initialSizePercent = settings.floatingBubbleSizePercent
        )
        ball.setBallAlpha(settings.floatingBallOpacity)
        ball.updateRecordingState(ScreenRecordingService.recordingStatus.value)
        ball.updateToolStates(isBrushActive, isFacecamActive)
        return try {
            wm.addView(ball, ball.layoutParams)
            floatingBallView = ball
            floatingBallWindowManager = wm
            floatingBallDisplayId = resolvedDisplayId
            isFloatingBallVisible = true
            _floatingBallVisibleFlow.value = true
            _switchSyncFlow.value = true
            Log.d(tag, "Floating Ball attached to displayId=$resolvedDisplayId")
            true
        } catch (e: Throwable) {
            Log.e(tag, "Error adding floating ball view on displayId=$resolvedDisplayId", e)
            false
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val settings = ScreenRecordingService.currentSettings
        floatingBallView?.applySizePercent(settings.floatingBubbleSizePercent)
        dexMiniBarView?.applyStyle(settings.dexMiniBarSizePercent, settings.dexMiniBarOpacityPercent)
        miniControlView?.applyStyle(settings.dexMiniBarSizePercent, settings.dexMiniBarOpacityPercent)
        facecamOverlayView?.applyConfig(settings)
    }

    /**
     * Inicia a gravação a partir do botão Gravar (Record) do Balão Flutuante.
     * Abre a MainActivity / fluxo de captura solicitando o início imediato da gravação.
     */
    private fun startRecordingFromOverlay() {
        val status = ScreenRecordingService.recordingStatus.value
        val alreadyRecording = status is RecordingStatus.Recording ||
            status is RecordingStatus.Paused ||
            status is RecordingStatus.Countdown
        if (alreadyRecording) return

        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_START_RECORDING_FROM_OVERLAY
            putExtra(MainActivity.EXTRA_AUTO_START_RECORDING, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }

    /**
     * Chamado ao clicar no botão "X" da bola flutuante
     * ou ao arrastar e soltar a bola sobre o alvo vermelho inferior.
     */
    private fun closeFloatingBallFromOverlay() {
        removeFloatingBallOverlay()
        val updated = ScreenRecordingService.currentSettings.copy(showFloatingBall = false)
        ScreenRecordingService.currentSettings = updated
        SettingsPreferences.save(this, updated)
        _switchSyncFlow.value = false
        stopSelfIfIdle()
    }

    private fun closeAllOverlaysAndStop() {
        removeFloatingBallOverlay()
        removeDexMiniBarOverlay()
        removeMiniControlOverlay()
        removeBrushOverlay()
        removeFacecamOverlay()
        val updated = ScreenRecordingService.currentSettings.copy(showFloatingBall = false)
        ScreenRecordingService.currentSettings = updated
        SettingsPreferences.save(this, updated)
        _switchSyncFlow.value = false
        stopSelf()
    }

    /**
     * Remove imediatamente a view da bola flutuante (e o alvo de arraste) do WindowManager
     * e atualiza o estado de visibilidade para false.
     */
    fun removeFloatingBallOverlay() {
        floatingBallView?.let { ball ->
            ball.hideCloseTargetOverlay()
            try {
                (floatingBallWindowManager ?: windowManager)?.removeView(ball)
            } catch (e: Exception) {
                Log.w(tag, "Error removing floating ball", e)
            }
        }
        floatingBallView = null
        floatingBallWindowManager = null
        floatingBallDisplayId = null
        isFloatingBallVisible = false
        _floatingBallVisibleFlow.value = false
    }

    /**
     * Fechar Automaticamente ao Encerrar o App nos Recentes (onTaskRemoved)
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val status = ScreenRecordingService.recordingStatus.value
        val isRecording = status is RecordingStatus.Recording ||
            status is RecordingStatus.Paused ||
            status is RecordingStatus.Countdown
        if (!isRecording) {
            removeFloatingBallOverlay()
            removeDexMiniBarOverlay()
            removeMiniControlOverlay()
            removeBrushOverlay()
            removeFacecamOverlay()
            ScreenRecordingService.cancelControlNotification(this)
            stopSelf()
        }
    }

    private fun toggleBrush() {
        if (brushOverlayView == null) {
            val wm = windowManager ?: return
            val brush = BrushOverlayView(this) {
                toggleBrush()
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                0,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(brush, lp)
                brushOverlayView = brush
                isBrushActive = true
                _brushActiveFlow.value = true
                Log.d(tag, "Brush overlay displayed")
            } catch (e: Exception) {
                Log.e(tag, "Error showing brush overlay", e)
            }
        } else {
            removeBrushOverlay()
        }
        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
        ScreenRecordingService.showOrUpdateControlNotification(this)
        stopSelfIfIdle()
    }

    private fun removeBrushOverlay() {
        brushOverlayView?.let {
            try {
                windowManager?.removeView(it)
            } catch (e: Exception) {
                Log.w(tag, "Error removing brush overlay", e)
            }
            brushOverlayView = null
        }
        isBrushActive = false
        _brushActiveFlow.value = false
    }

    private fun toggleFacecam(
        preferredDisplayId: Int? = null,
        initialFgOutcome: ForegroundPromotionOutcome? = null
    ) {
        if (facecamOverlayView == null) {
            openFacecam(preferredDisplayId, initialFgOutcome)
        } else {
            removeFacecamOverlay()
        }
        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
        dexMiniBarView?.updateFacecamState(isFacecamActive)
        ScreenRecordingService.showOrUpdateControlNotification(this)
        stopSelfIfIdle()
    }

    private fun openOrRefreshFacecam(
        preferredDisplayId: Int? = null,
        initialFgOutcome: ForegroundPromotionOutcome? = null
    ) {
        if (facecamOverlayView == null) {
            openFacecam(preferredDisplayId, initialFgOutcome)
        } else {
            updateActiveFacecamConfig(preferredDisplayId)
        }
        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
        dexMiniBarView?.updateFacecamState(isFacecamActive)
        ScreenRecordingService.showOrUpdateControlNotification(this)
        stopSelfIfIdle()
    }

    private fun switchFacecamSourceQuick(preferredDisplayId: Int? = null) {
        val currentSettings = ScreenRecordingService.currentSettings
        val nextSource = computeNextFacecamSource(this, currentSettings.facecamSource)
        val updated = currentSettings.copy(facecamSource = nextSource)
        ScreenRecordingService.currentSettings = updated
        SettingsPreferences.save(this, updated)
        emitFacecamSettingsSync(updated)
        if (facecamOverlayView != null) {
            val targetDisplay = preferredDisplayId ?: facecamDisplayId
            removeFacecamOverlay()
            openFacecam(targetDisplay)
        }
        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
        dexMiniBarView?.updateFacecamState(isFacecamActive)
        ScreenRecordingService.showOrUpdateControlNotification(this)
        stopSelfIfIdle()
    }

    private fun updateActiveFacecamConfig(preferredDisplayId: Int? = null) {
        val currentView = facecamOverlayView ?: return
        val settings = ScreenRecordingService.currentSettings
        val sourceChanged = activeFacecamSource != settings.facecamSource
        val displayChanged = activeFacecamDisplayTarget != settings.facecamDisplayTarget
        val usbDeviceChanged = settings.facecamSource == FacecamSourceType.USB_UVC &&
            activeFacecamUsbDeviceKey != settings.facecamPreferredUsbDeviceKey

        if (sourceChanged || displayChanged || usbDeviceChanged) {
            removeFacecamOverlay()
            openFacecam(preferredDisplayId)
        } else {
            currentView.applyConfig(settings)
        }
    }

    private fun emitFacecamError(message: String) {
        Log.e(tag, "Facecam error: $message")
        _facecamLastErrorFlow.value = message
        _facecamNoticeFlow.value = message
        mainHandler.post {
            runCatching { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun formatFacecamAttachError(
        target: FacecamDisplayTarget,
        error: Throwable?
    ): String {
        val errCode = error?.javaClass?.simpleName ?: "OverlayError"
        val errDetail = error?.message?.take(140)?.takeIf { it.isNotBlank() }
        val prefix = if (target == FacecamDisplayTarget.DEX_MONITOR) {
            "Falha ao abrir no Monitor DeX"
        } else {
            "Falha ao exibir janela da Webcam"
        }
        return if (errDetail != null) {
            "$prefix ($errCode: $errDetail)"
        } else {
            "$prefix ($errCode)"
        }
    }

    private fun openFacecam(
        preferredDisplayId: Int? = null,
        initialFgOutcome: ForegroundPromotionOutcome? = null
    ) {
        isOpeningFacecam = true
        try {
            ensureLifecycleResumed()

            if (!Settings.canDrawOverlays(this)) {
                emitFacecamError("Permissão de sobreposição (Exibir sobre outros apps) não concedida.")
                stopFacecamForeground()
                return
            }

            // Ordem obrigatória Android 14/15/16: confirma CAMERA antes de qualquer fluxo de câmera ou USB
            if (!UsbCameraDeviceManager.hasCameraPermission(this)) {
                emitFacecamError("Permissão de Câmera não concedida. Autorize o acesso à câmera primeiro.")
                val actIntent = Intent(this, MainActivity::class.java).apply {
                    action = ACTION_TOGGLE_FACECAM
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                startActivity(actIntent)
                stopFacecamForeground()
                return
            }

            val settings = ScreenRecordingService.currentSettings
            val isUsbCamera = settings.facecamSource == FacecamSourceType.USB_UVC
            var usbDevice: UsbDevice? = null
            var hasUsbPerm = false

            if (isUsbCamera) {
                UsbCameraDeviceManager.refreshDevices(this)
                usbDevice = UsbCameraDeviceManager.findTargetUsbDevice(
                    context = this,
                    preferredKey = settings.facecamPreferredUsbDeviceKey
                )
                if (usbDevice == null) {
                    emitFacecamError("Nenhuma câmera USB conectada. Conecte uma webcam USB ou altere a fonte.")
                    stopFacecamForeground()
                    return
                }
                hasUsbPerm = UsbCameraDeviceManager.hasUsbPermission(this, usbDevice)
                if (!hasUsbPerm) {
                    UsbCameraDeviceManager.requestUsbPermissionIfCameraGranted(
                        context = this,
                        preferredKey = settings.facecamPreferredUsbDeviceKey
                    )
                    emitFacecamError("Permissão USB pendente. Autorize o diálogo do sistema para abrir a Webcam USB.")
                    stopFacecamForeground()
                    return
                }
            }

            // Promoção opcional para notificação discreta de câmera (câmera interna NUNCA usa CONNECTED_DEVICE).
            // Quando iniciado via startService() normal, se o sistema recusar FGS, registra aviso técnico
            // sem encerrar o overlay da Facecam enquanto a câmera continuar ativa.
            val fgResult = when {
                initialFgOutcome != null && initialFgOutcome.promotedAsCamera -> initialFgOutcome
                initialFgOutcome == null -> startFacecamForegroundIfAllowed(
                    isUsbCamera = isUsbCamera,
                    hasUsbPermission = hasUsbPerm,
                    requireImmediateForeground = false
                )
                else -> initialFgOutcome
            }
            var fgWarningMessage: String? = null
            if (!fgResult.promotedAsCamera && fgResult.errorMessage != null) {
                fgWarningMessage = fgResult.errorMessage
                Log.w(tag, "Optional camera FGS unavailable ($fgWarningMessage); keeping Facecam overlay active")
                _facecamLastErrorFlow.value = fgWarningMessage
                _facecamNoticeFlow.value = fgWarningMessage
                if (initialFgOutcome == null) {
                    stopFacecamForeground()
                }
            }

            val effectivePreferredDisplayId = preferredDisplayId
                ?: lastKnownActiveDisplayId
                ?: floatingBallDisplayId
                ?: OverlayDisplayMetrics.getLastKnownExternalDisplayId()

            val primaryResolved = try {
                OverlayDisplayMetrics.resolveFacecamDisplayContextWithInfo(
                    baseContext = this,
                    target = settings.facecamDisplayTarget,
                    preferredActiveDisplayId = effectivePreferredDisplayId,
                    fallbackWindowManager = windowManager
                )
            } catch (t: Throwable) {
                emitFacecamError(formatFacecamAttachError(settings.facecamDisplayTarget, t))
                stopFacecamForeground()
                return
            }

            val primaryWm = primaryResolved.windowManager
            if (primaryWm == null) {
                emitFacecamError("WindowManager indisponível para o display alvo (${primaryResolved.displayId}).")
                stopFacecamForeground()
                return
            }

            val primaryAttempt = tryAttachFacecam(
                displayCtx = primaryResolved.context,
                targetWm = primaryWm,
                settings = settings,
                usbDevice = usbDevice,
                resolvedDisplayId = primaryResolved.displayId
            )
            if (primaryAttempt.isSuccess) {
                if (fgWarningMessage == null) {
                    _facecamLastErrorFlow.value = null
                }
                if (settings.facecamDisplayTarget == FacecamDisplayTarget.DEX_MONITOR &&
                    primaryResolved.fellBackToDefaultDisplay
                ) {
                    val note = "Monitor DeX externo não detectado; Webcam exibida na tela do celular."
                    _facecamNoticeFlow.value = note
                    runCatching { Toast.makeText(applicationContext, note, Toast.LENGTH_SHORT).show() }
                }
                return
            }

            val firstError = primaryAttempt.exceptionOrNull()
            val technicalErrorMsg = formatFacecamAttachError(settings.facecamDisplayTarget, firstError)
            Log.w(tag, "Falha ao anexar Facecam no display alvo (${settings.facecamDisplayTarget}, displayId=${primaryResolved.displayId}): $technicalErrorMsg", firstError)

            // Fallback seguro para o display principal caso addView/criação falhe no display secundário DeX
            if (primaryResolved.displayId != android.view.Display.DEFAULT_DISPLAY) {
                val fallbackResolved = runCatching {
                    OverlayDisplayMetrics.resolveDefaultDisplayContextWithInfo(this)
                }.getOrNull()
                val fallbackWm = fallbackResolved?.windowManager
                if (fallbackResolved != null && fallbackWm != null) {
                    val fallbackAttempt = tryAttachFacecam(
                        displayCtx = fallbackResolved.context,
                        targetWm = fallbackWm,
                        settings = settings,
                        usbDevice = usbDevice,
                        resolvedDisplayId = fallbackResolved.displayId
                    )
                    if (fallbackAttempt.isSuccess) {
                        val diagMsg = "$technicalErrorMsg. Webcam aberta na tela do celular."
                        _facecamLastErrorFlow.value = diagMsg
                        _facecamNoticeFlow.value = diagMsg
                        runCatching { Toast.makeText(applicationContext, diagMsg, Toast.LENGTH_SHORT).show() }
                        return
                    }
                }
            }

            emitFacecamError(technicalErrorMsg)
            stopFacecamForeground()
        } finally {
            isOpeningFacecam = false
        }
    }

    private fun tryAttachFacecam(
        displayCtx: Context,
        targetWm: WindowManager,
        settings: RecordingSettings,
        usbDevice: UsbDevice?,
        resolvedDisplayId: Int
    ): Result<Unit> {
        facecamAttachOverride?.let { override ->
            return runCatching {
                override(displayCtx, targetWm, settings, usbDevice, resolvedDisplayId).getOrThrow()
            }
        }

        var createdFacecam: FacecamOverlayView? = null
        return try {
            val facecam = FacecamOverlayView(
                context = displayCtx,
                lifecycleOwner = this,
                windowManager = targetWm,
                initialSettings = settings,
                initialUsbDevice = usbDevice,
                onClose = {
                    removeFacecamOverlay()
                    floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
                    dexMiniBarView?.updateFacecamState(isFacecamActive)
                    ScreenRecordingService.showOrUpdateControlNotification(this)
                    stopSelfIfIdle()
                },
                onCameraSwitchQuickClicked = {
                    switchFacecamSourceQuick(facecamDisplayId)
                },
                onShapeQuickCycled = { newShape ->
                    val updated = ScreenRecordingService.currentSettings.copy(facecamShape = newShape)
                    ScreenRecordingService.currentSettings = updated
                    SettingsPreferences.save(this, updated)
                    emitFacecamSettingsSync(updated)
                },
                onRotationQuickCycled = { newRotation ->
                    val updated = ScreenRecordingService.currentSettings.copy(facecamRotationDegrees = newRotation)
                    ScreenRecordingService.currentSettings = updated
                    SettingsPreferences.save(this, updated)
                    emitFacecamSettingsSync(updated)
                },
                onSizePercentLiveChanged = { liveSizePercent ->
                    val sanitized = SettingsPreferences.sanitizeFacecamSizePercent(liveSizePercent)
                    if (ScreenRecordingService.currentSettings.facecamSizePercent != sanitized) {
                        val updated = ScreenRecordingService.currentSettings.copy(facecamSizePercent = sanitized)
                        ScreenRecordingService.currentSettings = updated
                        emitFacecamSettingsSync(updated)
                    }
                },
                onSizePercentQuickChanged = { newSizePercent ->
                    val sanitized = SettingsPreferences.sanitizeFacecamSizePercent(newSizePercent)
                    val updated = ScreenRecordingService.currentSettings.copy(facecamSizePercent = sanitized)
                    ScreenRecordingService.currentSettings = updated
                    SettingsPreferences.save(this, updated)
                    emitFacecamSettingsSync(updated)
                },
                onSupportedResolutionsChanged = { resolutions ->
                    _supportedUvcResolutionsFlow.value = resolutions
                },
                onControllerError = { message ->
                    emitFacecamError(message)
                    val cleanup = {
                        // Encerra com segurança apenas o overlay da Facecam e o estado foreground em caso de falha da câmera,
                        // preservando o app, a gravação e todos os demais overlays ativos.
                        removeFacecamOverlay()
                        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
                        ScreenRecordingService.showOrUpdateControlNotification(this)
                        stopSelfIfIdle()
                    }
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        cleanup()
                    } else {
                        mainHandler.post { cleanup() }
                    }
                },
                onControllerWarning = { message ->
                    Log.w(tag, "Facecam warning: $message")
                    _facecamLastErrorFlow.value = message
                    _facecamNoticeFlow.value = message
                },
                onUsbDisconnected = {
                    val devId = activeFacecamSource?.let { facecamOverlayView?.activeUsbDeviceId } ?: -1
                    handleUsbDeviceDetached(devId, "")
                }
            )
            createdFacecam = facecam

            targetWm.addView(facecam, facecam.layoutParams)
            facecamOverlayView = facecam
            facecamWindowManager = targetWm
            facecamDisplayId = resolvedDisplayId
            activeFacecamDisplayTarget = settings.facecamDisplayTarget
            activeFacecamSource = settings.facecamSource
            activeFacecamUsbDeviceKey = settings.facecamPreferredUsbDeviceKey
            isFacecamActive = true
            _facecamActiveFlow.value = true
            dexMiniBarView?.updateFacecamState(true)
            facecam.ensureControllerStartedIfSurfaceAvailable()
            Log.d(
                tag,
                "Facecam Pro overlay displayed (source=${settings.facecamSource}, target=${settings.facecamDisplayTarget}, displayId=$resolvedDisplayId, size=${facecam.currentWidthPx}x${facecam.currentHeightPx}, pos=${facecam.layoutParams.x},${facecam.layoutParams.y})"
            )
            Result.success(Unit)
        } catch (t: Throwable) {
            Log.e(tag, "Error creating or adding facecam overlay on displayId=$resolvedDisplayId", t)
            runCatching { createdFacecam?.release() }
            Result.failure(t)
        }
    }

    /**
     * TAREFA 5: Ao desconectar a câmera USB durante a gravação, fecha SOMENTE a sessão UVC
     * e o overlay da Facecam com aviso discreto, preservando 100% intactos o ScreenRecordingService
     * e todos os demais overlays ativos.
     */
    fun handleUsbDeviceDetached(detachedDeviceId: Int, detachedDeviceName: String) {
        val currentFacecam = facecamOverlayView ?: return
        if (activeFacecamSource != FacecamSourceType.USB_UVC) return

        val activeId = currentFacecam.activeUsbDeviceId
        val matchesActive = detachedDeviceId < 0 || activeId == null || activeId == detachedDeviceId
        if (!matchesActive) return

        Log.w(tag, "USB camera detached ($detachedDeviceName / id=$detachedDeviceId) — closing ONLY Facecam overlay")
        removeFacecamOverlay()
        floatingBallView?.updateToolStates(isBrushActive, isFacecamActive)
        ScreenRecordingService.showOrUpdateControlNotification(this)

        val msg = "Câmera USB desconectada. Webcam encerrada sem interromper a gravação."
        _facecamNoticeFlow.value = msg
        runCatching { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
        stopSelfIfIdle()
    }

    internal data class ForegroundPromotionOutcome(
        val promotedAsCamera: Boolean,
        val usedEmergencyFallback: Boolean,
        val errorMessage: String? = null
    )

    internal var foregroundPromotionOverride: ((
        isUsbCamera: Boolean,
        hasUsbPermission: Boolean,
        requireImmediateForeground: Boolean
    ) -> ForegroundPromotionOutcome)? = null

    private fun startFacecamForegroundIfAllowed(
        isUsbCamera: Boolean,
        hasUsbPermission: Boolean,
        requireImmediateForeground: Boolean = false
    ): ForegroundPromotionOutcome {
        foregroundPromotionOverride?.let { override ->
            val outcome = override(isUsbCamera, hasUsbPermission, requireImmediateForeground)
            if (outcome.promotedAsCamera || outcome.usedEmergencyFallback) {
                isFacecamForegroundActive = true
            }
            return outcome
        }

        ensureFacecamNotificationChannel()
        val notification = buildFacecamForegroundNotification(isUsbCamera)

        if (!UsbCameraDeviceManager.hasCameraPermission(this)) {
            val missingPermMsg = "Permissão de Câmera não concedida para iniciar o serviço em primeiro plano."
            if (requireImmediateForeground) {
                val emergencyPromoted = startEmergencyShortForeground(notification)
                isFacecamForegroundActive = emergencyPromoted
                return ForegroundPromotionOutcome(
                    promotedAsCamera = false,
                    usedEmergencyFallback = emergencyPromoted,
                    errorMessage = missingPermMsg
                )
            }
            return ForegroundPromotionOutcome(
                promotedAsCamera = false,
                usedEmergencyFallback = false,
                errorMessage = missingPermMsg
            )
        }

        val primaryFgType = resolveFacecamForegroundServiceType(
            sdkInt = Build.VERSION.SDK_INT,
            isUsbCamera = isUsbCamera,
            hasUsbPermission = hasUsbPermission
        )

        var lastError: Throwable? = null
        val promotedAsCamera = try {
            ServiceCompat.startForeground(this, FACECAM_FG_NOTIF_ID, notification, primaryFgType)
            true
        } catch (firstErr: Throwable) {
            lastError = firstErr
            Log.w(tag, "Primary foreground start failed (type=$primaryFgType), trying safe CAMERA fallback", firstErr)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                primaryFgType != ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            ) {
                try {
                    ServiceCompat.startForeground(
                        this,
                        FACECAM_FG_NOTIF_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    )
                    true
                } catch (secondErr: Throwable) {
                    lastError = secondErr
                    Log.w(tag, "CAMERA-only foreground fallback also rejected", secondErr)
                    false
                }
            } else {
                false
            }
        }

        if (promotedAsCamera) {
            isFacecamForegroundActive = true
            return ForegroundPromotionOutcome(promotedAsCamera = true, usedEmergencyFallback = false)
        }

        val errSummary = buildString {
            append("Serviço de câmera em primeiro plano recusado pelo sistema")
            val causeName = lastError?.javaClass?.simpleName
            if (!causeName.isNullOrBlank()) {
                append(" (")
                append(causeName)
                append(")")
            }
            append(".")
        }

        if (requireImmediateForeground) {
            val emergencyPromoted = startEmergencyShortForeground(notification)
            isFacecamForegroundActive = emergencyPromoted
            return ForegroundPromotionOutcome(
                promotedAsCamera = false,
                usedEmergencyFallback = emergencyPromoted,
                errorMessage = errSummary
            )
        }

        return ForegroundPromotionOutcome(
            promotedAsCamera = false,
            usedEmergencyFallback = false,
            errorMessage = errSummary
        )
    }

    private fun startEmergencyShortForeground(notification: Notification): Boolean {
        val emergencyType = resolveEmergencyForegroundServiceType(Build.VERSION.SDK_INT)
        return try {
            ServiceCompat.startForeground(this, FACECAM_FG_NOTIF_ID, notification, emergencyType)
            true
        } catch (e: Throwable) {
            Log.e(tag, "Emergency shortService startForeground failed (type=$emergencyType)", e)
            false
        }
    }

    override fun onTimeout(startId: Int) {
        Log.w(tag, "Short foreground service timeout reached (startId=$startId); stopping foreground safely")
        stopFacecamForeground()
        stopSelfIfIdle()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(tag, "Foreground service timeout reached (fgsType=$fgsType); stopping foreground safely")
        stopFacecamForeground()
        stopSelfIfIdle()
    }

    private fun stopFacecamForeground() {
        if (isFacecamForegroundActive) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            isFacecamForegroundActive = false
        }
    }

    private fun ensureFacecamNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = manager.getNotificationChannel(FACECAM_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    FACECAM_CHANNEL_ID,
                    "Webcam Flutuante (Facecam)",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Indica quando a câmera interna ou USB está ativa na sobreposição."
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildFacecamForegroundNotification(isUsbCamera: Boolean): Notification {
        val title = if (isUsbCamera) "Webcam USB ativa" else "Webcam Flutuante ativa"
        val text = if (isUsbCamera) {
            "Transmitindo vídeo da câmera USB (UVC) na sobreposição."
        } else {
            "Exibindo câmera interna na sobreposição flutuante."
        }
        return NotificationCompat.Builder(this, FACECAM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun removeFacecamOverlay() {
        facecamOverlayView?.let { fc ->
            runCatching { fc.release() }
            try {
                (facecamWindowManager ?: windowManager)?.removeView(fc)
            } catch (e: Exception) {
                Log.w(tag, "Error removing facecam overlay", e)
            }
            facecamOverlayView = null
        }
        facecamWindowManager = null
        facecamDisplayId = null
        activeFacecamDisplayTarget = null
        activeFacecamSource = null
        activeFacecamUsbDeviceKey = null
        isFacecamActive = false
        _facecamActiveFlow.value = false
        dexMiniBarView?.updateFacecamState(false)
        _supportedUvcResolutionsFlow.value = emptyList()
        stopFacecamForeground()
    }

    override fun onDestroy() {
        super.onDestroy()
        UsbCameraDeviceManager.removeDetachListener(usbDetachListener)
        overlayScope.cancel()
        removeFloatingBallOverlay()
        removeDexMiniBarOverlay()
        removeMiniControlOverlay()
        removeBrushOverlay()
        removeFacecamOverlay()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }
}
