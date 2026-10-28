package ru.asop.terminal.krs

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.json.JSONObject
import ru.asop.terminal.db.dao.ReferenceRowDao
import ru.asop.terminal.nfc.TonePlayer
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Оркестрация handover КРС: HCE + Bluetooth + авторизация (VCM1, HMAC-dev).
 * Промпт 020.1: без DESFire/SignatureVerifier.
 */
class KrsHandoverManager(
    private val payloadBuilder: KrsPayloadBuilder,
    private val referenceRowDao: ReferenceRowDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val btServer = KrsBluetoothServer()

    // TODO(prod): заменить на ключ/подпись российской карты Микрон
    private val devHmacKey = "krs-dev-sign-key".toByteArray()

    companion object {
        private const val TOKEN_TTL_MS = 120_000L
        private val issuedTokens = ConcurrentHashMap<String, Long>()

        fun registerToken(token: ByteArray): Boolean {
            cleanup()
            val key = token.joinToString("") { "%02X".format(it) }
            val now = System.currentTimeMillis()
            return issuedTokens.putIfAbsent(key, now) == null
        }

        private fun cleanup() {
            val now = System.currentTimeMillis()
            issuedTokens.entries.removeIf { now - it.value > TOKEN_TTL_MS }
        }
    }

    init {
        btServer.state.onEach { btState ->
            val busState = when (btState) {
                is KrsBluetoothServer.ServerState.Idle -> KrsHandoverBus.HandoverState.Idle
                is KrsBluetoothServer.ServerState.Listening -> KrsHandoverBus.HandoverState.WaitingNfc
                is KrsBluetoothServer.ServerState.Authenticating -> KrsHandoverBus.HandoverState.Authenticating
                is KrsBluetoothServer.ServerState.Transferring -> KrsHandoverBus.HandoverState.Transferring(
                    btState.bytesSent,
                    btState.totalBytes
                )
                is KrsBluetoothServer.ServerState.Success -> {
                    TonePlayer.successBeep()
                    KrsHandoverBus.HandoverState.Success(btState.paymentsCount)
                }
                is KrsBluetoothServer.ServerState.Error -> {
                    TonePlayer.errorBeep()
                    KrsHandoverBus.HandoverState.Error(btState.message)
                }
            }
            KrsHandoverBus.state.value = busState
        }.launchIn(scope)

        KrsHandoverBus.authRequest.onEach { request ->
            Log.d("KrsHandoverManager", "Auth request from ${request.controllerUserId} for task ${request.taskId}")
        }.launchIn(scope)
    }

    fun start() {
        // Guard: handover возможен только при открытом рейсе
        val currentPayload = runCatching {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                payloadBuilder.buildPayload()
            }
        }.getOrNull()

        if (currentPayload == null) {
            Log.w("KrsHandoverManager", "Handover rejected: no open trip")
            KrsHandoverBus.state.value =
                KrsHandoverBus.HandoverState.Error("Рейс не открыт. Передайте данные после открытия рейса.")
            TonePlayer.errorBeep()
            return
        }

        KrsHandoverBus.state.value = KrsHandoverBus.HandoverState.WaitingNfc
        val token = ByteArray(32).apply { java.security.SecureRandom().nextBytes(this) }

        if (!registerToken(token)) {
            Log.w("KrsHandoverManager", "Token replay detected")
            KrsHandoverBus.state.value = KrsHandoverBus.HandoverState.Error("Ошибка безопасности: повторное использование токена")
            TonePlayer.errorBeep()
            return
        }

        KrsDataHostApduService.prepare(token) { currentPayload }

        scope.launch {
            val payloadJson = buildPayloadJson(currentPayload)

            btServer.start(
                token = token,
                payloadProvider = { payloadJson.toByteArray() },
                authVerifier = { request -> verifyAuth(request) }
            )
        }
    }

    fun stop() {
        btServer.stop()
        KrsDataHostApduService.reset()
        KrsHandoverBus.state.value = KrsHandoverBus.HandoverState.Idle
        scope.cancel()
    }

    private suspend fun verifyAuth(request: KrsAuthRequest): Boolean {
        // 1. Проверяем роль
        if (request.controllerRole !in listOf("KRS_CONTROLLER", "KRS_FOREMAN", "KRS_ADMIN")) {
            Log.w("KrsHandoverManager", "Invalid role: ${request.controllerRole}")
            return false
        }

        // 2. Проверяем timestamp (±60 сек)
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(now - request.timestamp) > 60_000) {
            Log.w("KrsHandoverManager", "Auth timestamp too old: ${request.timestamp}")
            return false
        }

        // 3. Проверяем HMAC-подпись (dev-ключ для VCM1)
        if (!verifyHmacSignature(request)) {
            Log.w("KrsHandoverManager", "HMAC verification failed for ${request.controllerUserId}")
            return false
        }

        // 4. Проверяем задание
        val taskJson = referenceRowDao.rawPayloadById("asop_audit_tasks", request.taskId) ?: run {
            Log.w("KrsHandoverManager", "Task not found: ${request.taskId}")
            return false
        }
        val taskObj = JSONObject(taskJson)
        val taskStatus = taskObj.optString("status")
        if (taskStatus !in listOf("OPEN", "IN_PROGRESS")) {
            Log.w("KrsHandoverManager", "Task not active: $taskStatus")
            return false
        }

        // 5. Проверяем, что текущий рейс входит в пути задания
        val payload = payloadBuilder.buildPayload()
        val currentPathId = payload?.trip?.pathId
        if (!currentPathId.isNullOrBlank()) {
            val taskPathIds = parseTaskPathIds(taskObj.optString("pathIds"))
            if (taskPathIds.isNotEmpty() && currentPathId !in taskPathIds) {
                Log.w("KrsHandoverManager", "Trip path $currentPathId not in task paths")
                return false
            }
        }

        // 6. Проверяем, что контролёр входит в бригаду задания
        val brigadeJson = referenceRowDao.findBrigadeByTaskId(request.taskId) ?: run {
            Log.w("KrsHandoverManager", "Brigade not found for task: ${request.taskId}")
            return false
        }
        val brigadeObj = JSONObject(brigadeJson)
        if (brigadeObj.optString("brigadeStatus") != "ACTIVE") {
            Log.w("KrsHandoverManager", "Brigade not active")
            return false
        }
        val brigadeId = brigadeObj.optString("brigadeId")

        // KRS_ADMIN может обходить проверку членства в бригаде
        if (request.controllerRole != "KRS_ADMIN") {
            val memberJson = referenceRowDao.findBrigadeMember(brigadeId, request.controllerUserId) ?: run {
                Log.w("KrsHandoverManager", "Controller not in brigade: ${request.controllerUserId}")
                return false
            }
            val memberRole = JSONObject(memberJson).optString("role")
            if (!isRoleAllowed(memberRole, request.controllerRole)) {
                Log.w("KrsHandoverManager", "Role ${request.controllerRole} not allowed for member role $memberRole")
                return false
            }
        }

        // 7. Проверяем чёрный список для карты контролёра
        if (referenceRowDao.findBlacklistEntry(request.controllerCardId, "") != null) {
            Log.w("KrsHandoverManager", "Controller card in blacklist: ${request.controllerCardId}")
            return false
        }

        Log.i("KrsHandoverManager", "KRS_HANDOVER_AUTHORIZED: task=${request.taskId}, user=${request.controllerUserId}")
        return true
    }

    private fun verifyHmacSignature(request: KrsAuthRequest): Boolean {
        return try {
            val payload = "${request.controllerUserId}:${request.controllerCardId}:${request.controllerRole}:${request.taskId}:${request.timestamp}"
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(devHmacKey, "HmacSHA256"))
            val expected = mac.doFinal(payload.toByteArray())
            val actual = Base64.decode(request.signature, Base64.DEFAULT)
            actual.size == expected.size && actual.indices.all { actual[it] == expected[it] }
        } catch (e: Exception) {
            Log.w("KrsHandoverManager", "HMAC check failed", e)
            false
        }
    }

    private fun isRoleAllowed(memberRole: String, requestedRole: String): Boolean {
        return when (requestedRole) {
            "KRS_ADMIN" -> memberRole == "KRS_ADMIN"
            "KRS_FOREMAN" -> memberRole in listOf("KRS_FOREMAN", "KRS_ADMIN")
            "KRS_CONTROLLER" -> memberRole in listOf("KRS_CONTROLLER", "KRS_FOREMAN", "KRS_ADMIN")
            else -> false
        }
    }

    private fun parseTaskPathIds(pathIdsJson: String): List<String> {
        return try {
            if (pathIdsJson.isBlank() || pathIdsJson == "[]") emptyList()
            else {
                val array = org.json.JSONArray(pathIdsJson)
                (0 until array.length()).map { array.getString(it) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun buildPayloadJson(payload: KrsTripPayload): String {
        val moshi = ru.asop.terminal.util.JsonUtil.moshi
        val adapter = moshi.adapter(KrsTripPayload::class.java)
        return adapter.toJson(payload)
    }
}
