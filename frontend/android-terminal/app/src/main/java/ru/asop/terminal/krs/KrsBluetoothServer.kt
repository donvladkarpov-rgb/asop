package ru.asop.terminal.krs

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import at.favre.lib.crypto.HKDF
import java.io.DataInputStream
import java.io.DataOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Bluetooth RFCOMM server на терминале.
 * Промпт 020.1: собственный UUID, таймаут accept, зашифрованный payload.
 */
class KrsBluetoothServer {

    companion object {
        const val TAG = "KrsBtServer"
        // ASOP-specific RFCOMM UUID (не стандартный SPP)
        val KRS_RFCOMM_UUID = java.util.UUID.fromString("A0B0C0D0-0000-1000-8000-00805F9B34FB")
        const val KRS_RFCOMM_PORT = 12
        private const val GCM_TAG_BITS = 128
        private const val ACCEPT_TIMEOUT_MS = 30_000L
    }

    private val _state = MutableStateFlow<ServerState>(ServerState.Idle)
    val state: StateFlow<ServerState> = _state

    sealed class ServerState {
        object Idle : ServerState()
        object Listening : ServerState()
        object Authenticating : ServerState()
        data class Transferring(val bytesSent: Int, val totalBytes: Int) : ServerState()
        data class Success(val paymentsCount: Int) : ServerState()
        data class Error(val message: String) : ServerState()
    }

    private var serverSocket: BluetoothServerSocket? = null
    private var socket: BluetoothSocket? = null

    suspend fun start(
        token: ByteArray,
        payloadProvider: () -> ByteArray,
        authVerifier: suspend (KrsAuthRequest) -> Boolean
    ) = withContext(Dispatchers.IO) {
        _state.value = ServerState.Listening
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
                ?: throw IllegalStateException("Bluetooth not available")

            serverSocket = adapter.listenUsingInsecureRfcommWithServiceRecord("ASOP-KRS", KRS_RFCOMM_UUID)
            Log.d(TAG, "Listening on RFCOMM")

            socket = withTimeoutOrNull(ACCEPT_TIMEOUT_MS) { serverSocket?.accept() }
            if (socket == null) {
                throw IllegalStateException("Bluetooth accept timeout")
            }
            Log.d(TAG, "Client connected: ${socket?.remoteDevice?.address}")

            val sock = socket ?: throw IllegalStateException("Socket is null")
            val input = DataInputStream(sock.inputStream)
            val output = DataOutputStream(sock.outputStream)

            _state.value = ServerState.Authenticating

            // Без NFC/HCE на Feitian токен не передаётся по NFC — шлём его первым по Bluetooth.
            output.writeInt(token.size)
            output.write(token)
            output.flush()
            Log.d(TAG, "Token sent: ${token.size} bytes")

            // Читаем зашифрованный auth request
            val ivSize = input.readInt()
            val iv = ByteArray(ivSize)
            input.readFully(iv)
            val encryptedSize = input.readInt()
            val encrypted = ByteArray(encryptedSize)
            input.readFully(encrypted)

            val sessionKey = deriveKey(token)
            val authJson = decrypt(encrypted, iv, sessionKey)
            val request = parseAuthRequest(authJson)
                ?: throw IllegalStateException("Invalid auth request")

            if (!authVerifier(request)) {
                sendError(output, sessionKey, "{\"errorCode\":\"UNAUTHORIZED\",\"message\":\"Controller not authorized\"}")
                _state.value = ServerState.Error("Unauthorized")
                return@withContext
            }

            // Отправляем payload
            val payload = payloadProvider()
            _state.value = ServerState.Transferring(0, payload.size)

            val (encryptedPayload, payloadIv) = encrypt(payload, sessionKey)
            output.writeInt(payloadIv.size)
            output.write(payloadIv)
            output.writeInt(encryptedPayload.size)
            output.write(encryptedPayload)
            output.flush()

            _state.value = ServerState.Success(countPayments(payload))

        } catch (e: Exception) {
            Log.e(TAG, "BT server error", e)
            _state.value = ServerState.Error(e.message ?: "Unknown error")
        } finally {
            close()
        }
    }

    fun stop() {
        close()
        _state.value = ServerState.Idle
    }

    private fun close() {
        try { socket?.close() } catch (_: Exception) { }
        try { serverSocket?.close() } catch (_: Exception) { }
        socket = null
        serverSocket = null
    }

    private fun sendError(output: DataOutputStream, sessionKey: ByteArray, message: String) {
        try {
            val (enc, iv) = encrypt(message.toByteArray(), sessionKey)
            output.writeInt(iv.size)
            output.write(iv)
            output.writeInt(enc.size)
            output.write(enc)
            output.flush()
        } catch (_: Exception) { }
    }

    private fun parseAuthRequest(json: String): KrsAuthRequest? {
        return try {
            val obj = org.json.JSONObject(json)
            KrsAuthRequest(
                taskId = obj.getString("taskId"),
                controllerUserId = obj.getString("controllerUserId"),
                controllerCardId = obj.getString("controllerCardId"),
                controllerRole = obj.getString("controllerRole"),
                signature = obj.getString("signature"),
                timestamp = obj.getLong("timestamp")
            )
        } catch (e: Exception) {
            Log.w(TAG, "Parse auth failed", e)
            null
        }
    }

    private fun countPayments(payload: ByteArray): Int {
        return try {
            val json = org.json.JSONObject(String(payload))
            json.getJSONArray("payments").length()
        } catch (_: Exception) { 0 }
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

    private fun decrypt(ciphertext: ByteArray, iv: ByteArray, key: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext))
    }
}
