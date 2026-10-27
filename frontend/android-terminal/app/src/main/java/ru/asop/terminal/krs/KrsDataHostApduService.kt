package ru.asop.terminal.krs

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import ru.asop.terminal.nfc.TonePlayer
import java.security.SecureRandom
import java.util.Base64

/**
 * HCE-сервис терминала для передачи данных КРС-контролёру.
 * Промпт 020.1: по NFC терминал отдаёт device name prefix + UUID + session token,
 * затем переходит в режим ожидания Bluetooth-соединения.
 */
class KrsDataHostApduService : HostApduService() {

    companion object {
        const val TAG = "KrsHce"

        // AID для ASOP-KRS (RID + PIX)
        val AID = byteArrayOf(
            0xA0.toByte(), 0x00, 0x00, 0x05, 0x27, 0x20, 0x01, 0x01
        )

        val SELECT_APDU by lazy {
            byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00) +
                    byteArrayOf(AID.size.toByte()) + AID + byteArrayOf(0x00)
        }

        const val INS_GET_BT_INFO = 0x01
        const val INS_AUTH_CONTROLLER = 0x02
        const val SW_SUCCESS = "9000"
        const val SW_FILE_NOT_FOUND = "6A82"
        const val SW_INS_NOT_SUPPORTED = "6D00"
        const val SW_WRONG_LENGTH = "6700"

        const val DEVICE_NAME_PREFIX = "ASOP-TERM-"

        @Volatile
        var currentState: HceState = HceState.Idle

        fun reset() {
            currentState = HceState.Idle
        }

        fun prepare(token: ByteArray, tripPayloadProvider: () -> KrsTripPayload?) {
            currentState = HceState.Ready(token, tripPayloadProvider)
        }
    }

    sealed class HceState {
        object Idle : HceState()
        data class Ready(
            val token: ByteArray,
            val tripPayloadProvider: () -> KrsTripPayload?
        ) : HceState()
        data class Connected(
            val token: ByteArray,
            val deviceNamePrefix: String,
            val port: Int,
            val tripPayloadProvider: () -> KrsTripPayload?
        ) : HceState()
    }

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        Log.d(TAG, "APDU: ${commandApdu.toHex()}")

        if (commandApdu.contentEquals(SELECT_APDU)) {
            Log.d(TAG, "SELECT AID OK")
            return hex(SW_SUCCESS)
        }

        if (commandApdu.size < 4) return hex(SW_WRONG_LENGTH)

        val ins = commandApdu[1].toInt() and 0xFF

        return when (ins) {
            INS_GET_BT_INFO -> handleGetBtInfo()
            INS_AUTH_CONTROLLER -> handleAuthController(commandApdu)
            else -> hex(SW_INS_NOT_SUPPORTED)
        }
    }

    private fun handleGetBtInfo(): ByteArray {
        val state = currentState
        if (state !is HceState.Ready && state !is HceState.Connected) {
            return response(hex(SW_FILE_NOT_FOUND))
        }

        val bluetoothAdapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
        val deviceName = bluetoothAdapter?.name ?: "ASOP-TERM-UNKNOWN"
        val port = KrsBluetoothServer.KRS_RFCOMM_PORT
        val token = when (state) {
            is HceState.Ready -> state.token
            is HceState.Connected -> state.token
            else -> return response(hex(SW_FILE_NOT_FOUND))
        }

        val payload = when (state) {
            is HceState.Ready -> state.tripPayloadProvider()
            is HceState.Connected -> state.tripPayloadProvider()
            else -> null
        }

        val tripId = payload?.trip?.tripId ?: ""
        val routeId = payload?.trip?.routeId ?: ""

        val json = JSONObject().apply {
            put("terminalId", payload?.terminalId ?: "")
            put("terminalSerial", payload?.terminalSerial ?: "")
            put("tripId", tripId)
            put("routeId", routeId)
            put("deviceNamePrefix", deviceName)
            put("port", port)
            put("token", Base64.getEncoder().encodeToString(token))
        }

        currentState = HceState.Connected(token, deviceName, port) { payload }

        TonePlayer.tapBeep()
        KrsHandoverBus.state.value = KrsHandoverBus.HandoverState.NfcConnected

        Log.d(TAG, "BT info sent: deviceName=$deviceName, port=$port")
        return response(hex(SW_SUCCESS), json.toString().toByteArray())
    }

    private fun handleAuthController(commandApdu: ByteArray): ByteArray {
        val state = currentState
        if (state !is HceState.Connected) {
            return response(hex(SW_FILE_NOT_FOUND))
        }

        val data = extractData(commandApdu) ?: return response(hex(SW_WRONG_LENGTH))
        val json = try {
            JSONObject(String(data))
        } catch (e: Exception) {
            Log.w(TAG, "Invalid auth JSON", e)
            return response(hex(SW_WRONG_LENGTH))
        }

        val taskId = json.optString("taskId")
        if (taskId.isBlank()) {
            Log.w(TAG, "Missing taskId in auth request")
            return response(hex(SW_WRONG_LENGTH))
        }

        val role = json.optString("controllerRole")
        if (role !in listOf("KRS_CONTROLLER", "KRS_FOREMAN", "KRS_ADMIN")) {
            Log.w(TAG, "Invalid role: $role")
            return response(hex(SW_WRONG_LENGTH))
        }

        val request = KrsAuthRequest(
            taskId = taskId,
            controllerUserId = json.optString("controllerUserId"),
            controllerCardId = json.optString("controllerCardId"),
            controllerRole = role,
            signature = json.optString("signature"),
            timestamp = json.optLong("timestamp")
        )

        CoroutineScope(Dispatchers.IO).launch {
            KrsHandoverBus.authRequest.emit(request)
        }

        return response(hex(SW_SUCCESS), "OK".toByteArray())
    }

    override fun onDeactivated(reason: Int) {
        Log.d(TAG, "HCE deactivated: $reason")
    }

    private fun extractData(apdu: ByteArray): ByteArray? {
        if (apdu.size < 5) return null
        val lc = apdu[4].toInt() and 0xFF
        if (apdu.size < 5 + lc) return null
        return apdu.copyOfRange(5, 5 + lc)
    }

    private fun response(sw: ByteArray, data: ByteArray = byteArrayOf()): ByteArray {
        return data + sw
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
    private fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
