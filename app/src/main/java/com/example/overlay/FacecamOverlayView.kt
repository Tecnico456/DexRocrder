package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import com.example.R
import com.example.camera.FacecamControllerListener
import com.example.camera.FacecamSourceController
import com.example.camera.InternalCameraController
import com.example.camera.LazyUvcControllerFactory
import com.example.model.FacecamShape
import com.example.model.FacecamSourceType
import com.example.model.RecordingSettings
import com.example.model.SettingsPreferences
import com.example.model.UvcResolutionOption
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Overlay flutuante profissional de Webcam (estilo USB Camera Pro):
 * - Usa exclusivamente TextureView (nunca SurfaceView) para arraste suave, opacidade e recorte geométrico.
 * - Isola o driver UVC via LazyUvcControllerFactory (câmeras internas jamais carregam JNI UVC).
 * - Recorte por ViewOutlineProvider (16:9, 1:1, Círculo, Arredondado), Espelhamento Horizontal, Rotação 0/90/180/270
 *   e escala de 60% a 300% respeitando teto de 94% da tela.
 * - Controles rápidos discretos (Alternar Câmera, Formato, Girar 90°, Fechar) + alça de redimensionamento no canto inferior direito
 *   revelados ao tocar e ocultos automaticamente após ~3 segundos.
 */
@SuppressLint("ViewConstructor")
class FacecamOverlayView(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val windowManager: WindowManager,
    initialSettings: RecordingSettings,
    private val initialUsbDevice: UsbDevice? = null,
    private val onClose: () -> Unit,
    private val onCameraSwitchQuickClicked: () -> Unit = {},
    private val onShapeQuickCycled: (FacecamShape) -> Unit = {},
    private val onRotationQuickCycled: (Int) -> Unit = {},
    private val onSizePercentQuickChanged: (Int) -> Unit = {},
    private val onSizePercentLiveChanged: (Int) -> Unit = {},
    private val onSupportedResolutionsChanged: (List<UvcResolutionOption>) -> Unit = {},
    private val onControllerError: (String) -> Unit = {},
    private val onControllerWarning: (String) -> Unit = {},
    private val onUsbDisconnected: () -> Unit = {},
    private val metricsProvider: () -> OverlayDisplaySnapshot = {
        OverlayDisplayMetrics.readMetrics(context, windowManager)
    }
) : FrameLayout(context) {

    companion object {
        private const val AUTO_HIDE_CONTROLS_DELAY_MS = 3000L
        private const val BASE_WIDE_WIDTH_DP = 200
        private const val BASE_SQUARE_WIDTH_DP = 156
        private const val DRAG_THRESHOLD_PX = 12f
    }

    private val appContext: Context = context.applicationContext ?: context
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoHideControlsRunnable = Runnable {
        if (!isResizingFromCorner) {
            quickControlsBar.visibility = View.GONE
            cornerResizeHandle.visibility = View.GONE
        }
    }

    private var currentSource: FacecamSourceType = initialSettings.facecamSource
    private var currentShape: FacecamShape = initialSettings.facecamShape
    var currentSizePercent: Int = SettingsPreferences.sanitizeFacecamSizePercent(initialSettings.facecamSizePercent)
        private set
    private var currentOpacityPercent: Int = SettingsPreferences.sanitizeFacecamOpacityPercent(initialSettings.facecamOpacityPercent)
    private var currentMirrorHorizontal: Boolean = initialSettings.facecamMirrorHorizontal
    private var currentRotationDegrees: Int = SettingsPreferences.sanitizeFacecamRotation(initialSettings.facecamRotationDegrees)
    private var currentUsbResolution: UvcResolutionOption = UvcResolutionOption(
        width = initialSettings.facecamUsbWidth,
        height = initialSettings.facecamUsbHeight,
        fps = initialSettings.facecamUsbFps,
        isMjpeg = true
    )

    private var videoWidth: Int = 1280
    private var videoHeight: Int = 720
    private var intrinsicRotationDegrees: Int = 0
    private var isSurfaceReady: Boolean = false
    private var isReleased: Boolean = false
    private var isResizingFromCorner: Boolean = false

    private var sourceController: FacecamSourceController? = null

    val activeUsbDeviceId: Int?
        get() = sourceController?.activeUsbDeviceId

    val activeSourceType: FacecamSourceType
        get() = currentSource

    val webcamContainer: FrameLayout
    val textureView: TextureView
    private val borderOverlay: View
    private val statusLabel: TextView
    val quickControlsBar: LinearLayout
    val cornerResizeHandle: TextView
    lateinit var btnQuickSwitchCamera: ImageButton
        private set
    lateinit var btnQuickShape: ImageButton
        private set
    lateinit var btnQuickRotate: ImageButton
        private set
    lateinit var btnQuickClose: ImageButton
        private set
    var currentQuickButtonSizePx: Int = 0
        private set
    var currentResizeHandleSizePx: Int = 0
        private set
    var currentWidthPx: Int = 0
        private set
    var currentHeightPx: Int = 0
        private set

    val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        val savedPos = runCatching { SettingsPreferences.loadFacecamPosition(appContext) }.getOrNull()
        x = savedPos?.first ?: 48
        y = savedPos?.second ?: 160
    }

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false

    private var resizeStartWidthPx = 0
    private var resizeStartRawX = 0f
    private var resizeStartRawY = 0f

    init {
        val metrics = metricsProvider()

        webcamContainer = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#11131A"))
            clipToOutline = true
        }

        textureView = TextureView(context).apply {
            isOpaque = false
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    try {
                        isSurfaceReady = true
                        applyVideoTransformMatrix()
                        startOrRestartController(surface, width, height)
                    } catch (t: Throwable) {
                        val msg = "Erro ao iniciar superfície da Webcam (${t.javaClass.simpleName}: ${t.message ?: "erro"})"
                        statusLabel.text = msg
                        statusLabel.visibility = View.VISIBLE
                        onControllerError.invoke(msg)
                    }
                }

                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                    runCatching { applyVideoTransformMatrix() }
                }

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    isSurfaceReady = false
                    runCatching { sourceController?.stop() }
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                    if (statusLabel.visibility == View.VISIBLE) {
                        statusLabel.visibility = View.GONE
                    }
                }
            }
        }

        statusLabel = TextView(context).apply {
            text = if (currentSource == FacecamSourceType.USB_UVC) {
                "Conectando USB..."
            } else {
                "Abrindo câmera..."
            }
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(metrics.dpToPx(8), metrics.dpToPx(4), metrics.dpToPx(8), metrics.dpToPx(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#990F172A"))
                cornerRadius = metrics.dpToPx(8).toFloat()
            }
        }

        borderOverlay = View(context)

        quickControlsBar = buildQuickControlsBar(metrics)
        quickControlsBar.visibility = View.GONE

        cornerResizeHandle = buildCornerResizeHandle(metrics)
        cornerResizeHandle.visibility = View.GONE

        webcamContainer.addView(
            textureView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        webcamContainer.addView(
            statusLabel,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        webcamContainer.addView(
            borderOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )

        addView(webcamContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Anexados diretamente no contêiner externo (fora do clipToOutline circular do webcamContainer)
        // para que o recorte em Círculo ou o tamanho mínimo (60%) jamais cortem os botões ou a alça.
        addView(
            quickControlsBar,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )
        addView(
            cornerResizeHandle,
            LayoutParams(
                metrics.dpToPx(40),
                metrics.dpToPx(40),
                Gravity.BOTTOM or Gravity.END
            )
        )

        applyVisualStyle(updateWindow = false)
        setupTouchListener()
        setupCornerResizeTouchListener()
        clampPositionToScreen()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureControllerStartedIfSurfaceAvailable()
    }

    /**
     * Garante que, caso o TextureView já possua um SurfaceTexture pronto no momento do attach
     * na partida a frio (ex.: display secundário Samsung DeX), o controlador de câmera seja iniciado imediatamente.
     */
    fun ensureControllerStartedIfSurfaceAvailable() {
        if (isReleased || sourceController != null) return
        if (textureView.isAvailable) {
            val surface = textureView.surfaceTexture ?: return
            val w = textureView.width.takeIf { it > 0 } ?: currentWidthPx
            val h = textureView.height.takeIf { it > 0 } ?: currentHeightPx
            try {
                isSurfaceReady = true
                applyVideoTransformMatrix()
                startOrRestartController(surface, w, h)
            } catch (t: Throwable) {
                val msg = "Erro ao iniciar superfície da Webcam (${t.javaClass.simpleName}: ${t.message ?: "erro"})"
                statusLabel.text = msg
                statusLabel.visibility = View.VISIBLE
                onControllerError.invoke(msg)
            }
        }
    }

    private fun createQuickActionButton(
        metrics: OverlayDisplaySnapshot,
        iconRes: Int,
        iconTint: Int,
        bgTint: Int,
        strokeTint: Int,
        description: String,
        onClickAction: () -> Unit
    ): ImageButton {
        val btnSize = metrics.dpToPx(40)
        val iconPad = metrics.dpToPx(8)
        return ImageButton(context).apply {
            setImageResource(iconRes)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setColorFilter(iconTint)
            contentDescription = description
            setPadding(iconPad, iconPad, iconPad, iconPad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bgTint)
                setStroke(metrics.dpToPx(1), strokeTint)
            }
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { onClickAction() }
        }
    }

    private fun buildQuickControlsBar(metrics: OverlayDisplaySnapshot): LinearLayout {
        val barPaddingH = metrics.dpToPx(8)
        val barPaddingV = metrics.dpToPx(5)

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(barPaddingH, barPaddingV, barPaddingH, barPaddingV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60B0F17"))
                cornerRadius = metrics.dpToPx(24).toFloat()
                setStroke((1.5f * metrics.density).roundToInt().coerceAtLeast(1), Color.parseColor("#66FFFFFF"))
            }

            btnQuickSwitchCamera = createQuickActionButton(
                metrics = metrics,
                iconRes = R.drawable.ic_camera_switch,
                iconTint = Color.WHITE,
                bgTint = Color.parseColor("#3322D3EE"),
                strokeTint = Color.parseColor("#8822D3EE"),
                description = "Alternar câmera (Frontal, Traseira ou USB)"
            ) {
                onCameraSwitchQuickClicked()
                scheduleAutoHideControls()
            }

            btnQuickShape = createQuickActionButton(
                metrics = metrics,
                iconRes = android.R.drawable.ic_menu_crop,
                iconTint = Color.WHITE,
                bgTint = Color.parseColor("#24FFFFFF"),
                strokeTint = Color.parseColor("#44FFFFFF"),
                description = "Alternar formato da webcam"
            ) {
                val values = FacecamShape.entries
                val next = values[(values.indexOf(currentShape) + 1) % values.size]
                currentShape = next
                applyVisualStyle(updateWindow = true)
                onShapeQuickCycled(next)
                scheduleAutoHideControls()
            }

            btnQuickRotate = createQuickActionButton(
                metrics = metrics,
                iconRes = android.R.drawable.ic_menu_rotate,
                iconTint = Color.parseColor("#67E8F9"),
                bgTint = Color.parseColor("#2622D3EE"),
                strokeTint = Color.parseColor("#6622D3EE"),
                description = "Girar webcam em 90 graus"
            ) {
                val nextRot = (currentRotationDegrees + 90) % 360
                currentRotationDegrees = nextRot
                applyVideoTransformMatrix()
                onRotationQuickCycled(nextRot)
                scheduleAutoHideControls()
            }

            btnQuickClose = createQuickActionButton(
                metrics = metrics,
                iconRes = android.R.drawable.ic_menu_close_clear_cancel,
                iconTint = Color.parseColor("#FCA5A5"),
                bgTint = Color.parseColor("#2EF87171"),
                strokeTint = Color.parseColor("#77F87171"),
                description = "Fechar webcam flutuante"
            ) {
                cancelAutoHideControls()
                onClose()
            }

            addView(btnQuickSwitchCamera)
            addView(btnQuickShape)
            addView(btnQuickRotate)
            addView(btnQuickClose)
        }
    }

    private fun buildCornerResizeHandle(metrics: OverlayDisplaySnapshot): TextView {
        return TextView(context).apply {
            text = "⤢"
            setTextColor(Color.parseColor("#67E8F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = "Arraste para redimensionar a webcam"
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60B0F17"))
                cornerRadius = metrics.dpToPx(12).toFloat()
                setStroke((1.5f * metrics.density).roundToInt().coerceAtLeast(1), Color.parseColor("#CC22D3EE"))
            }
        }
    }

    /**
     * Mantém os controles rápidos em 40dp com alto contraste para mouse no Samsung DeX,
     * mas adapta dinamicamente posicionamento e dimensões nos tamanhos compactos (ex.: 60%, 1:1 ou Círculo)
     * garantindo ZERO sobreposição e ZERO corte dentro dos limites da janela.
     */
    private fun updateQuickControlsLayout(
        metrics: OverlayDisplaySnapshot,
        widthPx: Int,
        heightPx: Int
    ) {
        val targetBtnPx = metrics.dpToPx(40)
        val targetHandlePx = metrics.dpToPx(40)
        val targetGapPx = metrics.dpToPx(6)
        val targetPadHPx = metrics.dpToPx(8)
        val targetPadVPx = metrics.dpToPx(5)
        val outerMarginPx = metrics.dpToPx(6)

        val idealBarW = (targetBtnPx * 4) + (targetGapPx * 3) + (targetPadHPx * 2)
        val idealBarH = targetBtnPx + (targetPadVPx * 2)

        val fitsBottomSideBySide = widthPx >= (idealBarW + targetHandlePx + outerMarginPx * 3) &&
            heightPx >= (idealBarH + outerMarginPx * 2)

        val btnPx: Int
        val handlePx: Int
        val gapPx: Int
        val padHPx: Int
        val padVPx: Int
        val barLp: LayoutParams
        val handleLp: LayoutParams

        if (fitsBottomSideBySide) {
            btnPx = targetBtnPx
            handlePx = targetHandlePx
            gapPx = targetGapPx
            padHPx = targetPadHPx
            padVPx = targetPadVPx

            val fitsCenteredWithoutOverlap = widthPx >= (idealBarW + (targetHandlePx + outerMarginPx * 2) * 2)
            barLp = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                if (fitsCenteredWithoutOverlap) {
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                } else {
                    Gravity.BOTTOM or Gravity.START
                }
            ).apply {
                bottomMargin = outerMarginPx
                if (!fitsCenteredWithoutOverlap) {
                    leftMargin = outerMarginPx
                }
            }
            handleLp = LayoutParams(handlePx, handlePx, Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = outerMarginPx
                bottomMargin = outerMarginPx
            }
        } else {
            // Separação vertical limpa (barra com 4 botões no topo + alça no canto inferior direito):
            // garante que mesmo em 60% (1:1, Círculo ou 16:9) nunca haja sobreposição nem recorte.
            val compactMargin = metrics.dpToPx(3)
            gapPx = if (widthPx >= metrics.dpToPx(170)) targetGapPx else metrics.dpToPx(2)
            padHPx = if (widthPx >= metrics.dpToPx(170)) targetPadHPx else metrics.dpToPx(3)
            padVPx = if (heightPx >= metrics.dpToPx(105)) targetPadVPx else metrics.dpToPx(2)

            val maxBtnByWidth = ((widthPx - compactMargin * 2 - padHPx * 2 - gapPx * 3) / 4)
                .coerceAtLeast(metrics.dpToPx(14))
            val maxSlotByHeight = ((heightPx - compactMargin * 3 - padVPx * 2) / 2)
                .coerceAtLeast(metrics.dpToPx(16))

            btnPx = minOf(targetBtnPx, maxBtnByWidth, maxSlotByHeight)
            handlePx = minOf(
                targetHandlePx,
                maxSlotByHeight,
                (widthPx / 3).coerceAtLeast(metrics.dpToPx(20))
            )

            barLp = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = compactMargin
            }
            handleLp = LayoutParams(handlePx, handlePx, Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = compactMargin
                bottomMargin = compactMargin
            }
        }

        currentQuickButtonSizePx = btnPx
        currentResizeHandleSizePx = handlePx

        quickControlsBar.setPadding(padHPx, padVPx, padHPx, padVPx)
        (quickControlsBar.background as? GradientDrawable)?.cornerRadius = ((btnPx + padVPx * 2) / 2f)

        val iconPad = (btnPx * 0.20f).roundToInt().coerceAtLeast(metrics.dpToPx(2))
        listOf(btnQuickSwitchCamera, btnQuickShape, btnQuickRotate, btnQuickClose).forEachIndexed { index, button ->
            button.setPadding(iconPad, iconPad, iconPad, iconPad)
            button.layoutParams = LinearLayout.LayoutParams(btnPx, btnPx).apply {
                if (index > 0) {
                    leftMargin = gapPx
                }
            }
        }

        cornerResizeHandle.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (handlePx >= metrics.dpToPx(36)) 18f else 14f
        )
        quickControlsBar.layoutParams = barLp
        cornerResizeHandle.layoutParams = handleLp
    }

    private fun baseWidthDpForCurrentShape(): Int {
        return when (currentShape) {
            FacecamShape.RECTANGLE_16_9, FacecamShape.ROUNDED_RECT -> BASE_WIDE_WIDTH_DP
            FacecamShape.SQUARE_1_1, FacecamShape.CIRCLE -> BASE_SQUARE_WIDTH_DP
        }
    }

    /**
     * TAREFA 3.3: Calcula e aplica novo percentual de tamanho (60%–300%) ao arrastar a alça do canto inferior direito,
     * respeitando o teto de 94% da largura da tela e atualizando layout e matriz do TextureView.
     */
    fun applyResizeDragDeltaPx(startWidthPx: Int, dxPx: Float, dyPx: Float): Int {
        val metrics = metricsProvider()
        val effectiveDeltaPx = if (abs(dxPx) >= abs(dyPx * currentShape.aspectRatio)) {
            dxPx
        } else {
            dyPx * currentShape.aspectRatio
        }
        val desiredWidthPx = (startWidthPx + effectiveDeltaPx)
            .roundToInt()
            .coerceIn(metrics.dpToPx(64), metrics.maxAllowedWidthPx)

        val baseWidthPx = (baseWidthDpForCurrentShape() * metrics.density).coerceAtLeast(1f)
        val rawPercent = ((desiredWidthPx / baseWidthPx) * 100f).roundToInt()
        val clampedPercent = SettingsPreferences.sanitizeFacecamSizePercent(rawPercent)
        if (clampedPercent != currentSizePercent) {
            currentSizePercent = clampedPercent
            applyVisualStyle(updateWindow = true)
            onSizePercentLiveChanged(clampedPercent)
        }
        return currentSizePercent
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCornerResizeTouchListener() {
        cornerResizeHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isResizingFromCorner = true
                    cancelAutoHideControls()
                    resizeStartWidthPx = currentWidthPx
                    resizeStartRawX = event.rawX
                    resizeStartRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - resizeStartRawX
                    val dy = event.rawY - resizeStartRawY
                    applyResizeDragDeltaPx(resizeStartWidthPx, dx, dy)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isResizingFromCorner = false
                    onSizePercentQuickChanged(currentSizePercent)
                    scheduleAutoHideControls()
                    true
                }
                else -> false
            }
        }
    }

    private fun startOrRestartController(surface: SurfaceTexture, width: Int, height: Int) {
        if (isReleased) return
        sourceController?.release()
        sourceController = null

        val listener = object : FacecamControllerListener {
            override fun onVideoSizeChanged(width: Int, height: Int, intrinsicRotationDegrees: Int) {
                if (isReleased) return
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                }
                this@FacecamOverlayView.intrinsicRotationDegrees = intrinsicRotationDegrees
                applyVideoTransformMatrix()
            }

            override fun onSupportedResolutionsChanged(resolutions: List<UvcResolutionOption>) {
                if (isReleased) return
                onSupportedResolutionsChanged.invoke(resolutions)
            }

            override fun onControllerError(message: String) {
                if (isReleased) return
                statusLabel.text = message
                statusLabel.visibility = View.VISIBLE
                onControllerError.invoke(message)
            }

            override fun onControllerWarning(message: String) {
                if (isReleased) return
                onControllerWarning.invoke(message)
            }

            override fun onUsbDisconnected() {
                if (isReleased) return
                onUsbDisconnected.invoke()
            }
        }

        val controller: FacecamSourceController? = when (currentSource) {
            FacecamSourceType.INTERNAL_FRONT, FacecamSourceType.INTERNAL_BACK -> {
                InternalCameraController(
                    context = appContext,
                    lifecycleOwner = lifecycleOwner,
                    activeSource = currentSource,
                    listener = listener
                )
            }
            FacecamSourceType.USB_UVC -> {
                val device = initialUsbDevice
                if (device != null) {
                    LazyUvcControllerFactory.createSafe(
                        context = appContext,
                        usbDevice = device,
                        desiredResolution = currentUsbResolution,
                        listener = listener
                    )
                } else {
                    val msg = "Nenhuma câmera USB conectada ou autorizada."
                    statusLabel.text = msg
                    statusLabel.visibility = View.VISIBLE
                    onControllerError.invoke(msg)
                    null
                }
            }
        }

        sourceController = controller
        controller?.start(surface, width, height)
    }

    fun applyConfig(settings: RecordingSettings) {
        currentShape = settings.facecamShape
        currentSizePercent = SettingsPreferences.sanitizeFacecamSizePercent(settings.facecamSizePercent)
        currentOpacityPercent = SettingsPreferences.sanitizeFacecamOpacityPercent(settings.facecamOpacityPercent)
        currentMirrorHorizontal = settings.facecamMirrorHorizontal
        currentRotationDegrees = SettingsPreferences.sanitizeFacecamRotation(settings.facecamRotationDegrees)

        val newRes = UvcResolutionOption(
            width = settings.facecamUsbWidth,
            height = settings.facecamUsbHeight,
            fps = settings.facecamUsbFps,
            isMjpeg = true
        )
        val resolutionChanged = currentSource == FacecamSourceType.USB_UVC &&
            (newRes.width != currentUsbResolution.width ||
                newRes.height != currentUsbResolution.height ||
                newRes.fps != currentUsbResolution.fps)
        currentUsbResolution = newRes

        applyVisualStyle(updateWindow = true)
        applyVideoTransformMatrix()

        if (resolutionChanged) {
            sourceController?.updateUsbResolution(newRes)
        }
    }

    private fun applyVisualStyle(updateWindow: Boolean) {
        val metrics = metricsProvider()
        val scale = currentSizePercent / 100f
        val baseWidthDp = baseWidthDpForCurrentShape()

        var targetWidth = metrics.scaledDp(baseWidthDp, scale)
        var targetHeight = (targetWidth / currentShape.aspectRatio).roundToInt().coerceAtLeast(metrics.dpToPx(64))

        val maxW = metrics.maxAllowedWidthPx
        val maxH = (metrics.heightPixels * 0.82f).roundToInt().coerceAtLeast(metrics.dpToPx(120))
        if (targetWidth > maxW) {
            val ratio = maxW.toFloat() / targetWidth.toFloat()
            targetWidth = maxW
            targetHeight = (targetHeight * ratio).roundToInt().coerceAtLeast(metrics.dpToPx(64))
        }
        if (targetHeight > maxH) {
            val ratio = maxH.toFloat() / targetHeight.toFloat()
            targetHeight = maxH
            targetWidth = (targetWidth * ratio).roundToInt().coerceAtLeast(metrics.dpToPx(64))
        }

        currentWidthPx = targetWidth.coerceAtLeast(metrics.dpToPx(64))
        currentHeightPx = targetHeight.coerceAtLeast(metrics.dpToPx(64))

        // Dimensões explícitas em pixels (> 0) na janela, no contêiner e no TextureView
        // para impedir colapso 0x0 com WRAP_CONTENT no display secundário do Samsung DeX
        layoutParams.width = currentWidthPx
        layoutParams.height = currentHeightPx
        webcamContainer.layoutParams = LayoutParams(currentWidthPx, currentHeightPx)
        textureView.layoutParams = LayoutParams(currentWidthPx, currentHeightPx)

        val cornerRadiusPx = when (currentShape) {
            FacecamShape.RECTANGLE_16_9 -> metrics.dpToPx(6).toFloat()
            FacecamShape.SQUARE_1_1 -> metrics.dpToPx(12).toFloat()
            FacecamShape.ROUNDED_RECT -> metrics.dpToPx(20).toFloat()
            FacecamShape.CIRCLE -> (minOf(targetWidth, targetHeight) / 2f)
        }

        webcamContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (currentShape == FacecamShape.CIRCLE) {
                    outline.setOval(0, 0, view.width, view.height)
                } else {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
        }
        webcamContainer.invalidateOutline()

        borderOverlay.background = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            shape = if (currentShape == FacecamShape.CIRCLE) {
                GradientDrawable.OVAL
            } else {
                GradientDrawable.RECTANGLE
            }
            if (currentShape != FacecamShape.CIRCLE) {
                cornerRadius = cornerRadiusPx
            }
            setStroke(
                metrics.dpToPx(2),
                if (currentSource == FacecamSourceType.USB_UVC) {
                    Color.parseColor("#CC22D3EE")
                } else {
                    Color.parseColor("#88FFFFFF")
                }
            )
        }

        alpha = (currentOpacityPercent / 100f).coerceIn(0.30f, 1.0f)

        updateQuickControlsLayout(metrics, currentWidthPx, currentHeightPx)
        requestLayout()
        clampPositionToScreen()

        if (updateWindow && isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(this, layoutParams) }
        }
        post { applyVideoTransformMatrix() }
    }

    /**
     * Aplica matriz de transformação no TextureView preservando proporção (center-crop),
     * espelhamento horizontal e rotação (0°, 90°, 180°, 270°).
     */
    fun applyVideoTransformMatrix() {
        val viewW = textureView.width.takeIf { it > 0 } ?: currentWidthPx
        val viewH = textureView.height.takeIf { it > 0 } ?: currentHeightPx
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) return

        val totalRotation = ((intrinsicRotationDegrees + currentRotationDegrees) % 360 + 360) % 360
        val cx = viewW / 2f
        val cy = viewH / 2f

        val bufW = videoWidth.toFloat()
        val bufH = videoHeight.toFloat()

        val matrix = Matrix()
        matrix.setScale(bufW / viewW.toFloat(), bufH / viewH.toFloat(), cx, cy)
        if (totalRotation != 0) {
            matrix.postRotate(totalRotation.toFloat(), cx, cy)
        }
        val rotatedW = if (totalRotation == 90 || totalRotation == 270) bufH else bufW
        val rotatedH = if (totalRotation == 90 || totalRotation == 270) bufW else bufH
        val fillScale = maxOf(viewW.toFloat() / rotatedW, viewH.toFloat() / rotatedH)
        matrix.postScale(fillScale, fillScale, cx, cy)
        if (currentMirrorHorizontal) {
            matrix.postScale(-1f, 1f, cx, cy)
        }

        textureView.setTransform(matrix)
    }

    private fun toggleQuickControls() {
        if (quickControlsBar.visibility == View.VISIBLE) {
            cancelAutoHideControls()
            quickControlsBar.visibility = View.GONE
            cornerResizeHandle.visibility = View.GONE
        } else {
            quickControlsBar.visibility = View.VISIBLE
            cornerResizeHandle.visibility = View.VISIBLE
            scheduleAutoHideControls()
        }
    }

    private fun scheduleAutoHideControls() {
        mainHandler.removeCallbacks(autoHideControlsRunnable)
        mainHandler.postDelayed(autoHideControlsRunnable, AUTO_HIDE_CONTROLS_DELAY_MS)
    }

    private fun cancelAutoHideControls() {
        mainHandler.removeCallbacks(autoHideControlsRunnable)
    }

    fun clampPositionToScreen() {
        val metrics = metricsProvider()
        val w = currentWidthPx.coerceAtLeast(metrics.dpToPx(80))
        val h = currentHeightPx.coerceAtLeast(metrics.dpToPx(64))
        val maxX = (metrics.widthPixels - w).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - h).coerceAtLeast(0)
        layoutParams.x = layoutParams.x.coerceIn(0, maxX)
        layoutParams.y = layoutParams.y.coerceIn(0, maxY)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchListener() {
        setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (abs(dx) > DRAG_THRESHOLD_PX || abs(dy) > DRAG_THRESHOLD_PX) {
                        isDragging = true
                        cancelAutoHideControls()
                    }
                    if (isDragging) {
                        layoutParams.x = initialX + dx.toInt()
                        layoutParams.y = initialY + dy.toInt()
                        clampPositionToScreen()
                        if (isAttachedToWindow) {
                            runCatching { windowManager.updateViewLayout(this, layoutParams) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        runCatching { SettingsPreferences.saveFacecamPosition(appContext, layoutParams.x, layoutParams.y) }
                        if (quickControlsBar.visibility == View.VISIBLE) {
                            scheduleAutoHideControls()
                        }
                    } else {
                        toggleQuickControls()
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }
    }

    fun release() {
        isReleased = true
        cancelAutoHideControls()
        sourceController?.release()
        sourceController = null
    }
}
