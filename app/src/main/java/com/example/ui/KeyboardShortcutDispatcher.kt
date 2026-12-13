package com.example.ui

import android.view.KeyEvent
import com.example.model.AudioCaptureMode

/**
 * Atalhos de teclado físico suportados no Samsung DeX quando a janela do DexRecorder está em foco.
 */
enum class DexKeyboardShortcut {
    START_RECORDING,
    STOP_RECORDING,
    PAUSE_RESUME_RECORDING,
    TOGGLE_FACECAM,
    SWITCH_CAMERA,
    TOGGLE_MIC,
    TOGGLE_BRUSH,
    TOGGLE_MINI_BAR_COLLAPSE,
    TOGGLE_HELP,
    CLOSE_HELP
}

/**
 * Resolutor puro e testável para atalhos de teclado físico no Samsung DeX.
 * - Ignora eventos repetidos (segurar tecla) e eventos diferentes de ACTION_DOWN.
 * - Ignora atalhos quando um campo de texto está em foco para não interferir na digitação.
 * - Suporta F1, Ctrl + / (KEYCODE_SLASH) e Ctrl + / do teclado numérico (KEYCODE_NUMPAD_DIVIDE)
 *   para excelente compatibilidade com teclados físicos ABNT2 / PT no Samsung DeX.
 */
object KeyboardShortcutDispatcher {

    fun resolveKeyEvent(
        event: KeyEvent,
        isTextInputFocused: Boolean,
        isHelpOpen: Boolean
    ): DexKeyboardShortcut? {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
            return null
        }
        return resolve(
            keyCode = event.keyCode,
            isCtrlPressed = event.isCtrlPressed,
            isShiftPressed = event.isShiftPressed,
            isAltPressed = event.isAltPressed,
            isTextInputFocused = isTextInputFocused,
            isHelpOpen = isHelpOpen
        )
    }

    fun resolve(
        keyCode: Int,
        isCtrlPressed: Boolean,
        isShiftPressed: Boolean,
        isAltPressed: Boolean,
        isTextInputFocused: Boolean,
        isHelpOpen: Boolean
    ): DexKeyboardShortcut? {
        if (isTextInputFocused || isAltPressed) return null

        // Escape fecha o painel lateral Ajuda quando aberto
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && isHelpOpen && !isCtrlPressed && !isShiftPressed) {
            return DexKeyboardShortcut.CLOSE_HELP
        }

        // F1 abre/fecha o painel lateral Ajuda
        if (keyCode == KeyEvent.KEYCODE_F1 && !isCtrlPressed && !isShiftPressed) {
            return DexKeyboardShortcut.TOGGLE_HELP
        }

        if (!isCtrlPressed) return null

        // Ctrl + / (tecla barra principal ou barra do teclado numérico, compatível com ABNT2/PT)
        if (keyCode == KeyEvent.KEYCODE_SLASH || keyCode == KeyEvent.KEYCODE_NUMPAD_DIVIDE) {
            return DexKeyboardShortcut.TOGGLE_HELP
        }

        return if (isShiftPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_C -> DexKeyboardShortcut.TOGGLE_FACECAM
                KeyEvent.KEYCODE_F -> DexKeyboardShortcut.SWITCH_CAMERA
                else -> null
            }
        } else {
            when (keyCode) {
                KeyEvent.KEYCODE_R -> DexKeyboardShortcut.START_RECORDING
                KeyEvent.KEYCODE_S -> DexKeyboardShortcut.STOP_RECORDING
                KeyEvent.KEYCODE_P -> DexKeyboardShortcut.PAUSE_RESUME_RECORDING
                KeyEvent.KEYCODE_M -> DexKeyboardShortcut.TOGGLE_MIC
                KeyEvent.KEYCODE_B -> DexKeyboardShortcut.TOGGLE_BRUSH
                KeyEvent.KEYCODE_H -> DexKeyboardShortcut.TOGGLE_MINI_BAR_COLLAPSE
                else -> null
            }
        }
    }

    /**
     * Alterna o microfone ligado/mudo preservando o áudio interno quando estiver configurado:
     * - MIXED_INTERNAL_MIC <-> INTERNAL_ONLY
     * - MIC_ONLY <-> MUTE
     */
    fun toggleMicrophoneMode(current: AudioCaptureMode): AudioCaptureMode {
        return when (current) {
            AudioCaptureMode.MIXED_INTERNAL_MIC -> AudioCaptureMode.INTERNAL_ONLY
            AudioCaptureMode.INTERNAL_ONLY -> AudioCaptureMode.MIXED_INTERNAL_MIC
            AudioCaptureMode.MIC_ONLY -> AudioCaptureMode.MUTE
            AudioCaptureMode.MUTE -> AudioCaptureMode.MIC_ONLY
        }
    }
}
