package ru.asop.krs.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Bluetooth RFCOMM client KRS-приложения.
 * Подключается к терминалу по device name prefix, отправляет auth, получает зашифрованный payload.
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
        deviceNamePrefix: String,
        tokenB64: String,
        taskId: String,
        controllerUserId: String,
        controllerCardId: String,
        controllerRole: String,
        signatureB64: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
                ?: throw IllegalStateException("Bluetooth not available")

            val device = findDevice(adapter, deviceNamePrefix)
                ?: throw IllegalStateException("Terminal not found by prefix $deviceNamePrefix")

            Log.d(TAG, "Connecting to ${device.name} (${device.address})")
            socket = device.createRfcommSocketToServiceRecord(KRS_RFCOMM_UUID)
            socket?.connect()

            val input = DataInputStream(socket!!.inputStream)
            val output = DataOutputStream(socket!!.outputStream)

            val token = android.util.Base64.decode(tokenB64, android.util.Base64.DEFAULT)
            val sessionKey = deriveKey(token)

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

    private suspend fun findDevice(adapter: BluetoothAdapter, prefix: String): BluetoothDevice? {
        // Сначала ищем в bonded devices
        adapter.bondedDevices?.find { it.name?.startsWith(prefix) == true }?.let { return it }

        // Если не нашли — запускаем discovery
        if (adapter.isDiscovering) adapter.cancelDiscovery()
        adapter.startDiscovery()

        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < DISCOVERY_TIMEOUT_MS) {
            val found = adapter.bondedDevices?.find { it.name?.startsWith(prefix) == true }
            if (found != null) {
                adapter.cancelDiscovery()
                return found
            }
            // scan through discovered devices is not directly accessible; bonded check is a proxy
            delay(500)
        }
        adapter.cancelDiscovery()
        return null
    }

    private fun deriveKey(token: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(token)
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
