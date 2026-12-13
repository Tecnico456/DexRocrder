package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.camera.UsbCameraDeviceManager
import com.example.camera.UsbPermissionRequestResult
import com.example.model.FacecamSourceType
import com.example.model.RecordingStatus
import com.example.model.ScreenCaptureMode
import com.example.model.createConfiguredScreenCaptureIntent
import com.example.overlay.OverlayDisplayMetrics
import com.example.service.FloatingOverlayService
import com.example.service.ScreenRecordingService
import com.example.ui.DexKeyboardShortcut
import com.example.ui.DexRecorderApp
import com.example.ui.KeyboardShortcutDispatcher
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel

/**
 * MainActivity enforcing Anti-Crash Architecture for Android 14+ (API 34+):
 *
 * ORDEM DE INICIALIZAÇÃO CRÍTICA:
 * 1. Permissões de Runtime Primeiro: POST_NOTIFICATIONS, RECORD_AUDIO e verificação de SYSTEM_ALERT_WINDOW.
 * 2. Inicialização Automática da Bola Flutuante (TAREFA 3): se showFloatingBall estiver ativo, verifica
 *    Settings.canDrawOverlays e inicia o serviço imediatamente ou solicita a permissão e inicia ao retornar.
 * 3. Intent de Captura de Tela (TAREFA 1): MediaProjectionManager.createScreenCaptureIntent() com
 *    MediaProjectionConfig.createConfigForDefaultDisplay() ("Tela cheia") ou createConfigForUserChoice() ("Um único aplicativo").
 * 4. Início Seguro do Serviço: startForegroundService() é chamado EXCLUSIVAMENTE após o usuário clicar em "Permitir"
 *    no diálogo do sistema, transferindo resultCode e Intent de dados para o ScreenRecordingService.
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val ACTION_START_RECORDING_FROM_OVERLAY = "com.example.action.START_RECORDING_FROM_OVERLAY"
        const val EXTRA_AUTO_START_RECORDING = "extra_auto_start_recording"
    }

    private val tag = "MainActivity"
    private val viewModel: MainViewModel by viewModels()

    // Flag para distinguir solicitação inicial de permissão vs clique explícito em Iniciar Gravação
    private var pendingRecordingAfterPermissions = false

    // Flag para minimizar a janela automaticamente quando a gravação ou ferramenta é acionada pelo Balão Flutuante / Notificação DeX
    private var minimizeAfterCaptureApproval = false
    private var isAwaitingCapturePermission = false
    private var pendingOverlayToolAction: String? = null

    // 1. Launcher para permissões de runtime (POST_NOTIFICATIONS, RECORD_AUDIO, CAMERA)
    private lateinit var runtimePermissionsLauncher: ActivityResultLauncher<Array<String>>

    // Launcher para SYSTEM_ALERT_WINDOW (overlay para bola flutuante, pincel e facecam)
    private lateinit var overlayPermissionLauncher: ActivityResultLauncher<Intent>

    // 2. Launcher para Intent de Captura de Tela (MediaProjection)
    private lateinit var screenCaptureLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Registra launchers no ciclo de vida da Activity antes do onStart
        setupActivityResultLaunchers()

        // Registra detecção Plug & Play de câmeras USB (UVC) para atualizar badge em tempo real
        UsbCameraDeviceManager.ensureRegistered(this)
        OverlayDisplayMetrics.rememberActiveDisplayId(OverlayDisplayMetrics.getActiveDisplayId(this))

        // Exibe imediatamente a Barra de Controle na Notificação (estado PRONTO 00:00) se já possuir permissão
        if (!ScreenRecordingService.isStartingOrRecording) {
            ScreenRecordingService.showOrUpdateControlNotification(this)
        }

        val triggeredFromExternalControl = isExternalControlIntent(intent)
        if (!triggeredFromExternalControl) {
            // Solicita permissões de runtime essenciais na inicialização da Activity
            requestInitialRuntimePermissions()
        }

        // TAREFA 3: Bola Flutuante ativa automaticamente ao iniciar o App
        ensureFloatingBallStartedOnLaunch()
        // Pílula Flutuante (Modo DeX) em Standby ao abrir o app (somente se canDrawOverlays já estiver concedido)
        ensureDexMiniBarStartedOnLaunch()

        if (triggeredFromExternalControl) {
            handleExternalControlIntent(intent)
        }

        setContent {
            MyApplicationTheme {
                DexRecorderApp(
                    viewModel = viewModel,
                    onRequestStartRecording = {
                        minimizeAfterCaptureApproval = true
                        startRecordingWorkflow()
                    },
                    onRequestOverlayPermission = { requestOverlayPermission() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalControlIntent(intent)
    }

    private fun isExternalControlIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == ACTION_START_RECORDING_FROM_OVERLAY ||
            intent.action == FloatingOverlayService.ACTION_TOGGLE_BRUSH ||
            intent.action == FloatingOverlayService.ACTION_TOGGLE_FACECAM ||
            intent.getBooleanExtra(EXTRA_AUTO_START_RECORDING, false)
    }

    private fun handleExternalControlIntent(intent: Intent?) {
        if (intent == null) return

        when {
            intent.action == ACTION_START_RECORDING_FROM_OVERLAY ||
                intent.getBooleanExtra(EXTRA_AUTO_START_RECORDING, false) -> {
                intent.removeExtra(EXTRA_AUTO_START_RECORDING)
                intent.action = Intent.ACTION_MAIN
                minimizeAfterCaptureApproval = true
                startRecordingWorkflow()
            }
            intent.action == FloatingOverlayService.ACTION_TOGGLE_BRUSH ||
                intent.action == FloatingOverlayService.ACTION_TOGGLE_FACECAM -> {
                val toolAction = intent.action!!
                intent.action = Intent.ACTION_MAIN
                handleExternalToolToggle(toolAction)
            }
        }
    }

    private fun handleExternalToolToggle(toolAction: String) {
        if (!Settings.canDrawOverlays(this)) {
            pendingOverlayToolAction = toolAction
            try {
                val overlayIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                overlayPermissionLauncher.launch(overlayIntent)
            } catch (e: Exception) {
                Log.w(tag, "Erro ao solicitar permissão de sobreposição para ferramenta", e)
            }
            return
        }

        if (toolAction == FloatingOverlayService.ACTION_TOGGLE_FACECAM &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingOverlayToolAction = toolAction
            runtimePermissionsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
            return
        }

        if (toolAction == FloatingOverlayService.ACTION_TOGGLE_FACECAM) {
            launchFacecamOverlayService(toolAction)
        } else {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(this)
            startService(Intent(this, FloatingOverlayService::class.java).apply {
                action = toolAction
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            })
            minimizeAppWindow()
        }
    }

    private fun launchFacecamOverlayService(actionName: String) {
        if (actionName == FloatingOverlayService.ACTION_TOGGLE_FACECAM && FloatingOverlayService.isFacecamActive) {
            runCatching {
                startService(Intent(this, FloatingOverlayService::class.java).apply {
                    action = FloatingOverlayService.ACTION_CLOSE_FACECAM
                })
            }
            return
        }
        val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(this)
        val serviceIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = actionName
            putExtra(FloatingOverlayService.EXTRA_STARTED_AS_FOREGROUND, false)
            putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
        }
        // Activity visível em primeiro plano: usa startService() normal (imune a ForegroundServiceDidNotStartInTimeException)
        runCatching { startService(serviceIntent) }
            .onFailure { err ->
                FloatingOverlayService.reportFacecamError(
                    "Falha ao iniciar serviço da Webcam (${err.javaClass.simpleName}: ${err.message ?: "erro"})"
                )
            }
    }

    override fun onResume() {
        super.onResume()
        OverlayDisplayMetrics.rememberActiveDisplayId(OverlayDisplayMetrics.getActiveDisplayId(this))
        UsbCameraDeviceManager.refreshDevices(this)
        // Garante que a Barra de Controle na Notificação esteja visível no estado ocioso
        // sem sobrescrever a notificação de gravação ou disparar atualizações extras durante o prompt de captura
        if (!ScreenRecordingService.isStartingOrRecording && !isAwaitingCapturePermission) {
            ScreenRecordingService.showOrUpdateControlNotification(this)
        }
        // Caso o usuário retorne da tela de permissão de sobreposição com ela aceita,
        // inicia a bola flutuante e a Pílula DeX automaticamente se as opções estiverem ativas.
        if (viewModel.settings.value.showFloatingBall && Settings.canDrawOverlays(this)) {
            startFloatingBallService()
        }
        ensureDexMiniBarStartedOnLaunch()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        OverlayDisplayMetrics.rememberActiveDisplayId(OverlayDisplayMetrics.getActiveDisplayId(this))
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val focused = currentFocus
        val isTextInputFocused = focused is EditText || focused?.onCheckIsTextEditor() == true
        val shortcut = KeyboardShortcutDispatcher.resolveKeyEvent(
            event = event,
            isTextInputFocused = isTextInputFocused,
            isHelpOpen = viewModel.isHelpSheetOpen.value
        )
        if (shortcut != null) {
            handleKeyboardShortcut(shortcut)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showShortcutToast(message: String) {
        runCatching {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleKeyboardShortcut(shortcut: DexKeyboardShortcut) {
        val status = ScreenRecordingService.recordingStatus.value
        val isRecording = status is RecordingStatus.Recording
        val isPaused = status is RecordingStatus.Paused
        val isActiveSession = ScreenRecordingService.isStartingOrRecording || isRecording || isPaused

        when (shortcut) {
            DexKeyboardShortcut.START_RECORDING -> {
                if (!isActiveSession) {
                    minimizeAfterCaptureApproval = true
                    startRecordingWorkflow()
                    showShortcutToast("Iniciando gravação (Ctrl + R)")
                } else {
                    showShortcutToast("Gravação já está em andamento")
                }
            }
            DexKeyboardShortcut.STOP_RECORDING -> {
                if (isRecording || isPaused) {
                    viewModel.stopRecording(this)
                    showShortcutToast("Gravação encerrada (Ctrl + S)")
                } else {
                    showShortcutToast("Nenhuma gravação ativa")
                }
            }
            DexKeyboardShortcut.PAUSE_RESUME_RECORDING -> {
                when {
                    isRecording -> {
                        viewModel.pauseRecording(this)
                        showShortcutToast("Gravação pausada (Ctrl + P)")
                    }
                    isPaused -> {
                        viewModel.resumeRecording(this)
                        showShortcutToast("Gravação retomada (Ctrl + P)")
                    }
                    else -> showShortcutToast("Nenhuma gravação ativa")
                }
            }
            DexKeyboardShortcut.TOGGLE_FACECAM -> {
                if (FloatingOverlayService.isFacecamActive) {
                    viewModel.closeFacecamOverlay(this)
                    showShortcutToast("Webcam desativada")
                } else if (Settings.canDrawOverlays(this) &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                ) {
                    launchFacecamOverlayService(FloatingOverlayService.ACTION_TOGGLE_FACECAM)
                    showShortcutToast("Webcam ativada")
                } else {
                    handleExternalToolToggle(FloatingOverlayService.ACTION_TOGGLE_FACECAM)
                }
            }
            DexKeyboardShortcut.SWITCH_CAMERA -> {
                val nextSource = viewModel.switchFacecamSourceQuick(this)
                showShortcutToast("Câmera: ${nextSource.title}")
            }
            DexKeyboardShortcut.TOGGLE_MIC -> {
                val feedback = viewModel.toggleMicrophoneShortcut()
                showShortcutToast(feedback)
            }
            DexKeyboardShortcut.TOGGLE_BRUSH -> {
                if (Settings.canDrawOverlays(this)) {
                    val willActivate = !FloatingOverlayService.isBrushActive
                    viewModel.toggleBrushOverlay(this)
                    showShortcutToast(if (willActivate) "Pincel ativado" else "Pincel desativado")
                } else {
                    handleExternalToolToggle(FloatingOverlayService.ACTION_TOGGLE_BRUSH)
                }
            }
            DexKeyboardShortcut.TOGGLE_MINI_BAR_COLLAPSE -> {
                if (Settings.canDrawOverlays(this)) {
                    viewModel.toggleMiniBarCollapse(this)
                    showShortcutToast("Pílula flutuante alternada")
                } else {
                    showShortcutToast("Conceda permissão de sobreposição para usar a Pílula")
                }
            }
            DexKeyboardShortcut.TOGGLE_HELP -> {
                viewModel.toggleHelpSheet()
            }
            DexKeyboardShortcut.CLOSE_HELP -> {
                viewModel.setHelpSheetOpen(false)
            }
        }
    }

    /**
     * Minimiza automaticamente a janela da Activity (inclusive em janelas livres do Samsung DeX)
     * para não cobrir a área que será gravada.
     */
    private fun minimizeAppWindow() {
        try {
            moveTaskToBack(true)
            window?.decorView?.post {
                try {
                    moveTaskToBack(true)
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.w(tag, "Não foi possível minimizar a janela automaticamente", e)
        }
    }

    private fun setupActivityResultLaunchers() {
        // Callback para permissões de sistema
        runtimePermissionsLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false
            val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissions[Manifest.permission.POST_NOTIFICATIONS] ?: false
            } else {
                true
            }
            val cameraGranted = permissions[Manifest.permission.CAMERA] ?: (
                ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            )

            Log.d(tag, "Permissões concedidas: Áudio=$audioGranted, Notificações=$notificationsGranted, Câmera=$cameraGranted")

            if (notificationsGranted && !ScreenRecordingService.isStartingOrRecording) {
                ScreenRecordingService.showOrUpdateControlNotification(this)
            }

            val toolAction = pendingOverlayToolAction
            if (toolAction != null) {
                pendingOverlayToolAction = null
                if (toolAction == FloatingOverlayService.ACTION_TOGGLE_FACECAM && cameraGranted && Settings.canDrawOverlays(this)) {
                    val currentSettings = viewModel.settings.value
                    if (currentSettings.facecamSource == FacecamSourceType.USB_UVC) {
                        val permRes = UsbCameraDeviceManager.requestUsbPermissionIfCameraGranted(
                            context = this,
                            preferredKey = currentSettings.facecamPreferredUsbDeviceKey
                        )
                        if (permRes == UsbPermissionRequestResult.ALREADY_GRANTED) {
                            launchFacecamOverlayService(toolAction)
                        } else if (permRes == UsbPermissionRequestResult.REQUESTED) {
                            Toast.makeText(this, "Autorize o acesso USB para abrir a Webcam.", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Nenhuma câmera USB detectada.", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        launchFacecamOverlayService(toolAction)
                    }
                }
            }

            // Se foi acionado pelo botão de gravação, avança para a captura de tela
            if (pendingRecordingAfterPermissions) {
                pendingRecordingAfterPermissions = false
                launchScreenCapturePrompt()
            }
        }

        // Callback para permissão de sobreposição (SYSTEM_ALERT_WINDOW)
        overlayPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) {
            if (Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Permissão de sobreposição concedida!", Toast.LENGTH_SHORT).show()
                if (viewModel.settings.value.showFloatingBall) {
                    startFloatingBallService()
                }
                ensureDexMiniBarStartedOnLaunch()
                val toolAction = pendingOverlayToolAction
                if (toolAction != null) {
                    pendingOverlayToolAction = null
                    handleExternalToolToggle(toolAction)
                }
            } else {
                pendingOverlayToolAction = null
                Toast.makeText(this, "Permissão de sobreposição necessária para ferramentas flutuantes.", Toast.LENGTH_SHORT).show()
            }
        }

        // Callback para captura de tela (MediaProjection)
        screenCaptureLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            // PASSO 3: INÍCIO SEGURO DO SERVIÇO
            // Só chamamos startForegroundService DEPOIS que o usuário aprovar o pop-up
            isAwaitingCapturePermission = false
            val shouldMinimize = minimizeAfterCaptureApproval
            minimizeAfterCaptureApproval = false
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                Log.d(tag, "Usuário autorizou captura de tela. Iniciando Foreground Service e minimizando janela.")
                ScreenRecordingService.prepareForRecordingStart()
                startSafeRecordingService(result.resultCode, result.data!!)
                minimizeAppWindow()
            } else {
                Log.w(tag, "Usuário recusou ou cancelou o pop-up de captura de tela.")
                Toast.makeText(this, "Captura de tela cancelada pelo usuário.", Toast.LENGTH_SHORT).show()
                if (shouldMinimize) {
                    minimizeAppWindow()
                }
            }
        }
    }


    /**
     * TAREFA 3: Verifica se a configuração da Bola Flutuante está ativa na abertura do App.
     * - Se Settings.canDrawOverlays(context) já estiver concedida, inicia o serviço imediatamente.
     * - Se ainda não estiver concedida, solicita a permissão (Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
     *   e inicia a bola flutuante assim que o usuário retornar com a permissão aceita.
     */
    private fun ensureFloatingBallStartedOnLaunch() {
        if (viewModel.settings.value.showFloatingBall) {
            if (Settings.canDrawOverlays(this)) {
                startFloatingBallService()
            } else {
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    overlayPermissionLauncher.launch(intent)
                } catch (e: Exception) {
                    Log.w(tag, "Não foi possível abrir configurações de sobreposição automaticamente", e)
                }
            }
        }
    }

    private fun startFloatingBallService() {
        try {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(this)
            val intent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_SHOW_BALL
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            }
            startService(intent)
        } catch (e: Exception) {
            Log.e(tag, "Erro ao iniciar serviço da Bola Flutuante", e)
        }
    }

    /**
     * Inicia a Pílula Flutuante (Modo DeX) em modo Pronto ao abrir o app.
     * Verifica sempre Settings.canDrawOverlays(this) antes para jamais disparar erro
     * nem abrir ecrã inesperado de permissão no arranque.
     */
    private fun ensureDexMiniBarStartedOnLaunch() {
        if (!Settings.canDrawOverlays(this)) return
        if (!FloatingOverlayService.shouldShowDexMiniBarInStandby(this)) return
        try {
            val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(this)
            val intent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_SYNC_MINI_BAR
                putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
            }
            startService(intent)
        } catch (e: Exception) {
            Log.w(tag, "Não foi possível sincronizar a Pílula Flutuante no arranque", e)
        }
    }

    /**
     * PASSO 1: Solicitação dinâmica de permissões de Runtime no início da Activity.
     */
    private fun requestInitialRuntimePermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            pendingRecordingAfterPermissions = false
            runtimePermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    /**
     * Fluxo completo e seguro de início de gravação:
     * 1. Valida se as permissões de Runtime estão concedidas.
     * 2. Lança createScreenCaptureIntent() configurado conforme Modo de Captura (Tela cheia vs Um único aplicativo).
     */
    fun startRecordingWorkflow() {
        val missingPermissions = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missingPermissions.add(Manifest.permission.RECORD_AUDIO)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                missingPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (missingPermissions.isNotEmpty()) {
            pendingRecordingAfterPermissions = true
            runtimePermissionsLauncher.launch(missingPermissions.toTypedArray())
        } else {
            launchScreenCapturePrompt()
        }
    }

    /**
     * TAREFA 1 & PASSO 2: Exibe o pop-up do sistema de Captura de Tela respeitando a opção selecionada:
     * - "Tela cheia" em Android 14+ (API 34+): MediaProjectionConfig.createConfigForDefaultDisplay()
     * - "Um único aplicativo" em Android 14+ (API 34+): MediaProjectionConfig.createConfigForUserChoice()
     */
    private fun launchScreenCapturePrompt() {
        try {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val captureMode = viewModel.settings.value.captureMode
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                when (captureMode) {
                    ScreenCaptureMode.FULL_SCREEN ->
                        projectionManager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    ScreenCaptureMode.SINGLE_APP ->
                        projectionManager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                }
            } else {
                projectionManager.createScreenCaptureIntent()
            }
            isAwaitingCapturePermission = true
            screenCaptureLauncher.launch(captureIntent)
        } catch (e: Exception) {
            isAwaitingCapturePermission = false
            Log.e(tag, "Falha ao criar ScreenCaptureIntent", e)
            Toast.makeText(this, "Erro ao iniciar captura: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * PASSO 3: Inicia o Foreground Service somente com dados válidos e autorização confirmada.
     */
    private fun startSafeRecordingService(resultCode: Int, data: Intent) {
        val activeDisplayId = OverlayDisplayMetrics.getActiveDisplayId(this)
        val serviceIntent = Intent(this, ScreenRecordingService::class.java).apply {
            action = ScreenRecordingService.ACTION_START
            putExtra(ScreenRecordingService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenRecordingService.EXTRA_RESULT_DATA, data)
            putExtra(FloatingOverlayService.EXTRA_TARGET_DISPLAY_ID, activeDisplayId)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    /**
     * Solicitação de SYSTEM_ALERT_WINDOW para ferramentas flutuantes.
     */
    fun requestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        } else {
            startFloatingBallService()
            Toast.makeText(this, "Permissão de sobreposição já está ativa.", Toast.LENGTH_SHORT).show()
        }
    }
}
