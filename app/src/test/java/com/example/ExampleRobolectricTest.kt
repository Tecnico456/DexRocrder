package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.service.ScreenRecordingService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("DexRecorder", appName)
    }

    @Test
    fun `verify service action constants`() {
        assertEquals("com.example.action.START", ScreenRecordingService.ACTION_START)
        assertEquals("com.example.action.PAUSE", ScreenRecordingService.ACTION_PAUSE)
        assertEquals("com.example.action.RESUME", ScreenRecordingService.ACTION_RESUME)
        assertEquals("com.example.action.STOP", ScreenRecordingService.ACTION_STOP)
        assertEquals("dex_recorder_control_channel_v2", ScreenRecordingService.CHANNEL_ID)
    }

    @Test
    fun `verify isDeXMode function executes without crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inDex = ScreenRecordingService.isDeXMode(context)
        // In standard Robolectric test environment, desktop mode is false
        assertEquals(false, inDex)
    }

    @Test
    fun `verify PCM ShortArray mixer sums, applies noise gate, and clamps properly`() {
        val internalShorts = shortArrayOf(0, 0, 25000, -25000, 10000, -10000)
        // Samples 4 and 5 (80, -120) are low-level mic hiss below NOISE_GATE_THRESHOLD (180)
        val micShorts = shortArrayOf(12000, -8000, 15000, -15000, 80, -120)
        val outputShorts = ShortArray(6)

        com.example.audio.AudioCaptureAndEncoder.mixPcmShortBuffers(
            internalBuffer = internalShorts,
            internalShortsRead = 6,
            internalVol = 1.0f,
            micBuffer = micShorts,
            micShortsRead = 6,
            micVol = 1.0f,
            outputShorts = outputShorts,
            sampleCount = 6
        )

        // When internal channel delivers 0 (DRM blocked), active mic audio passes through intact
        assertEquals(12000.toShort(), outputShorts[0])
        assertEquals((-8000).toShort(), outputShorts[1])
        // Clamping at Short.MAX_VALUE and Short.MIN_VALUE
        assertEquals(Short.MAX_VALUE, outputShorts[2])
        assertEquals(Short.MIN_VALUE, outputShorts[3])
        // Noise Gate blocks microphone hiss (< 180) from polluting clean internal game audio
        assertEquals(10000.toShort(), outputShorts[4])
        assertEquals((-10000).toShort(), outputShorts[5])
        // Verify AAC bitrate is 192 kbps
        assertEquals(192_000, com.example.audio.AudioCaptureAndEncoder.AUDIO_BIT_RATE)
    }

    @Test
    fun `verify blocked audio zero buffer detector on ByteArray and direct ByteBuffer`() {
        val zeroBuffer = ByteArray(4096)
        assertEquals(true, com.example.audio.AudioCaptureAndEncoder.isBufferAllZeros(zeroBuffer, 4096))

        zeroBuffer[100] = 5
        assertEquals(false, com.example.audio.AudioCaptureAndEncoder.isBufferAllZeros(zeroBuffer, 4096))

        val directBuf = java.nio.ByteBuffer.allocateDirect(1024)
        assertEquals(true, com.example.audio.AudioCaptureAndEncoder.isDirectBufferAllZeros(directBuf, 1024))
        directBuf.put(512, 1.toByte())
        assertEquals(false, com.example.audio.AudioCaptureAndEncoder.isDirectBufferAllZeros(directBuf, 1024))

        assertEquals(
            "Aviso: Este aplicativo/jogo bloqueia a gravação de áudio interno pelo Android.",
            com.example.audio.AudioCaptureAndEncoder.BLOCKED_AUDIO_WARNING_MESSAGE
        )
    }

    @Test
    fun `verify capture mode ordering, 2K resolution, 90 and 120 FPS ordering, dynamic bitrate, and SharedPreferences persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // TAREFA 1: "Tela cheia" at the top (index 0) and selected by default, "Um único aplicativo" below (index 1)
        val captureModes = com.example.model.ScreenCaptureMode.values()
        assertEquals(2, captureModes.size)
        assertEquals(com.example.model.ScreenCaptureMode.FULL_SCREEN, captureModes[0])
        assertEquals("Tela cheia", captureModes[0].title)
        assertEquals(com.example.model.ScreenCaptureMode.SINGLE_APP, captureModes[1])
        assertEquals("Um único aplicativo", captureModes[1].title)

        val defaultSettings = com.example.model.RecordingSettings()
        assertEquals(com.example.model.ScreenCaptureMode.FULL_SCREEN, defaultSettings.captureMode)
        // TAREFA 4: Floating Ball active (true) by default
        assertEquals(true, defaultSettings.showFloatingBall)

        // TAREFA 2: Resolutions strictly ordered: 720p, 1080p, 2K, 4K, Nativo
        val resolutions = com.example.model.ResolutionOption.values()
        assertEquals(
            listOf("720p", "1080p", "2K", "4K", "Nativo"),
            resolutions.map { it.shortLabel }
        )
        assertEquals(2560, com.example.model.ResolutionOption.RES_2K.width)
        assertEquals(1440, com.example.model.ResolutionOption.RES_2K.height)
        assertEquals(0, com.example.model.ResolutionOption.RES_2K.width % 16)
        assertEquals(0, com.example.model.ResolutionOption.RES_2K.height % 16)

        // TAREFA 3: FPS strictly ordered: 30, 60, 90, 120 FPS
        val fpsList = com.example.model.FpsOption.values().map { it.fps }
        assertEquals(listOf(30, 60, 90, 120), fpsList)

        // TAREFA 3: Dynamic Bitrate scaling between 16 Mbps and 40 Mbps for 2K/4K and 90/120 FPS
        val bitrate2K120 = com.example.video.ScreenVideoEncoder.calculateDynamicBitrate(2560, 1440, 120, 12_000_000)
        assertEquals(true, bitrate2K120 in 16_000_000..40_000_000)
        val bitrate4K90 = com.example.video.ScreenVideoEncoder.calculateDynamicBitrate(3840, 2160, 90, 12_000_000)
        assertEquals(true, bitrate4K90 in 16_000_000..40_000_000)

        // TAREFA 5: SharedPreferences persistence ("dexrecorder_prefs")
        val customSettings = com.example.model.RecordingSettings(
            captureMode = com.example.model.ScreenCaptureMode.SINGLE_APP,
            resolution = com.example.model.ResolutionOption.RES_2K,
            fps = com.example.model.FpsOption.FPS_120,
            audioMode = com.example.model.AudioCaptureMode.INTERNAL_ONLY,
            showFloatingBall = false,
            floatingBallOpacity = 0.6f
        )
        com.example.model.SettingsPreferences.save(context, customSettings)

        val loadedSettings = com.example.model.SettingsPreferences.load(context)
        assertEquals(com.example.model.ScreenCaptureMode.SINGLE_APP, loadedSettings.captureMode)
        assertEquals(com.example.model.ResolutionOption.RES_2K, loadedSettings.resolution)
        assertEquals(com.example.model.FpsOption.FPS_120, loadedSettings.fps)
        assertEquals(com.example.model.AudioCaptureMode.INTERNAL_ONLY, loadedSettings.audioMode)
        assertEquals(false, loadedSettings.showFloatingBall)
        assertEquals(0.6f, loadedSettings.floatingBallOpacity, 0.001f)
    }

    @Test
    fun `verify FloatingBallView clean action buttons, dynamic recording state, drag-to-close target, and FloatingOverlayService onTaskRemoved`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

        var startRecordingTriggered = false
        var closeCallbackTriggered = false
        val ballView = com.example.overlay.FloatingBallView(
            context = context,
            windowManager = wm,
            onStartRecording = { startRecordingTriggered = true },
            onToggleBrush = {},
            onToggleFacecam = {},
            onCloseBall = { closeCallbackTriggered = true }
        )

        // TAREFA 1 & 3: Verify only 6 buttons exist in menuContainer:
        // Record, Pause/Resume, Stop, Brush, Facecam, Close (no FastRewind or Crosshair)
        assertEquals(6, ballView.menuContainer.childCount)

        // TAREFA 2: When Idle (!isRecording), Record button is visible, Pause/Resume and Stop are GONE
        ballView.updateRecordingState(com.example.model.RecordingStatus.Idle)
        assertEquals(false, ballView.isRecordingState)
        assertEquals(false, ballView.isPausedState)
        assertEquals(android.view.View.VISIBLE, ballView.btnRecord.visibility)
        assertEquals(android.view.View.GONE, ballView.btnPauseResume.visibility)
        assertEquals(android.view.View.GONE, ballView.btnStop.visibility)

        // Clicking Record button triggers start recording callback
        ballView.btnRecord.performClick()
        assertEquals(true, startRecordingTriggered)

        // When Recording (!isPaused), Record is GONE, Pause/Resume ("Pausar Gravação") and Stop are VISIBLE
        ballView.updateRecordingState(com.example.model.RecordingStatus.Recording(5000L))
        assertEquals(true, ballView.isRecordingState)
        assertEquals(false, ballView.isPausedState)
        assertEquals(android.view.View.GONE, ballView.btnRecord.visibility)
        assertEquals(android.view.View.VISIBLE, ballView.btnPauseResume.visibility)
        assertEquals(android.view.View.VISIBLE, ballView.btnStop.visibility)
        assertEquals("Pausar Gravação", ballView.btnPauseResume.contentDescription)
        assertEquals("Parar Gravação", ballView.btnStop.contentDescription)

        // When Paused (isPaused), Pause/Resume switches dynamically to Resume ("Continuar Gravação")
        ballView.updateRecordingState(com.example.model.RecordingStatus.Paused(5000L))
        assertEquals(true, ballView.isRecordingState)
        assertEquals(true, ballView.isPausedState)
        assertEquals(android.view.View.GONE, ballView.btnRecord.visibility)
        assertEquals(android.view.View.VISIBLE, ballView.btnPauseResume.visibility)
        assertEquals(android.view.View.VISIBLE, ballView.btnStop.visibility)
        assertEquals("Continuar Gravação", ballView.btnPauseResume.contentDescription)

        // Verify menu expands on toggleMenu()
        assertEquals(false, ballView.isMenuExpanded)
        ballView.toggleMenu()
        assertEquals(true, ballView.isMenuExpanded)

        // Verify bottom-center drag-to-close zone detection
        val metrics = context.resources.displayMetrics
        val centerBottomX = metrics.widthPixels / 2f
        val centerBottomY = metrics.heightPixels - (64 * metrics.density)
        assertEquals(true, ballView.isInsideCloseTarget(centerBottomX, centerBottomY))
        assertEquals(false, ballView.isInsideCloseTarget(10f, 10f))

        // Verify onTaskRemoved on FloatingOverlayService removes overlay when not recording
        val service = org.robolectric.Robolectric.setupService(com.example.service.FloatingOverlayService::class.java)
        service.onTaskRemoved(android.content.Intent())
        assertEquals(false, com.example.service.FloatingOverlayService.isFloatingBallVisible)
        assertNotNull(ballView.closeTargetOverlay)
        assertEquals(false, closeCallbackTriggered)
    }

    @Test
    fun `verify Samsung DeX Notification RemoteViews layout, native Chronometer, and dynamic button states`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parent = android.widget.FrameLayout(context)

        // 1. Estado PRONTO (!isRecording)
        val readyRv = ScreenRecordingService.buildCustomControlRemoteViews(
            context = context,
            isRecording = false,
            isPaused = false,
            isBrushActive = false,
            isFacecamActive = false
        )
        val readyView = readyRv.apply(context, parent)
        val readyChronometer = readyView.findViewById<android.widget.Chronometer>(R.id.notif_chronometer)
        val readyStatus = readyView.findViewById<android.widget.TextView>(R.id.notif_status_label)
        val readyRecordBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_record)
        val readyPauseResumeBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_pause_resume)
        val readyStopBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_stop)
        val readyBrushBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_brush)
        val readyFacecamBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_facecam)
        val readyCloseBtn = readyView.findViewById<android.widget.ImageButton>(R.id.btn_notif_close)

        assertNotNull(readyChronometer)
        assertEquals("00:00", readyChronometer.text.toString())
        assertEquals("PRONTO", readyStatus.text.toString())
        assertEquals(android.view.View.VISIBLE, readyRecordBtn.visibility)
        assertEquals(android.view.View.GONE, readyPauseResumeBtn.visibility)
        assertEquals(android.view.View.GONE, readyStopBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyBrushBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyFacecamBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyCloseBtn.visibility)

        // 2. Estado GRAVANDO (isRecording = true, isPaused = false) com <Chronometer> nativo
        val base105s = android.os.SystemClock.elapsedRealtime() - 105_000L
        val recRv = ScreenRecordingService.buildCustomControlRemoteViews(
            context = context,
            isRecording = true,
            isPaused = false,
            isBrushActive = true,
            isFacecamActive = false,
            chronometerBase = base105s
        )
        val recView = recRv.apply(context, parent)
        val recChronometer = recView.findViewById<android.widget.Chronometer>(R.id.notif_chronometer)
        val recStatus = recView.findViewById<android.widget.TextView>(R.id.notif_status_label)
        val recRecordBtn = recView.findViewById<android.widget.ImageButton>(R.id.btn_notif_record)
        val recPauseResumeBtn = recView.findViewById<android.widget.ImageButton>(R.id.btn_notif_pause_resume)
        val recStopBtn = recView.findViewById<android.widget.ImageButton>(R.id.btn_notif_stop)

        assertEquals(base105s, recChronometer.base)
        assertEquals("REC", recStatus.text.toString())
        assertEquals(android.view.View.GONE, recRecordBtn.visibility)
        assertEquals(android.view.View.VISIBLE, recPauseResumeBtn.visibility)
        assertEquals(android.view.View.VISIBLE, recStopBtn.visibility)

        // 3. Estado PAUSADO (isRecording = true, isPaused = true)
        val pausedRv = ScreenRecordingService.buildCustomControlRemoteViews(
            context = context,
            isRecording = true,
            isPaused = true,
            isBrushActive = false,
            isFacecamActive = true,
            chronometerBase = base105s
        )
        val pausedView = pausedRv.apply(context, parent)
        val pausedChronometer = pausedView.findViewById<android.widget.Chronometer>(R.id.notif_chronometer)
        val pausedStatus = pausedView.findViewById<android.widget.TextView>(R.id.notif_status_label)
        val pausedPauseResumeBtn = pausedView.findViewById<android.widget.ImageButton>(R.id.btn_notif_pause_resume)
        assertEquals(base105s, pausedChronometer.base)
        assertEquals("PAUSADO", pausedStatus.text.toString())
        assertEquals(android.view.View.VISIBLE, pausedPauseResumeBtn.visibility)

        // 4. Transição via reapply: 00:00 PRONTO -> REC
        val base7s = android.os.SystemClock.elapsedRealtime() - 7_000L
        val tick7Rv = ScreenRecordingService.buildCustomControlRemoteViews(
            context = context,
            isRecording = true,
            isPaused = false,
            isBrushActive = false,
            isFacecamActive = false,
            chronometerBase = base7s
        )
        tick7Rv.reapply(context, readyView)
        assertEquals(base7s, readyChronometer.base)
        assertEquals("REC", readyStatus.text.toString())
        assertEquals(android.view.View.GONE, readyRecordBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyPauseResumeBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyStopBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyBrushBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyFacecamBtn.visibility)
        assertEquals(android.view.View.VISIBLE, readyCloseBtn.visibility)

        // 5. Verifica Notification completa no estilo CUSTOM (contentView, bigContentView, camada reserva nativa + VISIBILITY_PUBLIC)
        val notification = ScreenRecordingService.buildControlNotification(
            context = context,
            isRecording = true,
            isPaused = false,
            chronometerBase = base7s,
            notificationStyle = com.example.model.NotificationControlStyle.CUSTOM,
            tapOpensMiniControl = true
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = nm.getNotificationChannel(ScreenRecordingService.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        @Suppress("DEPRECATION")
        assertNotNull(notification.contentView)
        @Suppress("DEPRECATION")
        assertNotNull(notification.bigContentView)
        assertEquals(0L, notification.`when`)
        assertEquals(false, notification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_WHEN, true))
        assertEquals("DexRecorder • Gravando", notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertNotNull(notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT))
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(2, notification.actions?.size)
        assertEquals("Pausar", notification.actions?.get(0)?.title?.toString())
        assertEquals("Parar", notification.actions?.get(1)?.title?.toString())
        assertEquals(true, (notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(true, (notification.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE) != 0)

        // 6. Verifica Notification completa no estilo MEDIA_STYLE (MediaStyle compacto, cronômetro nativo, ações Pausar/Continuar + Parar)
        val mediaNotification = ScreenRecordingService.buildControlNotification(
            context = context,
            isRecording = true,
            isPaused = false,
            chronometerBase = base7s,
            notificationStyle = com.example.model.NotificationControlStyle.MEDIA_STYLE,
            tapOpensMiniControl = true
        )
        assertEquals("DexRecorder • Gravando", mediaNotification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertEquals(true, mediaNotification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER, false))
        assertEquals(true, mediaNotification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_WHEN, false))
        val compactActions = mediaNotification.extras.getIntArray(android.app.Notification.EXTRA_COMPACT_ACTIONS)
        assertNotNull(compactActions)
        assertEquals(2, compactActions?.size)
        assertEquals(0, compactActions?.get(0))
        assertEquals(1, compactActions?.get(1))
        assertEquals(2, mediaNotification.actions?.size)
        assertEquals("Pausar", mediaNotification.actions?.get(0)?.title?.toString())
        assertEquals("Parar", mediaNotification.actions?.get(1)?.title?.toString())

        val pausedMediaNotification = ScreenRecordingService.buildControlNotification(
            context = context,
            isRecording = true,
            isPaused = true,
            elapsedText = "00:12",
            chronometerBase = base7s,
            notificationStyle = com.example.model.NotificationControlStyle.MEDIA_STYLE,
            tapOpensMiniControl = false
        )
        assertEquals("DexRecorder • Pausado", pausedMediaNotification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertEquals("Continuar", pausedMediaNotification.actions?.get(0)?.title?.toString())
        assertEquals("Parar", pausedMediaNotification.actions?.get(1)?.title?.toString())

        // 7. Verifica que múltiplas gravações seguidas alocam IDs de notificação exclusivos e inéditos
        // (separados de NOTIFICATION_ID = 1001) para impedir Cooldown / CustomView Stripping na One UI 7.0
        val sessionId1 = ScreenRecordingService.nextNotificationId()
        val sessionId2 = ScreenRecordingService.nextNotificationId()
        val sessionId3 = ScreenRecordingService.nextNotificationId()
        assertEquals(true, sessionId1 > ScreenRecordingService.NOTIFICATION_ID)
        assertEquals(sessionId1 + 1, sessionId2)
        assertEquals(sessionId2 + 1, sessionId3)
        ScreenRecordingService.cancelControlNotification(context)
        assertEquals(ScreenRecordingService.NOTIFICATION_ID, ScreenRecordingService.activeNotificationId)
    }

    @Test
    fun `verify new DeX Mini Bar settings persistence, DexMiniBarView collapse modes, and NotificationMiniControlView`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

        // 1. Verifica valores padrão e persistência no SharedPreferences
        val defaults = com.example.model.RecordingSettings()
        assertEquals(com.example.model.DexMiniBarMode.DEX_ONLY, defaults.dexMiniBarMode)
        assertEquals(com.example.model.MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB, defaults.miniBarCollapseBehavior)
        assertEquals(com.example.model.NotificationControlStyle.CUSTOM, defaults.notificationStyle)
        assertEquals(true, defaults.notificationTapOpensMiniControl)

        val custom = defaults.copy(
            dexMiniBarMode = com.example.model.DexMiniBarMode.ALWAYS,
            miniBarCollapseBehavior = com.example.model.MiniBarCollapseBehavior.HIDE_UNTIL_NOTIFICATION_TAP,
            notificationStyle = com.example.model.NotificationControlStyle.MEDIA_STYLE,
            notificationTapOpensMiniControl = false
        )
        com.example.model.SettingsPreferences.save(context, custom)
        val reloaded = com.example.model.SettingsPreferences.load(context)
        assertEquals(com.example.model.DexMiniBarMode.ALWAYS, reloaded.dexMiniBarMode)
        assertEquals(com.example.model.MiniBarCollapseBehavior.HIDE_UNTIL_NOTIFICATION_TAP, reloaded.miniBarCollapseBehavior)
        assertEquals(com.example.model.NotificationControlStyle.MEDIA_STYLE, reloaded.notificationStyle)
        assertEquals(false, reloaded.notificationTapOpensMiniControl)

        // Persistência de posição (x, y) da Mini Barra DeX
        com.example.model.SettingsPreferences.saveDexMiniBarPosition(context, 120, 80)
        val savedPos = com.example.model.SettingsPreferences.loadDexMiniBarPosition(context)
        assertEquals(Pair(120, 80), savedPos)

        // 2. Verifica DexMiniBarView: estado, pausa/continuar, recolher em aba lateral e ocultar total
        var pauseResumeClicked = 0
        var stopClicked = 0
        var hideTotalClicked = 0
        val miniBar = com.example.overlay.DexMiniBarView(
            context = context,
            windowManager = wm,
            initialCollapseBehavior = com.example.model.MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB,
            onTogglePauseResume = { pauseResumeClicked++ },
            onStopRecording = { stopClicked++ },
            onHideUntilNotificationTap = { hideTotalClicked++ }
        )

        miniBar.updateRecordingState(com.example.model.RecordingStatus.Recording(65_000L))
        assertEquals("01:05", miniBar.timerText.text.toString())
        assertEquals(false, miniBar.isPausedState)
        assertEquals("Pausar Gravação", miniBar.btnPauseResume.contentDescription)

        miniBar.updateRecordingState(com.example.model.RecordingStatus.Paused(65_000L))
        assertEquals(true, miniBar.isPausedState)
        assertEquals("Continuar Gravação", miniBar.btnPauseResume.contentDescription)

        miniBar.btnPauseResume.performClick()
        miniBar.btnStop.performClick()
        assertEquals(1, pauseResumeClicked)
        assertEquals(1, stopClicked)

        // Modo Aba lateral: recolhe e reexpande
        miniBar.btnCollapseOrHide.performClick()
        assertEquals(true, miniBar.isCollapsedToEdgeTab)
        assertEquals(android.view.View.GONE, miniBar.pillContainer.visibility)
        assertEquals(android.view.View.VISIBLE, miniBar.edgeTabContainer.visibility)
        miniBar.expandFromEdgeTab()
        assertEquals(false, miniBar.isCollapsedToEdgeTab)
        assertEquals(android.view.View.VISIBLE, miniBar.pillContainer.visibility)

        // Modo Ocultar completamente até tocar na notificação
        miniBar.updateCollapseBehavior(com.example.model.MiniBarCollapseBehavior.HIDE_UNTIL_NOTIFICATION_TAP)
        miniBar.btnCollapseOrHide.performClick()
        assertEquals(1, hideTotalClicked)

        // 3. Verifica NotificationMiniControlView
        var miniPauseClicked = 0
        var miniStopClicked = 0
        var miniDismissClicked = 0
        val miniControl = com.example.overlay.NotificationMiniControlView(
            context = context,
            windowManager = wm,
            onTogglePauseResume = { miniPauseClicked++ },
            onStopRecording = { miniStopClicked++ },
            onDismissMenu = { miniDismissClicked++ }
        )
        miniControl.updateRecordingState(com.example.model.RecordingStatus.Recording(12_000L))
        assertEquals("00:12", miniControl.timerText.text.toString())
        assertEquals("Pausar", miniControl.pauseResumeLabel.text.toString())

        miniControl.updateRecordingState(com.example.model.RecordingStatus.Paused(12_000L))
        assertEquals("Continuar", miniControl.pauseResumeLabel.text.toString())

        miniControl.btnPauseResume.performClick()
        miniControl.btnStop.performClick()
        miniControl.btnCloseMenu.performClick()
        assertEquals(1, miniPauseClicked)
        assertEquals(1, miniStopClicked)
        assertEquals(1, miniDismissClicked)
    }

    @Test
    fun `verify overlay size and opacity SharedPreferences clamping and real proportional WindowManager resizing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

        // 1. Defaults e clamping de segurança (80..300 em passos de 10%; opacidade 25..100 em passos de 5%)
        val defaults = com.example.model.RecordingSettings()
        assertEquals(120, defaults.floatingBubbleSizePercent)
        assertEquals(120, defaults.dexMiniBarSizePercent)
        assertEquals(90, defaults.dexMiniBarOpacityPercent)

        assertEquals(80, com.example.model.SettingsPreferences.sanitizeSizePercent(50))
        assertEquals(300, com.example.model.SettingsPreferences.sanitizeSizePercent(380))
        assertEquals(130, com.example.model.SettingsPreferences.sanitizeSizePercent(126))
        assertEquals(260, com.example.model.SettingsPreferences.sanitizeSizePercent(260))
        assertEquals(25, com.example.model.SettingsPreferences.sanitizeMiniBarOpacityPercent(5))
        assertEquals(100, com.example.model.SettingsPreferences.sanitizeMiniBarOpacityPercent(150))
        assertEquals(65, com.example.model.SettingsPreferences.sanitizeMiniBarOpacityPercent(64))

        // Opacidade proporcional da Aba Lateral Recolhida: min(userAlpha * 0.65, 0.55) >= 0.25
        assertEquals(0.25f, com.example.model.SettingsPreferences.computeEdgeTabAlpha(25), 0.001f)
        assertEquals(0.325f, com.example.model.SettingsPreferences.computeEdgeTabAlpha(50), 0.001f)
        assertEquals(0.55f, com.example.model.SettingsPreferences.computeEdgeTabAlpha(90), 0.001f)
        assertEquals(0.55f, com.example.model.SettingsPreferences.computeEdgeTabAlpha(100), 0.001f)

        // Persistência + coerceIn ao salvar/recarregar SharedPreferences
        val outOfBounds = defaults.copy(
            floatingBubbleSizePercent = 420,
            dexMiniBarSizePercent = 40,
            dexMiniBarOpacityPercent = 10
        )
        com.example.model.SettingsPreferences.save(context, outOfBounds)
        val clampedReload = com.example.model.SettingsPreferences.load(context)
        assertEquals(300, clampedReload.floatingBubbleSizePercent)
        assertEquals(80, clampedReload.dexMiniBarSizePercent)
        assertEquals(25, clampedReload.dexMiniBarOpacityPercent)

        val validCustom = defaults.copy(
            floatingBubbleSizePercent = 280,
            dexMiniBarSizePercent = 240,
            dexMiniBarOpacityPercent = 75
        )
        com.example.model.SettingsPreferences.save(context, validCustom)
        val validReload = com.example.model.SettingsPreferences.load(context)
        assertEquals(280, validReload.floatingBubbleSizePercent)
        assertEquals(240, validReload.dexMiniBarSizePercent)
        assertEquals(75, validReload.dexMiniBarOpacityPercent)

        // 2. Redimensionamento proporcional real da FloatingBallView (sem scaleX/scaleY) em monitor largo DeX
        val wideDexDisplay = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 2,
            density = 1.0f,
            scaledDensity = 1.0f,
            widthPixels = 2560,
            heightPixels = 1440
        )
        val ball = com.example.overlay.FloatingBallView(
            context = context,
            windowManager = wm,
            onStartRecording = {},
            onToggleBrush = {},
            onToggleFacecam = {},
            onCloseBall = {},
            initialSizePercent = 80,
            metricsProvider = { wideDexDisplay }
        )
        val widthAt80 = ball.bubbleContainer.layoutParams.width
        val badgeWidthAt80 = ball.quickCloseBadge.layoutParams.width
        val btnWidthAt80 = ball.btnPauseResume.layoutParams.width
        ball.applySizePercent(300)
        val widthAt300 = ball.bubbleContainer.layoutParams.width
        val badgeWidthAt300 = ball.quickCloseBadge.layoutParams.width
        val btnWidthAt300 = ball.btnPauseResume.layoutParams.width
        assertEquals(300, ball.currentSizePercent)
        assertEquals(true, widthAt300 > widthAt80 * 3)
        assertEquals(true, badgeWidthAt300 > badgeWidthAt80 * 3)
        assertEquals(true, btnWidthAt300 > btnWidthAt80 * 3)
        assertEquals(false, ball.isMenuTwoRows)
        assertEquals(1.0f, ball.scaleX, 0.001f)
        assertEquals(1.0f, ball.scaleY, 0.001f)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, ball.layoutParams.width)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, ball.layoutParams.height)

        // 3. Redimensionamento proporcional real + opacidade da DexMiniBarView (+ Aba Lateral)
        val miniBar = com.example.overlay.DexMiniBarView(
            context = context,
            windowManager = wm,
            initialCollapseBehavior = com.example.model.MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB,
            onTogglePauseResume = {},
            onStopRecording = {},
            onHideUntilNotificationTap = {},
            initialSizePercent = 80,
            initialOpacityPercent = 90,
            metricsProvider = { wideDexDisplay }
        )
        val pillBtnWidthAt80 = miniBar.btnPauseResume.layoutParams.width
        miniBar.applyStyle(300, 50)
        val pillBtnWidthAt300 = miniBar.btnPauseResume.layoutParams.width
        assertEquals(300, miniBar.currentSizePercent)
        assertEquals(50, miniBar.currentOpacityPercent)
        assertEquals(3.0f, miniBar.effectivePillScale, 0.01f)
        assertEquals(true, pillBtnWidthAt300 > pillBtnWidthAt80 * 3)
        assertEquals(0.50f, miniBar.pillContainer.alpha, 0.001f)
        assertEquals(
            com.example.model.SettingsPreferences.computeEdgeTabAlpha(50),
            miniBar.edgeTabContainer.alpha,
            0.001f
        )
        assertEquals("tnum", miniBar.timerText.fontFeatureSettings)
        assertEquals(1.0f, miniBar.scaleX, 0.001f)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, miniBar.layoutParams.width)

        // 4. Redimensionamento proporcional real + opacidade do NotificationMiniControlView
        val miniControl = com.example.overlay.NotificationMiniControlView(
            context = context,
            windowManager = wm,
            onTogglePauseResume = {},
            onStopRecording = {},
            onDismissMenu = {},
            initialSizePercent = 80,
            initialOpacityPercent = 100,
            metricsProvider = { wideDexDisplay }
        )
        val closeWidthAt80 = miniControl.btnCloseMenu.layoutParams.width
        val btnPadAt80 = miniControl.btnPauseResume.paddingLeft
        val timerTextSizeAt80 = miniControl.timerText.textSize
        miniControl.applyStyle(260, 75)
        val closeWidthAt260 = miniControl.btnCloseMenu.layoutParams.width
        val btnPadAt260 = miniControl.btnPauseResume.paddingLeft
        val timerTextSizeAt260 = miniControl.timerText.textSize
        assertEquals(260, miniControl.currentSizePercent)
        assertEquals(75, miniControl.currentOpacityPercent)
        assertEquals(true, closeWidthAt260 > closeWidthAt80 * 2)
        assertEquals(true, btnPadAt260 > btnPadAt80 * 2)
        assertEquals(true, timerTextSizeAt260 > timerTextSizeAt80 * 2)
        assertEquals(0.75f, miniControl.cardContainer.alpha, 0.001f)
        assertEquals("tnum", miniControl.timerText.fontFeatureSettings)
        assertEquals(1.0f, miniControl.scaleX, 0.001f)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, miniControl.layoutParams.width)
    }

    @Test
    fun `verify real per-display density scaling, 2-row expanded bubble menu wrap, and 94 percent width safety guard at 300 percent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

        // Display externo Samsung DeX (densidade baixa 1.0x) vs Smartphone Galaxy S23 Ultra (densidade alta 3.5x em retrato)
        val lowDpiDex = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 2,
            density = 1.0f,
            scaledDensity = 1.0f,
            widthPixels = 1920,
            heightPixels = 1080
        )
        val highDpiPhonePortrait = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 0,
            density = 3.5f,
            scaledDensity = 3.5f,
            widthPixels = 1440,
            heightPixels = 3088
        )

        // 1. Densidade real: em 120%, a bola no smartphone 3.5x deve ter ~3.5x mais pixels reais que no monitor 1.0x
        val ballOnDex = com.example.overlay.FloatingBallView(
            context = context,
            windowManager = wm,
            onStartRecording = {},
            onToggleBrush = {},
            onToggleFacecam = {},
            onCloseBall = {},
            initialSizePercent = 120,
            metricsProvider = { lowDpiDex }
        )
        val ballOnPhone = com.example.overlay.FloatingBallView(
            context = context,
            windowManager = wm,
            onStartRecording = {},
            onToggleBrush = {},
            onToggleFacecam = {},
            onCloseBall = {},
            initialSizePercent = 120,
            metricsProvider = { highDpiPhonePortrait }
        )
        val dexBallPx = ballOnDex.bubbleContainer.layoutParams.width
        val phoneBallPx = ballOnPhone.bubbleContainer.layoutParams.width
        assertEquals(true, phoneBallPx >= (dexBallPx * 3))

        // 2. Em 300% no smartphone em retrato, o menu expandido da Bola quebra automaticamente em 2 linhas
        // mantendo todos os botões visíveis dentro de 94% da largura do display
        ballOnPhone.updateRecordingState(com.example.model.RecordingStatus.Recording(5000L))
        ballOnPhone.applySizePercent(300)
        assertEquals(true, ballOnPhone.isMenuTwoRows)
        assertEquals(2, ballOnPhone.menuContainer.childCount)
        assertEquals(3, ballOnPhone.menuRowTop.childCount)
        assertEquals(true, ballOnPhone.effectiveMenuScale < 3.0f)
        val estimatedTwoRowMenuPx = highDpiPhonePortrait.scaledDp((3 * 42) + 12, ballOnPhone.effectiveMenuScale)
        assertEquals(true, estimatedTwoRowMenuPx <= highDpiPhonePortrait.maxAllowedWidthPx + 4)

        // 3. Em 300% no smartphone em retrato, DexMiniBarView e NotificationMiniControlView limitam sua escala efetiva
        // para nunca ultrapassar 94% da largura real da tela
        val phoneMiniBar = com.example.overlay.DexMiniBarView(
            context = context,
            windowManager = wm,
            initialCollapseBehavior = com.example.model.MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB,
            onTogglePauseResume = {},
            onStopRecording = {},
            onHideUntilNotificationTap = {},
            initialSizePercent = 300,
            initialOpacityPercent = 90,
            metricsProvider = { highDpiPhonePortrait }
        )
        assertEquals(300, phoneMiniBar.currentSizePercent)
        assertEquals(true, phoneMiniBar.effectivePillScale < 3.0f)
        val estimatedPillPx = highDpiPhonePortrait.scaledDp(212, phoneMiniBar.effectivePillScale)
        assertEquals(true, estimatedPillPx <= highDpiPhonePortrait.maxAllowedWidthPx + 4)

        val phoneMiniControl = com.example.overlay.NotificationMiniControlView(
            context = context,
            windowManager = wm,
            onTogglePauseResume = {},
            onStopRecording = {},
            onDismissMenu = {},
            initialSizePercent = 300,
            initialOpacityPercent = 90,
            metricsProvider = { highDpiPhonePortrait }
        )
        assertEquals(300, phoneMiniControl.currentSizePercent)
        assertEquals(true, phoneMiniControl.effectivePillScale < 3.0f)
        val estimatedControlPx = highDpiPhonePortrait.scaledDp(240, phoneMiniControl.effectivePillScale)
        assertEquals(true, estimatedControlPx <= highDpiPhonePortrait.maxAllowedWidthPx + 4)
    }

    @Test
    fun `verify UVC class-14 device and interface filter plus VID PID fallback display name`() {
        // 1. Dispositivo com deviceClass == USB_CLASS_VIDEO (14) diretamente
        assertEquals(
            true,
            com.example.camera.UsbUvcDetector.isUvcDevice(
                deviceClass = android.hardware.usb.UsbConstants.USB_CLASS_VIDEO,
                interfaceClasses = emptyList()
            )
        )

        // 2. Webcam / Placa de captura HDMI-USB com deviceClass == 0xEF (Miscellaneous) e interface classe 14
        assertEquals(
            true,
            com.example.camera.UsbUvcDetector.isUvcDevice(
                deviceClass = 0xEF,
                interfaceClasses = listOf(
                    android.hardware.usb.UsbConstants.USB_CLASS_AUDIO,
                    android.hardware.usb.UsbConstants.USB_CLASS_VIDEO
                )
            )
        )

        // 3. Rejeita periféricos sem classe 14 (HID, Mass Storage, Audio-only)
        assertEquals(
            false,
            com.example.camera.UsbUvcDetector.isUvcDevice(
                deviceClass = 0x00,
                interfaceClasses = listOf(
                    android.hardware.usb.UsbConstants.USB_CLASS_HID,
                    android.hardware.usb.UsbConstants.USB_CLASS_MASS_STORAGE,
                    android.hardware.usb.UsbConstants.USB_CLASS_AUDIO
                )
            )
        )

        // 4. Nome amigável: productName quando disponível, ou fallback VID:PID em hexadecimal
        assertEquals(
            "Elgato Cam Link 4K",
            com.example.camera.UsbUvcDetector.buildDeviceDisplayName("  Elgato Cam Link 4K  ", 0x0FD9, 0x0066)
        )
        assertEquals(
            "Câmera USB (046D:0825)",
            com.example.camera.UsbUvcDetector.buildDeviceDisplayName(null, 0x046D, 0x0825)
        )
        assertEquals(
            "Câmera USB (534D:2109)",
            com.example.camera.UsbUvcDetector.buildDeviceDisplayName("   ", 0x534D, 0x2109)
        )
    }

    @Test
    fun `verify UVC resolution selector prioritizes MJPEG over YUY2 and defaults to 720p 30fps`() {
        val supported = listOf(
            com.example.model.UvcResolutionOption(1280, 720, 30, isMjpeg = false, rawFormatType = 5), // YUY2
            com.example.model.UvcResolutionOption(640, 480, 30, isMjpeg = true, rawFormatType = 7),
            com.example.model.UvcResolutionOption(1280, 720, 30, isMjpeg = true, rawFormatType = 7),
            com.example.model.UvcResolutionOption(1920, 1080, 60, isMjpeg = true, rawFormatType = 7)
        )

        // Deve escolher 1280x720 @ 30fps MJPEG (nunca YUY2)
        val bestDefault = com.example.model.UvcResolutionSelector.selectBestResolution(supported)
        assertEquals(1280, bestDefault.width)
        assertEquals(720, bestDefault.height)
        assertEquals(30, bestDefault.fps)
        assertEquals(true, bestDefault.isMjpeg)

        // Mesmo quando só YUY2 tem 1280x720 exato, deve priorizar MJPEG mais próximo de 720p
        val onlyMjpeg1080And480 = listOf(
            com.example.model.UvcResolutionOption(1280, 720, 30, isMjpeg = false, rawFormatType = 5),
            com.example.model.UvcResolutionOption(800, 600, 30, isMjpeg = true, rawFormatType = 7),
            com.example.model.UvcResolutionOption(1920, 1080, 30, isMjpeg = true, rawFormatType = 7)
        )
        val bestMjpeg = com.example.model.UvcResolutionSelector.selectBestResolution(onlyMjpeg1080And480)
        assertEquals(true, bestMjpeg.isMjpeg)
        assertEquals(800, bestMjpeg.width)
        assertEquals(600, bestMjpeg.height)

        // Respeita seleção explícita do usuário em MJPEG (1920x1080 @ 60fps)
        val preferred1080 = com.example.model.UvcResolutionSelector.selectBestResolution(
            supported = supported,
            preferredWidth = 1920,
            preferredHeight = 1080,
            preferredFps = 60
        )
        assertEquals(1920, preferred1080.width)
        assertEquals(1080, preferred1080.height)
        assertEquals(60, preferred1080.fps)
        assertEquals(true, preferred1080.isMjpeg)

        // normalizeForUi filtra apenas MJPEG quando disponível e ordena por resolução crescente
        val normalized = com.example.model.UvcResolutionSelector.normalizeForUi(supported)
        assertEquals(3, normalized.size)
        assertEquals(true, normalized.all { it.isMjpeg })
        assertEquals(listOf(640, 1280, 1920), normalized.map { it.width })
    }

    @Test
    fun `verify Facecam Pro SharedPreferences persistence, clamping, and position storage`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Clamping e sanitização (60%..300%, padrão 120%)
        assertEquals(120, com.example.model.RecordingSettings().facecamSizePercent)
        assertEquals(60, com.example.model.SettingsPreferences.sanitizeFacecamSizePercent(20))
        assertEquals(300, com.example.model.SettingsPreferences.sanitizeFacecamSizePercent(350))
        assertEquals(180, com.example.model.SettingsPreferences.sanitizeFacecamSizePercent(175))
        assertEquals(30, com.example.model.SettingsPreferences.sanitizeFacecamOpacityPercent(10))
        assertEquals(100, com.example.model.SettingsPreferences.sanitizeFacecamOpacityPercent(140))
        assertEquals(0, com.example.model.SettingsPreferences.sanitizeFacecamRotation(20))
        assertEquals(90, com.example.model.SettingsPreferences.sanitizeFacecamRotation(45))
        assertEquals(90, com.example.model.SettingsPreferences.sanitizeFacecamRotation(90))
        assertEquals(270, com.example.model.SettingsPreferences.sanitizeFacecamRotation(270))

        // Persistência completa dos campos Facecam Pro
        val custom = com.example.model.RecordingSettings(
            facecamSource = com.example.model.FacecamSourceType.USB_UVC,
            facecamShape = com.example.model.FacecamShape.CIRCLE,
            facecamSizePercent = 280,
            facecamOpacityPercent = 85,
            facecamMirrorHorizontal = true,
            facecamRotationDegrees = 90,
            facecamDisplayTarget = com.example.model.FacecamDisplayTarget.PHONE_SCREEN,
            facecamPreferredUsbDeviceKey = "0FD9:0066:/dev/bus/usb/001/002",
            facecamUsbWidth = 1920,
            facecamUsbHeight = 1080,
            facecamUsbFps = 30
        )
        com.example.model.SettingsPreferences.save(context, custom)
        val reloaded = com.example.model.SettingsPreferences.load(context)

        assertEquals(com.example.model.FacecamSourceType.USB_UVC, reloaded.facecamSource)
        assertEquals(com.example.model.FacecamShape.CIRCLE, reloaded.facecamShape)
        assertEquals(280, reloaded.facecamSizePercent)
        assertEquals(85, reloaded.facecamOpacityPercent)
        assertEquals(true, reloaded.facecamMirrorHorizontal)
        assertEquals(90, reloaded.facecamRotationDegrees)
        assertEquals(com.example.model.FacecamDisplayTarget.PHONE_SCREEN, reloaded.facecamDisplayTarget)
        assertEquals("0FD9:0066:/dev/bus/usb/001/002", reloaded.facecamPreferredUsbDeviceKey)
        assertEquals(1920, reloaded.facecamUsbWidth)
        assertEquals(1080, reloaded.facecamUsbHeight)
        assertEquals(30, reloaded.facecamUsbFps)

        // Persistência da posição arrastada (x, y) da Webcam
        com.example.model.SettingsPreferences.saveFacecamPosition(context, 310, 420)
        assertEquals(Pair(310, 420), com.example.model.SettingsPreferences.loadFacecamPosition(context))
    }

    @Test
    fun `verify Android 14 and 15 CAMERA-first USB permission guard and explicit PendingIntent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Sem permissão CAMERA concedida, NUNCA chama UsbManager.requestPermission() — retorna CAMERA_PERMISSION_REQUIRED
        val guardResult = com.example.camera.UsbCameraDeviceManager.requestUsbPermissionIfCameraGranted(context)
        assertEquals(com.example.camera.UsbPermissionRequestResult.CAMERA_PERMISSION_REQUIRED, guardResult)

        // PendingIntent de permissão USB é criado com sucesso em API 34 (Intent explícito + FLAG_MUTABLE)
        val pendingIntent = com.example.camera.UsbCameraDeviceManager.createExplicitUsbPermissionPendingIntent(context)
        assertNotNull(pendingIntent)
    }

    @Test
    fun `verify FacecamOverlayView uses TextureView only and hot-plug detach preserves recording session`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val service = org.robolectric.Robolectric.setupService(com.example.service.FloatingOverlayService::class.java)

        val facecamView = com.example.overlay.FacecamOverlayView(
            context = context,
            lifecycleOwner = service,
            windowManager = wm,
            initialSettings = com.example.model.RecordingSettings(
                facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
                facecamShape = com.example.model.FacecamShape.ROUNDED_RECT,
                facecamSizePercent = 140,
                facecamOpacityPercent = 80,
                facecamMirrorHorizontal = true,
                facecamRotationDegrees = 180
            ),
            onClose = {}
        )

        // Garante que usa exclusivamente TextureView e NUNCA SurfaceView
        fun findViews(group: android.view.ViewGroup): List<android.view.View> {
            val out = mutableListOf<android.view.View>()
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                out.add(child)
                if (child is android.view.ViewGroup) {
                    out.addAll(findViews(child))
                }
            }
            return out
        }

        val allChildren = findViews(facecamView)
        assertEquals(true, allChildren.any { it is android.view.TextureView })
        assertEquals(false, allChildren.any { it is android.view.SurfaceView })
        assertEquals(0.80f, facecamView.alpha, 0.01f)
        facecamView.release()

        // Garante que desconexão USB (hot-plug detach) executa de forma segura sem derrubar ScreenRecordingService
        val initialRecStatus = ScreenRecordingService.recordingStatus.value
        service.handleUsbDeviceDetached(detachedDeviceId = 99, detachedDeviceName = "/dev/bus/usb/001/099")
        assertEquals(false, com.example.service.FloatingOverlayService.isFacecamActive)
        assertEquals(initialRecStatus, ScreenRecordingService.recordingStatus.value)
    }

    @Test
    fun `verify Facecam foregroundServiceType never adds CONNECTED_DEVICE for internal cameras`() {
        val fgsCamera = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        val fgsConnected = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

        // Câmeras internas (Frontal/Traseira) no Android 14/15/16: ESTRITAMENTE CAMERA (nunca CONNECTED_DEVICE)
        listOf(34, 35, 36).forEach { sdk ->
            val internalType = com.example.service.FloatingOverlayService.resolveFacecamForegroundServiceType(
                sdkInt = sdk,
                isUsbCamera = false,
                hasUsbPermission = true
            )
            assertEquals(fgsCamera, internalType)
            assertEquals(0, internalType and fgsConnected)
        }

        // Câmera USB com permissão confirmada em API 34+: CAMERA | CONNECTED_DEVICE
        val usbPermittedType = com.example.service.FloatingOverlayService.resolveFacecamForegroundServiceType(
            sdkInt = 35,
            isUsbCamera = true,
            hasUsbPermission = true
        )
        assertEquals(fgsCamera or fgsConnected, usbPermittedType)

        // Câmera USB sem permissão USB confirmada: fallback seguro apenas CAMERA
        val usbNoPermType = com.example.service.FloatingOverlayService.resolveFacecamForegroundServiceType(
            sdkInt = 35,
            isUsbCamera = true,
            hasUsbPermission = false
        )
        assertEquals(fgsCamera, usbNoPermType)
        assertEquals(0, usbNoPermType and fgsConnected)

        // API < 30 não usa foregroundServiceType
        assertEquals(
            0,
            com.example.service.FloatingOverlayService.resolveFacecamForegroundServiceType(
                sdkInt = 29,
                isUsbCamera = false,
                hasUsbPermission = false
            )
        )
    }

    @Test
    fun `verify Facecam visible error propagation and clear lifecycle`() {
        com.example.service.FloatingOverlayService.clearFacecamLastError()
        assertEquals(null, com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)

        val expectedError = "Conceda a permissão 'Aparecer sobre outros apps' para abrir a Webcam flutuante."
        com.example.service.FloatingOverlayService.reportFacecamError(expectedError)
        assertEquals(expectedError, com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)

        com.example.service.FloatingOverlayService.clearFacecamLastError()
        assertEquals(null, com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)
    }

    @Test
    fun `verify live USB device list never injects disconnected saved preference`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Persiste uma webcam USB antiga nas preferências
        val savedWithOldUsb = com.example.model.RecordingSettings(
            facecamSource = com.example.model.FacecamSourceType.USB_UVC,
            facecamPreferredUsbDeviceKey = "291A:3369:/dev/bus/usb/001/005"
        )
        com.example.model.SettingsPreferences.save(context, savedWithOldUsb)

        // Sem nenhum dispositivo físico conectado no UsbManager, a lista ao vivo DEVE ser estritamente vazia
        val liveList = com.example.camera.UsbCameraDeviceManager.refreshDevices(context)
        assertEquals(emptyList<com.example.model.UsbCameraDeviceInfo>(), liveList)
        assertEquals(emptyList<com.example.model.UsbCameraDeviceInfo>(), com.example.camera.UsbCameraDeviceManager.connectedDevices.value)

        // Também não deve encontrar alvo desconectado mesmo com chave preferida salva
        assertEquals(
            null,
            com.example.camera.UsbCameraDeviceManager.findTargetUsbDevice(context, "291A:3369:/dev/bus/usb/001/005")
        )
    }

    @Test
    fun `verify Facecam 60 to 300 percent scaling, corner drag resize, and 94 percent display width cap`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val service = org.robolectric.Robolectric.setupService(com.example.service.FloatingOverlayService::class.java)

        val wideDexDisplay = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 2,
            density = 1.0f,
            scaledDensity = 1.0f,
            widthPixels = 2560,
            heightPixels = 1440
        )
        val highDpiPhonePortrait = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 0,
            density = 3.5f,
            scaledDensity = 3.5f,
            widthPixels = 1440,
            heightPixels = 3088
        )

        // 1. No monitor largo DeX: 120% -> arraste positivo até 300% -> arraste negativo até 60%
        val dexFacecam = com.example.overlay.FacecamOverlayView(
            context = context,
            lifecycleOwner = service,
            windowManager = wm,
            initialSettings = com.example.model.RecordingSettings(
                facecamSource = com.example.model.FacecamSourceType.INTERNAL_BACK,
                facecamShape = com.example.model.FacecamShape.RECTANGLE_16_9,
                facecamSizePercent = 120
            ),
            onClose = {},
            metricsProvider = { wideDexDisplay }
        )
        assertEquals(120, dexFacecam.currentSizePercent)
        assertEquals(240, dexFacecam.currentWidthPx)
        assertEquals(android.view.View.GONE, dexFacecam.cornerResizeHandle.visibility)

        val grownPercent = dexFacecam.applyResizeDragDeltaPx(
            startWidthPx = dexFacecam.currentWidthPx,
            dxPx = 420f,
            dyPx = 0f
        )
        assertEquals(300, grownPercent)
        assertEquals(300, dexFacecam.currentSizePercent)
        assertEquals(600, dexFacecam.currentWidthPx)

        val shrunkPercent = dexFacecam.applyResizeDragDeltaPx(
            startWidthPx = dexFacecam.currentWidthPx,
            dxPx = -520f,
            dyPx = 0f
        )
        assertEquals(60, shrunkPercent)
        assertEquals(60, dexFacecam.currentSizePercent)
        assertEquals(120, dexFacecam.currentWidthPx)
        dexFacecam.release()

        // 2. No celular retrato de alta densidade em 300%: respeita o teto de 94% da largura da tela
        val phoneFacecam = com.example.overlay.FacecamOverlayView(
            context = context,
            lifecycleOwner = service,
            windowManager = wm,
            initialSettings = com.example.model.RecordingSettings(
                facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
                facecamShape = com.example.model.FacecamShape.RECTANGLE_16_9,
                facecamSizePercent = 300
            ),
            onClose = {},
            metricsProvider = { highDpiPhonePortrait }
        )
        assertEquals(300, phoneFacecam.currentSizePercent)
        assertEquals(true, phoneFacecam.currentWidthPx <= highDpiPhonePortrait.maxAllowedWidthPx)
        phoneFacecam.release()
    }

    @Test
    fun `verify startForegroundService handshake calls startForeground before early returns and stops foreground safely on error`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = org.robolectric.Robolectric.setupService(com.example.service.FloatingOverlayService::class.java)
        val shadowService = org.robolectric.Shadows.shadowOf(service)

        // 1. Verifica resolução do tipo emergencial shortService em API 34/35/36 e 0 em API < 34
        assertEquals(
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
            com.example.service.FloatingOverlayService.resolveEmergencyForegroundServiceType(34)
        )
        assertEquals(
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
            com.example.service.FloatingOverlayService.resolveEmergencyForegroundServiceType(36)
        )
        assertEquals(0, com.example.service.FloatingOverlayService.resolveEmergencyForegroundServiceType(33))

        // 2. Retorno antecipado (ACTION_HIDE_BALL) com EXTRA_STARTED_AS_FOREGROUND=true:
        // deve chamar startForeground() antes do return e encerrar foreground com stopForeground()
        val earlyReturnIntent = android.content.Intent(context, com.example.service.FloatingOverlayService::class.java).apply {
            action = com.example.service.FloatingOverlayService.ACTION_HIDE_BALL
            putExtra(com.example.service.FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND, true)
        }
        service.onStartCommand(earlyReturnIntent, 0, 1)
        assertEquals(true, shadowService.lastForegroundNotificationId > 0)
        assertEquals(true, shadowService.isForegroundStopped)
        assertEquals(true, shadowService.notificationShouldRemoved)

        // 3. Abertura de Facecam com EXTRA_STARTED_AS_FOREGROUND=true sem permissão de sobreposição/câmera:
        // deve cumprir startForeground(), registrar erro em facecamLastErrorFlow e encerrar foreground sem crash
        com.example.service.FloatingOverlayService.clearFacecamLastError()
        val openFacecamIntent = android.content.Intent(context, com.example.service.FloatingOverlayService::class.java).apply {
            action = com.example.service.FloatingOverlayService.ACTION_OPEN_FACECAM
            putExtra(com.example.service.FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND, true)
        }
        service.onStartCommand(openFacecamIntent, 0, 2)
        assertEquals(true, shadowService.lastForegroundNotificationId > 0)
        assertEquals(true, shadowService.isForegroundStopped)
        assertNotNull(com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)
    }

    @Test
    fun `verify UvcCompatContextWrapper keeps applicationContext wrapped and forwards flagless registerReceiver with RECEIVER_EXPORTED`() {
        val baseApp = ApplicationProvider.getApplicationContext<Context>()
        val capturedFlags = mutableListOf<Int>()

        val spyBase = object : android.content.ContextWrapper(baseApp) {
            override fun registerReceiver(
                receiver: android.content.BroadcastReceiver?,
                filter: android.content.IntentFilter?,
                flags: Int
            ): android.content.Intent? {
                capturedFlags.add(flags)
                return null
            }

            override fun registerReceiver(
                receiver: android.content.BroadcastReceiver?,
                filter: android.content.IntentFilter?,
                broadcastPermission: String?,
                scheduler: android.os.Handler?,
                flags: Int
            ): android.content.Intent? {
                capturedFlags.add(flags)
                return null
            }
        }

        val wrapper = com.example.camera.UvcCompatContextWrapper(spyBase)

        // 1. applicationContext deve permanecer encapsulado em UvcCompatContextWrapper (jamais escapar)
        val appCtx = wrapper.applicationContext
        assertEquals(true, appCtx is com.example.camera.UvcCompatContextWrapper)
        assertEquals(true, appCtx.applicationContext is com.example.camera.UvcCompatContextWrapper)

        // 2. Sobrecargas sem flag em API 34 delegam diretamente para sobrecarga com RECEIVER_EXPORTED sem recursão
        val dummyReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: android.content.Intent?) {}
        }
        val filter = android.content.IntentFilter("com.example.test.USB_BROADCAST")
        @Suppress("UnspecifiedRegisterReceiverFlag")
        wrapper.registerReceiver(dummyReceiver, filter)
        @Suppress("UnspecifiedRegisterReceiverFlag")
        wrapper.registerReceiver(dummyReceiver, filter, null, null)

        assertEquals(listOf(Context.RECEIVER_EXPORTED, Context.RECEIVER_EXPORTED), capturedFlags)

        // 3. DexRecorderApplication também executa registerReceiver sem flag em API 34 sem recursão ou SecurityException
        @Suppress("UnspecifiedRegisterReceiverFlag")
        baseApp.registerReceiver(dummyReceiver, filter)
        runCatching { baseApp.unregisterReceiver(dummyReceiver) }
    }

    @Test
    fun `verify CrashDiagnosticsStore saves, reads, bounds native trace, and clears crash reports`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.diagnostics.CrashDiagnosticsStore.clear(context, clearedAtMs = 1_000L)
        assertEquals(null, com.example.diagnostics.CrashDiagnosticsStore.loadSavedReport(context))
        assertEquals(null, com.example.diagnostics.CrashDiagnosticsStore.latestCrash.value)

        // 1. Gravação síncrona de exceção Java/Kotlin (commit) e leitura completa
        val rootCause = SecurityException("One of RECEIVER_EXPORTED or RECEIVER_NOT_EXPORTED should be specified")
        val wrapped = RuntimeException("USBMonitor init failed", rootCause)
        val saved = com.example.diagnostics.CrashDiagnosticsStore.recordUncaughtException(
            context = context,
            threadName = "UVC-Thread",
            throwable = wrapped,
            timestampMs = 5_000L
        )
        assertEquals("Exceção Java/Kotlin", saved.crashType)
        assertEquals(true, saved.summary.contains("UVC-Thread"))
        assertEquals(true, saved.summary.contains("SecurityException"))
        assertEquals(true, saved.fullReport.contains("USBMonitor init failed"))
        assertEquals(true, saved.fullReport.contains("RECEIVER_EXPORTED"))

        val reloaded = com.example.diagnostics.CrashDiagnosticsStore.loadSavedReport(context)
        assertNotNull(reloaded)
        assertEquals(saved.summary, reloaded?.summary)
        assertEquals(saved.fullReport, reloaded?.fullReport)
        assertEquals(5_000L, reloaded?.timestampMs)

        // 2. Limpeza remove relatório e impede que timestamps antigos sejam reexibidos
        com.example.diagnostics.CrashDiagnosticsStore.clear(context, clearedAtMs = 6_000L)
        assertEquals(null, com.example.diagnostics.CrashDiagnosticsStore.loadSavedReport(context))
        assertEquals(null, com.example.diagnostics.CrashDiagnosticsStore.latestCrash.value)

        // Crash com timestamp <= last_cleared_timestamp (6_000L) deve ser filtrado por loadSavedReport
        com.example.diagnostics.CrashDiagnosticsStore.saveReportSync(
            context,
            com.example.diagnostics.CrashDiagnosticReport(
                crashType = "Crash Nativo (C/C++ / .so)",
                summary = "Nativo antigo já limpo",
                fullReport = "old native trace",
                timestampMs = 5_500L
            )
        )
        assertEquals(null, com.example.diagnostics.CrashDiagnosticsStore.loadSavedReport(context))

        // Crash com timestamp > last_cleared_timestamp (6_000L) deve ser carregado normalmente
        com.example.diagnostics.CrashDiagnosticsStore.saveReportSync(
            context,
            com.example.diagnostics.CrashDiagnosticReport(
                crashType = "Crash Nativo (C/C++ / .so)",
                summary = "Nativo novo (SIGSEGV)",
                fullReport = "new native trace",
                timestampMs = 7_500L
            )
        )
        val newerReloaded = com.example.diagnostics.CrashDiagnosticsStore.loadSavedReport(context)
        assertNotNull(newerReloaded)
        assertEquals(7_500L, newerReloaded?.timestampMs)
        com.example.diagnostics.CrashDiagnosticsStore.clear(context, clearedAtMs = 8_000L)

        // 3. Leitura limitada de traceInputStream (<= 4 KB e <= 40 linhas) protege inicialização e SharedPreferences
        val hugeTrace = (1..200).joinToString("\n") { idx ->
            "#$idx pc 0000000000042abc /data/app/libUVCCamera.so (uvc_open+128) — extra_padding_payload_for_size_cap"
        }
        val bounded = com.example.diagnostics.CrashDiagnosticsStore.readBoundedTrace(
            hugeTrace.byteInputStream(Charsets.UTF_8)
        )
        assertEquals(true, bounded.isNotBlank())
        assertEquals(true, bounded.toByteArray(Charsets.UTF_8).size <= com.example.diagnostics.CrashDiagnosticsStore.MAX_NATIVE_TRACE_BYTES)
        assertEquals(true, bounded.lines().size <= com.example.diagnostics.CrashDiagnosticsStore.MAX_NATIVE_TRACE_LINES)
    }

    @Test
    fun `verify UvcCameraController guarded callbacks catch Throwable and propagate error to facecamLastError`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val usbDevice = org.robolectric.util.ReflectionHelpers.newInstance(android.hardware.usb.UsbDevice::class.java)
        org.robolectric.util.ReflectionHelpers.setField(usbDevice, "mName", "/dev/bus/usb/001/002")

        val usbManager = context.getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
        org.robolectric.Shadows.shadowOf(usbManager).addOrUpdateUsbDevice(usbDevice, true)

        com.example.service.FloatingOverlayService.clearFacecamLastError()
        val capturedErrors = mutableListOf<String>()

        val throwingHelper = java.lang.reflect.Proxy.newProxyInstance(
            com.herohan.uvcapp.ICameraHelper::class.java.classLoader,
            arrayOf(com.herohan.uvcapp.ICameraHelper::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "openCamera" -> throw UnsatisfiedLinkError("dlopen failed: libUVCCamera.so 16KB page alignment mismatch")
                "getSupportedSizeList" -> throw SecurityException("UVC native query blocked")
                "removeSurface", "stopPreview", "closeCamera", "release", "setStateCallback" -> null
                else -> null
            }
        } as com.herohan.uvcapp.ICameraHelper

        val controller = com.example.camera.UvcCameraController(
            context = context,
            usbDevice = usbDevice,
            desiredResolution = com.example.model.UvcResolutionOption(1280, 720, 30, isMjpeg = true),
            listener = object : com.example.camera.FacecamControllerListener {
                override fun onVideoSizeChanged(width: Int, height: Int, intrinsicRotationDegrees: Int) {}
                override fun onSupportedResolutionsChanged(resolutions: List<com.example.model.UvcResolutionOption>) {}
                override fun onControllerError(message: String) {
                    capturedErrors.add(message)
                    com.example.service.FloatingOverlayService.reportFacecamError(message)
                }
                override fun onUsbDisconnected() {}
            },
            helperFactory = { throwingHelper }
        )

        val callback = controller.createGuardedStateCallback(throwingHelper)

        // Nenhuma exceção (inclusive Error / UnsatisfiedLinkError / SecurityException) deve escapar dos callbacks
        callback.onAttach(usbDevice)
        callback.onDeviceOpen(usbDevice, true)
        assertEquals(1, capturedErrors.size)
        assertEquals(true, capturedErrors.first().contains("UnsatisfiedLinkError"))
        assertEquals(capturedErrors.first(), com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)

        // onCancel também reporta de forma limpa sem lançar exceção
        callback.onCancel(usbDevice)
        assertEquals(2, capturedErrors.size)
        assertEquals(true, capturedErrors.last().contains("cancelado"))

        controller.release()
    }

    @Test
    fun `verify DeX display selector prioritizes activeDisplayId and strictly rejects virtual and private displays`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()

        // 1. Regra pura rejeita displays virtuais/privados (inclusive "DexRecorder") e aceita monitor DeX físico
        assertEquals(
            true,
            com.example.overlay.OverlayDisplayMetrics.isVirtualOrPrivateDisplay(
                displayId = 2,
                flags = android.view.Display.FLAG_PRIVATE,
                state = android.view.Display.STATE_ON,
                name = "DexRecorder"
            )
        )
        assertEquals(
            true,
            com.example.overlay.OverlayDisplayMetrics.isVirtualOrPrivateDisplay(
                displayId = 3,
                flags = 0,
                state = android.view.Display.STATE_ON,
                name = "ScreenRecord Virtual Display"
            )
        )
        assertEquals(
            true,
            com.example.overlay.OverlayDisplayMetrics.isVirtualOrPrivateDisplay(
                displayId = 4,
                flags = 0,
                state = android.view.Display.STATE_ON,
                name = "MediaProjectionCapture"
            )
        )
        assertEquals(
            true,
            com.example.overlay.OverlayDisplayMetrics.isVirtualOrPrivateDisplay(
                displayId = 5,
                flags = android.view.Display.FLAG_PRESENTATION,
                state = android.view.Display.STATE_OFF,
                name = "Samsung HDMI"
            )
        )
        assertEquals(
            false,
            com.example.overlay.OverlayDisplayMetrics.isVirtualOrPrivateDisplay(
                displayId = 6,
                flags = android.view.Display.FLAG_PRESENTATION,
                state = android.view.Display.STATE_ON,
                name = "Samsung DeX Monitor"
            )
        )

        val addedDisplayIds = mutableListOf<Int>()
        try {
            // 2. Cria um VirtualDisplay de gravação ("DexRecorder" + FLAG_PRIVATE)
            val virtualId = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi")
            addedDisplayIds.add(virtualId)
            val virtualDisplay = displayManager.getDisplay(virtualId)!!
            org.robolectric.Shadows.shadowOf(virtualDisplay).apply {
                setName("DexRecorder")
                setFlags(android.view.Display.FLAG_PRIVATE)
                setState(android.view.Display.STATE_ON)
            }

            // Com apenas o VirtualDisplay presente, nenhum monitor DeX deve ser retornado e há fallback seguro
            assertEquals(null, com.example.overlay.OverlayDisplayMetrics.resolveDeXExternalDisplay(context, virtualId))
            assertEquals(false, com.example.overlay.OverlayDisplayMetrics.hasExternalDeXDisplay(context))
            val fallbackResolved = com.example.overlay.OverlayDisplayMetrics.resolveFacecamDisplayContextWithInfo(
                baseContext = context,
                target = com.example.model.FacecamDisplayTarget.DEX_MONITOR,
                preferredActiveDisplayId = virtualId
            )
            assertEquals(android.view.Display.DEFAULT_DISPLAY, fallbackResolved.displayId)
            assertEquals(true, fallbackResolved.fellBackToDefaultDisplay)

            // 3. Adiciona dois monitores externos físicos e valida prioridade de activeDisplayId
            val hdmiId = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi")
            addedDisplayIds.add(hdmiId)
            org.robolectric.Shadows.shadowOf(displayManager.getDisplay(hdmiId)!!).apply {
                setName("HDMI External")
                setFlags(android.view.Display.FLAG_PRESENTATION)
                setState(android.view.Display.STATE_ON)
            }

            val dexId = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi")
            addedDisplayIds.add(dexId)
            org.robolectric.Shadows.shadowOf(displayManager.getDisplay(dexId)!!).apply {
                setName("Samsung DeX Monitor")
                setFlags(android.view.Display.FLAG_PRESENTATION)
                setState(android.view.Display.STATE_ON)
            }

            // Passar o virtualId como preferred não pode enganar o seletor; deve cair no monitor físico válido
            val rejectingVirtual = com.example.overlay.OverlayDisplayMetrics.resolveDeXExternalDisplay(context, virtualId)
            assertNotNull(rejectingVirtual)
            assertEquals(false, rejectingVirtual!!.displayId == virtualId)

            // Passar o dexId real da Activity tem prioridade absoluta (Facecam e Mini Barra)
            val selectedFacecam = com.example.overlay.OverlayDisplayMetrics.resolveDisplayForFacecamTarget(
                baseContext = context,
                target = com.example.model.FacecamDisplayTarget.DEX_MONITOR,
                preferredActiveDisplayId = dexId
            )
            assertEquals(dexId, selectedFacecam?.displayId)

            val miniBarResolved = com.example.overlay.OverlayDisplayMetrics.resolveDexMiniBarDisplayContext(
                baseContext = context,
                preferredActiveDisplayId = dexId,
                preferDeXMonitor = true
            )
            assertEquals(dexId, miniBarResolved.displayId)
            assertEquals(false, miniBarResolved.fellBackToDefaultDisplay)

            // 4. FacecamOverlayView usa dimensões explícitas > 0, FLAG_HARDWARE_ACCELERATED sem FLAG_LAYOUT_NO_LIMITS e clamping no DeX
            val dummyLifecycle = object : androidx.lifecycle.LifecycleOwner {
                private val reg = androidx.lifecycle.LifecycleRegistry(this).apply {
                    currentState = androidx.lifecycle.Lifecycle.State.RESUMED
                }
                override val lifecycle: androidx.lifecycle.Lifecycle get() = reg
            }
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            val dexMetrics = com.example.overlay.OverlayDisplaySnapshot(
                displayId = dexId,
                density = 1.0f,
                scaledDensity = 1.0f,
                widthPixels = 1920,
                heightPixels = 1080
            )
            val fc = com.example.overlay.FacecamOverlayView(
                context = context,
                lifecycleOwner = dummyLifecycle,
                windowManager = wm,
                initialSettings = com.example.model.RecordingSettings(
                    facecamDisplayTarget = com.example.model.FacecamDisplayTarget.DEX_MONITOR,
                    facecamSizePercent = 120
                ),
                onClose = {},
                metricsProvider = { dexMetrics }
            )
            assertEquals(true, fc.layoutParams.width > 0)
            assertEquals(true, fc.layoutParams.height > 0)
            assertEquals(fc.currentWidthPx, fc.layoutParams.width)
            assertEquals(fc.currentHeightPx, fc.layoutParams.height)
            assertEquals(fc.currentWidthPx, fc.textureView.layoutParams.width)
            assertEquals(fc.currentHeightPx, fc.textureView.layoutParams.height)
            assertEquals(
                true,
                (fc.layoutParams.flags and android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED) != 0
            )
            assertEquals(
                true,
                (fc.layoutParams.flags and android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS) == 0
            )

            // Força posição fora dos limites e verifica clamping estrito nos limites do display 1920x1080
            fc.layoutParams.x = 5000
            fc.layoutParams.y = -400
            fc.clampPositionToScreen()
            assertEquals(true, fc.layoutParams.x in 0..(1920 - fc.currentWidthPx))
            assertEquals(true, fc.layoutParams.y in 0..(1080 - fc.currentHeightPx))
            fc.release()
        } finally {
            addedDisplayIds.forEach { id ->
                runCatching { org.robolectric.shadows.ShadowDisplayManager.removeDisplay(id) }
            }
            com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()
        }
    }

    @Test
    fun `verify Facecam attach failure on DeX display is caught without crash, sets facecamLastError, and falls back safely`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val displayManager = app.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)

        val dexId = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi")
        org.robolectric.Shadows.shadowOf(displayManager.getDisplay(dexId)!!).apply {
            setName("Samsung DeX Monitor")
            setFlags(android.view.Display.FLAG_PRESENTATION)
            setState(android.view.Display.STATE_ON)
        }

        val controller = org.robolectric.Robolectric.buildService(com.example.service.FloatingOverlayService::class.java)
        val service = controller.create().get()
        try {
            val dexSettings = com.example.model.RecordingSettings(
                facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
                facecamDisplayTarget = com.example.model.FacecamDisplayTarget.DEX_MONITOR
            )
            ScreenRecordingService.currentSettings = dexSettings
            com.example.model.SettingsPreferences.save(app, dexSettings)

            // Caso A: Falha ao anexar no display DeX (BadTokenException) -> capturada, facecamLastError preenchido e fallback no display 0
            val attemptedDisplayIds = mutableListOf<Int>()
            service.facecamAttachOverride = { _, _, _, _, resolvedDisplayId ->
                attemptedDisplayIds.add(resolvedDisplayId)
                if (resolvedDisplayId == dexId) {
                    Result.failure(android.view.WindowManager.BadTokenException("Unable to add window on display $dexId"))
                } else {
                    Result.success(Unit)
                }
            }
            com.example.service.FloatingOverlayService.clearFacecamLastError()

            val intent = android.content.Intent(app, com.example.service.FloatingOverlayService::class.java).apply {
                action = com.example.service.FloatingOverlayService.ACTION_TOGGLE_FACECAM
                putExtra(com.example.service.FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, dexId)
            }
            service.onStartCommand(intent, 0, 1)

            assertEquals(listOf(dexId, android.view.Display.DEFAULT_DISPLAY), attemptedDisplayIds)
            val fallbackError = com.example.service.FloatingOverlayService.facecamLastErrorFlow.value
            assertNotNull(fallbackError)
            assertEquals(true, fallbackError!!.contains("Monitor DeX"))
            assertEquals(true, fallbackError.contains("BadTokenException"))
            assertEquals(true, fallbackError.contains("tela do celular"))

            // Caso B: Falha também no fallback -> nenhuma exceção escapa, erro técnico preservado em facecamLastError e overlay permanece inativo
            attemptedDisplayIds.clear()
            service.facecamAttachOverride = { _, _, _, _, resolvedDisplayId ->
                attemptedDisplayIds.add(resolvedDisplayId)
                Result.failure(IllegalStateException("Display surface unavailable on $resolvedDisplayId"))
            }
            com.example.service.FloatingOverlayService.clearFacecamLastError()
            service.onStartCommand(intent, 0, 2)

            assertEquals(listOf(dexId, android.view.Display.DEFAULT_DISPLAY), attemptedDisplayIds)
            val totalFailError = com.example.service.FloatingOverlayService.facecamLastErrorFlow.value
            assertNotNull(totalFailError)
            assertEquals(true, totalFailError!!.contains("IllegalStateException"))
            assertEquals(true, totalFailError.contains("Display surface unavailable"))
            assertEquals(false, com.example.service.FloatingOverlayService.facecamActiveFlow.value)
        } finally {
            service.facecamAttachOverride = null
            runCatching { service.onDestroy() }
            runCatching { org.robolectric.shadows.ShadowDisplayManager.removeDisplay(dexId) }
            com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()
            com.example.service.FloatingOverlayService.clearFacecamLastError()
        }
    }

    @Test
    fun `verify CrashDiagnosticsStore preserves detailed Java stack trace against generic REASON_CRASH within 15s while capturing REASON_CRASH_NATIVE`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.diagnostics.CrashDiagnosticsStore.clear(context, clearedAtMs = 1_000L)

        // 1. Grava um stack trace Java/Kotlin detalhado no instante T = 100_000 ms
        val javaCrash = com.example.diagnostics.CrashDiagnosticsStore.recordUncaughtException(
            context = context,
            threadName = "main",
            throwable = android.view.WindowManager.BadTokenException("Unable to add window on secondary DeX display"),
            timestampMs = 100_000L
        )
        assertEquals(true, com.example.diagnostics.CrashDiagnosticsStore.hasDetailedJavaStackTrace(javaCrash))

        // 2. Regras de deduplicação (janela de 15s para REASON_CRASH genérico; REASON_CRASH_NATIVE sempre aceito)
        assertEquals(
            false,
            com.example.diagnostics.CrashDiagnosticsStore.shouldAcceptProcessExitReason(
                exitReason = android.app.ApplicationExitInfo.REASON_CRASH,
                exitTimestampMs = 100_250L,
                lastClearedTs = 1_000L,
                currentSaved = javaCrash
            )
        )
        assertEquals(
            false,
            com.example.diagnostics.CrashDiagnosticsStore.shouldAcceptProcessExitReason(
                exitReason = android.app.ApplicationExitInfo.REASON_CRASH,
                exitTimestampMs = 115_000L,
                lastClearedTs = 1_000L,
                currentSaved = javaCrash
            )
        )
        assertEquals(
            true,
            com.example.diagnostics.CrashDiagnosticsStore.shouldAcceptProcessExitReason(
                exitReason = android.app.ApplicationExitInfo.REASON_CRASH,
                exitTimestampMs = 116_000L,
                lastClearedTs = 1_000L,
                currentSaved = javaCrash
            )
        )
        assertEquals(
            true,
            com.example.diagnostics.CrashDiagnosticsStore.shouldAcceptProcessExitReason(
                exitReason = android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                exitTimestampMs = 100_250L,
                lastClearedTs = 1_000L,
                currentSaved = javaCrash
            )
        )

        // 3. Fluxo end-to-end com ActivityManager.getHistoricalProcessExitReasons no Android 14/15:
        // REASON_CRASH genérico registrado 300ms depois NÃO sobrescreve o stack trace Java detalhado
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val shadowAm = org.robolectric.Shadows.shadowOf(am)
        val genericExit = org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(context.packageName)
            .setReason(android.app.ApplicationExitInfo.REASON_CRASH)
            .setStatus(0)
            .setTimestamp(100_300L)
            .setDescription("crash")
            .build()
        shadowAm.addApplicationExitInfo(genericExit)

        val afterGenericRefresh = com.example.diagnostics.CrashDiagnosticsStore.refreshFromDiskAndSystem(context)
        assertNotNull(afterGenericRefresh)
        assertEquals(com.example.diagnostics.CrashDiagnosticsStore.JAVA_CRASH_TYPE, afterGenericRefresh!!.crashType)
        assertEquals(true, afterGenericRefresh.fullReport.contains("BadTokenException"))
        assertEquals(true, afterGenericRefresh.fullReport.contains("Stack Trace"))

        // 4. Um REASON_CRASH_NATIVE posterior (C/C++ .so) continua sendo capturado normalmente
        val nativeExit = org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(context.packageName)
            .setReason(android.app.ApplicationExitInfo.REASON_CRASH_NATIVE)
            .setStatus(11)
            .setTimestamp(105_000L)
            .setDescription("SIGSEGV in libUVCCamera.so")
            .build()
        shadowAm.addApplicationExitInfo(nativeExit)

        val afterNativeRefresh = com.example.diagnostics.CrashDiagnosticsStore.refreshFromDiskAndSystem(context)
        assertNotNull(afterNativeRefresh)
        assertEquals(com.example.diagnostics.CrashDiagnosticsStore.NATIVE_CRASH_TYPE, afterNativeRefresh!!.crashType)
        assertEquals(true, afterNativeRefresh.summary.contains("REASON_CRASH_NATIVE"))
        assertEquals(true, afterNativeRefresh.fullReport.contains("SIGSEGV in libUVCCamera.so"))

        com.example.diagnostics.CrashDiagnosticsStore.clear(context, clearedAtMs = 200_000L)
    }

    @Test
    fun `verify Facecam launch without recording uses normal startService, declares FGS types in Manifest, and keeps overlay active if optional FGS fails`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        com.example.service.FloatingOverlayService.clearFacecamLastError()
        com.example.service.FloatingOverlayService.clearFacecamNotice()

        // 1. Confere no AndroidManifest que FloatingOverlayService declara explicitamente camera|connectedDevice|shortService
        val serviceInfo = app.packageManager.getServiceInfo(
            android.content.ComponentName(app, com.example.service.FloatingOverlayService::class.java),
            0
        )
        val fgTypes = serviceInfo.foregroundServiceType
        assertEquals(
            true,
            (fgTypes and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA) != 0
        )
        assertEquals(
            true,
            (fgTypes and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) != 0
        )
        assertEquals(
            true,
            (fgTypes and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) != 0
        )

        // 2. MainViewModel abre Facecam SEM gravação usando startService() normal (EXTRA_STARTED_AS_FOREGROUND=false)
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        shadowApp.clearStartedServices()
        val vm = com.example.viewmodel.MainViewModel(app)
        vm.openFacecamOverlay(app)

        val startedIntent = shadowApp.nextStartedService
        assertNotNull(startedIntent)
        assertEquals(com.example.service.FloatingOverlayService.ACTION_OPEN_FACECAM, startedIntent.action)
        assertEquals(
            false,
            startedIntent.getBooleanExtra(
                com.example.service.FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND,
                true
            )
        )

        // 3. Executa onStartCommand sem gravação ativa simulando recusa da promoção opcional de foreground:
        // deve registrar o aviso técnico em facecamLastError/facecamNotice SEM encerrar o overlay nem dar crash
        val serviceController = org.robolectric.Robolectric.buildService(com.example.service.FloatingOverlayService::class.java)
        val service = serviceController.create().get()
        try {
            val phoneSettings = com.example.model.RecordingSettings(
                facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
                facecamDisplayTarget = com.example.model.FacecamDisplayTarget.PHONE_SCREEN
            )
            ScreenRecordingService.currentSettings = phoneSettings
            com.example.model.SettingsPreferences.save(app, phoneSettings)

            val fgsRejectMsg = "Serviço de câmera em primeiro plano recusado pelo sistema (ForegroundServiceStartNotAllowedException)."
            service.foregroundPromotionOverride = { _, _, requireImmediate ->
                assertEquals(false, requireImmediate)
                com.example.service.FloatingOverlayService.ForegroundPromotionOutcome(
                    promotedAsCamera = false,
                    usedEmergencyFallback = false,
                    errorMessage = fgsRejectMsg
                )
            }
            var attachedDisplays = 0
            service.facecamAttachOverride = { _, _, _, _, _ ->
                attachedDisplays++
                Result.success(Unit)
            }

            service.onStartCommand(startedIntent, 0, 1)

            // Overlay foi anexado sem crash e aviso opcional de FGS permanece registrado sem derrubar a Webcam
            assertEquals(1, attachedDisplays)
            assertEquals(fgsRejectMsg, com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)
            assertEquals(fgsRejectMsg, com.example.service.FloatingOverlayService.facecamNoticeFlow.value)
        } finally {
            service.foregroundPromotionOverride = null
            service.facecamAttachOverride = null
            runCatching { service.onDestroy() }
            com.example.service.FloatingOverlayService.clearFacecamLastError()
            com.example.service.FloatingOverlayService.clearFacecamNotice()
        }
    }

    @Test
    fun `verify Overlay quick controls sync live to MainViewModel and never overlap or clip at 60 percent, 1 to 1, or Circle`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val initial = com.example.model.RecordingSettings(
            facecamShape = com.example.model.FacecamShape.RECTANGLE_16_9,
            facecamRotationDegrees = 0,
            facecamSizePercent = 120
        )
        ScreenRecordingService.currentSettings = initial
        com.example.model.SettingsPreferences.save(app, initial)

        val vm = com.example.viewmodel.MainViewModel(app)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(com.example.model.FacecamShape.RECTANGLE_16_9, vm.settings.value.facecamShape)
        assertEquals(0, vm.settings.value.facecamRotationDegrees)
        assertEquals(120, vm.settings.value.facecamSizePercent)

        val dummyLifecycle = object : androidx.lifecycle.LifecycleOwner {
            private val reg = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = reg
        }
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val dexMetrics = com.example.overlay.OverlayDisplaySnapshot(
            displayId = 2,
            density = 1.0f,
            scaledDensity = 1.0f,
            widthPixels = 1920,
            heightPixels = 1080
        )

        val fc = com.example.overlay.FacecamOverlayView(
            context = app,
            lifecycleOwner = dummyLifecycle,
            windowManager = wm,
            initialSettings = initial,
            onClose = {},
            onShapeQuickCycled = { newShape ->
                val updated = ScreenRecordingService.currentSettings.copy(facecamShape = newShape)
                ScreenRecordingService.currentSettings = updated
                com.example.service.FloatingOverlayService.emitFacecamSettingsSync(updated)
            },
            onRotationQuickCycled = { newRot ->
                val updated = ScreenRecordingService.currentSettings.copy(facecamRotationDegrees = newRot)
                ScreenRecordingService.currentSettings = updated
                com.example.service.FloatingOverlayService.emitFacecamSettingsSync(updated)
            },
            onSizePercentLiveChanged = { liveSize ->
                val updated = ScreenRecordingService.currentSettings.copy(facecamSizePercent = liveSize)
                ScreenRecordingService.currentSettings = updated
                com.example.service.FloatingOverlayService.emitFacecamSettingsSync(updated)
            },
            onSizePercentQuickChanged = { finalSize ->
                val updated = ScreenRecordingService.currentSettings.copy(facecamSizePercent = finalSize)
                ScreenRecordingService.currentSettings = updated
                com.example.service.FloatingOverlayService.emitFacecamSettingsSync(updated)
            },
            metricsProvider = { dexMetrics }
        )

        try {
            // 1. Controles rápidos em 40dp no tamanho padrão DeX (120% 16:9) e montados fora do clipToOutline circular
            assertEquals(fc, fc.quickControlsBar.parent)
            assertEquals(fc, fc.cornerResizeHandle.parent)
            assertEquals(40, fc.currentQuickButtonSizePx)
            assertEquals(40, fc.currentResizeHandleSizePx)

            // 2. Clique em Formato e Girar 90° sincroniza imediatamente Overlay -> MainViewModel
            assertEquals(4, fc.quickControlsBar.childCount)
            fc.btnQuickShape.performClick() // RECTANGLE_16_9 -> SQUARE_1_1
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(com.example.model.FacecamShape.SQUARE_1_1, vm.settings.value.facecamShape)

            fc.btnQuickRotate.performClick() // 0 -> 90
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(90, vm.settings.value.facecamRotationDegrees)

            // 3. Arraste ao vivo na alça de redimensionamento atualiza MainViewModel antes mesmo de soltar
            val livePercent = fc.applyResizeDragDeltaPx(startWidthPx = fc.currentWidthPx, dxPx = 60f, dyPx = 0f)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(livePercent, vm.settings.value.facecamSizePercent)
            assertEquals(true, livePercent > 120)

            // Mesmo voltando no Painel e reaplicando o mesmo valor via Overlay, SharedFlow não descarta a emissão
            vm.updateSettings { it.copy(facecamSizePercent = 100) }
            val reappliedPercent = fc.applyResizeDragDeltaPx(startWidthPx = fc.currentWidthPx, dxPx = -40f, dyPx = 0f)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(reappliedPercent, vm.settings.value.facecamSizePercent)

            // 4. Cuidado #2: No tamanho mínimo (60%) em 1:1, Círculo e 16:9, barra rápida e alça
            // nunca se sobrepõem e nunca são cortadas para fora da janela da Facecam
            fc.quickControlsBar.visibility = android.view.View.VISIBLE
            fc.cornerResizeHandle.visibility = android.view.View.VISIBLE
            val minShapes = listOf(
                com.example.model.FacecamShape.SQUARE_1_1,
                com.example.model.FacecamShape.CIRCLE,
                com.example.model.FacecamShape.RECTANGLE_16_9
            )
            for (shape in minShapes) {
                fc.applyConfig(
                    initial.copy(
                        facecamShape = shape,
                        facecamSizePercent = com.example.model.SettingsPreferences.MIN_FACECAM_SIZE_PERCENT
                    )
                )
                val wSpec = android.view.View.MeasureSpec.makeMeasureSpec(
                    fc.currentWidthPx,
                    android.view.View.MeasureSpec.EXACTLY
                )
                val hSpec = android.view.View.MeasureSpec.makeMeasureSpec(
                    fc.currentHeightPx,
                    android.view.View.MeasureSpec.EXACTLY
                )
                fc.measure(wSpec, hSpec)
                fc.layout(0, 0, fc.currentWidthPx, fc.currentHeightPx)

                val barRect = android.graphics.Rect(
                    fc.quickControlsBar.left,
                    fc.quickControlsBar.top,
                    fc.quickControlsBar.right,
                    fc.quickControlsBar.bottom
                )
                val handleRect = android.graphics.Rect(
                    fc.cornerResizeHandle.left,
                    fc.cornerResizeHandle.top,
                    fc.cornerResizeHandle.right,
                    fc.cornerResizeHandle.bottom
                )

                assertEquals("Bar left clipped for $shape", true, barRect.left >= 0)
                assertEquals("Bar top clipped for $shape", true, barRect.top >= 0)
                assertEquals("Bar right clipped for $shape", true, barRect.right <= fc.currentWidthPx)
                assertEquals("Bar bottom clipped for $shape", true, barRect.bottom <= fc.currentHeightPx)

                assertEquals("Handle left clipped for $shape", true, handleRect.left >= 0)
                assertEquals("Handle top clipped for $shape", true, handleRect.top >= 0)
                assertEquals("Handle right clipped for $shape", true, handleRect.right <= fc.currentWidthPx)
                assertEquals("Handle bottom clipped for $shape", true, handleRect.bottom <= fc.currentHeightPx)

                assertEquals(
                    "Bar and corner resize handle must NOT overlap at 60% for $shape (bar=$barRect, handle=$handleRect)",
                    false,
                    android.graphics.Rect.intersects(barRect, handleRect)
                )
            }
        } finally {
            fc.release()
        }
    }

    @Test
    fun `verify RecordingPauseSyncCoordinator blocks all video and audio during pause, enforces IDR barrier fallback, and handles stop-while-paused cleanly`() {
        var fakeClockMs = 1_000L
        val coordinator = com.example.video.RecordingPauseSyncCoordinator(
            targetFps = 60,
            sampleRate = 48_000,
            resumeKeyframeFallbackMaxFrames = 30,
            resumeKeyframeFallbackTimeoutMs = 1_500L,
            resumeAudioFadeInMs = 15,
            elapsedRealtimeMsProvider = { fakeClockMs }
        )

        // 1. Gravação inicial ativa (frame 0 IDR + 1 bloco de áudio)
        val firstVideo = coordinator.onVideoFrameAvailable(rawVideoPtsUs = 5_000_000L, isKeyFrame = true)
        assertEquals(true, firstVideo is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write)
        assertEquals(0L, (firstVideo as com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write).adjustedPtsUs)

        val firstAudioIn = coordinator.prepareAudioInputChunk(stereoFrames = 1024)
        assertNotNull(firstAudioIn)
        assertEquals(0L, firstAudioIn!!.presentationTimeUs)
        assertEquals(0L, coordinator.acceptAudioOutputForMuxer(firstAudioIn.presentationTimeUs))

        // 2. Durante isPaused == true: ZERO vídeo e ZERO áudio são aceitos para o muxer
        coordinator.pause()
        assertEquals(true, coordinator.isPaused)
        assertEquals(false, coordinator.isAudioCaptureWritable)

        var videoWrittenWhilePaused = 0
        var audioInputAcceptedWhilePaused = 0
        var audioOutputAcceptedWhilePaused = 0
        for (i in 1..60) {
            val rawPts = 5_000_000L + (i * 16_666L)
            val vDecision = coordinator.onVideoFrameAvailable(rawPts, isKeyFrame = (i % 10 == 0))
            if (vDecision is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write) {
                videoWrittenWhilePaused++
            }
            if (coordinator.prepareAudioInputChunk(1024) != null) {
                audioInputAcceptedWhilePaused++
            }
            if (coordinator.acceptAudioOutputForMuxer(i * 21_333L) != null) {
                audioOutputAcceptedWhilePaused++
            }
        }
        assertEquals(0, videoWrittenWhilePaused)
        assertEquals(0, audioInputAcceptedWhilePaused)
        assertEquals(0, audioOutputAcceptedWhilePaused)

        // 3. Ao retomar: barreira IDR bloqueia 29 non-keyframes e áudio; no 30º frame libera por fallback de segurança
        coordinator.resume()
        assertEquals(false, coordinator.isPaused)
        assertEquals(true, coordinator.awaitingResumeKeyframe)
        assertEquals(false, coordinator.isAudioCaptureWritable)

        for (i in 1..29) {
            val decision = coordinator.onVideoFrameAvailable(15_000_000L + (i * 16_666L), isKeyFrame = false)
            assertEquals(com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Drop, decision)
            assertEquals(null, coordinator.prepareAudioInputChunk(1024))
            assertEquals(null, coordinator.acceptAudioOutputForMuxer(100_000L))
        }
        val fallback30 = coordinator.onVideoFrameAvailable(15_500_000L, isKeyFrame = false)
        assertEquals(true, fallback30 is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write)
        val fallbackWrite = fallback30 as com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write
        assertEquals(true, fallbackWrite.releasedResumeBarrier)
        assertEquals(true, fallbackWrite.usedFallbackWithoutKeyframe)
        assertEquals(false, coordinator.awaitingResumeKeyframe)
        assertEquals(true, coordinator.isAudioCaptureWritable)

        // 4. Fallback por timeout (1,5s) caso cheguem poucos frames sem keyframe
        coordinator.pause()
        fakeClockMs += 5_000L
        coordinator.resume()
        assertEquals(
            com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Drop,
            coordinator.onVideoFrameAvailable(21_000_000L, isKeyFrame = false)
        )
        fakeClockMs += 1_500L
        val timedOutRelease = coordinator.onVideoFrameAvailable(22_500_000L, isKeyFrame = false)
        assertEquals(true, timedOutRelease is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write)
        assertEquals(true, (timedOutRelease as com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write).usedFallbackWithoutKeyframe)

        // 5. Cuidado #1: Parar gravação diretamente durante a pausa sai de imediato da pausa/barreira
        // e impede que qualquer áudio ou vídeo residual seja escrito no MediaMuxer no EOS
        coordinator.pause()
        coordinator.markStopping()
        assertEquals(true, coordinator.isStopping)
        assertEquals(false, coordinator.isPaused)
        assertEquals(false, coordinator.awaitingResumeKeyframe)
        assertEquals(true, coordinator.wasStoppedWhilePausedOrBlocked)
        assertEquals(false, coordinator.isAudioCaptureWritable)
        assertEquals(
            com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Drop,
            coordinator.onVideoFrameAvailable(30_000_000L, isKeyFrame = true)
        )
        assertEquals(null, coordinator.prepareAudioInputChunk(1024))
        assertEquals(
            null,
            coordinator.acceptAudioOutputForMuxer(
                codecOutputPtsUs = coordinator.nextAudioEosPtsUs(),
                discardOutputs = false,
                allowDuringStopEos = true
            )
        )
    }

    @Test
    fun `verify RecordingPauseSyncCoordinator removes 40s freeze across 3 pauses, re-anchors audio under 20ms drift, discards residual AAC, and applies 15ms fade-in`() {
        val fpsList = listOf(60, 120)
        for (targetFps in fpsList) {
            var fakeClockMs = 0L
            val coordinator = com.example.video.RecordingPauseSyncCoordinator(
                targetFps = targetFps,
                sampleRate = 48_000,
                elapsedRealtimeMsProvider = { fakeClockMs }
            )
            val frameDurationUs = 1_000_000L / targetFps
            val writtenVideoPts = mutableListOf<Long>()
            val writtenAudioPts = mutableListOf<Long>()

            var rawClockUs = 100_000_000L
            val audioChunkFrames = 1024 // ~21.333ms por chunk em 48kHz

            fun recordActiveSegment(durationSeconds: Int) {
                val totalVideoFrames = durationSeconds * targetFps
                for (f in 0 until totalVideoFrames) {
                    val isKey = (f % targetFps == 0)
                    val decision = coordinator.onVideoFrameAvailable(rawClockUs, isKeyFrame = isKey)
                    if (decision is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write) {
                        writtenVideoPts.add(decision.adjustedPtsUs)
                    }
                    rawClockUs += frameDurationUs
                    fakeClockMs += (frameDurationUs / 1000L).coerceAtLeast(1L)
                }

                val totalAudioChunks = ((durationSeconds * 48_000L) / audioChunkFrames).toInt()
                for (c in 0 until totalAudioChunks) {
                    val token = coordinator.prepareAudioInputChunk(audioChunkFrames)
                    assertNotNull(token)
                    val outPts = coordinator.acceptAudioOutputForMuxer(token!!.presentationTimeUs)
                    assertNotNull(outPts)
                    writtenAudioPts.add(outPts!!)
                }
            }

            // Segmento 1 inicial: 5s ativos
            recordActiveSegment(durationSeconds = 5)
            assertEquals(true, writtenVideoPts.isNotEmpty())
            assertEquals(true, writtenAudioPts.isNotEmpty())

            // 3 ciclos seguidos de pausa/retomada: 40s (pausa longa), 15s e 25s
            val pauseDurationsSec = listOf(40L, 15L, 25L)
            for (pauseSec in pauseDurationsSec) {
                val lastVideoPtsBeforePause = writtenVideoPts.last()
                val lastAudioPtsBeforePause = writtenAudioPts.last()

                coordinator.pause()
                val pauseSteps = 20
                val pauseStepUs = (pauseSec * 1_000_000L) / pauseSteps
                for (s in 1..pauseSteps) {
                    rawClockUs += pauseStepUs
                    fakeClockMs += (pauseStepUs / 1000L)
                    // Durante a pausa, nenhum pacote pode passar
                    assertEquals(
                        com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Drop,
                        coordinator.onVideoFrameAvailable(rawClockUs, isKeyFrame = true)
                    )
                    assertEquals(null, coordinator.prepareAudioInputChunk(audioChunkFrames))
                }

                // Retoma gravação: 2 P-frames antes do IDR devem ser descartados
                coordinator.resume()
                for (dropIdx in 0 until 2) {
                    rawClockUs += frameDurationUs
                    assertEquals(
                        com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Drop,
                        coordinator.onVideoFrameAvailable(rawClockUs, isKeyFrame = false)
                    )
                    assertEquals(null, coordinator.prepareAudioInputChunk(audioChunkFrames))
                }

                // Chega o primeiro Keyframe (IDR) pós-retomada
                rawClockUs += frameDurationUs
                val resumeDecision = coordinator.onVideoFrameAvailable(rawClockUs, isKeyFrame = true)
                assertEquals(true, resumeDecision is com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write)
                val resumeVideoPts = (resumeDecision as com.example.video.RecordingPauseSyncCoordinator.VideoFrameDecision.Write).adjustedPtsUs
                writtenVideoPts.add(resumeVideoPts)

                // Continuidade imediata de 1 intervalo nominal de frame (ZERO lacuna de 40s / ZERO imagem congelada)
                assertEquals(lastVideoPtsBeforePause + frameDurationUs, resumeVideoPts)

                // Cuidado #2: Pacote AAC residual do segmento anterior (PTS < audioSegmentBasePtsUs) é descartado
                assertEquals(
                    null,
                    coordinator.acceptAudioOutputForMuxer(codecOutputPtsUs = (lastAudioPtsBeforePause - 10_000L).coerceAtLeast(0L))
                )
                assertEquals(
                    null,
                    coordinator.acceptAudioOutputForMuxer(codecOutputPtsUs = resumeVideoPts - 1L)
                )

                // Primeiro pacote de áudio pós-retomada nasce reancorado exatamente no keyframe de vídeo + fade-in armado
                val firstResumedAudioToken = coordinator.prepareAudioInputChunk(audioChunkFrames)
                assertNotNull(firstResumedAudioToken)
                assertNotNull(firstResumedAudioToken!!.fadeInSlice)
                assertEquals(0, firstResumedAudioToken.fadeInSlice!!.startFrameIndex)
                assertEquals(720, firstResumedAudioToken.fadeInSlice!!.totalFadeFrames)

                val firstResumedAudioOutPts = coordinator.acceptAudioOutputForMuxer(firstResumedAudioToken.presentationTimeUs)
                assertNotNull(firstResumedAudioOutPts)
                writtenAudioPts.add(firstResumedAudioOutPts!!)

                // Deriva A/V no ponto de retomada < 20ms (exatamente 0 us quando áudio não ultrapassou o último vídeo)
                val avDriftUs = kotlin.math.abs(firstResumedAudioOutPts - resumeVideoPts)
                assertEquals(
                    "Deriva A/V excessiva após pausa de ${pauseSec}s em ${targetFps}fps: ${avDriftUs}us",
                    true,
                    avDriftUs < 20_000L
                )

                // Continua gravando mais 2 segundos ativos após cada retomada
                rawClockUs += frameDurationUs
                recordActiveSegment(durationSeconds = 2)
            }

            // Valida monotonicidade estrita (pts[i] > pts[i-1]) em TODA a faixa de vídeo e TODA a faixa de áudio
            for (i in 1 until writtenVideoPts.size) {
                assertEquals(
                    "Vídeo não monotônico no índice $i (${writtenVideoPts[i - 1]} -> ${writtenVideoPts[i]})",
                    true,
                    writtenVideoPts[i] > writtenVideoPts[i - 1]
                )
            }
            for (i in 1 until writtenAudioPts.size) {
                assertEquals(
                    "Áudio não monotônico no índice $i (${writtenAudioPts[i - 1]} -> ${writtenAudioPts[i]})",
                    true,
                    writtenAudioPts[i] > writtenAudioPts[i - 1]
                )
            }
        }

        // Valida rampa linear de fade-in de 15ms (720 frames estéreo) em ShortArray (Mixer/Mic) e ByteBuffer direto (Interno)
        val totalFadeFrames = 720
        val pcmShorts = ShortArray(1024 * 2) { 10_000 }
        val consumedShorts = com.example.video.RecordingPauseSyncCoordinator.applyStereoFadeInToShorts(
            shorts = pcmShorts,
            shortCount = pcmShorts.size,
            startFadeFrameIndex = 0,
            totalFadeFrames = totalFadeFrames
        )
        assertEquals(totalFadeFrames, consumedShorts)
        assertEquals(0.toShort(), pcmShorts[0]) // frame 0 -> ganho 0.0
        assertEquals(0.toShort(), pcmShorts[1])
        assertEquals(5_000.toShort(), pcmShorts[360 * 2]) // metade do fade -> ganho 0.5
        assertEquals(10_000.toShort(), pcmShorts[720 * 2]) // após 15ms -> 100% intacto

        val directBuf = java.nio.ByteBuffer.allocateDirect(1024 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 1024 * 2) {
            directBuf.putShort(i * 2, 10_000)
        }
        val consumedDirect = com.example.video.RecordingPauseSyncCoordinator.applyStereoFadeInToDirectBuffer(
            buffer = directBuf,
            bytesRead = 1024 * 4,
            startFadeFrameIndex = 0,
            totalFadeFrames = totalFadeFrames
        )
        assertEquals(totalFadeFrames, consumedDirect)
        assertEquals(0.toShort(), directBuf.getShort(0))
        assertEquals(5_000.toShort(), directBuf.getShort(360 * 4))
        assertEquals(10_000.toShort(), directBuf.getShort(720 * 4))
    }

    @Test
    fun `verify cold start Facecam on DEX_MONITOR without ScreenRecordingService stays alive, propagates displayId via ContextWrapper, attaches with positive dimensions, and keeps Lifecycle RESUMED`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val displayManager = app.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager

        // 1. Garante cenário estritamente frio: nenhuma gravação iniciada, Bola Flutuante desligada e cache DeX zerado
        assertEquals(com.example.model.RecordingStatus.Idle, ScreenRecordingService.recordingStatus.value)
        com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()
        assertEquals(null, com.example.overlay.OverlayDisplayMetrics.getLastKnownExternalDisplayId())
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        com.example.service.FloatingOverlayService.clearFacecamLastError()
        com.example.service.FloatingOverlayService.clearFacecamNotice()

        val coldSettings = com.example.model.RecordingSettings(
            showFloatingBall = false,
            facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
            facecamDisplayTarget = com.example.model.FacecamDisplayTarget.DEX_MONITOR,
            facecamSizePercent = 120
        )
        ScreenRecordingService.currentSettings = coldSettings
        com.example.model.SettingsPreferences.save(app, coldSettings)

        val addedDisplayIds = mutableListOf<Int>()
        var service: com.example.service.FloatingOverlayService? = null
        try {
            // 2. Cria Monitor Samsung DeX físico (FLAG_PRESENTATION, STATE_ON)
            val dexDisplayId = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi")
            addedDisplayIds.add(dexDisplayId)
            val dexDisplay = displayManager.getDisplay(dexDisplayId)!!
            org.robolectric.Shadows.shadowOf(dexDisplay).apply {
                setName("Samsung DeX Monitor")
                setFlags(android.view.Display.FLAG_PRESENTATION)
                setState(android.view.Display.STATE_ON)
            }

            // 3. Simula clique vindo de dentro de ModalBottomSheet/Dialog (ContextWrapper aninhado sobre DisplayContext do DeX)
            val dexDisplayContext = app.createDisplayContext(dexDisplay)
            val wrappedModalContext = android.view.ContextThemeWrapper(
                android.content.ContextWrapper(dexDisplayContext),
                android.R.style.Theme_DeviceDefault
            )
            val resolvedClickDisplayId = com.example.overlay.OverlayDisplayMetrics.getActiveDisplayId(wrappedModalContext)
            assertEquals(dexDisplayId, resolvedClickDisplayId)
            assertEquals(dexDisplayId, com.example.overlay.OverlayDisplayMetrics.getLastKnownExternalDisplayId())

            // Valida unwrapActivity() seguro com cadeia de ContextWrapper
            val activityController = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).create()
            val activity = activityController.get()
            val wrappedActivityContext = android.view.ContextThemeWrapper(
                android.content.ContextWrapper(activity),
                android.R.style.Theme_DeviceDefault
            )
            assertEquals(activity, com.example.overlay.OverlayDisplayMetrics.unwrapActivity(wrappedActivityContext))
            activityController.destroy()

            // Limpa o cache novamente para provar que o EXTRA_TARGET_DISPLAY_ID propagado pela UI resolve tudo sozinho na partida a frio
            com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()

            // 4. MainViewModel dispara abertura da Facecam (sem gravação) propagando o displayId do DeX
            val shadowApp = org.robolectric.Shadows.shadowOf(app)
            shadowApp.clearStartedServices()
            val vm = com.example.viewmodel.MainViewModel(app)
            vm.toggleFacecamOverlay(wrappedModalContext)

            val startedIntent = shadowApp.nextStartedService
            assertNotNull(startedIntent)
            assertEquals(com.example.service.FloatingOverlayService.ACTION_TOGGLE_FACECAM, startedIntent.action)
            assertEquals(
                dexDisplayId,
                startedIntent.getIntExtra(com.example.service.FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, -1)
            )
            assertEquals(
                false,
                startedIntent.getBooleanExtra(com.example.service.FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND, true)
            )

            // 5. Partida a frio do FloatingOverlayService: onCreate() com RecordingStatus.Idle NÃO pode chamar stopSelf()!
            val serviceController = org.robolectric.Robolectric.buildService(com.example.service.FloatingOverlayService::class.java)
            service = serviceController.create().get()
            val shadowService = org.robolectric.Shadows.shadowOf(service)
            assertEquals(false, shadowService.isStoppedBySelf)
            assertEquals(0, service.stopSelfCallCount)
            assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, service.lifecycle.currentState)

            // Promoção opcional de câmera FGS bem-sucedida com Activity em primeiro plano
            service.foregroundPromotionOverride = { isUsb, _, requireImmediate ->
                assertEquals(false, isUsb)
                assertEquals(false, requireImmediate)
                com.example.service.FloatingOverlayService.ForegroundPromotionOutcome(
                    promotedAsCamera = true,
                    usedEmergencyFallback = false
                )
            }

            // 6. Executa onStartCommand REAL (sem facecamAttachOverride) anexando FacecamOverlayView no WindowManager do DeX
            service.onStartCommand(startedIntent, 0, 1)

            assertEquals(false, shadowService.isStoppedBySelf)
            assertEquals(0, service.stopSelfCallCount)
            assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, service.lifecycle.currentState)
            assertEquals(true, com.example.service.FloatingOverlayService.isFacecamActive)
            assertEquals(true, com.example.service.FloatingOverlayService.facecamActiveFlow.value)
            assertEquals(dexDisplayId, service.currentFacecamDisplayId)
            assertEquals(null, com.example.service.FloatingOverlayService.facecamLastErrorFlow.value)

            val attachedOverlay = service.currentFacecamOverlayView
            assertNotNull(attachedOverlay)
            assertEquals(true, attachedOverlay!!.currentWidthPx > 0)
            assertEquals(true, attachedOverlay.currentHeightPx > 0)
            assertEquals(true, attachedOverlay.layoutParams.width > 0)
            assertEquals(true, attachedOverlay.layoutParams.height > 0)

            // 7. Verifica que fechar manualmente depois limpa a Facecam e encerra o serviço ocioso de forma limpa
            val closeIntent = android.content.Intent(app, com.example.service.FloatingOverlayService::class.java).apply {
                action = com.example.service.FloatingOverlayService.ACTION_CLOSE_FACECAM
            }
            service.onStartCommand(closeIntent, 0, 2)
            assertEquals(false, com.example.service.FloatingOverlayService.isFacecamActive)
            assertEquals(true, shadowService.isStoppedBySelf)
            assertEquals(1, service.stopSelfCallCount)
        } finally {
            service?.foregroundPromotionOverride = null
            runCatching { service?.onDestroy() }
            addedDisplayIds.forEach { id ->
                runCatching { org.robolectric.shadows.ShadowDisplayManager.removeDisplay(id) }
            }
            com.example.overlay.OverlayDisplayMetrics.clearLastKnownExternalDisplayIdForTest()
            com.example.service.FloatingOverlayService.clearFacecamLastError()
            com.example.service.FloatingOverlayService.clearFacecamNotice()
        }
    }

    @Test
    fun `verify InternalCameraController reports inactive lifecycle error, formats CameraState errors, and suppresses false errors after stop`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()

        // 1. Verifica formatação clara de CameraState.StateError para Android 15 (ZERO falha silenciosa)
        val disabledMsg = com.example.camera.InternalCameraController.formatCameraStateError(
            androidx.camera.core.CameraState.StateError.create(
                androidx.camera.core.CameraState.ERROR_CAMERA_DISABLED
            )
        )
        assertEquals(true, disabledMsg.contains("desabilitada", ignoreCase = true))

        val inUseMsg = com.example.camera.InternalCameraController.formatCameraStateError(
            androidx.camera.core.CameraState.StateError.create(
                androidx.camera.core.CameraState.ERROR_CAMERA_IN_USE
            )
        )
        assertEquals(true, inUseMsg.contains("em uso", ignoreCase = true))

        // 2. Verifica que iniciar câmera interna com Lifecycle inativo (CREATED) reporta erro explícito em vez de falhar em silêncio
        val fakeOwner = object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.CREATED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
        val errors = mutableListOf<String>()
        val controller = com.example.camera.InternalCameraController(
            context = app,
            lifecycleOwner = fakeOwner,
            activeSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
            listener = object : com.example.camera.FacecamControllerListener {
                override fun onVideoSizeChanged(width: Int, height: Int, intrinsicRotationDegrees: Int) {}
                override fun onSupportedResolutionsChanged(resolutions: List<com.example.model.UvcResolutionOption>) {}
                override fun onControllerError(message: String) {
                    errors.add(message)
                }
                override fun onUsbDisconnected() {}
            }
        )
        val dummyTexture = android.graphics.SurfaceTexture(0)
        try {
            controller.start(dummyTexture, 640, 360)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(1, errors.size)
            assertEquals(true, errors[0].contains("Ciclo de vida da Webcam inativo", ignoreCase = true))

            // 3. Após stop()/release(), nenhuma nova tentativa dispara falso erro
            controller.release()
            controller.start(dummyTexture, 640, 360)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(1, errors.size)
        } finally {
            dummyTexture.release()
        }
    }

    @Test
    fun `verify FacecamOverlayView camera switch button syncs live to MainViewModel and cycles Front Back cleanly without USB`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val initial = com.example.model.RecordingSettings(
            facecamSource = com.example.model.FacecamSourceType.INTERNAL_FRONT,
            facecamShape = com.example.model.FacecamShape.RECTANGLE_16_9,
            facecamSizePercent = 100
        )
        ScreenRecordingService.currentSettings = initial
        com.example.model.SettingsPreferences.save(app, initial)

        val vm = com.example.viewmodel.MainViewModel(app)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(com.example.model.FacecamSourceType.INTERNAL_FRONT, vm.settings.value.facecamSource)

        val dummyLifecycle = object : androidx.lifecycle.LifecycleOwner {
            private val reg = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = reg
        }
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

        val fc = com.example.overlay.FacecamOverlayView(
            context = app,
            lifecycleOwner = dummyLifecycle,
            windowManager = wm,
            initialSettings = initial,
            onClose = {},
            onCameraSwitchQuickClicked = {
                val next = com.example.service.FloatingOverlayService.computeNextFacecamSource(
                    app,
                    ScreenRecordingService.currentSettings.facecamSource
                )
                val updated = ScreenRecordingService.currentSettings.copy(facecamSource = next)
                ScreenRecordingService.currentSettings = updated
                com.example.model.SettingsPreferences.save(app, updated)
                com.example.service.FloatingOverlayService.emitFacecamSettingsSync(updated)
            }
        )

        try {
            // 1º clique: Frontal -> Traseira (sem USB conectada, jamais falha nem toca UVC)
            fc.btnQuickSwitchCamera.performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(com.example.model.FacecamSourceType.INTERNAL_BACK, vm.settings.value.facecamSource)

            // 2º clique: Traseira -> Frontal
            fc.btnQuickSwitchCamera.performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(com.example.model.FacecamSourceType.INTERNAL_FRONT, vm.settings.value.facecamSource)
        } finally {
            fc.release()
        }
    }

    @Test
    fun `verify Standby DexMiniBar auto-launches, toggles Facecam, auto-collapses on Recording, auto-reexpands on Idle, and hides immediately when disabled`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        val statusField = ScreenRecordingService::class.java.getDeclaredField("_recordingStatus").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val statusFlow = statusField.get(null) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.RecordingStatus>

        val standbySettings = com.example.model.RecordingSettings(
            showFloatingBall = false,
            dexMiniBarMode = com.example.model.DexMiniBarMode.ALWAYS,
            autoShowDexMiniBarOnLaunch = true,
            autoCollapseDexMiniBarOnRecord = true,
            miniBarCollapseBehavior = com.example.model.MiniBarCollapseBehavior.COLLAPSE_TO_EDGE_TAB
        )
        ScreenRecordingService.currentSettings = standbySettings
        com.example.model.SettingsPreferences.save(app, standbySettings)
        statusFlow.value = com.example.model.RecordingStatus.Idle

        // 1. Cuidado #1: sem permissão de sobreposição, MainViewModel.syncDexMiniBar não dispara serviço nem erro
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        shadowApp.clearStartedServices()
        val vm = com.example.viewmodel.MainViewModel(app)
        vm.syncDexMiniBar(app)
        assertEquals(null, shadowApp.nextStartedService)

        // 2. Com permissão de sobreposição, Pílula abre em Standby (PRONTO) com REC e Câmera visíveis
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        val serviceController = org.robolectric.Robolectric.buildService(com.example.service.FloatingOverlayService::class.java)
        val service = serviceController.create().get()
        try {
            service.foregroundPromotionOverride = { _, _, _ ->
                com.example.service.FloatingOverlayService.ForegroundPromotionOutcome(
                    promotedAsCamera = true,
                    usedEmergencyFallback = false
                )
            }

            val syncIntent = android.content.Intent(app, com.example.service.FloatingOverlayService::class.java).apply {
                action = com.example.service.FloatingOverlayService.ACTION_SYNC_MINI_BAR
            }
            service.onStartCommand(syncIntent, 0, 1)

            val miniBar = service.currentDexMiniBarView
            assertNotNull(miniBar)
            assertEquals(true, com.example.service.FloatingOverlayService.isDexMiniBarVisible)
            assertEquals(true, miniBar!!.isStandbyMode)
            assertEquals(false, miniBar.isCollapsedToEdgeTab)
            assertEquals(android.view.View.VISIBLE, miniBar.btnRecord.visibility)
            assertEquals(android.view.View.VISIBLE, miniBar.btnFacecam.visibility)
            assertEquals(android.view.View.GONE, miniBar.btnPauseResume.visibility)
            assertEquals(android.view.View.GONE, miniBar.btnStop.visibility)

            // 3. Clique em Câmera na Pílula liga/desliga Facecam em 1 clique e atualiza destaque
            miniBar.btnFacecam.performClick()
            assertEquals(true, com.example.service.FloatingOverlayService.isFacecamActive)
            assertEquals(true, miniBar.isFacecamActiveState)
            miniBar.btnFacecam.performClick()
            assertEquals(false, com.example.service.FloatingOverlayService.isFacecamActive)
            assertEquals(false, miniBar.isFacecamActiveState)

            // 4. Ao iniciar gravação, Pílula muda para modo gravando e encolhe automaticamente para o canto
            statusFlow.value = com.example.model.RecordingStatus.Recording(1_000L)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(false, miniBar.isStandbyMode)
            assertEquals(true, miniBar.isCollapsedToEdgeTab)
            assertEquals(android.view.View.GONE, miniBar.btnRecord.visibility)
            assertEquals(android.view.View.VISIBLE, miniBar.btnPauseResume.visibility)
            assertEquals(android.view.View.VISIBLE, miniBar.btnStop.visibility)
            assertEquals(android.view.View.VISIBLE, miniBar.btnFacecam.visibility)

            // 5. Ao finalizar gravação (Idle), Pílula permanece viva e reexpande automaticamente para o modo Pronto
            statusFlow.value = com.example.model.RecordingStatus.Idle
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(true, com.example.service.FloatingOverlayService.isDexMiniBarVisible)
            assertEquals(true, miniBar.isStandbyMode)
            assertEquals(false, miniBar.isCollapsedToEdgeTab)
            assertEquals(android.view.View.VISIBLE, miniBar.btnRecord.visibility)

            // 6. Cuidado #1: Desligar autoShowDexMiniBarOnLaunch nos Ajustes remove a Pílula imediatamente
            shadowApp.clearStartedServices()
            vm.setAutoShowDexMiniBarOnLaunch(app, false)
            val hideIntent = shadowApp.nextStartedService
            assertNotNull(hideIntent)
            assertEquals(com.example.service.FloatingOverlayService.ACTION_HIDE_MINI_BAR, hideIntent.action)
            service.onStartCommand(hideIntent, 0, 2)
            assertEquals(false, com.example.service.FloatingOverlayService.isDexMiniBarVisible)
            assertEquals(null, service.currentDexMiniBarView)
        } finally {
            statusFlow.value = com.example.model.RecordingStatus.Idle
            service.foregroundPromotionOverride = null
            runCatching { service.onDestroy() }
        }
    }

    @Test
    fun `verify DeX keyboard shortcuts dispatch all actions, support ABNT2 numpad slash, respect text input focus, and mute mic live without interrupting internal audio`() {
        // 1. Resolução completa de todos os atalhos físicos DeX
        assertEquals(
            com.example.ui.DexKeyboardShortcut.START_RECORDING,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_R,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.STOP_RECORDING,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_S,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.PAUSE_RESUME_RECORDING,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_P,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_FACECAM,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_C,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.SWITCH_CAMERA,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_F,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_MIC,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_M,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_BRUSH,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_B,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_MINI_BAR_COLLAPSE,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_H,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )

        // 2. Cuidado #3: Aba Ajuda aceita F1, Ctrl + KEYCODE_SLASH e Ctrl + KEYCODE_NUMPAD_DIVIDE (ABNT2/PT) + Escape
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_HELP,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_F1,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_HELP,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_SLASH,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.TOGGLE_HELP,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_NUMPAD_DIVIDE,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )
        assertEquals(
            com.example.ui.DexKeyboardShortcut.CLOSE_HELP,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_ESCAPE,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
                isHelpOpen = true
            )
        )

        // 3. Bloqueio total quando um campo de texto está em foco ou tecla repetida
        assertEquals(
            null,
            com.example.ui.KeyboardShortcutDispatcher.resolve(
                keyCode = android.view.KeyEvent.KEYCODE_R,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
                isHelpOpen = false
            )
        )
        val repeatedEvent = android.view.KeyEvent(
            0L,
            0L,
            android.view.KeyEvent.ACTION_DOWN,
            android.view.KeyEvent.KEYCODE_R,
            1,
            android.view.KeyEvent.META_CTRL_ON
        )
        assertEquals(
            null,
            com.example.ui.KeyboardShortcutDispatcher.resolveKeyEvent(
                event = repeatedEvent,
                isTextInputFocused = false,
                isHelpOpen = false
            )
        )

        // 4. Ctrl + M preserva áudio interno quando ocioso (MIXED <-> INTERNAL_ONLY, MIC <-> MUTE)
        assertEquals(
            com.example.model.AudioCaptureMode.INTERNAL_ONLY,
            com.example.ui.KeyboardShortcutDispatcher.toggleMicrophoneMode(
                com.example.model.AudioCaptureMode.MIXED_INTERNAL_MIC
            )
        )
        assertEquals(
            com.example.model.AudioCaptureMode.MIXED_INTERNAL_MIC,
            com.example.ui.KeyboardShortcutDispatcher.toggleMicrophoneMode(
                com.example.model.AudioCaptureMode.INTERNAL_ONLY
            )
        )
        assertEquals(
            com.example.model.AudioCaptureMode.MUTE,
            com.example.ui.KeyboardShortcutDispatcher.toggleMicrophoneMode(
                com.example.model.AudioCaptureMode.MIC_ONLY
            )
        )
        assertEquals(
            com.example.model.AudioCaptureMode.MIC_ONLY,
            com.example.ui.KeyboardShortcutDispatcher.toggleMicrophoneMode(
                com.example.model.AudioCaptureMode.MUTE
            )
        )

        // 5. Cuidado #2: Mixer PCM com mic mudo ao vivo (micVol = 0f) mantém áudio interno 100% intacto
        val internalSamples = shortArrayOf(4000, -4000, 8000, -8000)
        val micSamples = shortArrayOf(2500, 2500, -2500, -2500)
        val mixedOut = ShortArray(4)
        com.example.audio.AudioCaptureAndEncoder.mixPcmShortBuffers(
            internalBuffer = internalSamples,
            internalShortsRead = 4,
            internalVol = 1.0f,
            micBuffer = micSamples,
            micShortsRead = 4,
            micVol = 0f,
            outputShorts = mixedOut,
            sampleCount = 4
        )
        assertEquals(4000.toShort(), mixedOut[0])
        assertEquals((-4000).toShort(), mixedOut[1])
        assertEquals(8000.toShort(), mixedOut[2])
        assertEquals((-8000).toShort(), mixedOut[3])
    }
}










