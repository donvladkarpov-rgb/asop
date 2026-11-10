package ru.asop.terminal.krs

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import at.favre.lib.crypto.HKDF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * WiFi-based handover server для КРС.
 * Feitian F20 не умеет Android HCE и нестабилен в Bluetooth discoverability,
 * поэтому терминал рассылает UDP-beacon в локальной сети и принимает TCP-соединение.
 */
class KrsWifiServer {

    companion object {
        const val TAG = "KrsWifiServer"
        const val PORT = 9876
        const val BEACON_INTERVAL_MS = 500L
        private const val GCM_TAG_BITS = 128
    }

    private val _state = MutableStateFlow<ServerState>(ServerState.Idle)
    val state: StateFlow<ServerState> = _state

    private var serverSocket: ServerSocket? = null
    private var beaconSocket: DatagramSocket? = null
    private var clientSocket: Socket? = null

    sealed class ServerState {
        object Idle : ServerState()
        object Listening : ServerState()
        object Authenticating : ServerState()
        data class Transferring(val bytesSent: Int, val totalBytes: Int) : ServerState()
        data class Success(val paymentsCount: Int) : ServerState()
        data class Error(val message: String) : ServerState()
    }

    suspend fun start(
        context: Context,
        token: ByteArray,
        terminalSerial: String,
        payloadProvider: () -> ByteArray,
        authVerifier: suspend (KrsAuthRequest) -> Boolean
    ) = withContext(Dispatchers.IO) {
        _state.value = ServerState.Listening
        try {
            val localIp = getWifiIp(context)
                ?: throw IllegalStateException("WiFi IP not available")
            val broadcastAddr = getBroadcastAddress(localIp)
            Log.d(TAG, "WiFi IP: $localIp, broadcast: $broadcastAddr")

            serverSocket = ServerSocket(PORT, 1, localIp)
            beaconSocket = DatagramSocket().apply { @Suppress("DEPRECATION") setBroadcast(true) }

            // UDP beacon в фоне
            val beaconJob = launch {
                val beaconText = "ASOP-TERM:$terminalSerial:${localIp.hostAddress}:$PORT"
                val data = beaconText.toByteArray()
                while (isActive) {
                    try {
                        beaconSocket?.send(
                            DatagramPacket(data, data.size, broadcastAddr, PORT)
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Beacon send failed", e)
                    }
                    delay(BEACON_INTERVAL_MS)
                }
            }

            try {
                clientSocket = serverSocket?.accept()
                Log.d(TAG, "Client connected: ${clientSocket?.inetAddress}")
            } finally {
                beaconJob.cancel()
            }

            val sock = clientSocket ?: throw IllegalStateException("Socket is null")
            val input = DataInputStream(sock.getInputStream())
            val output = DataOutputStream(sock.getOutputStream())

            _state.value = ServerState.Authenticating

            // Отправляем токен
            output.writeInt(token.size)
            output.write(token)
            output.flush()

            // Читаем зашифрованный auth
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
            Log.e(TAG, "WiFi server error", e)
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
        try { clientSocket?.close() } catch (_: Exception) {}
        try { serverSocket?.close() } catch (_: Exception) {}
        try { beaconSocket?.close() } catch (_: Exception) {}
        clientSocket = null
        serverSocket = null
        beaconSocket = null
    }

    private fun getWifiIp(context: Context): InetAddress? {
        return try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val ipInt = wifiManager?.connectionInfo?.ipAddress ?: return null
            val bytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(ipInt).array()
            InetAddress.getByAddress(bytes)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get WiFi IP", e)
            null
        }
    }

    private fun getBroadcastAddress(ip: InetAddress): InetAddress {
        val bytes = ip.address
        bytes[3] = 0xFF.toByte()
        return InetAddress.getByAddress(bytes)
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
