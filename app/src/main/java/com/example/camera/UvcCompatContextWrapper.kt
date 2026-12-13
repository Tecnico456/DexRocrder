package com.example.camera

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler

/**
 * TAREFA 1: Wrapper dedicado para blindar a biblioteca UVCAndroid (CameraHelper / USBMonitor)
 * contra SecurityException em Android 13/14/15/16 (targetSdk 34+) quando a biblioteca registra
 * BroadcastReceivers dinamicamente sem especificar RECEIVER_EXPORTED / RECEIVER_NOT_EXPORTED.
 *
 * - Sobrescreve ambas as sobrecargas sem flag de registerReceiver() delegando para super.registerReceiver(..., RECEIVER_EXPORTED) sem recursão.
 * - Mantém getApplicationContext() encapsulado neste mesmo wrapper para impedir escape via context.applicationContext.registerReceiver(...).
 */
class UvcCompatContextWrapper(base: Context) : ContextWrapper(base) {

    private val wrappedAppContext: Context by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val rawApp = base.applicationContext
        if (rawApp == null || rawApp === base) {
            this
        } else if (rawApp is UvcCompatContextWrapper) {
            rawApp
        } else {
            UvcCompatContextWrapper(rawApp)
        }
    }

    override fun getApplicationContext(): Context = wrappedAppContext

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun registerReceiver(
        receiver: BroadcastReceiver?,
        filter: IntentFilter?
    ): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            super.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            super.registerReceiver(receiver, filter)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun registerReceiver(
        receiver: BroadcastReceiver?,
        filter: IntentFilter?,
        broadcastPermission: String?,
        scheduler: Handler?
    ): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            super.registerReceiver(
                receiver,
                filter,
                broadcastPermission,
                scheduler,
                Context.RECEIVER_EXPORTED
            )
        } else {
            super.registerReceiver(receiver, filter, broadcastPermission, scheduler)
        }
    }
}
