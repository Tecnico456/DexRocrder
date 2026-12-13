package com.example.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.example.model.FacecamSourceType
import com.example.model.UvcResolutionOption

/**
 * Callbacks unificados emitidos pelos controladores de fonte de vídeo da Webcam (CameraX interna ou USB UVC).
 */
interface FacecamControllerListener {
    fun onVideoSizeChanged(width: Int, height: Int, intrinsicRotationDegrees: Int = 0)
    fun onSupportedResolutionsChanged(resolutions: List<UvcResolutionOption>)
    fun onControllerError(message: String)
    fun onControllerWarning(message: String) {}
    fun onUsbDisconnected()
}

/**
 * Abstração desacoplada para manter a biblioteca UVC (libusb/libuvc) e CameraX isoladas do restante do app.
 */
interface FacecamSourceController {
    val activeSource: FacecamSourceType
    val activeUsbDeviceId: Int?
    fun start(surfaceTexture: SurfaceTexture, viewWidth: Int, viewHeight: Int)
    fun updateUsbResolution(option: UvcResolutionOption)
    fun stop()
    fun release()
}

/**
 * Fábrica 100% preguiçosa (lazy) para instanciar o driver UVC somente quando o usuário
 * escolhe explicitamente USB_UVC, blindando câmeras internas contra carregamento JNI / UnsatisfiedLinkError.
 */
object LazyUvcControllerFactory {
    fun createSafe(
        context: Context,
        usbDevice: UsbDevice,
        desiredResolution: UvcResolutionOption,
        listener: FacecamControllerListener
    ): FacecamSourceController? {
        return try {
            val clazz = Class.forName("com.example.camera.UvcCameraController")
            val ctor = clazz.getConstructor(
                Context::class.java,
                UsbDevice::class.java,
                UvcResolutionOption::class.java,
                FacecamControllerListener::class.java
            )
            val compatCtx = UvcCompatContextWrapper(context.applicationContext)
            ctor.newInstance(compatCtx, usbDevice, desiredResolution, listener) as FacecamSourceController
        } catch (t: Throwable) {
            val root = t.cause ?: t
            val code = root.javaClass.simpleName
            val detail = root.message?.take(120)?.takeIf { it.isNotBlank() }
            val msg = if (detail != null) {
                "Falha ao carregar driver USB UVC ($code: $detail)"
            } else {
                "Falha ao carregar driver USB UVC ($code)"
            }
            listener.onControllerError(msg)
            null
        }
    }
}

/**
 * Controlador de câmeras internas (Frontal / Traseira) usando CameraX direto em SurfaceTexture (TextureView),
 * utilizando applicationContext no ProcessCameraProvider para evitar conflitos com WindowContext no DeX.
 */
class InternalCameraController(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    override val activeSource: FacecamSourceType,
    private val listener: FacecamControllerListener
) : FacecamSourceController {

    companion object {
        fun formatCameraStateError(error: CameraState.StateError): String {
            val reason = when (error.code) {
                CameraState.ERROR_CAMERA_IN_USE -> "Câmera em uso por outro aplicativo"
                CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Limite máximo de câmeras simultâneas atingido"
                CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> "Erro recuperável ao abrir câmera (verifique acesso em primeiro plano)"
                CameraState.ERROR_STREAM_CONFIG -> "Falha na configuração do stream da câmera"
                CameraState.ERROR_CAMERA_DISABLED -> "Câmera desabilitada pelo sistema ou política de privacidade"
                CameraState.ERROR_CAMERA_FATAL_ERROR -> "Erro fatal no hardware/serviço de câmera"
                CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Modo Não Perturbe bloqueando abertura da câmera"
                else -> "Erro de câmera (código ${error.code})"
            }
            val cause = error.cause
            val causeDetail = cause?.let { "${it.javaClass.simpleName}: ${it.message ?: ""}".trimEnd(':', ' ') }
            return if (!causeDetail.isNullOrBlank()) {
                "$reason ($causeDetail)"
            } else {
                reason
            }
        }
    }

    private val appContext: Context = context.applicationContext ?: context
    private val tag = "InternalCamController"
    private val mainHandler = Handler(Looper.getMainLooper())
    override val activeUsbDeviceId: Int? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var cameraStateObserver: Observer<CameraState>? = null
    private var activeSurface: Surface? = null
    @Volatile
    private var isStoppingOrReleased = false

    private val cameraSelector: CameraSelector
        get() = if (activeSource == FacecamSourceType.INTERNAL_BACK) {
            CameraSelector.DEFAULT_BACK_CAMERA
        } else {
            CameraSelector.DEFAULT_FRONT_CAMERA
        }

    override fun start(surfaceTexture: SurfaceTexture, viewWidth: Int, viewHeight: Int) {
        if (isStoppingOrReleased) return
        try {
            val currentState = lifecycleOwner.lifecycle.currentState
            if (!currentState.isAtLeast(Lifecycle.State.STARTED)) {
                val msg = "Ciclo de vida da Webcam inativo ($currentState) ao iniciar câmera interna."
                Log.e(tag, msg)
                mainHandler.post { listener.onControllerError(msg) }
                return
            }

            val providerFuture = ProcessCameraProvider.getInstance(appContext)
            val mainExecutor = ContextCompat.getMainExecutor(appContext)

            providerFuture.addListener({
                if (isStoppingOrReleased) return@addListener
                try {
                    val lifecycleNow = lifecycleOwner.lifecycle.currentState
                    if (!lifecycleNow.isAtLeast(Lifecycle.State.STARTED)) {
                        val msg = "Ciclo de vida da Webcam encerrado ($lifecycleNow) antes de vincular CameraX."
                        Log.e(tag, msg)
                        mainHandler.post { listener.onControllerError(msg) }
                        return@addListener
                    }

                    val provider = providerFuture.get()
                    cameraProvider = provider

                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider { request ->
                        if (isStoppingOrReleased) {
                            runCatching { request.willNotProvideSurface() }
                            return@setSurfaceProvider
                        }
                        try {
                            val resolution = request.resolution
                            surfaceTexture.setDefaultBufferSize(resolution.width, resolution.height)

                            activeSurface?.let { old -> runCatching { old.release() } }
                            val newSurface = Surface(surfaceTexture)
                            activeSurface = newSurface

                            var lastRotation = 0
                            request.setTransformationInfoListener(mainExecutor) { info ->
                                runCatching {
                                    lastRotation = info.rotationDegrees
                                    listener.onVideoSizeChanged(resolution.width, resolution.height, lastRotation)
                                }
                            }
                            mainHandler.post {
                                listener.onVideoSizeChanged(resolution.width, resolution.height, lastRotation)
                            }

                            request.provideSurface(newSurface, mainExecutor) {
                                if (activeSurface === newSurface) {
                                    activeSurface = null
                                }
                                runCatching { newSurface.release() }
                            }
                        } catch (t: Throwable) {
                            Log.e(tag, "Erro ao fornecer Surface da câmera interna", t)
                            runCatching { request.willNotProvideSurface() }
                            mainHandler.post {
                                if (!isStoppingOrReleased) {
                                    listener.onControllerError(
                                        "Erro no vídeo da câmera interna (${t.javaClass.simpleName}: ${t.message ?: "erro"})"
                                    )
                                }
                            }
                        }
                    }

                    detachCameraStateObserver()
                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
                    boundCamera = camera
                    attachCameraStateObserver(camera)

                    mainHandler.post {
                        if (!isStoppingOrReleased) {
                            listener.onSupportedResolutionsChanged(emptyList())
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(tag, "Erro ao vincular câmera interna ($activeSource)", t)
                    val code = t.javaClass.simpleName
                    val detail = t.message?.take(120)?.takeIf { it.isNotBlank() }
                    val msg = if (detail != null) {
                        "Não foi possível abrir a câmera interna ($code: $detail)"
                    } else {
                        "Não foi possível abrir a câmera interna ($code)"
                    }
                    mainHandler.post {
                        if (!isStoppingOrReleased) {
                            listener.onControllerError(msg)
                        }
                    }
                }
            }, mainExecutor)
        } catch (t: Throwable) {
            Log.e(tag, "Erro ao inicializar CameraX ($activeSource)", t)
            mainHandler.post {
                if (!isStoppingOrReleased) {
                    listener.onControllerError(
                        "Falha ao inicializar câmera interna (${t.javaClass.simpleName}: ${t.message ?: "erro"})"
                    )
                }
            }
        }
    }

    private fun attachCameraStateObserver(camera: Camera) {
        val observer = Observer<CameraState> { state ->
            if (isStoppingOrReleased) return@Observer
            val camError = state.error ?: return@Observer
            val errorMsg = formatCameraStateError(camError)
            Log.e(
                tag,
                "CameraX CameraState error (source=$activeSource, type=${camError.type}, code=${camError.code}): $errorMsg",
                camError.cause
            )
            if (camError.type == CameraState.ErrorType.CRITICAL) {
                mainHandler.post {
                    if (!isStoppingOrReleased) {
                        listener.onControllerError(errorMsg)
                    }
                }
            } else {
                mainHandler.post {
                    if (!isStoppingOrReleased) {
                        listener.onControllerWarning(errorMsg)
                    }
                }
            }
        }
        cameraStateObserver = observer
        camera.cameraInfo.cameraState.observe(lifecycleOwner, observer)
    }

    private fun detachCameraStateObserver() {
        val cam = boundCamera
        val obs = cameraStateObserver
        boundCamera = null
        cameraStateObserver = null
        if (cam != null && obs != null) {
            val detachAction = {
                runCatching { cam.cameraInfo.cameraState.removeObserver(obs) }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                detachAction()
            } else {
                mainHandler.post { detachAction() }
            }
        }
    }

    override fun updateUsbResolution(option: UvcResolutionOption) {
        // Sem efeito em câmeras internas
    }

    override fun stop() {
        isStoppingOrReleased = true
        detachCameraStateObserver()
        runCatching { cameraProvider?.unbindAll() }
        activeSurface?.let { s -> runCatching { s.release() } }
        activeSurface = null
    }

    override fun release() {
        stop()
        cameraProvider = null
    }
}
