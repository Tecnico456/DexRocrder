package com.example.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import com.example.model.FacecamSourceType
import com.example.model.UvcResolutionOption
import com.example.model.UvcResolutionSelector
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.Size
import com.serenegiant.usb.UVCCamera

/**
 * Controlador de câmeras USB externas e placas de captura HDMI-USB (UVC) isolado em classe própria
 * para carregamento estritamente preguiçoso (lazy) — jamais tocado ao usar câmeras internas.
 * - Utiliza UvcCompatContextWrapper (e proteção em DexRecorderApplication) contra crashes de
 *   registerReceiver() sem flag no Android 14/15/16.
 * - Valida usbManager.hasPermission(usbDevice) antes de chamar selectDevice / openCamera,
 *   evitando PendingIntent implícito duplicado dentro da UVCAndroid.
 * - Envolve todos os callbacks de ICameraHelper.StateCallback em try/catch (Throwable),
 *   reportando qualquer erro para facecamLastError sem derrubar o app.
 */
class UvcCameraController @JvmOverloads constructor(
    context: Context,
    private val usbDevice: UsbDevice,
    private var desiredResolution: UvcResolutionOption,
    private val listener: FacecamControllerListener,
    private val helperFactory: (Context) -> ICameraHelper = { compatCtx ->
        createCompatCameraHelper(compatCtx)
    }
) : FacecamSourceController {

    companion object {
        private const val TAG = "UvcCameraController"

        /**
         * Instancia CameraHelper aplicando o UvcCompatContextWrapper caso exista sobrecarga de
         * construtor com Context ou inicializador estático da biblioteca, com fallback seguro para CameraHelper().
         */
        private fun createCompatCameraHelper(compatContext: Context): ICameraHelper {
            // Tenta construtor CameraHelper(Context) se existir nesta versão da biblioteca
            val ctxCtor = runCatching {
                CameraHelper::class.java.getConstructor(Context::class.java)
            }.getOrNull()
            if (ctxCtor != null) {
                return ctxCtor.newInstance(compatContext)
            }
            return CameraHelper()
        }
    }

    private val uvcCompatContext: UvcCompatContextWrapper =
        if (context is UvcCompatContextWrapper) context else UvcCompatContextWrapper(context.applicationContext)

    private val mainHandler = Handler(Looper.getMainLooper())
    override val activeSource: FacecamSourceType = FacecamSourceType.USB_UVC
    override val activeUsbDeviceId: Int = usbDevice.deviceId

    private var cameraHelper: ICameraHelper? = null
    private var activeSurface: Surface? = null
    private var supportedNativeSizes: List<Size> = emptyList()

    @Volatile
    private var isCameraOpen = false

    @Volatile
    private var isReleased = false

    private fun hasLiveUsbPermission(): Boolean {
        val usbManager = uvcCompatContext.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        return runCatching { usbManager.hasPermission(usbDevice) }.getOrDefault(false)
    }

    private fun dispatchControllerError(message: String) {
        isCameraOpen = false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener.onControllerError(message)
        } else {
            mainHandler.post {
                if (!isReleased) {
                    listener.onControllerError(message)
                }
            }
        }
    }

    private inline fun runGuardedCallback(stage: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e(TAG, "Exceção capturada em callback UVC ($stage)", t)
            dispatchControllerError(formatTechnicalError("Erro na câmera USB ($stage)", t))
        }
    }

    /**
     * Cria o StateCallback com todos os métodos blindados por try/catch(Throwable).
     * Visível como internal para testes unitários diretos de resiliência de callbacks.
     */
    internal fun createGuardedStateCallback(helper: ICameraHelper): ICameraHelper.StateCallback {
        return object : ICameraHelper.StateCallback {
            override fun onAttach(device: UsbDevice?) {
                runGuardedCallback("onAttach") {
                    // Detecção e permissão USB são gerenciadas exclusivamente pelo UsbCameraDeviceManager
                }
            }

            override fun onDeviceOpen(device: UsbDevice?, isFirstOpen: Boolean) {
                runGuardedCallback("onDeviceOpen") {
                    if (isReleased) return
                    if (device != null && device.deviceId == usbDevice.deviceId) {
                        if (!hasLiveUsbPermission()) {
                            dispatchControllerError("Permissão USB revogada ou ausente ao abrir a câmera.")
                            return
                        }
                        helper.openCamera()
                    }
                }
            }

            override fun onCameraOpen(device: UsbDevice?) {
                runGuardedCallback("onCameraOpen") {
                    if (isReleased) return
                    if (device != null && device.deviceId == usbDevice.deviceId) {
                        isCameraOpen = true
                        configureAndStartPreview(helper)
                    }
                }
            }

            override fun onCameraClose(device: UsbDevice?) {
                runGuardedCallback("onCameraClose") {
                    isCameraOpen = false
                    activeSurface?.let { s ->
                        runCatching { helper.removeSurface(s) }
                    }
                }
            }

            override fun onDeviceClose(device: UsbDevice?) {
                runGuardedCallback("onDeviceClose") {
                    isCameraOpen = false
                }
            }

            override fun onDetach(device: UsbDevice?) {
                runGuardedCallback("onDetach") {
                    if (device != null && device.deviceId == usbDevice.deviceId && !isReleased) {
                        isCameraOpen = false
                        mainHandler.post {
                            if (!isReleased) {
                                listener.onUsbDisconnected()
                            }
                        }
                    }
                }
            }

            override fun onCancel(device: UsbDevice?) {
                runGuardedCallback("onCancel") {
                    if (device != null && device.deviceId == usbDevice.deviceId && !isReleased) {
                        isCameraOpen = false
                        dispatchControllerError("Acesso USB cancelado pelo sistema ou usuário.")
                    }
                }
            }
        }
    }

    override fun start(surfaceTexture: SurfaceTexture, viewWidth: Int, viewHeight: Int) {
        if (isReleased) return
        if (!UsbCameraDeviceManager.hasCameraPermission(uvcCompatContext)) {
            dispatchControllerError("Permissão de Câmera necessária antes de abrir a câmera USB.")
            return
        }
        // Validação estrita antes de selectDevice/openCamera para evitar PendingIntent duplicado na UVCAndroid
        if (!hasLiveUsbPermission()) {
            dispatchControllerError("Conceda permissão USB para a câmera externa antes de ativar.")
            return
        }

        stop()

        try {
            surfaceTexture.setDefaultBufferSize(
                desiredResolution.width.coerceAtLeast(320),
                desiredResolution.height.coerceAtLeast(240)
            )
            val surface = Surface(surfaceTexture)
            activeSurface = surface

            val helper = helperFactory(uvcCompatContext)
            cameraHelper = helper
            helper.setStateCallback(createGuardedStateCallback(helper))

            // Reconfirma permissão imediatamente antes de selectDevice() para impedir diálogo implícito da biblioteca
            if (!hasLiveUsbPermission()) {
                dispatchControllerError("Permissão USB não confirmada para selecionar o dispositivo.")
                stop()
                return
            }
            helper.selectDevice(usbDevice)
        } catch (t: Throwable) {
            Log.e(TAG, "Erro ao inicializar UVCAndroid (CameraHelper)", t)
            stop()
            dispatchControllerError(formatTechnicalError("Falha ao iniciar driver USB UVC", t))
        }
    }

    private fun configureAndStartPreview(helper: ICameraHelper) {
        try {
            val rawSizes = runCatching { helper.supportedSizeList }.getOrNull().orEmpty()
            supportedNativeSizes = rawSizes

            val mappedOptions = rawSizes.map { nativeSize ->
                val isMjpeg = isMjpegFormat(nativeSize.type)
                UvcResolutionOption(
                    width = nativeSize.width,
                    height = nativeSize.height,
                    fps = nativeSize.fps.takeIf { it > 0 } ?: UvcResolutionSelector.DEFAULT_FPS,
                    isMjpeg = isMjpeg,
                    rawFormatType = nativeSize.type
                )
            }

            val bestOption = UvcResolutionSelector.selectBestResolution(
                supported = mappedOptions,
                preferredWidth = desiredResolution.width,
                preferredHeight = desiredResolution.height,
                preferredFps = desiredResolution.fps
            )
            desiredResolution = bestOption

            val matchingNative = findMatchingNativeSize(rawSizes, bestOption)
            if (matchingNative != null) {
                runCatching { helper.setPreviewSize(matchingNative) }
                    .onFailure { Log.w(TAG, "setPreviewSize fallback: ${it.message}") }
            }

            val surface = activeSurface
            if (surface != null && surface.isValid) {
                helper.addSurface(surface, false)
            }
            helper.startPreview()

            val normalizedForUi = UvcResolutionSelector.normalizeForUi(mappedOptions)
            mainHandler.post {
                if (!isReleased) {
                    listener.onSupportedResolutionsChanged(normalizedForUi)
                    listener.onVideoSizeChanged(bestOption.width, bestOption.height, 0)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Erro ao configurar preview UVC", t)
            dispatchControllerError(formatTechnicalError("Falha no stream MJPEG/UVC", t))
        }
    }

    override fun updateUsbResolution(option: UvcResolutionOption) {
        desiredResolution = option
        val helper = cameraHelper ?: return
        if (!isCameraOpen || isReleased) return

        val matchingNative = findMatchingNativeSize(supportedNativeSizes, option) ?: return
        try {
            helper.stopPreview()
            helper.setPreviewSize(matchingNative)
            val surface = activeSurface
            if (surface != null && surface.isValid) {
                helper.addSurface(surface, false)
            }
            helper.startPreview()
            mainHandler.post {
                if (!isReleased) {
                    listener.onVideoSizeChanged(option.width, option.height, 0)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Erro ao alternar resolução UVC para ${option.label}", t)
            dispatchControllerError(formatTechnicalError("Erro ao aplicar ${option.label}", t))
        }
    }

    override fun stop() {
        isCameraOpen = false
        val helper = cameraHelper
        val surface = activeSurface
        activeSurface = null
        cameraHelper = null

        if (helper != null) {
            runCatching { helper.setStateCallback(null) }
            if (surface != null) {
                runCatching { helper.removeSurface(surface) }
            }
            runCatching { helper.stopPreview() }
            runCatching { helper.closeCamera() }
            runCatching { helper.release() }
        }
        if (surface != null) {
            runCatching { surface.release() }
        }
    }

    override fun release() {
        isReleased = true
        stop()
    }

    private fun isMjpegFormat(type: Int): Boolean {
        return type == UVCCamera.UVC_VS_FRAME_MJPEG || type == UVCCamera.FRAME_FORMAT_MJPEG
    }

    private fun findMatchingNativeSize(rawSizes: List<Size>, target: UvcResolutionOption): Size? {
        if (rawSizes.isEmpty()) return null
        rawSizes.firstOrNull {
            isMjpegFormat(it.type) == target.isMjpeg &&
                it.width == target.width &&
                it.height == target.height &&
                (it.fps == target.fps || it.fps <= 0)
        }?.let { return it }

        rawSizes.firstOrNull {
            isMjpegFormat(it.type) && it.width == target.width && it.height == target.height
        }?.let { return it }

        rawSizes.firstOrNull {
            it.width == target.width && it.height == target.height
        }?.let { return it }

        return rawSizes.firstOrNull { isMjpegFormat(it.type) } ?: rawSizes.firstOrNull()
    }

    private fun formatTechnicalError(prefix: String, throwable: Throwable): String {
        val code = throwable.javaClass.simpleName
        val detail = throwable.message?.take(120)?.takeIf { it.isNotBlank() }
        return if (detail != null) "$prefix ($code: $detail)" else "$prefix ($code)"
    }
}
