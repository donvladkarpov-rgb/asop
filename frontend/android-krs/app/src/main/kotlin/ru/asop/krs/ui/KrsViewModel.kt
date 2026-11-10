package ru.asop.krs.ui

import android.app.Activity
import android.content.Context
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Vibrator
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.asop.krs.bt.KrsBluetoothClient
import ru.asop.krs.bt.KrsWifiClient
import ru.asop.krs.data.AuditTask
import ru.asop.krs.data.ControllerIdentity
import ru.asop.krs.data.PassengerCheck
import ru.asop.krs.data.PassengerCheckUseCase
import ru.asop.krs.data.Repository
import ru.asop.krs.data.TripPayload
import ru.asop.krs.data.Vcm1CardData
import ru.asop.krs.nfc.ControllerCardReader
import ru.asop.krs.nfc.KrsNfcReader
import ru.asop.krs.nfc.PassengerCardReader
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class KrsViewModel(context: android.content.Context) : ViewModel() {

    private val repository = Repository(context.applicationContext)
    private val nfcReader = KrsNfcReader()
    private val btClient = KrsBluetoothClient()
    private val passengerCardReader = PassengerCardReader()
    private val controllerCardReader = ControllerCardReader()
    private val checkUseCase = PassengerCheckUseCase()

    private val devHmacKey = "krs-dev-sign-key".toByteArray()

    // TODO(prod): заменить на ключи из защищённого хранилища/сервера
    private val devAsopKey: ByteArray by lazy {
        Base64.decode("AAECAwQFBgcICQoLDA0ODxAREhMUFRYX", Base64.DEFAULT)
    }

    var currentTrip by mutableStateOf<TripPayload?>(null)
        private set

    var state by mutableStateOf<ScreenState>(ScreenState.Home)
        private set

    var message by mutableStateOf("")
        private set

    var tasks by mutableStateOf<List<AuditTask>>(emptyList())
        private set

    var selectedTask by mutableStateOf<AuditTask?>(null)
        private set

    var controllerIdentity by mutableStateOf<ControllerIdentity?>(repository.getControllerIdentity())
        private set

    var pendingCheckCardId by mutableStateOf<String?>(null)
        private set

    var nfcTagCallback by mutableStateOf<((Tag) -> Unit)?>(null)
        private set

    var lastCheck by mutableStateOf<PassengerCheck?>(null)
        private set

    fun registerNfcTagCallback(callback: ((Tag) -> Unit)?) {
        nfcTagCallback = callback
    }

    fun selectTask(task: AuditTask) {
        selectedTask = task
    }

    /**
     * Чтение карты контролёра (VCM1) и сохранение identity.
     * Используется на экране входа.
     */
    fun readControllerCard(tag: Tag, onResult: (ControllerIdentity?, String?) -> Unit) {
        viewModelScope.launch {
            try {
                // Пробуем dev-ключ и нулевой fallback
                val keys = listOf(devAsopKey, ByteArray(24))
                val identity = controllerCardReader.readControllerCard(tag, keys)
                if (identity != null) {
                    repository.saveControllerIdentity(identity)
                    controllerIdentity = identity
                    onResult(identity, null)
                } else {
                    onResult(null, "Не удалось прочитать карту контролёра")
                }
            } catch (e: Exception) {
                onResult(null, "Ошибка чтения карты: ${e.message}")
            }
        }
    }

    fun logout() {
        repository.clearControllerIdentity()
        controllerIdentity = null
        currentTrip = null
        selectedTask = null
        tasks = emptyList()
        message = ""
    }

    fun startHandover(activity: Activity) {
        val identity = controllerIdentity ?: run {
            message = "Сначала привяжите карту контролёра"
            return
        }
        val task = selectedTask ?: run {
            message = "Выберите задание"
            return
        }

        state = ScreenState.Handover("Поиск терминала по WiFi...")
        viewModelScope.launch {
            try {
                val timestamp = System.currentTimeMillis()
                val signature = signAuth(identity, task.id.toString(), timestamp)
                val payloadJson = try {
                    KrsWifiClient().connectAndReceive(
                        taskId = task.id.toString(),
                        controllerUserId = identity.userId,
                        controllerCardId = identity.cardId,
                        controllerRole = "KRS_CONTROLLER",
                        signatureB64 = signature,
                        timestamp = timestamp
                    )
                } catch (e: Exception) {
                    Log.w("KrsViewModel", "WiFi handover failed, trying Bluetooth", e)
                    state = ScreenState.Handover("Поиск терминала по Bluetooth...")
                    btClient.connectAndReceive(
                        context = activity,
                        deviceNamePrefix = "ASOP-TERM-",
                        taskId = task.id.toString(),
                        controllerUserId = identity.userId,
                        controllerCardId = identity.cardId,
                        controllerRole = "KRS_CONTROLLER",
                        signatureB64 = signature
                    )
                } ?: throw IllegalStateException("Пустой payload")

                val payload = parsePayload(payloadJson)
                Log.d("KrsViewModel", "Payload received: trip=${payload.trip.tripId}, payments=${payload.payments.size}, keys=${payload.asopKeyMaterial.size}")
                repository.saveTripSnapshot(payload)
                currentTrip = payload

                state = ScreenState.Home
                message = "Получено ${payload.payments.size} оплат"
            } catch (e: Exception) {
                state = ScreenState.Home
                message = "Ошибка: ${e.message}"
            }
        }
    }

    fun onPassengerCardTapped(tag: Tag) {
        val trip = currentTrip ?: run {
            message = "Нет данных рейса"
            return
        }
        val task = selectedTask ?: run {
            message = "Выберите задание"
            return
        }

        viewModelScope.launch {
            val keys = trip.asopKeyMaterial.mapNotNull {
                try {
                    Base64.decode(it, Base64.DEFAULT)
                } catch (_: Exception) { null }
            }
            Log.d("KrsViewModel", "Card tapped. Keys available: ${keys.size}, key sizes: ${keys.map { it.size }}")

            val cardData = withContext(Dispatchers.IO) {
                passengerCardReader.readVcm1(tag, keys)
            }
            Log.d("KrsViewModel", "Card data: $cardData")
            if (cardData != null) {
                val check = withContext(Dispatchers.IO) {
                    checkUseCase.checkVcm1(
                        taskId = task.id.toString(),
                        tripId = trip.trip.tripId,
                        payload = trip,
                        cardData = cardData
                    )
                }
                Log.d("KrsViewModel", "Check result: ${check.result}")
                repository.saveCheck(check)
                lastCheck = check
                message = "Проверено: ${check.result}"
            } else {
                // Fallback: попробовать определить по UID (банковская карта или нераспознанная)
                val uidHex = tag.id.joinToString("") { "%02X".format(it) }
                Log.d("KrsViewModel", "Fallback uid=$uidHex, payments=${trip.payments.size}, payment uids=${trip.payments.map { it.uid }}")
                val check = withContext(Dispatchers.IO) {
                    checkUseCase.checkByCardIdOrUid(
                        taskId = task.id.toString(),
                        tripId = trip.trip.tripId,
                        payload = trip,
                        cardId = null,
                        uid = uidHex,
                        maskedPan = null
                    )
                }
                Log.d("KrsViewModel", "Fallback check result: ${check.result}, matched uid=${check.uid}, pan=${check.maskedPan}")
                repository.saveCheck(check)
                lastCheck = check
                message = "Проверено (fallback): ${check.result}"
            }
        }
    }

    fun onCardChecked(check: PassengerCheck) {
        viewModelScope.launch {
            repository.saveCheck(check)
            message = "Проверено: ${check.result}"
        }
    }

    fun syncChecks() {
        viewModelScope.launch {
            val identity = controllerIdentity ?: run {
                message = "Сначала привяжите карту контролёра"
                return@launch
            }
            val result = repository.syncChecks(identity.userId)
            message = result.fold(
                { "Синхронизировано: $it" },
                { "Ошибка синхронизации: ${it.message}" }
            )
        }
    }

    fun loadTasks() {
        viewModelScope.launch {
            val result = repository.loadTasks()
            result.onSuccess { tasks = it }
            result.onFailure { message = "Ошибка загрузки заданий: ${it.message}" }
        }
    }

    fun showMessage(text: String) {
        message = text
    }

    private fun signAuth(identity: ControllerIdentity, taskId: String, timestamp: Long): String {
        val payload = "${identity.userId}:${identity.cardId}:KRS_CONTROLLER:${taskId}:${timestamp}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(devHmacKey, "HmacSHA256"))
        val signature = Base64.encodeToString(mac.doFinal(payload.toByteArray()), Base64.DEFAULT)
        Log.d("KrsViewModel", "HMAC payload: $payload")
        Log.d("KrsViewModel", "HMAC signature: $signature")
        return signature
    }

    private fun parsePayload(json: String): TripPayload {
        val moshi = com.squareup.moshi.Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(TripPayload::class.java)
        return adapter.fromJson(json) ?: throw IllegalStateException("Invalid payload")
    }

    private fun vibrate(activity: Activity) {
        val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator?.vibrate(android.os.VibrationEffect.createOneShot(150, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
    }

    sealed class ScreenState {
        object Home : ScreenState()
        data class Handover(val status: String) : ScreenState()
        object Check : ScreenState()
        object Tasks : ScreenState()
    }
}
