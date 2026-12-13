package com.example.camera

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.UsbCameraDeviceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * TAREFA 2: Filtro puro e testável de dispositivos UVC (USB Video Class - classe 14).
 * Reconhece webcams e placas de captura HDMI-USB tanto quando reportam USB_CLASS_VIDEO no
 * nível do dispositivo quanto quando reportam 0xEF (Miscellaneous) e expõem classe 14 em
 * qualquer interface interna.
 */
object UsbUvcDetector {

    fun isUvcDevice(deviceClass: Int, interfaceClasses: List<Int>): Boolean {
        if (deviceClass == UsbConstants.USB_CLASS_VIDEO) return true
        return interfaceClasses.any { it == UsbConstants.USB_CLASS_VIDEO }
    }

    fun isUvcDevice(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_VIDEO) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_VIDEO) {
                return true
            }
        }
        return false
    }

    fun buildDeviceDisplayName(productName: String?, vendorId: Int, productId: Int): String {
        val cleaned = productName?.trim()
        if (!cleaned.isNullOrEmpty()) return cleaned
        return "Câmera USB (%04X:%04X)".format(vendorId, productId)
    }

    fun toDeviceInfo(device: UsbDevice, hasPermission: Boolean): UsbCameraDeviceInfo {
        val product = runCatching { device.productName }.getOrNull()
        return UsbCameraDeviceInfo(
            deviceId = device.deviceId,
            deviceName = device.deviceName,
            vendorId = device.vendorId,
            productId = device.productId,
            displayName = buildDeviceDisplayName(product, device.vendorId, device.productId),
            hasPermission = hasPermission
        )
    }
}

enum class UsbPermissionRequestResult {
    ALREADY_GRANTED,
    REQUESTED,
    CAMERA_PERMISSION_REQUIRED,
    NO_DEVICE_FOUND
}

/**
 * Gerenciador Plug & Play de câmeras USB (UVC) compatível com Android 14/15 (API 34/35):
 * - Nunca chama UsbManager.requestPermission() antes de confirmar android.permission.CAMERA.
 * - Usa Intent explícito (.setPackage(context.packageName)) + PendingIntent.FLAG_MUTABLE.
 * - Registra ACTION_USB_PERMISSION com RECEIVER_NOT_EXPORTED e ATTACH/DETACH com RECEIVER_EXPORTED.
 */
object UsbCameraDeviceManager {
    private const val TAG = "UsbCameraDeviceManager"
    const val ACTION_USB_PERMISSION = "com.example.action.USB_CAMERA_PERMISSION"

    private val _connectedDevices = MutableStateFlow<List<UsbCameraDeviceInfo>>(emptyList())
    val connectedDevices: StateFlow<List<UsbCameraDeviceInfo>> = _connectedDevices.asStateFlow()

    private val _usbStatusEvent = MutableStateFlow<String?>(null)
    val usbStatusEvent: StateFlow<String?> = _usbStatusEvent.asStateFlow()

    @Volatile
    private var isRegistered = false
    private var registeredContext: Context? = null

    private val detachListeners = mutableListOf<(UsbDevice) -> Unit>()
    private val permissionGrantedListeners = mutableListOf<(UsbDevice) -> Unit>()

    fun addDetachListener(listener: (UsbDevice) -> Unit) {
        synchronized(detachListeners) {
            if (!detachListeners.contains(listener)) detachListeners.add(listener)
        }
    }

    fun removeDetachListener(listener: (UsbDevice) -> Unit) {
        synchronized(detachListeners) {
            detachListeners.remove(listener)
        }
    }

    fun addPermissionGrantedListener(listener: (UsbDevice) -> Unit) {
        synchronized(permissionGrantedListeners) {
            if (!permissionGrantedListeners.contains(listener)) permissionGrantedListeners.add(listener)
        }
    }

    fun removePermissionGrantedListener(listener: (UsbDevice) -> Unit) {
        synchronized(permissionGrantedListeners) {
            permissionGrantedListeners.remove(listener)
        }
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != ACTION_USB_PERMISSION) return
            val device = extractUsbDevice(intent)
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            refreshDevices(context)
            if (device != null && granted) {
                Log.d(TAG, "USB permission granted for ${device.deviceName}")
                val name = UsbUvcDetector.buildDeviceDisplayName(
                    runCatching { device.productName }.getOrNull(),
                    device.vendorId,
                    device.productId
                )
                _usbStatusEvent.value = "Permissão USB concedida: $name"
                val listeners = synchronized(permissionGrantedListeners) { permissionGrantedListeners.toList() }
                listeners.forEach { it(device) }
            } else {
                Log.w(TAG, "USB permission denied by user")
                _usbStatusEvent.value = "Permissão USB recusada pelo usuário."
            }
        }
    }

    private val usbAttachDetachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            val device = extractUsbDevice(intent)
            when (action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices(context)
                    if (device != null && UsbUvcDetector.isUvcDevice(device)) {
                        val name = UsbUvcDetector.buildDeviceDisplayName(
                            runCatching { device.productName }.getOrNull(),
                            device.vendorId,
                            device.productId
                        )
                        Log.d(TAG, "UVC camera attached: $name")
                        _usbStatusEvent.value = "USB Conectada: $name"
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null) {
                        Log.d(TAG, "USB device detached: ${device.deviceName} (id=${device.deviceId})")
                        // Remove imediatamente o dispositivo desconectado antes/durante a revarredura do UsbManager
                        refreshDevices(
                            context = context,
                            excludedDeviceId = device.deviceId,
                            excludedDeviceName = device.deviceName
                        )
                        val listeners = synchronized(detachListeners) { detachListeners.toList() }
                        listeners.forEach { it(device) }
                    } else {
                        refreshDevices(context)
                    }
                }
            }
        }
    }

    fun ensureRegistered(context: Context) {
        val appCtx = context.applicationContext
        if (!isRegistered) {
            synchronized(this) {
                if (!isRegistered) {
                    val permFilter = IntentFilter(ACTION_USB_PERMISSION)
                    ContextCompat.registerReceiver(
                        appCtx,
                        usbPermissionReceiver,
                        permFilter,
                        ContextCompat.RECEIVER_NOT_EXPORTED
                    )

                    val hardwareFilter = IntentFilter().apply {
                        addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                        addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    }
                    ContextCompat.registerReceiver(
                        appCtx,
                        usbAttachDetachReceiver,
                        hardwareFilter,
                        ContextCompat.RECEIVER_EXPORTED
                    )

                    registeredContext = appCtx
                    isRegistered = true
                }
            }
        }
        refreshDevices(appCtx)
    }

    /**
     * TAREFA 2: Reconstrói a lista de dispositivos UVC estritamente a partir do barramento USB ao vivo
     * (usbManager.deviceList.values), sem jamais injetar dispositivos salvos em SharedPreferences.
     */
    fun refreshDevices(
        context: Context,
        excludedDeviceId: Int? = null,
        excludedDeviceName: String? = null
    ): List<UsbCameraDeviceInfo> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        if (usbManager == null) {
            _connectedDevices.value = emptyList()
            return emptyList()
        }
        val uvcList = runCatching {
            val liveDevices = usbManager.deviceList?.values.orEmpty()
            liveDevices
                .filter { device ->
                    val excludedById = excludedDeviceId != null && device.deviceId == excludedDeviceId
                    val excludedByName = !excludedDeviceName.isNullOrEmpty() && device.deviceName == excludedDeviceName
                    !excludedById && !excludedByName && UsbUvcDetector.isUvcDevice(device)
                }
                .map { device ->
                    val perm = runCatching { usbManager.hasPermission(device) }.getOrDefault(false)
                    UsbUvcDetector.toDeviceInfo(device, perm)
                }
                .sortedBy { it.displayName.lowercase() }
        }.getOrDefault(emptyList())

        _connectedDevices.value = uvcList
        return uvcList
    }

    fun findTargetUsbDevice(context: Context, preferredKey: String? = null): UsbDevice? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        val uvcDevices = runCatching {
            usbManager.deviceList.values.filter { UsbUvcDetector.isUvcDevice(it) }
        }.getOrDefault(emptyList())
        if (uvcDevices.isEmpty()) return null

        if (!preferredKey.isNullOrBlank()) {
            uvcDevices.firstOrNull { device ->
                val key = "%04X:%04X:%s".format(device.vendorId, device.productId, device.deviceName)
                key == preferredKey
            }?.let { return it }
        }
        return uvcDevices.firstOrNull()
    }

    fun hasCameraPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasUsbPermission(context: Context, device: UsbDevice): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        return runCatching { usbManager.hasPermission(device) }.getOrDefault(false)
    }

    /**
     * TAREFA 1 (Android 14/15): PendingIntent explícito + FLAG_MUTABLE para UsbManager.requestPermission().
     */
    fun createExplicitUsbPermissionPendingIntent(context: Context): PendingIntent {
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, 4041, intent, flags)
    }

    /**
     * TAREFA 1 (Ordem obrigatória Android 14/15):
     * Nunca chama UsbManager.requestPermission() antes de confirmar android.permission.CAMERA.
     */
    fun requestUsbPermissionIfCameraGranted(
        context: Context,
        preferredKey: String? = null
    ): UsbPermissionRequestResult {
        ensureRegistered(context)
        if (!hasCameraPermission(context)) {
            return UsbPermissionRequestResult.CAMERA_PERMISSION_REQUIRED
        }
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return UsbPermissionRequestResult.NO_DEVICE_FOUND
        val device = findTargetUsbDevice(context, preferredKey)
            ?: return UsbPermissionRequestResult.NO_DEVICE_FOUND
        if (runCatching { usbManager.hasPermission(device) }.getOrDefault(false)) {
            refreshDevices(context)
            return UsbPermissionRequestResult.ALREADY_GRANTED
        }
        return try {
            usbManager.requestPermission(device, createExplicitUsbPermissionPendingIntent(context))
            UsbPermissionRequestResult.REQUESTED
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting USB permission", e)
            UsbPermissionRequestResult.NO_DEVICE_FOUND
        }
    }

    fun clearStatusEvent() {
        _usbStatusEvent.value = null
    }

    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }
}
