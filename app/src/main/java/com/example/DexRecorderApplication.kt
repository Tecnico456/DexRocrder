package com.example

import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import com.example.data.AppDatabase
import com.example.data.VideoRepository
import com.example.diagnostics.CrashDiagnosticsStore
import com.example.model.SettingsPreferences
import com.example.service.ScreenRecordingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DexRecorderApplication : Application() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database by lazy { AppDatabase.getDatabase(this) }
    val videoRepository by lazy { VideoRepository(database.recordedVideoDao(), this) }

    override fun onCreate() {
        super.onCreate()
        // TAREFA 2: Instala captura de crash Java/Kotlin (commit síncrono) e inspeciona crashes nativos (API 30+)
        CrashDiagnosticsStore.installAndInspect(this)

        // Carrega imediatamente as configurações salvas do SharedPreferences na inicialização
        ScreenRecordingService.currentSettings = SettingsPreferences.load(this)

        // Auto-purge any videos left in trash for more than 3 days
        applicationScope.launch {
            try {
                videoRepository.purgeExpiredTrash()
            } catch (e: Exception) {
                // Log and ignore
            }
        }
    }

    /**
     * TAREFA 1: Proteção global em Application contra bibliotecas legadas (como UVCAndroid/USBMonitor)
     * que chamam applicationContext.registerReceiver(...) sem flags em Android 13/14/15/16.
     * Chama super.registerReceiver(..., RECEIVER_EXPORTED) diretamente sem recursão.
     */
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
