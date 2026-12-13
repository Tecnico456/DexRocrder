package com.example.model

import kotlin.math.abs

enum class FacecamSourceType(val shortLabel: String, val title: String) {
    INTERNAL_FRONT("Frontal", "Câmera Frontal"),
    INTERNAL_BACK("Traseira", "Câmera Traseira"),
    USB_UVC("Câmera USB", "Câmera USB / Placa HDMI-USB")
}

enum class FacecamShape(val shortLabel: String, val aspectRatio: Float) {
    RECTANGLE_16_9("16:9", 16f / 9f),
    SQUARE_1_1("1:1", 1f),
    CIRCLE("Círculo", 1f),
    ROUNDED_RECT("Arredondado", 16f / 9f)
}

enum class FacecamDisplayTarget(val shortLabel: String, val title: String, val description: String) {
    DEX_MONITOR(
        shortLabel = "Monitor DeX",
        title = "Monitor Samsung DeX",
        description = "Exibe a webcam no monitor DeX para aparecer gravada no vídeo."
    ),
    PHONE_SCREEN(
        shortLabel = "Celular",
        title = "Tela do Celular",
        description = "Mantém a webcam apenas na tela principal do smartphone."
    )
}

data class UsbCameraDeviceInfo(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val displayName: String,
    val hasPermission: Boolean
) {
    val deviceKey: String
        get() = "%04X:%04X:%s".format(vendorId, productId, deviceName)

    val vidPidLabel: String
        get() = "%04X:%04X".format(vendorId, productId)
}

data class UvcResolutionOption(
    val width: Int,
    val height: Int,
    val fps: Int = 30,
    val isMjpeg: Boolean = true,
    val rawFormatType: Int = 7
) {
    val label: String
        get() {
            val fmt = if (isMjpeg) "MJPEG" else "YUY2"
            return "${width}×${height} @ ${fps}fps ($fmt)"
        }

    val shortLabel: String
        get() = "${height}p ${fps}fps"
}

/**
 * Seletor inteligente de resolução/formato UVC:
 * - Prioriza SEMPRE MJPEG sobre YUY2/sem compressão para não saturar o hub USB-C no Samsung DeX.
 * - Prefere 1280×720 @ 30 FPS (ou a resolução MJPEG disponível mais próxima de 720p).
 */
object UvcResolutionSelector {
    const val DEFAULT_WIDTH = 1280
    const val DEFAULT_HEIGHT = 720
    const val DEFAULT_FPS = 30

    val STANDARD_MJPEG_PRESETS: List<UvcResolutionOption> = listOf(
        UvcResolutionOption(640, 480, 30, isMjpeg = true),
        UvcResolutionOption(1280, 720, 30, isMjpeg = true),
        UvcResolutionOption(1920, 1080, 30, isMjpeg = true)
    )

    fun selectBestResolution(
        supported: List<UvcResolutionOption>,
        preferredWidth: Int = DEFAULT_WIDTH,
        preferredHeight: Int = DEFAULT_HEIGHT,
        preferredFps: Int = DEFAULT_FPS
    ): UvcResolutionOption {
        if (supported.isEmpty()) {
            return UvcResolutionOption(
                width = preferredWidth.coerceAtLeast(320),
                height = preferredHeight.coerceAtLeast(240),
                fps = preferredFps.coerceIn(15, 60),
                isMjpeg = true
            )
        }

        // Prioriza estritamente MJPEG quando existir ao menos uma opção MJPEG suportada
        val mjpegPool = supported.filter { it.isMjpeg }
        val pool = if (mjpegPool.isNotEmpty()) mjpegPool else supported

        // 1. Correspondência exata com a preferência do usuário
        pool.firstOrNull {
            it.width == preferredWidth && it.height == preferredHeight && it.fps == preferredFps
        }?.let { return it }

        // 2. Correspondência de largura×altura com FPS mais próximo
        val sameDimensions = pool.filter { it.width == preferredWidth && it.height == preferredHeight }
        if (sameDimensions.isNotEmpty()) {
            return sameDimensions.minBy { abs(it.fps - preferredFps) }
        }

        // 3. Mais próximo de 1280×720 @ 30 FPS (proteção de banda no hub DeX)
        val targetPixels = DEFAULT_WIDTH * DEFAULT_HEIGHT
        return pool.minWith(
            compareBy<UvcResolutionOption>(
                { abs((it.width * it.height) - targetPixels) },
                { abs(it.fps - DEFAULT_FPS) }
            )
        )
    }

    /**
     * Filtra e ordena lista amigável para o seletor de resoluções na UI,
     * dando prioridade a MJPEG e evitando duplicatas da mesma resolução/FPS.
     */
    fun normalizeForUi(supported: List<UvcResolutionOption>): List<UvcResolutionOption> {
        if (supported.isEmpty()) return STANDARD_MJPEG_PRESETS
        val mjpegOnly = supported.filter { it.isMjpeg }
        val base = if (mjpegOnly.isNotEmpty()) mjpegOnly else supported
        return base
            .distinctBy { Triple(it.width, it.height, it.fps) }
            .sortedWith(compareBy<UvcResolutionOption>({ it.width * it.height }, { it.fps }))
    }
}
