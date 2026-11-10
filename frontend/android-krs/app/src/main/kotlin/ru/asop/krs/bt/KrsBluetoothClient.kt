package ru.asop.krs.bt

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import at.favre.lib.crypto.HKDF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * Bluetooth RFCOMM client KRS-приложения.
 * Подключается к терминалу по device name prefix, отправляет auth, получает зашифрованный payload.
 * Промпт 020.1 fix: реальный discovery через BroadcastReceiver ACTION_FOUND + runtime permissions.
 */
class KrsBluetoothClient {

    companion object {
        // ASOP-specific RFCOMM UUID (должен совпадать с сервером)
        val KRS_RFCOMM_UUID = java.util.UUID.fromString("A0B0C0D0-0000-1000-8000-00805F9B34FB")
        const val KRS_RFCOMM_PORT = 12
        private const val GCM_TAG_BITS = 128
        private const val DISCOVERY_TIMEOUT_MS = 10_000L
        private const val TAG = "KrsBtClient"
    }

    private var socket: BluetoothSocket? = null

    suspend fun connectAndReceive(
        context: Context,
        deviceNamePrefix: String,
        taskId: String,
        controllerUserId: String,
        controllerCardId: String,
        controllerRole: String,
        signatureB64: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
                ?: throw IllegalStateException("Bluetooth not available")

            val device = findDevice(context, adapter, deviceNamePrefix)
                ?: throw IllegalStateException("Terminal not found by prefix $deviceNamePrefix")

            Log.d(TAG, "Connecting to ${device.name} (${device.address})")
            socket = createSocket(device) ?: throw IllegalStateException("Cannot create Bluetooth socket")
            socket?.connect()

            val sock = socket ?: throw IllegalStateException("Socket is null")
            val input = DataInputStream(sock.inputStream)
            val output = DataOutputStream(sock.outputStream)

            // Терминал (Feitian) не поддерживает HCE, поэтому токен приходит первым по Bluetooth.
            val tokenSize = input.readInt()
            if (tokenSize <= 0 || tokenSize > 1024) throw IllegalStateException("Invalid token size: $tokenSize")
            val token = ByteArray(tokenSize)
            input.readFully(token)
            val sessionKey = deriveKey(token)
            Log.d(TAG, "Token received: $tokenSize bytes")

            // Отправляем зашифрованный auth
            val authJson = org.json.JSONObject().apply {
                put("taskId", taskId)
                put("controllerUserId", controllerUserId)
                put("controllerCardId", controllerCardId)
                put("controllerRole", controllerRole)
                put("signature", signatureB64)
                put("timestamp", System.currentTimeMillis())
            }.toString().toByteArray()

            val (encAuth, authIv) = encrypt(authJson, sessionKey)
            output.writeInt(authIv.size)
            output.write(authIv)
            output.writeInt(encAuth.size)
            output.write(encAuth)
            output.flush()

            // Читаем ответ (payload или error)
            val ivSize = input.readInt()
            val iv = ByteArray(ivSize)
            input.readFully(iv)
            val encryptedSize = input.readInt()
            val encrypted = ByteArray(encryptedSize)
            input.readFully(encrypted)

            String(decrypt(encrypted, iv, sessionKey))
        } catch (e: Exception) {
            Log.e(TAG, "BT client error", e)
            throw e
        } finally {
            socket?.close()
        }
    }

    private fun createSocket(device: BluetoothDevice): BluetoothSocket? {
        // Пробуем стандартный insecure socket (совместим с listenUsingInsecureRfcommWithServiceRecord)
        try {
            return device.createInsecureRfcommSocketToServiceRecord(KRS_RFCOMM_UUID)
        } catch (e: Exception) {
            Log.w(TAG, "Insecure RFCOMM failed, trying reflection on channel $KRS_RFCOMM_PORT", e)
        }
        // Fallback: reflection на фиксированный RFCOMM channel (Samsung/старые устройства)
        try {
            val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
            return method.invoke(device, KRS_RFCOMM_PORT) as BluetoothSocket
        } catch (e: Exception) {
            Log.w(TAG, "Reflection fallback failed", e)
        }
        return null
    }

    private suspend fun findDevice(context: Context, adapter: BluetoothAdapter, prefix: String): BluetoothDevice? {
        // Сначала ищем в уже спаренных устройствах
        adapter.bondedDevices?.find { it.name?.startsWith(prefix) == true }?.let { return it }

        // Проверяем runtime permissions
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    throw SecurityException("BLUETOOTH_SCAN permission not granted")
                }
            }
            else -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    throw SecurityException("ACCESS_FINE_LOCATION permission required for Bluetooth discovery")
                }
            }
        }

        if (adapter.isDiscovering) adapter.cancelDiscovery()
        adapter.startDiscovery()

        return withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        if (BluetoothDevice.ACTION_FOUND != intent.action) return
                        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                        if (device?.name?.startsWith(prefix) == true) {
                            Log.d(TAG, "Found terminal during discovery: ${device.name}")
                            adapter.cancelDiscovery()
                            ctx.unregisterReceiver(this)
                            continuation.resume(device)
                        }
                    }
                }

                context.registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_FOUND))

                continuation.invokeOnCancellation {
                    try {
                        adapter.cancelDiscovery()
                        context.unregisterReceiver(receiver)
                    } catch (_: Exception) { }
                }
            }
        }
    }

    private fun deriveKey(token: ByteArray): ByteArray {
        val hkdf = HKDF.fromHmacSha256()
        val prk = hkdf.extract(null as ByteArray?, token)
        return hkdf.expand(prk, "asop-krs-handover".toByteArray(Charsets.UTF_8), 32)
    }

    private fun encrypt(plaintext: ByteArray, key: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12).apply { java.security.SecureRandom().nextBytes(this) }
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(plaintext) to iv
    }

    private fun decrypt(ciphertext: ByteArray, iv: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}
