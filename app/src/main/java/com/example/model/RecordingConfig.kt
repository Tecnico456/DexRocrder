package com.example.model

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build

/**
 * TAREFA 1: Ordem do Modo de Captura ("Tela cheia" no topo e padrão, "Um único aplicativo" logo abaixo)
 */
enum class ScreenCaptureMode(val title: String, val description: String) {
    FULL_SCREEN(
        "Tela cheia",
        "Grava a tela inteira diretamente (Monitor DeX ou Display Principal) sem perguntar o aplicativo."
    ),
    SINGLE_APP(
        "Um único aplicativo",
        "Permite escolher uma janela ou aplicativo específico no seletor do sistema."
    )
}

/**
 * TAREFA 2: Ordem estritamente crescente de Resoluções:
 * 720p (1280x720) -> 1080p (1920x1080) -> 2K (2560x1440) -> 4K (3840x2160) -> Nativo
 */
enum class ResolutionOption(val shortLabel: String, val label: String, val width: Int, val height: Int) {
    RES_720P("720p", "720p (1280x720)", 1280, 720),
    RES_1080P("1080p", "1080p (1920x1080)", 1920, 1080),
    RES_2K("2K", "2K (2560x1440)", 2560, 1440),
    RES_4K("4K", "4K (3840x2160)", 3840, 2160),
    NATIVE("Nativo", "Nativo (Resolução real do display/monitor DeX)", 0, 0)
}

/**
 * TAREFA 3: Taxa de Quadros (FPS) ordenada estritamente: 30 FPS, 60 FPS, 90 FPS, 120 FPS
 */
enum class FpsOption(val label: String, val fps: Int) {
    FPS_30("30 FPS", 30),
    FPS_60("60 FPS", 60),
    FPS_90("90 FPS", 90),
    FPS_120("120 FPS", 120)
}

enum class BitrateOption(val label: String, val bps: Int) {
    MBPS_4("4 Mbps", 4_000_000),
    MBPS_8("8 Mbps", 8_000_000),
    MBPS_12("12 Mbps (Padrão 1080p)", 12_000_000),
    MBPS_16("16 Mbps (Alta Fidelidade)", 16_000_000),
    MBPS_24("24 Mbps (2K / 90 FPS)", 24_000_000),
    MBPS_32("32 Mbps (2K / 120 FPS)", 32_000_000),
    MBPS_40("40 Mbps (4K Ultra)", 40_000_000)
}

enum class AudioCaptureMode(val title: String, val description: String) {
    INTERNAL_ONLY(
        "Apenas Áudio Interno",
        "Captura o som dos jogos/apps (Android 10+). Funciona com alto-falante ou fones de ouvido."
    ),
    MIXED_INTERNAL_MIC(
        "Áudio Interno + Microfone",
        "Ideal para Gameplays e Reações. Mixagem de som em tempo real em alta fidelidade."
    ),
    MIC_ONLY(
        "Apenas Microfone",
        "Grava a sua voz pelo microfone do aparelho ou fone conectado."
    ),
    MUTE(
        "Mudo / Sem Áudio",
        "Grava apenas a imagem da tela sem trilha de áudio."
    )
}

enum class DexMiniBarMode(val title: String, val shortLabel: String, val description: String) {
    OFF(
        "Desativada",
        "Desativada",
        "Não exibe a Mini Barra Flutuante durante a gravação."
    ),
    DEX_ONLY(
        "Apenas no Samsung DeX",
        "Apenas DeX",
        "Ativada automaticamente quando o modo Samsung DeX estiver ativo."
    ),
    ALWAYS(
        "Sempre (DeX e Celular)",
        "Sempre",
        "Exibe a Mini Barra Flutuante durante gravações tanto no DeX quanto no celular."
    )
}

enum class MiniBarCollapseBehavior(val title: String, val shortLabel: String, val description: String) {
    COLLAPSE_TO_EDGE_TAB(
        "Recolher em aba lateral",
        "Aba lateral",
        "Recolhe em uma pequena aba lateral semitransparente e discreta na borda da tela."
    ),
    HIDE_UNTIL_NOTIFICATION_TAP(
        "Ocultar completamente até tocar na notificação",
        "Ocultar total",
        "Remove a barra da tela para gravação 100% limpa até tocar na notificação."
    )
}

enum class NotificationControlStyle(val title: String, val shortLabel: String, val description: String) {
    CUSTOM(
        "Barra Customizada",
        "Customizada",
        "Layout escuro DeX com cronômetro em destaque + ações nativas de reserva."
    ),
    MEDIA_STYLE(
        "Estilo Mídia Nativo",
        "Mídia Nativo",
        "Notificação compacta nativa do Android com botões de Pausar/Continuar e Parar."
    )
}

data class RecordingSettings(
    val captureMode: ScreenCaptureMode = ScreenCaptureMode.FULL_SCREEN,
    val resolution: ResolutionOption = ResolutionOption.RES_1080P,
    val fps: FpsOption = FpsOption.FPS_60,
    val bitrate: BitrateOption = BitrateOption.MBPS_12,
    val audioMode: AudioCaptureMode = AudioCaptureMode.MIXED_INTERNAL_MIC,
    val internalAudioVolume: Float = 1.0f,
    val micAudioVolume: Float = 1.0f,
    val countdownSeconds: Int = 3,
    val showFloatingBall: Boolean = true,
    val hideFloatingBallWhileRecording: Boolean = false,
    val floatingBallOpacity: Float = 0.85f,
    val floatingBubbleSizePercent: Int = SettingsPreferences.DEFAULT_BUBBLE_SIZE_PERCENT,
    val enableFacecam: Boolean = false,
    val facecamSource: FacecamSourceType = FacecamSourceType.INTERNAL_FRONT,
    val facecamShape: FacecamShape = FacecamShape.RECTANGLE_16_9,
    val facecamSizePercent: Int = SettingsPreferences.DEFAULT_FACECAM_SIZE_PERCENT,
    val facecamOpacityPercent: Int = SettingsPreferences.DEFAULT_FACECAM_OPACITY_PERCENT,
    val facecamMirrorHorizontal: Boolean = true,
    val facecamRotationDegrees: Int = 0,
    val facecamDisplayTarget: FacecamDisplayTarget = FacecamDisplayTarget.DEX_MONITOR,
    val facecamPreferredUsbDeviceKey: String = "",
    val facecamUsbWidth: Int = UvcResolutionSelector.DEFAULT_WIDTH,
    val facecamUsbHeight: Int = UvcResolutionSelector.DEFAULT_HEIGHT,
    val facecamUsbFps: Int = UvcResolutionSelector.DEFAULT_FPS,
    val enableBrush: Boolean = false,
    val useHevcCodec: Boolean = false, // H.265 vs H.264
    val dexMiniBarMode: DexMiniBarMode = DexMiniBarMode.DEX_ONLY,
    val autoShowDexMiniBarOnLaunch: Boolean = true,
    val autoCollapseDexMiniBarOnRecord: Boolean = true,
    val miniBarCollapseBehavior: MiniBarCollapseBehavior = MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB,
    val dexMiniBarSizePercent: Int = SettingsPreferences.DEFAULT_MINI_BAR_SIZE_PERCENT,
    val dexMiniBarOpacityPercent: Int = SettingsPreferences.DEFAULT_MINI_BAR_OPACITY_PERCENT,
    val notificationStyle: NotificationControlStyle = NotificationControlStyle.CUSTOM,
    val notificationTapOpensMiniControl: Boolean = true
) {
    val enableDexMiniBar: Boolean
        get() = dexMiniBarMode != DexMiniBarMode.OFF
}

/**
 * TAREFA 1: Integração com Android 14+ (API 34+ / UPSIDE_DOWN_CAKE) para criação do Intent do MediaProjectionManager.
 * - Se for "Tela cheia" (FULL_SCREEN): MediaProjectionConfig.createConfigForDefaultDisplay()
 * - Se for "Um único aplicativo" (SINGLE_APP): MediaProjectionConfig.createConfigForUserChoice()
 */
fun createConfiguredScreenCaptureIntent(
    projectionManager: MediaProjectionManager,
    captureMode: ScreenCaptureMode
): Intent {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val config = when (captureMode) {
            ScreenCaptureMode.FULL_SCREEN -> MediaProjectionConfig.createConfigForDefaultDisplay()
            ScreenCaptureMode.SINGLE_APP -> MediaProjectionConfig.createConfigForUserChoice()
        }
        projectionManager.createScreenCaptureIntent(config)
    } else {
        projectionManager.createScreenCaptureIntent()
    }
}

/**
 * TAREFA 4: Persistência local de todas as configurações do usuário via SharedPreferences ("dexrecorder_prefs").
 */
object SettingsPreferences {
    const val PREFS_NAME = "dexrecorder_prefs"

    const val MIN_SIZE_PERCENT = 80
    const val MAX_SIZE_PERCENT = 300
    const val SIZE_SLIDER_STEP_PERCENT = 10
    const val DEFAULT_BUBBLE_SIZE_PERCENT = 120
    const val DEFAULT_MINI_BAR_SIZE_PERCENT = 120

    const val MIN_MINI_BAR_OPACITY_PERCENT = 25
    const val MAX_MINI_BAR_OPACITY_PERCENT = 100
    const val OPACITY_SLIDER_STEP_PERCENT = 5
    const val DEFAULT_MINI_BAR_OPACITY_PERCENT = 90
    const val SLIDER_STEP_PERCENT = 5

    const val MIN_FACECAM_SIZE_PERCENT = 60
    const val MAX_FACECAM_SIZE_PERCENT = 300
    const val FACECAM_SIZE_STEP_PERCENT = 10
    const val DEFAULT_FACECAM_SIZE_PERCENT = 120

    const val MIN_FACECAM_OPACITY_PERCENT = 30
    const val MAX_FACECAM_OPACITY_PERCENT = 100
    const val DEFAULT_FACECAM_OPACITY_PERCENT = 100

    fun sanitizeSizePercent(value: Int): Int {
        val clamped = value.coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT)
        val snapped = ((clamped + SIZE_SLIDER_STEP_PERCENT / 2) / SIZE_SLIDER_STEP_PERCENT) * SIZE_SLIDER_STEP_PERCENT
        return snapped.coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT)
    }

    fun sanitizeMiniBarOpacityPercent(value: Int): Int {
        val clamped = value.coerceIn(MIN_MINI_BAR_OPACITY_PERCENT, MAX_MINI_BAR_OPACITY_PERCENT)
        val snapped = ((clamped + OPACITY_SLIDER_STEP_PERCENT / 2) / OPACITY_SLIDER_STEP_PERCENT) * OPACITY_SLIDER_STEP_PERCENT
        return snapped.coerceIn(MIN_MINI_BAR_OPACITY_PERCENT, MAX_MINI_BAR_OPACITY_PERCENT)
    }

    fun sanitizeFacecamSizePercent(value: Int): Int {
        val clamped = value.coerceIn(MIN_FACECAM_SIZE_PERCENT, MAX_FACECAM_SIZE_PERCENT)
        val snapped = ((clamped + FACECAM_SIZE_STEP_PERCENT / 2) / FACECAM_SIZE_STEP_PERCENT) * FACECAM_SIZE_STEP_PERCENT
        return snapped.coerceIn(MIN_FACECAM_SIZE_PERCENT, MAX_FACECAM_SIZE_PERCENT)
    }

    fun sanitizeFacecamOpacityPercent(value: Int): Int {
        val clamped = value.coerceIn(MIN_FACECAM_OPACITY_PERCENT, MAX_FACECAM_OPACITY_PERCENT)
        val snapped = ((clamped + OPACITY_SLIDER_STEP_PERCENT / 2) / OPACITY_SLIDER_STEP_PERCENT) * OPACITY_SLIDER_STEP_PERCENT
        return snapped.coerceIn(MIN_FACECAM_OPACITY_PERCENT, MAX_FACECAM_OPACITY_PERCENT)
    }

    fun sanitizeFacecamRotation(degrees: Int): Int {
        val normalized = ((degrees % 360) + 360) % 360
        return when {
            normalized in 45..134 -> 90
            normalized in 135..224 -> 180
            normalized in 225..314 -> 270
            else -> 0
        }
    }

    fun computeEdgeTabAlpha(opacityPercent: Int): Float {
        val userAlpha = sanitizeMiniBarOpacityPercent(opacityPercent) / 100f
        return minOf(userAlpha * 0.65f, 0.55f).coerceAtLeast(0.25f)
    }

    private const val KEY_CAPTURE_MODE = "capture_mode"
    private const val KEY_RESOLUTION = "resolution"
    private const val KEY_FPS = "fps"
    private const val KEY_BITRATE = "bitrate"
    private const val KEY_AUDIO_MODE = "audio_mode"
    private const val KEY_INTERNAL_VOLUME = "internal_volume"
    private const val KEY_MIC_VOLUME = "mic_volume"
    private const val KEY_COUNTDOWN_SECONDS = "countdown_seconds"
    private const val KEY_SHOW_FLOATING_BALL = "show_floating_ball"
    private const val KEY_HIDE_BALL_WHILE_RECORDING = "hide_floating_ball_while_recording"
    private const val KEY_FLOATING_BALL_OPACITY = "floating_ball_opacity"
    private const val KEY_FLOATING_BUBBLE_SIZE_PERCENT = "floating_bubble_size_percent"
    private const val KEY_ENABLE_FACECAM = "enable_facecam"
    private const val KEY_FACECAM_SOURCE = "facecam_source"
    private const val KEY_FACECAM_SHAPE = "facecam_shape"
    private const val KEY_FACECAM_SIZE_PERCENT = "facecam_size_percent"
    private const val KEY_FACECAM_OPACITY_PERCENT = "facecam_opacity_percent"
    private const val KEY_FACECAM_MIRROR_H = "facecam_mirror_horizontal"
    private const val KEY_FACECAM_ROTATION_DEG = "facecam_rotation_degrees"
    private const val KEY_FACECAM_DISPLAY_TARGET = "facecam_display_target"
    private const val KEY_FACECAM_USB_DEVICE_KEY = "facecam_preferred_usb_device_key"
    private const val KEY_FACECAM_USB_WIDTH = "facecam_usb_width"
    private const val KEY_FACECAM_USB_HEIGHT = "facecam_usb_height"
    private const val KEY_FACECAM_USB_FPS = "facecam_usb_fps"
    private const val KEY_FACECAM_POS_X = "facecam_pos_x"
    private const val KEY_FACECAM_POS_Y = "facecam_pos_y"
    private const val KEY_ENABLE_BRUSH = "enable_brush"
    private const val KEY_USE_HEVC_CODEC = "use_hevc_codec"
    private const val KEY_DEX_MINI_BAR_MODE = "dex_mini_bar_mode"
    private const val KEY_AUTO_SHOW_MINI_BAR_ON_LAUNCH = "auto_show_dex_mini_bar_on_launch"
    private const val KEY_AUTO_COLLAPSE_MINI_BAR_ON_RECORD = "auto_collapse_dex_mini_bar_on_record"
    private const val KEY_MINI_BAR_COLLAPSE_BEHAVIOR = "mini_bar_collapse_behavior"
    private const val KEY_DEX_MINI_BAR_SIZE_PERCENT = "dex_mini_bar_size_percent"
    private const val KEY_DEX_MINI_BAR_OPACITY_PERCENT = "dex_mini_bar_opacity_percent"
    private const val KEY_NOTIFICATION_STYLE = "notification_style"
    private const val KEY_NOTIFICATION_TAP_MINI_CONTROL = "notification_tap_opens_mini_control"
    private const val KEY_MINI_BAR_POS_X = "dex_mini_bar_pos_x"
    private const val KEY_MINI_BAR_POS_Y = "dex_mini_bar_pos_y"
    private const val POS_UNSET = Int.MIN_VALUE

    fun save(context: Context, settings: RecordingSettings) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString(KEY_CAPTURE_MODE, settings.captureMode.name)
            putString(KEY_RESOLUTION, settings.resolution.name)
            putString(KEY_FPS, settings.fps.name)
            putString(KEY_BITRATE, settings.bitrate.name)
            putString(KEY_AUDIO_MODE, settings.audioMode.name)
            putFloat(KEY_INTERNAL_VOLUME, settings.internalAudioVolume)
            putFloat(KEY_MIC_VOLUME, settings.micAudioVolume)
            putInt(KEY_COUNTDOWN_SECONDS, settings.countdownSeconds)
            putBoolean(KEY_SHOW_FLOATING_BALL, settings.showFloatingBall)
            putBoolean(KEY_HIDE_BALL_WHILE_RECORDING, settings.hideFloatingBallWhileRecording)
            putFloat(KEY_FLOATING_BALL_OPACITY, settings.floatingBallOpacity)
            putInt(KEY_FLOATING_BUBBLE_SIZE_PERCENT, sanitizeSizePercent(settings.floatingBubbleSizePercent))
            putBoolean(KEY_ENABLE_FACECAM, settings.enableFacecam)
            putString(KEY_FACECAM_SOURCE, settings.facecamSource.name)
            putString(KEY_FACECAM_SHAPE, settings.facecamShape.name)
            putInt(KEY_FACECAM_SIZE_PERCENT, sanitizeFacecamSizePercent(settings.facecamSizePercent))
            putInt(KEY_FACECAM_OPACITY_PERCENT, sanitizeFacecamOpacityPercent(settings.facecamOpacityPercent))
            putBoolean(KEY_FACECAM_MIRROR_H, settings.facecamMirrorHorizontal)
            putInt(KEY_FACECAM_ROTATION_DEG, sanitizeFacecamRotation(settings.facecamRotationDegrees))
            putString(KEY_FACECAM_DISPLAY_TARGET, settings.facecamDisplayTarget.name)
            putString(KEY_FACECAM_USB_DEVICE_KEY, settings.facecamPreferredUsbDeviceKey)
            putInt(KEY_FACECAM_USB_WIDTH, settings.facecamUsbWidth.coerceIn(320, 3840))
            putInt(KEY_FACECAM_USB_HEIGHT, settings.facecamUsbHeight.coerceIn(240, 2160))
            putInt(KEY_FACECAM_USB_FPS, settings.facecamUsbFps.coerceIn(15, 60))
            putBoolean(KEY_ENABLE_BRUSH, settings.enableBrush)
            putBoolean(KEY_USE_HEVC_CODEC, settings.useHevcCodec)
            putString(KEY_DEX_MINI_BAR_MODE, settings.dexMiniBarMode.name)
            putBoolean(KEY_AUTO_SHOW_MINI_BAR_ON_LAUNCH, settings.autoShowDexMiniBarOnLaunch)
            putBoolean(KEY_AUTO_COLLAPSE_MINI_BAR_ON_RECORD, settings.autoCollapseDexMiniBarOnRecord)
            putString(KEY_MINI_BAR_COLLAPSE_BEHAVIOR, settings.miniBarCollapseBehavior.name)
            putInt(KEY_DEX_MINI_BAR_SIZE_PERCENT, sanitizeSizePercent(settings.dexMiniBarSizePercent))
            putInt(KEY_DEX_MINI_BAR_OPACITY_PERCENT, sanitizeMiniBarOpacityPercent(settings.dexMiniBarOpacityPercent))
            putString(KEY_NOTIFICATION_STYLE, settings.notificationStyle.name)
            putBoolean(KEY_NOTIFICATION_TAP_MINI_CONTROL, settings.notificationTapOpensMiniControl)
            apply()
        }
    }

    fun load(context: Context): RecordingSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaults = RecordingSettings()

        val captureModeName = prefs.getString(KEY_CAPTURE_MODE, defaults.captureMode.name) ?: defaults.captureMode.name
        val resolutionName = prefs.getString(KEY_RESOLUTION, defaults.resolution.name) ?: defaults.resolution.name
        val fpsName = prefs.getString(KEY_FPS, defaults.fps.name) ?: defaults.fps.name
        val bitrateName = prefs.getString(KEY_BITRATE, defaults.bitrate.name) ?: defaults.bitrate.name
        val audioModeName = prefs.getString(KEY_AUDIO_MODE, defaults.audioMode.name) ?: defaults.audioMode.name
        val miniBarModeName = prefs.getString(KEY_DEX_MINI_BAR_MODE, defaults.dexMiniBarMode.name) ?: defaults.dexMiniBarMode.name
        val collapseBehaviorName = prefs.getString(
            KEY_MINI_BAR_COLLAPSE_BEHAVIOR,
            defaults.miniBarCollapseBehavior.name
        ) ?: defaults.miniBarCollapseBehavior.name
        val notifStyleName = prefs.getString(KEY_NOTIFICATION_STYLE, defaults.notificationStyle.name) ?: defaults.notificationStyle.name
        val facecamSourceName = prefs.getString(KEY_FACECAM_SOURCE, defaults.facecamSource.name) ?: defaults.facecamSource.name
        val facecamShapeName = prefs.getString(KEY_FACECAM_SHAPE, defaults.facecamShape.name) ?: defaults.facecamShape.name
        val facecamDisplayName = prefs.getString(KEY_FACECAM_DISPLAY_TARGET, defaults.facecamDisplayTarget.name)
            ?: defaults.facecamDisplayTarget.name

        val captureMode = runCatching { ScreenCaptureMode.valueOf(captureModeName) }.getOrDefault(defaults.captureMode)
        val resolution = runCatching { ResolutionOption.valueOf(resolutionName) }.getOrDefault(defaults.resolution)
        val fps = runCatching { FpsOption.valueOf(fpsName) }.getOrDefault(defaults.fps)
        val bitrate = runCatching { BitrateOption.valueOf(bitrateName) }.getOrDefault(defaults.bitrate)
        val audioMode = runCatching { AudioCaptureMode.valueOf(audioModeName) }.getOrDefault(defaults.audioMode)
        val miniBarMode = runCatching { DexMiniBarMode.valueOf(miniBarModeName) }.getOrDefault(defaults.dexMiniBarMode)
        val collapseBehavior = runCatching { MiniBarCollapseBehavior.valueOf(collapseBehaviorName) }
            .getOrDefault(defaults.miniBarCollapseBehavior)
        val notifStyle = runCatching { NotificationControlStyle.valueOf(notifStyleName) }
            .getOrDefault(defaults.notificationStyle)
        val facecamSource = runCatching { FacecamSourceType.valueOf(facecamSourceName) }
            .getOrDefault(defaults.facecamSource)
        val facecamShape = runCatching { FacecamShape.valueOf(facecamShapeName) }
            .getOrDefault(defaults.facecamShape)
        val facecamDisplayTarget = runCatching { FacecamDisplayTarget.valueOf(facecamDisplayName) }
            .getOrDefault(defaults.facecamDisplayTarget)

        val bubbleSize = sanitizeSizePercent(
            prefs.getInt(KEY_FLOATING_BUBBLE_SIZE_PERCENT, defaults.floatingBubbleSizePercent)
        )
        val miniBarSize = sanitizeSizePercent(
            prefs.getInt(KEY_DEX_MINI_BAR_SIZE_PERCENT, defaults.dexMiniBarSizePercent)
        )
        val miniBarOpacity = sanitizeMiniBarOpacityPercent(
            prefs.getInt(KEY_DEX_MINI_BAR_OPACITY_PERCENT, defaults.dexMiniBarOpacityPercent)
        )
        val facecamSize = sanitizeFacecamSizePercent(
            prefs.getInt(KEY_FACECAM_SIZE_PERCENT, defaults.facecamSizePercent)
        )
        val facecamOpacity = sanitizeFacecamOpacityPercent(
            prefs.getInt(KEY_FACECAM_OPACITY_PERCENT, defaults.facecamOpacityPercent)
        )
        val facecamRotation = sanitizeFacecamRotation(
            prefs.getInt(KEY_FACECAM_ROTATION_DEG, defaults.facecamRotationDegrees)
        )

        return RecordingSettings(
            captureMode = captureMode,
            resolution = resolution,
            fps = fps,
            bitrate = bitrate,
            audioMode = audioMode,
            internalAudioVolume = prefs.getFloat(KEY_INTERNAL_VOLUME, defaults.internalAudioVolume),
            micAudioVolume = prefs.getFloat(KEY_MIC_VOLUME, defaults.micAudioVolume),
            countdownSeconds = prefs.getInt(KEY_COUNTDOWN_SECONDS, defaults.countdownSeconds),
            showFloatingBall = prefs.getBoolean(KEY_SHOW_FLOATING_BALL, defaults.showFloatingBall),
            hideFloatingBallWhileRecording = prefs.getBoolean(
                KEY_HIDE_BALL_WHILE_RECORDING,
                defaults.hideFloatingBallWhileRecording
            ),
            floatingBallOpacity = prefs.getFloat(KEY_FLOATING_BALL_OPACITY, defaults.floatingBallOpacity)
                .coerceIn(0.2f, 1.0f),
            floatingBubbleSizePercent = bubbleSize,
            enableFacecam = prefs.getBoolean(KEY_ENABLE_FACECAM, defaults.enableFacecam),
            facecamSource = facecamSource,
            facecamShape = facecamShape,
            facecamSizePercent = facecamSize,
            facecamOpacityPercent = facecamOpacity,
            facecamMirrorHorizontal = prefs.getBoolean(KEY_FACECAM_MIRROR_H, defaults.facecamMirrorHorizontal),
            facecamRotationDegrees = facecamRotation,
            facecamDisplayTarget = facecamDisplayTarget,
            facecamPreferredUsbDeviceKey = prefs.getString(KEY_FACECAM_USB_DEVICE_KEY, "") ?: "",
            facecamUsbWidth = prefs.getInt(KEY_FACECAM_USB_WIDTH, defaults.facecamUsbWidth).coerceIn(320, 3840),
            facecamUsbHeight = prefs.getInt(KEY_FACECAM_USB_HEIGHT, defaults.facecamUsbHeight).coerceIn(240, 2160),
            facecamUsbFps = prefs.getInt(KEY_FACECAM_USB_FPS, defaults.facecamUsbFps).coerceIn(15, 60),
            enableBrush = prefs.getBoolean(KEY_ENABLE_BRUSH, defaults.enableBrush),
            useHevcCodec = prefs.getBoolean(KEY_USE_HEVC_CODEC, defaults.useHevcCodec),
            dexMiniBarMode = miniBarMode,
            autoShowDexMiniBarOnLaunch = prefs.getBoolean(
                KEY_AUTO_SHOW_MINI_BAR_ON_LAUNCH,
                defaults.autoShowDexMiniBarOnLaunch
            ),
            autoCollapseDexMiniBarOnRecord = prefs.getBoolean(
                KEY_AUTO_COLLAPSE_MINI_BAR_ON_RECORD,
                defaults.autoCollapseDexMiniBarOnRecord
            ),
            miniBarCollapseBehavior = collapseBehavior,
            dexMiniBarSizePercent = miniBarSize,
            dexMiniBarOpacityPercent = miniBarOpacity,
            notificationStyle = notifStyle,
            notificationTapOpensMiniControl = prefs.getBoolean(
                KEY_NOTIFICATION_TAP_MINI_CONTROL,
                defaults.notificationTapOpensMiniControl
            )
        )
    }

    fun saveDexMiniBarPosition(context: Context, x: Int, y: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_MINI_BAR_POS_X, x)
            .putInt(KEY_MINI_BAR_POS_Y, y)
            .apply()
    }

    fun loadDexMiniBarPosition(context: Context): Pair<Int, Int>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val x = prefs.getInt(KEY_MINI_BAR_POS_X, POS_UNSET)
        val y = prefs.getInt(KEY_MINI_BAR_POS_Y, POS_UNSET)
        return if (x != POS_UNSET && y != POS_UNSET) Pair(x, y) else null
    }

    fun saveFacecamPosition(context: Context, x: Int, y: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_FACECAM_POS_X, x)
            .putInt(KEY_FACECAM_POS_Y, y)
            .apply()
    }

    fun loadFacecamPosition(context: Context): Pair<Int, Int>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val x = prefs.getInt(KEY_FACECAM_POS_X, POS_UNSET)
        val y = prefs.getInt(KEY_FACECAM_POS_Y, POS_UNSET)
        return if (x != POS_UNSET && y != POS_UNSET) Pair(x, y) else null
    }
}

sealed class RecordingStatus {
    object Idle : RecordingStatus()
    data class Countdown(val secondsLeft: Int) : RecordingStatus()
    data class Recording(val durationMs: Long) : RecordingStatus()
    data class Paused(val durationMs: Long) : RecordingStatus()
    object Stopping : RecordingStatus()
    data class Error(val message: String) : RecordingStatus()
}
