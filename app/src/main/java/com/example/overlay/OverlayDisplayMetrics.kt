package com.example.overlay

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import com.example.model.FacecamDisplayTarget
import kotlin.math.roundToInt

/**
 * Snapshot imutável das métricas físicas reais do display onde o overlay está sendo anexado.
 */
data class OverlayDisplaySnapshot(
    val displayId: Int,
    val density: Float,
    val scaledDensity: Float,
    val widthPixels: Int,
    val heightPixels: Int
) {
    /**
     * TAREFA 3: Teto de segurança de 94% da largura útil do display atual para evitar recorte de botões em 300%.
     */
    val maxAllowedWidthPx: Int
        get() = (widthPixels * 0.94f).roundToInt().coerceAtLeast(dpToPx(180))

    fun dpToPx(dp: Int): Int {
        return (dp * density + 0.5f).toInt().coerceAtLeast(1)
    }

    fun scaledDp(baseDp: Int, scale: Float): Int {
        return (baseDp * scale * density).roundToInt().coerceAtLeast(1)
    }

    fun scaledSpPx(baseSp: Float, scale: Float): Float {
        return (baseSp * scale * scaledDensity).coerceAtLeast(1f)
    }
}

/**
 * Resultado acoplado de resolução de display + WindowContext + WindowManager,
 * garantindo que addView/updateViewLayout/removeView SEMPRE usem o WindowManager
 * obtido do MESMO WindowContext do display alvo (nunca misturando displays no Android 14–16).
 */
data class ResolvedOverlayContext(
    val context: Context,
    val windowManager: WindowManager?,
    val displayId: Int,
    val fellBackToDefaultDisplay: Boolean = false
)

/**
 * Resolve displays físicos reais (Celular vs Monitor Samsung DeX) excluindo estritamente
 * displays virtuais/privados (como o VirtualDisplay "DexRecorder" criado durante a gravação)
 * e construindo um WindowContext compatível com API 31–36.
 */
object OverlayDisplayMetrics {

    private const val TAG = "OverlayDisplayMetrics"

    private val EXCLUDED_VIRTUAL_DISPLAY_KEYWORDS = listOf(
        "dexrecorder",
        "screenrecord",
        "virtual",
        "mediaprojection"
    )

    @Volatile
    private var lastKnownExternalDisplayId: Int? = null

    fun rememberActiveDisplayId(displayId: Int?) {
        if (displayId != null && displayId != Display.DEFAULT_DISPLAY && displayId > 0) {
            lastKnownExternalDisplayId = displayId
        }
    }

    fun getLastKnownExternalDisplayId(): Int? = lastKnownExternalDisplayId

    internal fun clearLastKnownExternalDisplayIdForTest() {
        lastKnownExternalDisplayId = null
    }

    /**
     * Percorre a cadeia de ContextWrapper (ex.: ContextThemeWrapper dentro de ModalBottomSheet/Dialog do Compose)
     * para recuperar a Activity hospedeira e não perder o displayId real do Monitor Samsung DeX.
     */
    fun unwrapActivity(context: Context): Activity? {
        var current: Context? = context
        var depth = 0
        while (current is ContextWrapper && depth < 16) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next == null || next === current) break
            current = next
            depth++
        }
        return current as? Activity
    }

    fun getActiveDisplayId(context: Context): Int {
        val activity = unwrapActivity(context)
        val candidates = mutableListOf<Int>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { activity?.display?.displayId }.getOrNull()?.let { candidates.add(it) }
            runCatching { context.display?.displayId }.getOrNull()?.let { candidates.add(it) }
        }
        runCatching { activity?.window?.decorView?.display?.displayId }.getOrNull()?.let { candidates.add(it) }
        if (activity != null) {
            @Suppress("DEPRECATION")
            runCatching { activity.windowManager?.defaultDisplay?.displayId }.getOrNull()?.let { candidates.add(it) }
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        runCatching { wm?.defaultDisplay?.displayId }.getOrNull()?.let { candidates.add(it) }

        val resolved = candidates.firstOrNull { it != Display.DEFAULT_DISPLAY && it > 0 }
            ?: candidates.firstOrNull { it >= 0 }
            ?: Display.DEFAULT_DISPLAY

        rememberActiveDisplayId(resolved)
        return resolved
    }

    /**
     * Regra pura (testável em JVM/Robolectric) para identificar displays virtuais, privados ou desligados
     * que NUNCA devem ser selecionados como Monitor Samsung DeX (ex.: VirtualDisplay do MediaProjection).
     */
    fun isVirtualOrPrivateDisplay(
        displayId: Int,
        flags: Int,
        state: Int,
        name: String?
    ): Boolean {
        if (displayId < 0) return true
        if (state == Display.STATE_OFF) return true
        if ((flags and Display.FLAG_PRIVATE) != 0) return true
        val normalizedName = name?.lowercase().orEmpty()
        if (normalizedName.isNotEmpty() &&
            EXCLUDED_VIRTUAL_DISPLAY_KEYWORDS.any { keyword -> normalizedName.contains(keyword) }
        ) {
            return true
        }
        return false
    }

    /**
     * Retorna true somente se o Display for um monitor externo físico válido (!= DEFAULT_DISPLAY,
     * ligado e não virtual/privado).
     */
    fun isValidExternalPhysicalDisplay(display: Display?): Boolean {
        if (display == null) return false
        if (display.displayId == Display.DEFAULT_DISPLAY) return false
        return runCatching {
            !isVirtualOrPrivateDisplay(
                displayId = display.displayId,
                flags = display.flags,
                state = display.state,
                name = display.name
            )
        }.getOrDefault(false)
    }

    /**
     * Resolve o display físico do Monitor Samsung DeX na ordem estrita de prioridade:
     * 1) preferredActiveDisplayId recebido da Activity (ou último display DeX válido conhecido),
     *    se for físico, != DEFAULT_DISPLAY, != STATE_OFF e não virtual/privado;
     * 2) DisplayManager.getDisplays(DISPLAY_CATEGORY_PRESENTATION) filtrado contra virtuais/privados;
     * 3) DisplayManager.displays filtrado estritamente contra FLAG_PRIVATE e nomes de VirtualDisplay.
     */
    fun resolveDeXExternalDisplay(
        baseContext: Context,
        preferredActiveDisplayId: Int? = null
    ): Display? {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            ?: return null

        // 1ª prioridade: activeDisplayId real vindo da janela da Activity (ou último display DeX conhecido)
        val candidateIds = listOfNotNull(
            preferredActiveDisplayId?.takeIf { it != Display.DEFAULT_DISPLAY },
            lastKnownExternalDisplayId?.takeIf { it != Display.DEFAULT_DISPLAY && it != preferredActiveDisplayId }
        )
        for (id in candidateIds) {
            val requested = runCatching { displayManager.getDisplay(id) }.getOrNull()
            if (isValidExternalPhysicalDisplay(requested)) {
                return requested
            }
        }

        // 2ª prioridade: categoria PRESENTATION (monitores externos HDMI / USB-C / Samsung DeX)
        val presentationDisplays = runCatching {
            displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        }.getOrNull().orEmpty()
        presentationDisplays.firstOrNull { isValidExternalPhysicalDisplay(it) }?.let { return it }

        // 3ª prioridade: todos os displays filtrando estritamente virtuais/privados
        val allDisplays = runCatching { displayManager.displays }.getOrNull().orEmpty()
        return allDisplays.firstOrNull { isValidExternalPhysicalDisplay(it) }
    }

    fun hasExternalDeXDisplay(baseContext: Context): Boolean {
        return resolveDeXExternalDisplay(baseContext, null) != null
    }

    /**
     * Cria um WindowContext real para TYPE_APPLICATION_OVERLAY na API 30/31+,
     * indispensável para anexar overlays em displays secundários (Samsung DeX) no Android 12–16.
     */
    fun createOverlayWindowContext(baseContext: Context, targetDisplay: Display): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                return baseContext.createWindowContext(
                    targetDisplay,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
            }.onFailure { err ->
                Log.w(TAG, "createWindowContext(baseContext, display=${targetDisplay.displayId}) falhou", err)
            }
            val appCtx = baseContext.applicationContext
            if (appCtx != null && appCtx !== baseContext) {
                runCatching {
                    return appCtx.createWindowContext(
                        targetDisplay,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        null
                    )
                }.onFailure { err ->
                    Log.w(TAG, "createWindowContext(appContext, display=${targetDisplay.displayId}) falhou", err)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val displayCtx = baseContext.createDisplayContext(targetDisplay)
                return displayCtx.createWindowContext(
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
            }.onFailure { err ->
                Log.w(TAG, "createDisplayContext+createWindowContext(display=${targetDisplay.displayId}) falhou", err)
            }
        }
        return runCatching {
            baseContext.createDisplayContext(targetDisplay)
        }.getOrDefault(baseContext)
    }

    private fun buildResolvedOverlayContext(
        baseContext: Context,
        targetDisplay: Display?,
        fellBackToDefault: Boolean = false
    ): ResolvedOverlayContext {
        if (targetDisplay == null) {
            val wm = baseContext.getSystemService(WindowManager::class.java)
                ?: (baseContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            return ResolvedOverlayContext(
                context = baseContext,
                windowManager = wm,
                displayId = Display.DEFAULT_DISPLAY,
                fellBackToDefaultDisplay = fellBackToDefault
            )
        }
        val windowCtx = createOverlayWindowContext(baseContext, targetDisplay)
        val windowWm = windowCtx.getSystemService(WindowManager::class.java)
            ?: (windowCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        return ResolvedOverlayContext(
            context = windowCtx,
            windowManager = windowWm,
            displayId = targetDisplay.displayId,
            fellBackToDefaultDisplay = fellBackToDefault
        )
    }

    fun resolveDisplayById(
        baseContext: Context,
        preferredDisplayId: Int?,
        fallbackWindowManager: WindowManager? = null
    ): Display? {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (preferredDisplayId != null && displayManager != null) {
            val requested = runCatching { displayManager.getDisplay(preferredDisplayId) }.getOrNull()
            if (requested != null) {
                if (requested.displayId == Display.DEFAULT_DISPLAY && requested.state != Display.STATE_OFF) {
                    return requested
                }
                if (isValidExternalPhysicalDisplay(requested)) {
                    return requested
                }
            }
        }
        return resolveTargetDisplay(baseContext, fallbackWindowManager)
    }

    fun resolveDisplayForFacecamTarget(
        baseContext: Context,
        target: FacecamDisplayTarget,
        fallbackWindowManager: WindowManager? = null,
        preferredActiveDisplayId: Int? = null
    ): Display? {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (displayManager != null) {
            when (target) {
                FacecamDisplayTarget.PHONE_SCREEN -> {
                    displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.let { return it }
                }
                FacecamDisplayTarget.DEX_MONITOR -> {
                    resolveDeXExternalDisplay(baseContext, preferredActiveDisplayId)?.let { return it }
                    displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.let { return it }
                }
            }
        }
        return resolveTargetDisplay(baseContext, fallbackWindowManager)
    }

    /**
     * Resolve WindowContext + WindowManager estritamente pareados para a Facecam no display alvo.
     */
    fun resolveFacecamDisplayContextWithInfo(
        baseContext: Context,
        target: FacecamDisplayTarget,
        preferredActiveDisplayId: Int? = null,
        fallbackWindowManager: WindowManager? = null
    ): ResolvedOverlayContext {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return when (target) {
            FacecamDisplayTarget.PHONE_SCREEN -> {
                val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                    ?: resolveTargetDisplay(baseContext, fallbackWindowManager)
                buildResolvedOverlayContext(baseContext, defaultDisplay, fellBackToDefault = false)
            }
            FacecamDisplayTarget.DEX_MONITOR -> {
                val external = resolveDeXExternalDisplay(baseContext, preferredActiveDisplayId)
                if (external != null) {
                    buildResolvedOverlayContext(baseContext, external, fellBackToDefault = false)
                } else {
                    val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                        ?: resolveTargetDisplay(baseContext, fallbackWindowManager)
                    buildResolvedOverlayContext(baseContext, defaultDisplay, fellBackToDefault = true)
                }
            }
        }
    }

    fun resolveFacecamDisplayContext(
        baseContext: Context,
        target: FacecamDisplayTarget,
        fallbackWindowManager: WindowManager? = null,
        preferredActiveDisplayId: Int? = null
    ): Context {
        return resolveFacecamDisplayContextWithInfo(
            baseContext = baseContext,
            target = target,
            preferredActiveDisplayId = preferredActiveDisplayId,
            fallbackWindowManager = fallbackWindowManager
        ).context
    }

    /**
     * Resolve o display da Mini Barra Flutuante / Mini Controle (priorizando o Monitor DeX
     * quando o modo DeX ou monitor externo físico está ativo, sempre rejeitando VirtualDisplays).
     */
    fun resolveDexMiniBarDisplayContext(
        baseContext: Context,
        preferredActiveDisplayId: Int? = null,
        preferDeXMonitor: Boolean = true
    ): ResolvedOverlayContext {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (preferDeXMonitor) {
            val external = resolveDeXExternalDisplay(baseContext, preferredActiveDisplayId)
            if (external != null) {
                return buildResolvedOverlayContext(baseContext, external, fellBackToDefault = false)
            }
        }
        val requested = preferredActiveDisplayId?.let { id ->
            runCatching { displayManager?.getDisplay(id) }.getOrNull()
        }?.takeIf {
            it.displayId == Display.DEFAULT_DISPLAY || isValidExternalPhysicalDisplay(it)
        }
        val chosen = requested ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        return buildResolvedOverlayContext(
            baseContext = baseContext,
            targetDisplay = chosen,
            fellBackToDefault = preferDeXMonitor && chosen?.displayId == Display.DEFAULT_DISPLAY
        )
    }

    fun resolveDefaultDisplayContextWithInfo(baseContext: Context): ResolvedOverlayContext {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        return buildResolvedOverlayContext(baseContext, defaultDisplay, fellBackToDefault = true)
    }

    fun resolveDefaultDisplayWindowContext(baseContext: Context): Context {
        return resolveDefaultDisplayContextWithInfo(baseContext).context
    }

    fun resolveTargetDisplay(baseContext: Context, windowManager: WindowManager? = null): Display? {
        val displayManager = baseContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

        val ctxDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { baseContext.display }.getOrNull()
        } else {
            null
        }
        @Suppress("DEPRECATION")
        val wmDisplay = runCatching { windowManager?.defaultDisplay }.getOrNull()

        val candidateId = ctxDisplay?.displayId
            ?: wmDisplay?.displayId
            ?: Display.DEFAULT_DISPLAY

        return displayManager?.getDisplay(candidateId)
            ?: ctxDisplay
            ?: wmDisplay
            ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    /**
     * Cria um WindowContext/DisplayContext vinculado ao display alvo (respeitando preferredDisplayId
     * quando a Activity está aberta no Samsung DeX) para que addView e métricas usem a tela correta.
     */
    fun resolveOverlayDisplayContext(
        baseContext: Context,
        windowManager: WindowManager? = null,
        preferredDisplayId: Int? = null
    ): Context {
        val targetDisplay = resolveDisplayById(baseContext, preferredDisplayId, windowManager)
            ?: return baseContext
        return createOverlayWindowContext(baseContext, targetDisplay)
    }

    /**
     * Lê as DisplayMetrics físicas reais do display alvo (density, scaledDensity, largura e altura).
     */
    fun readMetrics(context: Context, windowManager: WindowManager? = null): OverlayDisplaySnapshot {
        val fallbackMetrics = context.resources.displayMetrics
        val targetDisplay = resolveTargetDisplay(context, windowManager)

        val realMetrics = DisplayMetrics()
        var hasRealMetrics = false
        if (targetDisplay != null) {
            hasRealMetrics = runCatching {
                @Suppress("DEPRECATION")
                targetDisplay.getRealMetrics(realMetrics)
                realMetrics.density > 0f && realMetrics.widthPixels > 0 && realMetrics.heightPixels > 0
            }.getOrDefault(false)
        }

        val ctxAlreadyMatchesDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && targetDisplay != null) {
            runCatching { context.display?.displayId == targetDisplay.displayId }.getOrDefault(false)
        } else {
            false
        }

        val displayContextMetrics = when {
            ctxAlreadyMatchesDisplay -> fallbackMetrics
            targetDisplay != null -> runCatching {
                context.createDisplayContext(targetDisplay).resources.displayMetrics
            }.getOrNull()
            else -> null
        }

        var windowMetricsDensity: Float? = null
        var windowMetricsWidth: Int? = null
        var windowMetricsHeight: Int? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
            runCatching {
                val wmMetrics = windowManager.currentWindowMetrics
                val bounds = wmMetrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    windowMetricsWidth = bounds.width()
                    windowMetricsHeight = bounds.height()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val d = wmMetrics.density
                    if (d > 0f) {
                        windowMetricsDensity = d
                    }
                }
            }
        }

        val chosenDensity = when {
            hasRealMetrics && realMetrics.density > 0f -> realMetrics.density
            windowMetricsDensity != null && windowMetricsDensity!! > 0f -> windowMetricsDensity!!
            displayContextMetrics != null && displayContextMetrics.density > 0f -> displayContextMetrics.density
            else -> fallbackMetrics.density.coerceAtLeast(1f)
        }

        val fontScale = context.resources.configuration.fontScale.takeIf { it > 0f } ?: 1f
        val chosenScaledDensity = (chosenDensity * fontScale).coerceAtLeast(1f)

        val chosenWidth = windowMetricsWidth ?: when {
            hasRealMetrics && realMetrics.widthPixels > 0 -> realMetrics.widthPixels
            displayContextMetrics != null && displayContextMetrics.widthPixels > 0 -> displayContextMetrics.widthPixels
            else -> fallbackMetrics.widthPixels
        }
        val chosenHeight = windowMetricsHeight ?: when {
            hasRealMetrics && realMetrics.heightPixels > 0 -> realMetrics.heightPixels
            displayContextMetrics != null && displayContextMetrics.heightPixels > 0 -> displayContextMetrics.heightPixels
            else -> fallbackMetrics.heightPixels
        }

        val minSafePx = (320 * chosenDensity).roundToInt().coerceAtLeast(320)
        return OverlayDisplaySnapshot(
            displayId = targetDisplay?.displayId ?: Display.DEFAULT_DISPLAY,
            density = chosenDensity,
            scaledDensity = chosenScaledDensity,
            widthPixels = chosenWidth.coerceAtLeast(minSafePx),
            heightPixels = chosenHeight.coerceAtLeast(minSafePx)
        )
    }
}
