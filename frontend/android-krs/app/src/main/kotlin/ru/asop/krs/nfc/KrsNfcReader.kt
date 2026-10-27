package ru.asop.krs.nfc

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * NFC reader KRS-приложения: подносим устройство к терминалу,
 * выбираем ASOP-KRS AID и читаем Bluetooth-реквизиты + session token.
 */
class KrsNfcReader {

    companion object {
        val AID = byteArrayOf(
            0xA0.toByte(), 0x00, 0x00, 0x05, 0x27, 0x20, 0x01, 0x01
        )
        const val INS_GET_BT_INFO = 0x01
        const val INS_AUTH_CONTROLLER = 0x02
    }

    data class TerminalInfo(
        val terminalId: String,
        val terminalSerial: String,
        val tripId: String,
        val routeId: String,
        val deviceNamePrefix: String,
        val port: Int,
        val tokenB64: String
    )

    suspend fun readTerminalInfo(adapter: NfcAdapter, activity: android.app.Activity): TerminalInfo? =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { continuation ->
                val callback = NfcAdapter.ReaderCallback { tag ->
                    try {
                        val info = readFromTag(tag)
                        continuation.resume(info)
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                    }
                }

                val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B
                val extras = Bundle().apply {
                    putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250)
                }

                adapter.enableReaderMode(activity, callback, flags, extras)

                continuation.invokeOnCancellation {
                    adapter.disableReaderMode(activity)
                }
            }
        }

    private fun readFromTag(tag: Tag): TerminalInfo? {
        val isoDep = IsoDep.get(tag) ?: return null
        isoDep.connect()
        try {
            // SELECT AID
            val select = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00) +
                    byteArrayOf(AID.size.toByte()) + AID + byteArrayOf(0x00)
            val selectResp = isoDep.transceive(select)
            if (!isSuccess(selectResp)) return null

            // GET BT INFO
            val getInfo = byteArrayOf(0x00, INS_GET_BT_INFO.toByte(), 0x00, 0x00, 0x00)
            val infoResp = isoDep.transceive(getInfo)
            if (!isSuccess(infoResp)) return null

            val data = extractData(infoResp) ?: return null
            val json = org.json.JSONObject(String(data))

            return TerminalInfo(
                terminalId = json.optString("terminalId"),
                terminalSerial = json.optString("terminalSerial"),
                tripId = json.optString("tripId"),
                routeId = json.optString("routeId"),
                deviceNamePrefix = json.optString("deviceNamePrefix"),
                port = json.optInt("port", 12),
                tokenB64 = json.optString("token")
            )
        } finally {
            isoDep.close()
        }
    }

    fun buildAuthApdu(
        taskId: String,
        controllerUserId: String,
        controllerCardId: String,
        controllerRole: String,
        signatureB64: String
    ): ByteArray {
        val json = org.json.JSONObject().apply {
            put("taskId", taskId)
            put("controllerUserId", controllerUserId)
            put("controllerCardId", controllerCardId)
            put("controllerRole", controllerRole)
            put("signature", signatureB64)
            put("timestamp", System.currentTimeMillis())
        }
        val data = json.toString().toByteArray()
        return byteArrayOf(0x00, INS_AUTH_CONTROLLER.toByte(), 0x00, 0x00, data.size.toByte()) + data
    }

    private fun isSuccess(resp: ByteArray): Boolean {
        if (resp.size < 2) return false
        val sw1 = resp[resp.size - 2].toInt() and 0xFF
        val sw2 = resp[resp.size - 1].toInt() and 0xFF
        return sw1 == 0x90 && sw2 == 0x00
    }

    private fun extractData(resp: ByteArray): ByteArray? {
        if (resp.size < 2) return null
        return resp.copyOfRange(0, resp.size - 2)
    }
}
