package ru.asop.krs.bt

import android.util.Log
import at.favre.lib.crypto.HKDF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * WiFi-based handover client для КРС.
 * Слушает UDP-beacon терминала, подключается по TCP и получает зашифрованный payload.
 */
class KrsWifiClient {

    companion object {
        private const val PORT = 9876
        private const val DISCOVERY_TIMEOUT_MS = 10_000L
        private const val GCM_TAG_BITS = 128
        private const val TAG = "KrsWifiClient"
    }

    suspend fun connectAndReceive(
        taskId: String,
        controllerUserId: String,
        controllerCardId: String,
        controllerRole: String,
        signatureB64: String,
        timestamp: Long
    ): String? = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        var beaconSocket: DatagramSocket? = null
        try {
            beaconSocket = DatagramSocket(PORT).apply { broadcast = true }
            val buffer = ByteArray(256)
            val packet = DatagramPacket(buffer, buffer.size)

            Log.d(TAG, "Waiting for UDP beacon...")
            val beaconText = withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
                while (true) {
                    beaconSocket?.receive(packet)
                    val text = String(packet.data, 0, packet.length)
                    if (text.startsWith("ASOP-TERM:")) {
                        Log.d(TAG, "Beacon received: $text")
                        return@withTimeoutOrNull text
                    }
                    delay(50)
                }
                null
            } ?: throw IllegalStateException("Terminal not found via WiFi beacon")

            val parts = beaconText.split(":")
            if (parts.size < 4) throw IllegalStateException("Invalid beacon: $beaconText")
            val ip = parts[2]
            val port = parts[3].toIntOrNull() ?: PORT

            Log.d(TAG, "Connecting to $ip:$port")
            socket = Socket(InetAddress.getByName(ip), port)
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())

            // Читаем токен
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
                put("timestamp", timestamp)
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
            Log.e(TAG, "WiFi client error", e)
            throw e
        } finally {
            try { socket?.close() } catch (_: Exception) {}
            try { beaconSocket?.close() } catch (_: Exception) {}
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
