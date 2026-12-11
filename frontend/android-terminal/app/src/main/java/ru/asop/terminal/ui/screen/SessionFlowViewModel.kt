package ru.asop.terminal.ui.screen

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.nfc.Tag
import com.github.f4b6a3.uuid.UuidCreator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.asop.terminal.NfcTagBus
import ru.asop.nfc.AsopCardType
import ru.asop.nfc.CardIdentityVcm1
import ru.asop.terminal.db.SyncPreferences
import ru.asop.nfc.TerminalKeyCryptor
import ru.asop.terminal.db.dao.PendingEventDao
import ru.asop.terminal.db.dao.ReferenceRowDao
import ru.asop.terminal.db.dao.SessionDao
import ru.asop.terminal.db.dao.TerminalKeyDao
import ru.asop.terminal.db.dao.TripPaymentDao
import ru.asop.terminal.db.entity.PendingEventEntity
import ru.asop.terminal.db.entity.SessionEntity
import ru.asop.terminal.db.entity.TripPaymentEntity
import ru.asop.terminal.network.SyncApi
import ru.asop.terminal.network.models.FiscalReceiptRequest
import ru.asop.terminal.network.models.SessionCloseRequest
import ru.asop.terminal.network.models.SessionOpenRequest
import ru.asop.terminal.network.models.TransactionCompleteRequest
import ru.asop.terminal.nfc.CardClassifier
import ru.asop.terminal.nfc.TapCardKind
import ru.asop.terminal.nfc.TonePlayer
import ru.asop.nfc.Vcm1CardAuth
import ru.asop.terminal.payment.PaymentHandoff
import ru.asop.terminal.payment.PaymentHttpClient
import ru.asop.terminal.payment.FiscalQrResolver
import ru.asop.terminal.util.JsonUtil
import ru.asop.terminal.worker.EventTypes
import javax.inject.Inject

/**
 * Промпт 011: shared ViewModel для Open/Close shift + open/close trip.
 *
 * Клиент генерирует UUIDv7 для sessionId/tripPaymentId (= idempotent).
 * Insert в Room + PendingEvent.SESSION_OPEN → SyncWorker → gateway → Kafka →
 * session-service → ON CONFLICT (SESSION_ID) DO NOTHING → безопасно от дублей при retry.
 *
 * cardAuth() ждёт NFC tap → read VCM1 (sector 1, 48 bytes) → проверяет роль
 * (водитель/диспетчер или админ-карта) и наличие user_carriers в локальном
 * справочнике (asop_user_carriers) — для админ-карт привязка не требуется.
 */
@HiltViewModel
class SessionFlowViewModel @Inject constructor(
    application: Application,
    private val sessionDao: SessionDao,
    private val tripPaymentDao: TripPaymentDao,
    private val pendingEventDao: PendingEventDao,
    private val referenceRowDao: ReferenceRowDao,
    private val terminalKeyDao: TerminalKeyDao,
    private val terminalKeyCryptor: TerminalKeyCryptor,
    private val syncPreferences: SyncPreferences,
    @Suppress("unused") private val syncApi: SyncApi,
    private val workScheduler: ru.asop.terminal.worker.WorkScheduler,
    private val fiscalQrResolver: FiscalQrResolver,
    private val terminalDao: ReferenceRowDao = referenceRowDao
) : AndroidViewModel(application) {

    enum class FlowKind { OPEN_SHIFT, CLOSE_SHIFT, OPEN_TRIP, CLOSE_TRIP, TAP_PASSENGER }
    enum class CardStep {
        WAITING_TAP,      // экран ждёт tap
        PROCESSING,        // tag detected, читаем VCM1 (UI показывает UID)
        AUTH_OK,           // // успешно прочитана VCM1 + роль на смены/рейсы
        AUTH_DENIED,       // // auth не прошёл / ключ не тот / карта не активирована
        NOT_DRIVER,        // // карта ОК, но роль не подходит (не водитель/диспетчер/админ)
        NFC_ERROR,         // // quick-vcm1-reader упал / не MifareClassic / auth error и т. п.
        IDLE               // // дефолт до setKind
    }
    enum class SubmitState { IDLE, SUBMITTING, ACCEPTED, FAILED }

    /** Промпт 016 §3.6: фазовое состояние handoff'а банковской карты. */
    enum class BankPaymentPhase { NONE, REQUESTED, PROCESSING, SUCCESS, FAILED }

    /**
     * Состояние банковской оплаты в TAP_PASSENGER. REQUESTED/PROCESSING = терминал погасил
     * свой reader и ждёт app-payment (handingOff); SUCCESS/FAILED — результат показывается
     * [resultDisplayMs], reader уже перевооружён.
     */
    data class BankPaymentState(
        val phase: BankPaymentPhase,
        val requestId: String? = null,
        val amount: Double = 0.0,
        val request: PaymentHandoff.Request? = null,
        val maskedPan: String? = null,
        val acqReference: String? = null,
        val rrn: String? = null,
        val errorMessage: String? = null
    ) {
        val handingOff: Boolean
            get() = phase == BankPaymentPhase.REQUESTED || phase == BankPaymentPhase.PROCESSING
    }

    /**
     * Промпт 017 §10: QR фискального чека, показывается ~3 с после успешной банковской
     * оплаты проезда. URL строится офлайн по клиентскому [receiptId] (fiscal-service
     * асинхронно создаёт чек и шлёт в ОФД — терминал не ждёт ответа).
     */
    data class FiscalQrState(
        val receiptId: String,
        val url: String
    )

    companion object {
        /**
         * Роли, которым разрешено открывать/закрывать смены и рейсы:
         * водители/диспетчеры (промпт 011) + админ-карты по правилам оператора:
         *  - root (SUPER_ADMIN) — любая смена
         *  - REGION_ADMIN — в пределах региона
         *  - ORGANIZER_ADMIN — в пределах перевозчиков организатора
         *  - CARRIER_ADMIN — в пределах перевозчика
         * Scope-проверку выполняет сервер (SessionService.canClose) по
         * ASOP_USER_CARRIERS / ASOP_USER_REGIONS + ASOP_USER_ROLES.
         */
        private val SHIFT_OPERATOR_ROLES = setOf(
            "DRIVER", "CARRIER_DISPATCHER", "KRS_DISPATCHER",
            "SUPER_ADMIN", "REGION_ADMIN", "ORGANIZER_ADMIN", "CARRIER_ADMIN"
        )

        /** Админские роли — не требуют локальной привязки пользователя к перевозчику. */
        private val SHIFT_ADMIN_ROLES = setOf(
            "SUPER_ADMIN", "REGION_ADMIN", "ORGANIZER_ADMIN", "CARRIER_ADMIN"
        )

        /**
         * Промпт 016: сумма проезда для банковской карты по умолчанию, если тариф
         * из `tariff-rates` не найден (fare-decision). Реальный расчёт — [lookupBankFare].
         */
        private const val BANK_FARE_PLACEHOLDER = 0.0

        /** Владелец NFC-шины на время handoff'а банковской карты (промпт 016 §3.6). */
        private const val BANK_BUS_OWNER = "payment"

        /** Промпт 017 §10: сколько держать QR фискального чека на экране. */
        private const val FISCAL_QR_DISPLAY_MS = 3000L
    }

    data class CardTapInfo(
        val cardId: String,
        val userId: String,
        val userFullName: String,
        val carrierId: String?,
        val roles: List<String>,
        val tapTimestamp: Long
    )

    data class State(
        val kind: FlowKind = FlowKind.OPEN_SHIFT,
        val cardStep: CardStep = CardStep.IDLE,
        val lastTapUidHex: String? = null,
        val lastTapAtMillis: Long? = null,
        val cardTap: CardTapInfo? = null,
        val submitState: SubmitState = SubmitState.IDLE,
        val errorMessage: String? = null,
        val infoMessage: String? = null,
        val openShift: SessionEntity? = null,
        val openTrip: SessionEntity? = null,
        val tripPayments: List<TripPaymentEntity> = emptyList(),
        // Промпт 014: feedback для экрана ожидания пассажиров
        val validationResult: Boolean? = null,
        val validationResultTime: Long = 0L,
        /** Деталь результата валидации: остаток поездок / название льготы / причина отказа. */
        val validationDetail: String? = null,
        // Промпт 011: OpenTrip cascade picker (TID → Vehicle → Route → Path)
        val tripTidId: String? = null,
        val tripTidLabel: String? = null,
        val tripVehicleId: String? = null,
        val tripVehicleLabel: String? = null,
        val tripRouteId: String? = null,
        val tripRouteLabel: String? = null,
        val tripPathId: String? = null,
        val tripPathLabel: String? = null,
        // Промпт 011: подпись для ShiftTripInformer (вернее — имена, а не ID).
        val informerText: String? = null,
        // Промпт 014+: контекст открытого рейса для экрана ожидания пассажиров
        // (наименование маршрута и имя водителя, открывшего рейс).
        val passengerRouteLabel: String? = null,
        val passengerDriverLabel: String? = null,
        // Промпт 016 §3.6: handoff банковской карты в app-payment (режим A).
        val bankPayment: BankPaymentState? = null,
        // Промпт 017 §10: QR фискального чека после успешной банковской оплаты.
        val fiscalQr: FiscalQrState? = null,
        // Прикладывание карты водителя в открытом маршруте → переход на экран «Закрыть маршрут».
        val closeRouteRequested: Boolean = false,
        // Шапка «Сияние Pro»: инвентарный номер терминала + перевозчик/регион из справочников.
        val terminalNumber: String? = null,
        val terminalCarrierName: String? = null,
        val terminalRegionName: String? = null
    ) {
        val canConfirmOpenShift: Boolean
            get() = cardStep == CardStep.AUTH_OK && submitState == SubmitState.IDLE
        val canConfirmOpenTrip: Boolean
            get() = cardStep == CardStep.AUTH_OK &&
                submitState == SubmitState.IDLE &&
                openShift != null &&
                tripTidId != null &&
                tripVehicleId != null && tripPathId != null

        /**
         * Промпт 016/017: пока идёт handoff банковской карты или показан QR чека —
         * NFC-чтение приостановлено (иначе QR закроется чужим tap'ом, а app-payment
         * не получит эквайер).
         */
        val nfcBlocked: Boolean
            get() = bankPayment?.handingOff == true || fiscalQr != null
    }

    fun setTripTid(id: String?, label: String?) {
        _state.update { it.copy(tripTidId = id, tripTidLabel = label) }
    }
    fun setTripVehicle(id: String?, label: String?) {
        // Порядок полей в дизайне «Сияние Pro»: Маршрут → Направление → Транспорт →
        // Терминал. Транспорт — последний в каскаде, поэтому маршрут/направление
        // НЕ сбрасываются (в старой раскладке ТС шло вторым и сбрасывало их).
        _state.update { it.copy(tripVehicleId = id, tripVehicleLabel = label) }
    }
    fun setTripRoute(id: String?, label: String?) {
        _state.update { it.copy(tripRouteId = id, tripRouteLabel = label, tripPathId = null, tripPathLabel = null) }
    }
    fun setTripPath(id: String?, label: String?) {
        _state.update { it.copy(tripPathId = id, tripPathLabel = label) }
    }

    /**
     * Реактивные потоки для cascade dropdowns (TID → Vehicle → Route → Path).
     * Все фильтруются по carrierId из [State.openShift] (кроме маршрутов и путей,
     * которые глобальные по routeId и перевозчику).
     */
    fun observeTids(): Flow<List<String>> {
        val carrier = _state.value.cardTap?.carrierId ?: _state.value.openShift?.carrierId
        return if (carrier.isNullOrEmpty()) kotlinx.coroutines.flow.flowOf(emptyList())
        else terminalDao.observeValidTidsByCarrier(carrier)
    }

    fun observeVehicles(): Flow<List<String>> {
        val carrier = _state.value.cardTap?.carrierId ?: _state.value.openShift?.carrierId
        return if (carrier.isNullOrEmpty()) kotlinx.coroutines.flow.flowOf(emptyList())
        else terminalDao.observeVehiclesByCarrier(carrier)
    }

    fun observeRoutes(): Flow<List<String>> = terminalDao.observeAllRoutes()

    fun observePaths(): Flow<List<String>> {
        val route = _state.value.tripRouteId
        return if (route.isNullOrEmpty()) kotlinx.coroutines.flow.flowOf(emptyList())
        else terminalDao.observePathsByRoute(route)
    }

    /**
     * Промпт 014: переключение в режим приёма пассажиров после открытия рейса.
     *
     * Идемпотентно по текущему kind (а НЕ по одноразовому флагу): после возврата
     * с экрана «Закрыть маршрут» экран пересоздаётся и снова зовёт setKind(OPEN_TRIP),
     * после чего auto-switch обязан вернуть пользователя в ожидание карт, даже если
     * он уже был в этом режиме раньше.
     */
    fun switchToPassengerMode() {
        if (_state.value.kind == FlowKind.TAP_PASSENGER) return
        _state.update {
            it.copy(
                kind = FlowKind.TAP_PASSENGER,
                cardStep = CardStep.IDLE,
                submitState = SubmitState.IDLE,
                infoMessage = "Маршрут активен. Ждите карты пассажиров",
                cardTap = null,
                closeRouteRequested = false
            )
        }
    }

    /** Сброс однократного сигнала перехода на экран «Закрыть маршрут». */
    fun consumeCloseRouteRequest() {
        _state.update { it.copy(closeRouteRequested = false) }
    }

    fun exitPassengerMode() {
        _state.update {
            it.copy(
                kind = FlowKind.OPEN_TRIP,
                submitState = SubmitState.ACCEPTED,
                cardStep = CardStep.IDLE,
                infoMessage = "Режим ожидания завершён. Маршрут активен.",
                cardTap = null
            )
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** true, пока ЭКРАН этой VM в composition. Dormant-VM (в backstack) не ест таги из шины. */
    @Volatile private var screenVisible = false

    /** Вызывается из SessionFlowScreen.DisposableEffect — разрешает потребление NfcTagBus. */
    fun onScreenEnter() {
        screenVisible = true
        loadTerminalContext()
    }

    private var terminalContextLoaded = false

    /** Номер терминала + названия перевозчика/региона для шапки сценариев «Сияние Pro». */
    private fun loadTerminalContext() {
        if (terminalContextLoaded) return
        terminalContextLoaded = true
        viewModelScope.launch {
            try {
                val number = syncPreferences.terminalNumber.first()
                val carrierId = syncPreferences.carrierId.first()
                val regionId = syncPreferences.regionId.first()
                val carrierName = carrierId?.let { id ->
                    referenceRowDao.rawPayloadById("asop_carriers", id)
                }?.let { raw ->
                    JSONObject(raw).let { obj ->
                        obj.optString("carrierName").ifBlank {
                            obj.optString("shortName")
                        }.ifBlank { null }
                    }
                }
                val regionName = regionId?.let { id ->
                    referenceRowDao.rawPayloadById("asop_regions", id)
                }?.let { raw ->
                    JSONObject(raw).let { obj ->
                        obj.optString("municipalDivision").ifBlank {
                            obj.optString("adminDivision")
                        }.ifBlank { null }
                    }
                }
                _state.update {
                    it.copy(
                        terminalNumber = number,
                        terminalCarrierName = carrierName,
                        terminalRegionName = regionName
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    fun onScreenExit() {
        screenVisible = false
        // Промпт 016 §3.6: уход с экрана во время handoff'а не должен оставлять claim
        // на NFC-шине (release идемпотентен).
        NfcTagBus.release(BANK_BUS_OWNER)
    }

    init {
        // Feitian F20 fallback: опрос NfcTagBus на случай если ReaderMode binder не
        // зарегистрирован и единственный путь к карте — через ForegroundDispatch /
        // onNewIntent в MainActivity.
        // Ревью-фикс: ONLY while screen visible — viewModelScope переживает уход экрана
        // в backstack, и dormant-VM (напр. открытый рейс в TAP_PASSENGER с cardStep=IDLE)
        // воровала таги у видимого экрана («Закрыть смену» не реагировал на карты).
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(300L)
                if (!screenVisible) continue
                if (state.value.cardStep == CardStep.WAITING_TAP ||
                    state.value.cardStep == CardStep.IDLE) {
                    // Промпт 017 §10: во время показа QR фискального чека (как и во время
                    // handoff'а) NFC-чтение приостановлено — иначе чужой tap закроет QR.
                    if (state.value.nfcBlocked) continue
                    // Ревью-фикс: если другой экран (TopUp) заявил права на NfcTagBus — не трогаем.
                    // consumeIfNotClaimed — атомарная проверка+изъятие (isClaimed()+consume() имели TOCTOU-окно).
                    val pending = NfcTagBus.consumeIfNotClaimed()
                    if (pending != null) {
                        android.util.Log.i("SessionFlowVM", "NFC bus yielded tag, calling onTagDiscovered")
                        onTagDiscovered(pending)
                    }
                }
            }
        }
    }

    fun setKind(kind: FlowKind) {
        _state.update {
            it.copy(
                kind = kind,
                submitState = SubmitState.IDLE,
                cardStep = CardStep.WAITING_TAP,
                cardTap = null,
                errorMessage = null,
                infoMessage = null
            )
        }
        observeSessions()
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private var tripPaymentsJob: kotlinx.coroutines.Job? = null

    private fun observeSessions() {
        viewModelScope.launch {
            sessionDao.observeCurrentOpenShift().collect { shift ->
                _state.update { it.copy(openShift = shift) }
                refreshInformer()
            }
        }
        viewModelScope.launch {
            sessionDao.observeCurrentOpenTrip().collect { trip ->
                _state.update { it.copy(openTrip = trip) }
                refreshInformer()
                tripPaymentsJob?.cancel()
                if (trip != null) {
                    tripPaymentsJob = viewModelScope.launch {
                        observeTripPayments(trip.id)
                    }
                    resolveTripContext(trip)
                } else {
                    _state.update { it.copy(tripPayments = emptyList(), passengerRouteLabel = null, passengerDriverLabel = null) }
                }
            }
        }
    }

    /**
     * Промпт 014+: контекст открытого рейса для экрана ожидания пассажиров —
     * наименование маршрута (path → route: routeNumber routeName) и имя водителя
     * (openedByUserId → asop_users). Резолвится офлайн из reference_rows.
     */
    private fun resolveTripContext(trip: SessionEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val pathId = trip.pathId
            var routeLabel: String? = null
            if (!pathId.isNullOrBlank()) {
                // path payload → routeId
                val routeId = referenceRowDao.getActiveByTable("asop_paths")
                    .firstOrNull { row ->
                        runCatching {
                            org.json.JSONObject(row.payloadJson).optString("pathId") == pathId
                        }.getOrDefault(false)
                    }?.let { row ->
                        runCatching { org.json.JSONObject(row.payloadJson).optString("routeId") }.getOrNull()
                    }?.takeIf { it.isNotBlank() }
                // route payload → "routeNumber routeName"
                if (routeId != null) {
                    routeLabel = referenceRowDao.getActiveByTable("asop_routes")
                        .firstOrNull { row ->
                            runCatching {
                                org.json.JSONObject(row.payloadJson).optString("routeId") == routeId
                            }.getOrDefault(false)
                        }?.let { row ->
                            runCatching {
                                val obj = org.json.JSONObject(row.payloadJson)
                                val num = obj.optString("routeNumber", "")
                                val name = obj.optString("routeName", "")
                                listOf(num, name).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
                            }.getOrNull()
                        }
                }
                // fallback: имя пути, если маршрут не найден
                if (routeLabel == null) {
                    routeLabel = lookupPathLabel(pathId)
                }
            }
            val driverLabel = trip.openedByUserId?.let { lookupUserFullName(it) }
            _state.update {
                it.copy(
                    passengerRouteLabel = routeLabel,
                    passengerDriverLabel = driverLabel ?: it.passengerDriverLabel
                )
            }
        }
    }

    /** Промпт 011: informer на MainScreen показывает ИМЕНА (а не UUID). */
    private fun refreshInformer() {
        viewModelScope.launch {
            val s = _state.value
            val shift = s.openShift
            val trip = s.openTrip
            val text = when {
                trip != null && shift != null -> {
                    val driver = if (shift.openedByUserId != null)
                        lookupUserFullName(shift.openedByUserId) ?: shift.openedByUserId.take(8)
                    else "—"
                    val vehicle = trip.vehicleId?.let { lookupVehicleLabel(it) } ?: "—"
                    val path = trip.pathId?.let { lookupPathLabel(it) } ?: "—"
                    "Маршрут открыт: водитель=$driver, транспорт=$vehicle, направление=$path"
                }
                shift != null -> {
                    val driver = if (shift.openedByUserId != null)
                        lookupUserFullName(shift.openedByUserId) ?: shift.openedByUserId.take(8)
                    else "—"
                    "Смена открыта: водитель=$driver"
                }
                else -> "Смена закрыта. Откройте смену через меню."
            }
            _state.update { it.copy(informerText = text) }
        }
    }

    private suspend fun observeTripPayments(tripId: String) {
        tripPaymentDao.observeForTrip(tripId).collect { ps ->
            _state.update { it.copy(tripPayments = ps) }
        }
    }

    /**
     * NFC tap auth: парсит VCM1 bytes (48-байтный sector 1), проверяет роль DRIVER /
     * CARRIER_DISPATCHER / KRS_DISPATCHER, резолвит carrier через локальный справочник
     * asop_user_carriers.
     */
    fun onCardTappedForAuth(rawCardUid: String, vcm1Bytes: ByteArray?, carrierFilter: String? = null) {
        try {
            val identity = vcm1Bytes?.let { CardIdentityVcm1.decodeFromBytes(it) }
            if (identity == null) {
                _state.update { it.copy(cardStep = CardStep.AUTH_DENIED, errorMessage = "Карта не распознана (VCM1)") }
                ru.asop.terminal.nfc.TonePlayer.errorBeep()
                return
            }
            val userId = identity.entity?.id?.toString()
                ?: identity.entity?.id?.toString()
            val cardId = identity.cardId.toString()

            if (userId.isNullOrEmpty()) {
                _state.update { it.copy(cardStep = CardStep.AUTH_DENIED, errorMessage = "Карта не активирована") }
                ru.asop.terminal.nfc.TonePlayer.errorBeep()
                return
            }

            val roles = AsopCardType.allRolesForBitmask(identity.bitmask)
            val roleNames = roles.map { it.role }
            // Водители/диспетчеры + админ-карты (root/регион/организатор/перевозчик).
            val isAdminCard = roleNames.any { it in SHIFT_ADMIN_ROLES }
            if (roleNames.none { it in SHIFT_OPERATOR_ROLES }) {
                _state.update {
                    it.copy(
                        cardStep = CardStep.NOT_DRIVER,
                        errorMessage = "Роль карты не позволяет открывать/закрывать смены"
                    )
                }
                ru.asop.terminal.nfc.TonePlayer.errorBeep()
                return
            }

            viewModelScope.launch {
                // Карта должна быть ЗАРЕГИСТРИРОВАНА/АКТИВИРОВАНА на сервере и доехать до
                // локального справочника терминала (asop_cards в reference_rows, только
                // персональные). Иначе открытие смены/рейса упадёт на сервере по FK
                // (fk_sessions_card_id) — лучше отклонить сразу на клиенте.
                val registered = referenceRowDao.findUserIdByCardId(cardId)
                if (registered == null) {
                    _state.update {
                        it.copy(
                            cardStep = CardStep.AUTH_DENIED,
                            errorMessage = "Карта не зарегистрирована или не активирована"
                        )
                    }
                    ru.asop.terminal.nfc.TonePlayer.errorBeep()
                    return@launch
                }
                // Админ-карты не обязаны быть привязаны к перевозчику терминала (scope
                // проверяет серверная canClose по user_carriers/user_regions + роли).
                // На локальную карту для смены/рейса берём перевозчик самого терминала.
                val carrierId = if (isAdminCard) {
                    syncPreferences.carrierId.first() ?: carrierFilter
                } else {
                    lookupUserCarrier(userId, carrierFilter)
                }
                if (carrierId == null) {
                    _state.update {
                        it.copy(
                            cardStep = CardStep.AUTH_DENIED,
                            errorMessage = "Пользователь $userId не привязан к перевозчику"
                        )
                    }
                    ru.asop.terminal.nfc.TonePlayer.errorBeep()
                    return@launch
                }
                val fullName = lookupUserFullName(userId) ?: userId
                val tap = CardTapInfo(
                    cardId = cardId,
                    userId = userId,
                    userFullName = fullName,
                    carrierId = carrierId,
                    roles = roles.map { it.name },
                    tapTimestamp = System.currentTimeMillis()
                )
                _state.update { it.copy(cardStep = CardStep.AUTH_OK, cardTap = tap) }
                ru.asop.terminal.nfc.TonePlayer.tapBeep()
            }
        } catch (e: Exception) {
            _state.update { it.copy(cardStep = CardStep.AUTH_DENIED, errorMessage = "Ошибка парсинга карты: ${e.message}") }
            ru.asop.terminal.nfc.TonePlayer.errorBeep()
        }
    }

    /**
     * Открыть смену. Если успешно:
     *  - INSERT Room sessions (status=OPEN)
     *  - emit PendingEvent SESSION_OPEN → SyncWorker
     *  - обновить SyncPreferences.lastCardId
     */
    fun confirmOpenShift() {
        val tap = _state.value.cardTap ?: return
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val sessionId = UuidCreator.getTimeOrderedEpoch().toString()
                val shiftTypeId = "00000000-0000-0000-0000-000000000601"  // SHIFT
                val carrier = tap.carrierId ?: ""
                val region = syncPreferences.regionId.first()
                val timezone = syncPreferences.timezone.first()
                val terminalId = syncPreferences.terminalId.first()

                val entity = SessionEntity(
                    id = sessionId,
                    sessionTypeCode = SessionEntity.TYPE_SHIFT,
                    sessionTypeId = shiftTypeId,
                    parentSessionId = null,
                    terminalId = terminalId,
                    tidId = null,
                    openedByUserId = tap.userId,
                    closedByUserId = null,
                    cardId = tap.cardId,
                    pathId = null,
                    vehicleId = null,
                    carrierId = carrier,
                    regionId = region,
                    timezone = timezone,
                    status = SessionEntity.STATUS_OPEN,
                    openedAt = now,
                    closedAt = null,
                    openedAtLocal = now,
                    closedAtLocal = null,
                    expirationTime = now + SessionEntity.DEFAULT_EXPIRATION_HOURS * 60 * 60 * 1000
                )
                sessionDao.insert(entity)

                val payload = SessionOpenRequest(
                    sessionId = sessionId,
                    sessionTypeId = shiftTypeId,
                    parentSessionId = null,
                    terminalId = terminalId,
                    tidId = null,
                    pathId = null,
                    vehicleId = null,
                    openedByUserId = tap.userId,
                    cardId = tap.cardId,
                    carrierId = carrier,
                    regionId = region,
                    timezone = timezone,
                    attributes = null
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = sessionId,
                        topic = "asop.session.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.SESSION_OPEN,
                        pathParam = null
                   ,
                        seq = syncPreferences.nextSeq())
                )
                syncPreferences.setLastCardTap(null, tap.cardId)
                workScheduler.enqueueOneShotSync()
                _state.update {
                    it.copy(
                        submitState = SubmitState.ACCEPTED,
                        infoMessage = "Смена открыта: ${tap.userFullName}",
                        cardStep = CardStep.IDLE,
                        cardTap = null
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Ошибка: ${e.message}") }
            }
        }
    }

    /**
     * Открыть рейс (TRIP). Берёт tidId/vehicleId/pathId из state (выбранных в cascade dropdowns).
     */
    fun confirmOpenTrip() {
        val s = _state.value
        val shift = s.openShift
        if (shift == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Сначала откройте смену") }
            return
        }
        if (s.openTrip != null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Маршрут уже открыт") }
            return
        }
        if (s.tripVehicleId == null || s.tripPathId == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Выберите транспорт и направление") }
            return
        }
        // Промпт 016 §3.1.7: TID обязателен — на него вешаются все платежи и льготы рейса
        // (фискальный чек резолвит перевозчика именно через ASOP_SESSIONS.TID_ID).
        if (s.tripTidId == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Выберите TID банковского эквайринга") }
            return
        }
        val tidId = s.tripTidId
        val vehicleId = s.tripVehicleId
        val pathId = s.tripPathId
        val tap = s.cardTap
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val tripId = UuidCreator.getTimeOrderedEpoch().toString()
                val tripTypeId = "00000000-0000-0000-0000-000000000603"  // TRIP
                val entity = SessionEntity(
                    id = tripId,
                    sessionTypeCode = SessionEntity.TYPE_TRIP,
                    sessionTypeId = tripTypeId,
                    parentSessionId = shift.id,
                    terminalId = shift.terminalId,
                    tidId = tidId,
                    openedByUserId = shift.openedByUserId,
                    closedByUserId = null,
                    cardId = tap?.cardId,
                    pathId = pathId,
                    vehicleId = vehicleId,
                    carrierId = shift.carrierId,
                    regionId = shift.regionId,
                    timezone = shift.timezone,
                    status = SessionEntity.STATUS_OPEN,
                    openedAt = now,
                    closedAt = null,
                    openedAtLocal = now,
                    closedAtLocal = null,
                    expirationTime = now + SessionEntity.DEFAULT_EXPIRATION_HOURS * 60 * 60 * 1000
                )
                sessionDao.insert(entity)

                val payload = SessionOpenRequest(
                    sessionId = tripId,
                    sessionTypeId = tripTypeId,
                    parentSessionId = shift.id,
                    terminalId = shift.terminalId,
                    tidId = tidId,
                    pathId = pathId,
                    vehicleId = vehicleId,
                    openedByUserId = shift.openedByUserId,
                    cardId = tap?.cardId,
                    carrierId = shift.carrierId,
                    regionId = shift.regionId,
                    timezone = shift.timezone,
                    attributes = null
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = tripId,
                        topic = "asop.session.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.SESSION_OPEN,
                        pathParam = null
                   ,
                        seq = syncPreferences.nextSeq())
                )
                workScheduler.enqueueOneShotSync()
                _state.update {
                    it.copy(
                        submitState = SubmitState.IDLE,
                        kind = FlowKind.TAP_PASSENGER,
                        infoMessage = "Маршрут открыт. Ждите карты пассажиров",
                        cardStep = CardStep.IDLE,
                        cardTap = null,
                        tripTidId = null,
                        tripTidLabel = null,
                        tripVehicleId = null,
                        tripVehicleLabel = null,
                        tripRouteId = null,
                        tripRouteLabel = null,
                        tripPathId = null,
                        tripPathLabel = null,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Ошибка: ${e.message}") }
            }
        }
    }

    /**
     * Закрыть смену (промпт 011 §13, §16).
     *
     * Закрыть может ЛЮБОЙ из:
     *  - водитель (сам открывший)
     *  - другой водитель того же перевозчика
     *  - диспетчер перевозчика
     *  - админ перевозчика / организатора перевозок / региона / root
     *
     * Client-side НЕ ограничивает — серверная SessionService.canClose()
     * делает cascading check через ASOP_USER_CARRIERS / ASOP_USER_REGIONS /
     * ASOP_USER_ROLES.
     */
    fun confirmCloseShift() {
        val tap = _state.value.cardTap ?: run {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Сначала приложите карту водителя/администратора") }
            return
        }
        val shift = _state.value.openShift
        if (shift == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Смена уже закрыта") }
            return
        }
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                sessionDao.close(shift.id, closedAt = now, closedByUserId = tap.userId)

                // Каскад: закрываем открытый маршрут этой смены. Берём из БД, а не из
                // state — при быстром входе на экран state.openTrip мог ещё не приехать
                // из observeSessions(), и маршрут оставался открытым.
                val openTrip = runCatching { sessionDao.getCurrentOpenTrip(shift.id) }
                    .getOrNull() ?: _state.value.openTrip
                if (openTrip != null && openTrip.parentSessionId == shift.id) {
                    sessionDao.close(openTrip.id, closedAt = now, closedByUserId = tap.userId)
                    val tripPayload = SessionCloseRequest(
                        reason = null,
                        regionId = openTrip.regionId,
                        timezone = openTrip.timezone,
                        cardId = tap.cardId,
                        closedByUserId = tap.userId
                    )
                    pendingEventDao.insert(
                        PendingEventEntity(
                            id = "close-${openTrip.id}",
                            topic = "asop.session.commands",
                            payload = JsonUtil.encode(tripPayload),
                            eventType = EventTypes.SESSION_CLOSE,
                            pathParam = openTrip.id
                       ,
                            seq = syncPreferences.nextSeq())
                    )
                }

                val payload = SessionCloseRequest(
                    reason = null,
                    regionId = shift.regionId,
                    timezone = shift.timezone,
                    cardId = tap.cardId,
                    closedByUserId = tap.userId
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = "close-${shift.id}",
                        topic = "asop.session.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.SESSION_CLOSE,
                        pathParam = shift.id
                   ,
                        seq = syncPreferences.nextSeq())
                )
                workScheduler.enqueueOneShotSync()
                _state.update {
                    it.copy(
                        submitState = SubmitState.ACCEPTED,
                        infoMessage = "Смена и маршрут закрыты",
                        cardStep = CardStep.IDLE,
                        cardTap = null
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Ошибка: ${e.message}") }
            }
        }
    }

    /**
     * Закрыть рейс (промпт 011 §12, §17).
     *
     * Закрыть может ЛЮБОЙ из:
     *  - водитель, открывший смену (или открывший этот рейс)
     *  - другой водитель того же перевозчика
     *  - диспетчер / админ перевозчика / организатора / региона / root
     *
     * Client-side НЕ ограничивает — серверная SessionService.canClose()
     * делает cascading check через ASOP_USER_CARRIERS / ASOP_USER_REGIONS /
     * ASOP_USER_ROLES.
     */
    fun confirmCloseTrip() {
        val tap = _state.value.cardTap
        val trip = _state.value.openTrip
        if (trip == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Маршрут уже закрыт") }
            return
        }
        if (tap == null) {
            _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Сначала приложите карту водителя/администратора") }
            return
        }
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                sessionDao.close(trip.id, closedAt = now, closedByUserId = tap.userId)
                val payload = SessionCloseRequest(
                    reason = null,
                    regionId = trip.regionId,
                    timezone = trip.timezone,
                    cardId = tap.cardId,
                    closedByUserId = tap.userId
                )
                 pendingEventDao.insert(
                    PendingEventEntity(
                        id = "close-${trip.id}",
                        topic = "asop.session.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.SESSION_CLOSE,
                        pathParam = trip.id
                   ,
                        seq = syncPreferences.nextSeq())
                )
                workScheduler.enqueueOneShotSync()
                _state.update {
                    it.copy(
                        submitState = SubmitState.ACCEPTED,
                        infoMessage = "Маршрут закрыт",
                        cardStep = CardStep.IDLE,
                        cardTap = null
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(submitState = SubmitState.FAILED, errorMessage = "Ошибка: ${e.message}") }
            }
        }
    }

    /**
     * Прикладывание пассажирской карты (внутри открытого TRIP → trip_payments Room + emit transaction).
     *
     * Промпт 014:
     *  - персональная (PASSENGER) с льготой → поездки не снимаем (tripsDebited=0, benefitId=...)
     *  - иначе → снимаем 1 поездку если tripsLeft>0, иначе отказ (declined=true)
     *
     * NFC-запись выполняется ВЫЗЫВАЮЩИМ в той же mfc-сессии (handlePassengerTap →
     * Vcm1CardAuth.Session.updateTrips) — здесь только фиксация результата.
     */
    fun recordTripPayment(
        cardId: String?,
        tapUserId: String?,
        isPassengerAnon: Boolean = false,
        tripsDebited: Int = 0,
        declined: Boolean = false,
        writeFailed: Boolean = false,
        benefitId: String? = null,
        validationDetail: String? = null,
        tripsBefore: Int? = null,
        tripsAfter: Int? = null
    ) {
        val trip = _state.value.openTrip ?: return
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val paymentId = UuidCreator.getTimeOrderedEpoch().toString()
                val paymentTypeId = "00000000-0000-0000-0000-000000000803"   // VALIDATION
                val resultId = "00000000-0000-0000-0000-000000000903"         // VALIDATION_ONLY

                // metadata JSON: {tripsDebited, benefitId, declined, writeFailed,
                // tripsBefore/tripsAfter/tripsAt — для серверного баланса поездок карты
                // (ASOP_CARD_MIFARES.TRIPS_LEFT, last-wins по tripsAt — транзакции
                // с терминалов могут запаздывать), anonymous — признак анонимной карты}.
                val meta = org.json.JSONObject().apply {
                    put("tripsDebited", tripsDebited)
                    put("benefitId", benefitId ?: org.json.JSONObject.NULL)
                    put("declined", declined)
                    put("writeFailed", writeFailed)
                    put("anonymous", isPassengerAnon)
                    tripsBefore?.let { put("tripsBefore", it) }
                    tripsAfter?.let { put("tripsAfter", it) }
                    put("tripsAt", now)
                }.toString()

                val payment = TripPaymentEntity(
                    id = paymentId,
                    tripSessionId = trip.id,
                    cardId = cardId,
                    transactionTypeId = paymentTypeId,
                    transactionResultId = resultId,
                    amount = 0.0,
                    currency = "RUB",
                    timestamp = now,
                    regionId = trip.regionId,
                    carrierId = trip.carrierId,
                    timezone = trip.timezone,
                    lastSyncAt = null,
                    metadata = meta
                )
                tripPaymentDao.insert(payment)

                val payload = TransactionCompleteRequest(
                    sessionId = trip.id,
                    transactionTypeId = paymentTypeId,
                    transactionResultId = resultId,
                    amount = 0.0,
                    currency = "RUB",
                    cardId = cardId,
                    metadata = meta,
                    regionId = trip.regionId,
                    carrierId = trip.carrierId,
                    timezone = trip.timezone
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = paymentId,
                        topic = "asop.transaction.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.TRANSACTION_COMPLETE,
                        pathParam = null
                   ,
                        seq = syncPreferences.nextSeq())
                )
                workScheduler.enqueueOneShotSync()
                val resultTime = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        submitState = SubmitState.IDLE,
                        infoMessage = when {
                            writeFailed -> "Ошибка записи на карту — приложите карту ещё раз"
                            declined -> "Нет поездок на карте"
                            else -> "Валидация зафиксирована"
                        },
                        cardStep = CardStep.IDLE,
                        validationResult = !declined,
                        validationResultTime = resultTime,
                        validationDetail = validationDetail
                    )
                }
                kotlinx.coroutines.delay(resultDisplayMs)
                _state.update {
                    if (it.validationResultTime == resultTime) {
                        it.copy(validationResult = null, validationResultTime = 0L, validationDetail = null)
                    } else it
                }
            } catch (e: Exception) {
                val resultTime = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        submitState = SubmitState.IDLE,
                        validationResult = false,
                        validationResultTime = resultTime,
                        validationDetail = "Ошибка валидации: ${e.message}",
                        errorMessage = "Ошибка валидации: ${e.message}"
                    )
                }
                kotlinx.coroutines.delay(resultDisplayMs)
                _state.update {
                    if (it.validationResultTime == resultTime) {
                        it.copy(validationResult = null, validationResultTime = 0L, validationDetail = null)
                    } else it
                }
            }
        }
    }

    private suspend fun lookupUserCarrier(userId: String, carrierFilter: String?): String? {
        return try {
            val rowJson = referenceRowDao.rawUserCarriersFor(userId)
            if (rowJson != null) {
                extractFirstCarrierId(rowJson)
            } else carrierFilter
        } catch (e: Exception) { carrierFilter }
    }

    /**
     * Промпт 016: запись банковской оплаты проезда как транзакции (тип «Оплата проезда»
     * …0801 / результат «Успешно» …0901). Сумма = тариф, метаданные несут платёжную
     * систему, последние 4 цифры и CARD_TOKEN (для серверного резолва льготы по
     * ASOP_CARDS.USER_ID — банк-карта и MIFARE в общей базовой таблице ASOP_CARDS).
     */
    fun recordBankPayment(result: PaymentHandoff.Result) {
        val trip = _state.value.openTrip ?: return
        _state.update { it.copy(submitState = SubmitState.SUBMITTING) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val paymentId = UuidCreator.getTimeOrderedEpoch().toString()
                val paymentTypeId = "00000000-0000-0000-0000-000000000801"   // Оплата проезда
                val resultId = "00000000-0000-0000-0000-000000000901"         // Успешно
                val system = PaymentHandoff.paymentSystem(result.bin)

                val meta = org.json.JSONObject().apply {
                    put("bankCard", true)
                    put("paymentSystem", system ?: org.json.JSONObject.NULL)
                    put("cardLast4", result.cardLast4 ?: org.json.JSONObject.NULL)
                    put("amount", result.amount)
                    put("cardToken", result.cardToken ?: org.json.JSONObject.NULL)
                    put("acqReference", result.acqReference ?: org.json.JSONObject.NULL)
                    put("rrn", result.rrn ?: org.json.JSONObject.NULL)
                    put("benefitId", org.json.JSONObject.NULL)
                    put("tripsAt", now)
                    put("uid", _state.value.lastTapUidHex ?: org.json.JSONObject.NULL)
                }.toString()

                val payment = TripPaymentEntity(
                    id = paymentId,
                    tripSessionId = trip.id,
                    cardId = null,
                    transactionTypeId = paymentTypeId,
                    transactionResultId = resultId,
                    amount = result.amount,
                    currency = "RUB",
                    timestamp = now,
                    regionId = trip.regionId,
                    carrierId = trip.carrierId,
                    timezone = trip.timezone,
                    lastSyncAt = null,
                    metadata = meta
                )
                tripPaymentDao.insert(payment)

                val payload = TransactionCompleteRequest(
                    sessionId = trip.id,
                    transactionTypeId = paymentTypeId,
                    transactionResultId = resultId,
                    amount = result.amount,
                    currency = "RUB",
                    cardId = null,
                    metadata = meta,
                    regionId = trip.regionId,
                    carrierId = trip.carrierId,
                    timezone = trip.timezone
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = paymentId,
                        topic = "asop.transaction.commands",
                        payload = JsonUtil.encode(payload),
                        eventType = EventTypes.TRANSACTION_COMPLETE,
                        pathParam = null,
                        seq = syncPreferences.nextSeq()
                    )
                )
                workScheduler.enqueueOneShotSync()
                _state.update { it.copy(submitState = SubmitState.IDLE) }

                // Промпт 017 §10: офлайн-фискализация чека проезда. Терминал сам генерирует
                // receiptId (UUIDv7) → сразу строит fiscalUrl для QR; запрос уходит в очередь
                // (SyncWorker → gateway → Kafka → fiscal-service → ОФД). Серверный авто-контур
                // по payment-событию дедуплицирует по acqReference — двойного чека не будет.
                enqueueFiscalReceipt(trip, result)
            } catch (e: Exception) {
                android.util.Log.e("SessionFlowVM", "recordBankPayment failed", e)
                _state.update { it.copy(submitState = SubmitState.IDLE) }
            }
        }
    }

    /**
     * Промпт 017 §10: поставить запрос фискализации чека проезда в офлайн-очередь и показать
     * QR. Ошибка фискализации НЕ должна ломать UX (проезд уже оплачен): любые сбои логируются.
     */
    private fun enqueueFiscalReceipt(trip: SessionEntity, result: PaymentHandoff.Result) {
        viewModelScope.launch {
            try {
                val receiptId = UuidCreator.getTimeOrderedEpoch().toString()
                val fiscalRequest = FiscalReceiptRequest(
                    receiptId = receiptId,
                    amount = result.amount,
                    description = "Оплата проезда",
                    regionId = trip.regionId,
                    carrierId = trip.carrierId,
                    sessionId = trip.id,
                    source = "TERMINAL",
                    acqReference = result.acqReference,
                    rrn = result.rrn,
                    timezone = trip.timezone
                )
                pendingEventDao.insert(
                    PendingEventEntity(
                        id = receiptId,
                        topic = "asop.fiscal.commands",
                        payload = JsonUtil.encode(fiscalRequest),
                        eventType = EventTypes.FISCAL_RECEIPT,
                        pathParam = null,
                        seq = syncPreferences.nextSeq()
                    )
                )
                val url = fiscalQrResolver.resolveUrl(trip.carrierId, receiptId)
                _state.update { it.copy(fiscalQr = FiscalQrState(receiptId, url)) }
                workScheduler.enqueueOneShotSync()
                kotlinx.coroutines.delay(FISCAL_QR_DISPLAY_MS)
                _state.update { st ->
                    if (st.fiscalQr?.receiptId == receiptId) st.copy(fiscalQr = null) else st
                }
            } catch (e: Exception) {
                android.util.Log.e("SessionFlowVM", "enqueueFiscalReceipt failed", e)
            }
        }
    }

    /** Название льготы из справочника asop_benefits (для показа при валидации). */
    private suspend fun lookupBenefitName(benefitId: String): String? {
        return try {
            referenceRowDao.findBenefitById(benefitId)
                ?.let { org.json.JSONObject(it).optString("benefitName").takeIf { n -> n.isNotBlank() } }
        } catch (e: Exception) { null }
    }

    /**
     * Промпт 014: активная льгота пользователя (первая).
     * Связка ASOP_USER_BENEFITS → BENEFIT_ID; активность = validUntil будущее/пусто,
     * validFrom прошлое/пусто, строка не удалена (DAO фильтрует deleted_at).
     */
    private suspend fun lookupBenefitForUser(userId: String): String? {
        return try {
            referenceRowDao.findUserBenefits(userId)
                .firstOrNull { row -> isActiveBenefitRow(row) }
                ?.let { org.json.JSONObject(it).optString("benefitId").takeIf { b -> b.isNotBlank() } }
        } catch (e: Exception) {
            null
        }
    }

    private fun isActiveBenefitRow(row: String): Boolean = runCatching {
        val o = org.json.JSONObject(row)
        val nowMs = System.currentTimeMillis()
        val vu = o.optString("validUntil")
        val vf = o.optString("validFrom")
        val untilOk = vu.isBlank() || runCatching { java.time.Instant.parse(vu).toEpochMilli() }.getOrDefault(Long.MAX_VALUE) > nowMs
        val fromOk = vf.isBlank() || runCatching { java.time.Instant.parse(vf).toEpochMilli() }.getOrDefault(0L) <= nowMs
        untilOk && fromOk
    }.getOrDefault(false)

    /**
     * Промпт 014: определяет льготу пассажира по связке
     * cardId → ASOP_CARDS.USER_ID → ASOP_USER_BENEFITS → BENEFIT_ID.
     * Берём первую активную льготу. null — льготы нет.
     */
    private suspend fun lookupBenefitForCard(cardId: String): String? {
        return try {
            val cardRow = referenceRowDao.findUserIdByCardId(cardId) ?: return null
            val userId = org.json.JSONObject(cardRow).optString("userId")
            if (userId.isBlank()) null else lookupBenefitForUser(userId)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * NFC tap event из SessionFlowScreen.enableReaderMode.
     * Использует [Vcm1CardAuth] — единый читатель VCM1, идентичный процедуре «Прочитать карту».
     * Раньше был свой QuickVcm1Reader. read() (упрощённый): он плохо обрабатывал
     * TagLostException на clone-картах (CRYPTO1-сессия обрывалась посреди readBlock, и
     * пользователь видел «Исключение при чтении: null» без объяснений). Vcm1CardAuth
     * делегирует в MifareClassicReader.read() — у которого многопроходный retry на каждый
     * сектор с правильной обработкой IOException / TagLostException.
     */
    /**
     * Anti-duplicate debounce: Feitian PICC ReaderMode посылает `onTagDiscovered`
     * callback ПОВТОРНО пока карта держится в поле (типично каждые ~250мс при hold
     * ~1с). Без dedup второй callback стартует параллельный read, который
     * приходит после первого состояния PROCESSING и перетирает state в READ_FAILED
     * (race в Feitian PICC — пока первый read открыл mfc.connect, второй запускает
     * mfc.connect с тем же tag handle → IOException). Драйвер видит, что на короткий
     * tap всё работает, а если передержать — READ_FAILED.
     *
     * Решение: если новый callback пришёл с тем же UID в течение [DEBOUNCE_MS] —
     * игнорируем. После [DEBOUNCE_MS] (читать закончили) — пускаем второй read,
     * потому что пользователь мог переподнести карту.
     */
    private val debounceMs = 1500L

    /** Сколько показывать круг ✓/✗ + деталь (остаток поездок / льгота) на экране валидации. */
    private val resultDisplayMs = 2500L

    fun onTagDiscovered(tag: Tag) {
        try {
            android.util.Log.i("SessionFlowVM", "onTagDiscovered: techList=${tag.techList.joinToString(",")}, uid=${tag.id.joinToString("") { "%02X".format(it) }}")
            // Промпт 014: писк убран отсюда — не сигнализируем «карта обнаружена»,
            // а пищим только после завершения операции (AUTH_OK / AUTH_DENIED).
        } catch (_: Exception) { }
        val now = System.currentTimeMillis()
        val newUidHex = tag.id.joinToString("") { "%02X".format(it) }
        val lastUid = _state.value.lastTapUidHex
        val lastAt = _state.value.lastTapAtMillis
        val sameUid = lastUid != null && lastUid == newUidHex
        val tooSoon = lastAt != null && (now - lastAt) < debounceMs
        if (sameUid && tooSoon) {
            android.util.Log.d(
                "SessionFlowVM",
                "debounce: ignored repeat tag within ${debounceMs}ms (uid=$newUidHex)"
            )
            return
        }
        // Шаг 1: мгновенный UI feedback — пользователь видит, что tap обнаружен.
        _state.update {
            it.copy(
                cardStep = CardStep.PROCESSING,
                lastTapUidHex = newUidHex,
                lastTapAtMillis = now,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            try {
                val kind = _state.value.kind
                val tapKind = withContext(Dispatchers.IO) { CardClassifier.classify(tag) }
                android.util.Log.i("SessionFlowVM", "tap class=$tapKind, kind=$kind")

                if (kind == FlowKind.TAP_PASSENGER) {
                    when (tapKind) {
                        TapCardKind.MIFARE_CLASSIC -> {
                            // Read + debit в ОДНОЙ mfc-сессии: Feitian F20 не даёт второй connect()
                            // по тому же Tag после close() (IOException null) — writeTripsLeft
                            // с отдельным подключением здесь не работает.
                            handlePassengerTap(tag, loadAsopKeys())
                        }
                        TapCardKind.BANK_EMV -> beginBankHandoff()
                        TapCardKind.ASOP_DESFIRE -> rejectPassengerTap(
                            "DESFire-карта: проезд по DESFire пока не поддерживается"
                        )
                        TapCardKind.UNSUPPORTED -> rejectPassengerTap("Карта не поддерживается")
                    }
                } else {
                    // Авторизация водителя/администратора — только ASOP MIFARE Classic (VCM1).
                    // Банковская карта здесь не запускает handoff и не уходит в долгий неудачный read.
                    if (tapKind != TapCardKind.MIFARE_CLASSIC) {
                        TonePlayer.errorBeep()
                        _state.update {
                            it.copy(cardStep = CardStep.NFC_ERROR, errorMessage = "Это не ASOP-карта")
                        }
                        return@launch
                    }
                    val outcome = ru.asop.nfc.Vcm1CardAuth.read(tag, loadAsopKeys())
                    when (outcome) {
                        is ru.asop.nfc.Vcm1CardAuth.Outcome.Ok -> {
                            android.util.Log.i("SessionFlowVM",
                                "VCM1 auth OK: uid=${outcome.uidHex}, " +
                                    "bitmask=0x${outcome.identity.bitmask.toString(16)}, " +
                                    "cardId=${outcome.identity.cardId}")
                            android.util.Log.d("SessionFlowVM", "VCM1 OK handler: kind=${_state.value.kind}")
                            onCardTappedForAuth(outcome.uidHex, outcome.rawVcm1Bytes)
                        }
                        is ru.asop.nfc.Vcm1CardAuth.Outcome.Failed -> {
                            android.util.Log.w("SessionFlowVM",
                                "VCM1 auth failed: uid=${outcome.uidHex}, status=${outcome.status}, " +
                                    "details=${outcome.details}")
                            TonePlayer.errorBeep()
                            _state.update {
                                it.copy(
                                    cardStep = CardStep.NFC_ERROR,
                                    errorMessage = outcome.details
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("SessionFlowVM", "readVcm1 outer catch", e)
                TonePlayer.errorBeep()
                _state.update {
                    it.copy(
                        cardStep = CardStep.NFC_ERROR,
                        errorMessage = "Ошибка чтения NFC: ${e.javaClass.simpleName} ${e.message ?: "(без сообщения)"}"
                    )
                }
            }
        }
    }

    /**
     * Отказ в приёме пассажирской карты в TAP_PASSENGER (не MIFARE/банк): показываем ✗ с
     * причиной на [resultDisplayMs] и сразу возвращаем cardStep в IDLE, чтобы ForegroundDispatch-
     * поллинг NfcTagBus продолжал принимать следующие тапы.
     */
    private fun rejectPassengerTap(detail: String) {
        TonePlayer.errorBeep()
        val t = System.currentTimeMillis()
        _state.update {
            it.copy(
                cardStep = CardStep.IDLE,
                validationResult = false,
                validationResultTime = t,
                validationDetail = detail,
                errorMessage = detail
            )
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(resultDisplayMs)
            _state.update {
                if (it.validationResultTime == t) {
                    it.copy(validationResult = null, validationResultTime = 0L, validationDetail = null)
                } else it
            }
        }
    }

    /** Загружает и расшифровывает активные терминальные ключи (для VCM1-операций). */
    private suspend fun loadAsopKeys(): List<ByteArray> {
        val rows = terminalKeyDao.getActive(limit = 20)
        val keys = rows.mapNotNull { entity ->
            runCatching { terminalKeyCryptor.decrypt(entity.keyMaterialEnc) }.getOrNull()
        }
        android.util.Log.i("SessionFlowVM", "ASOP-keys loaded: ${keys.size}")
        return keys
    }

    /**
     * Промпт 016 §3.6: старт handoff'а банковской карты. Если app-payment не установлен —
     * мгновенный отказ (без запуска Activity). Иначе генерим requestId и переводим состояние
     * в REQUESTED: экран погасит reader и запустит app-payment.
     */
    private suspend fun beginBankHandoff() {
        val app = getApplication<Application>()
        if (!PaymentHandoff.isPaymentAppInstalled(app)) {
            TonePlayer.errorBeep()
            val message = "Приложение оплаты не установлено"
            _state.update {
                it.copy(
                    cardStep = CardStep.IDLE,
                    errorMessage = "Банковская карта: $message",
                    bankPayment = BankPaymentState(phase = BankPaymentPhase.FAILED, errorMessage = message)
                )
            }
            viewModelScope.launch {
                kotlinx.coroutines.delay(resultDisplayMs)
                clearBankPaymentIfPhase(BankPaymentPhase.FAILED)
            }
            return
        }
        NfcTagBus.claim(BANK_BUS_OWNER)
        val terminalSerial = runCatching {
            android.provider.Settings.Secure.getString(
                app.contentResolver, android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()
        val regionId = runCatching { syncPreferences.regionId.first() }.getOrNull()
        val fare = lookupBankFare(_state.value.openTrip?.pathId)
        if (fare <= 0.0) {
            TonePlayer.errorBeep()
            val message = "Не найден тариф для маршрута — обновите справочники"
            _state.update {
                it.copy(
                    cardStep = CardStep.IDLE,
                    errorMessage = message,
                    bankPayment = BankPaymentState(phase = BankPaymentPhase.FAILED, errorMessage = message)
                )
            }
            viewModelScope.launch {
                kotlinx.coroutines.delay(resultDisplayMs)
                clearBankPaymentIfPhase(BankPaymentPhase.FAILED)
            }
            return
        }
        val request = PaymentHandoff.Request(
            requestId = UuidCreator.getTimeOrderedEpoch().toString(),
            amount = fare,
            currency = "RUB",
            terminalSerial = terminalSerial,
            carrierId = _state.value.cardTap?.carrierId ?: _state.value.openShift?.carrierId,
            regionId = regionId,
            sessionId = _state.value.openTrip?.id,
            issuedAt = System.currentTimeMillis()
        )
        TonePlayer.tapBeep()
        _state.update {
            it.copy(
                cardStep = CardStep.PROCESSING,
                errorMessage = null,
                bankPayment = BankPaymentState(
                    phase = BankPaymentPhase.REQUESTED,
                    requestId = request.requestId,
                    amount = request.amount,
                    request = request
                )
            )
        }
        // Промпт 016 §3.6 (HTTP-контур): терминал шлёт POST /pay в app-payment по loopback
        // (фоновый сервис, без Intent/foreground). Пока app-payment ждёт карту (FTSDK),
        // UI показывает «приложите карту повторно»; результат — через onBankPaymentResult.
        viewModelScope.launch {
            val result = PaymentHttpClient().pay(request)
            onBankPaymentResult(result)
        }
    }

    /** Результат из app-payment (ActivityResult). */
    fun onBankPaymentResult(result: PaymentHandoff.Result) {
        NfcTagBus.release(BANK_BUS_OWNER)
        val current = _state.value.bankPayment
        if (result.success) {
            TonePlayer.successBeep()
            recordBankPayment(result)
            _state.update {
                it.copy(
                    cardStep = CardStep.IDLE,
                    errorMessage = null,
                    bankPayment = (it.bankPayment ?: current ?: BankPaymentState(BankPaymentPhase.SUCCESS)).copy(
                        phase = BankPaymentPhase.SUCCESS,
                        amount = result.amount,
                        request = null,
                        maskedPan = result.maskedPan,
                        acqReference = result.acqReference,
                        rrn = result.rrn,
                        errorMessage = null
                    )
                )
            }
            viewModelScope.launch {
                kotlinx.coroutines.delay(resultDisplayMs)
                clearBankPaymentIfPhase(BankPaymentPhase.SUCCESS)
            }
        } else {
            TonePlayer.errorBeep()
            val message = result.errorMessage ?: "Оплата банковской картой не прошла"
            _state.update {
                it.copy(
                    cardStep = CardStep.IDLE,
                    errorMessage = message,
                    bankPayment = (it.bankPayment ?: current ?: BankPaymentState(BankPaymentPhase.FAILED)).copy(
                        phase = BankPaymentPhase.FAILED,
                        request = null,
                        errorMessage = message
                    )
                )
            }
            viewModelScope.launch {
                kotlinx.coroutines.delay(resultDisplayMs)
                clearBankPaymentIfPhase(BankPaymentPhase.FAILED)
            }
        }
    }

    /** Пользователь отменил оплату / app-payment вернул RESULT_CANCELED без деталей. */
    fun onBankPaymentCancelled() {
        NfcTagBus.release(BANK_BUS_OWNER)
        _state.update { it.copy(bankPayment = null, cardStep = CardStep.IDLE) }
    }

    private fun clearBankPaymentIfPhase(phase: BankPaymentPhase) {
        NfcTagBus.release(BANK_BUS_OWNER)
        _state.update {
            if (it.bankPayment?.phase == phase) it.copy(bankPayment = null) else it
        }
    }

    /**
     * Валидация пассажирской карты в открытом рейсе: чтение VCM1 + списание поездки
     * в той же mfc-сессии ([Vcm1CardAuth.readWithSession] + [Vcm1CardAuth.Session.updateTrips]).
     *
     * Промпт 014:
     *  - карта водиля/диспетчера → выход из режима валидации
     *  - персональная со льготой → tripsDebited=0, benefitId
     *  - иначе → списываем 1 поездку (запись в той же сессии), tripsLeft=0 → отказ
     */
    private suspend fun handlePassengerTap(tag: Tag, asopKeys: List<ByteArray>) {
        withContext(Dispatchers.IO) {
            val result = ru.asop.nfc.Vcm1CardAuth.readWithSession(tag, asopKeys)
            try {
                when (val outcome = result.outcome) {
                    is ru.asop.nfc.Vcm1CardAuth.Outcome.Ok -> {
                        android.util.Log.i("SessionFlowVM",
                            "VCM1 auth OK: uid=${outcome.uidHex}, " +
                                "bitmask=0x${outcome.identity.bitmask.toString(16)}, " +
                                "cardId=${outcome.identity.cardId}, tripsLeft=${outcome.identity.tripsLeft}")
                        val roles = ru.asop.nfc.AsopCardType
                            .allRolesForBitmask(outcome.identity.bitmask)
                        val isDriver = roles.any {
                            it == ru.asop.nfc.AsopCardType.DRIVER ||
                            it == ru.asop.nfc.AsopCardType.CARRIER_DISPATCHER ||
                            it == ru.asop.nfc.AsopCardType.KRS_DISPATCHER
                        }
                        if (isDriver) {
                            // Промпт «Сияние Pro»: карта водителя в режиме маршрута — это
                            // сигнал «закрыть маршрут», а не просто выход в ожидание.
                            // Тот же tap авторизует закрытие: сохраняем cardTap, иначе
                            // confirmCloseTrip() потребует приложить карту ещё раз.
                            ru.asop.terminal.nfc.TonePlayer.tapBeep()
                            val driverIdentity = outcome.identity
                            val driverUserId = driverIdentity.entity?.id?.toString().orEmpty()
                            val driverName = if (driverUserId.isNotBlank()) {
                                runCatching { lookupUserFullName(driverUserId) }.getOrNull()
                            } else null
                            _state.update { current ->
                                current.copy(
                                    closeRouteRequested = true,
                                    cardStep = CardStep.AUTH_OK,
                                    submitState = SubmitState.IDLE,
                                    cardTap = CardTapInfo(
                                        cardId = driverIdentity.cardId.toString(),
                                        userId = driverUserId,
                                        userFullName = driverName ?: "Водитель",
                                        carrierId = current.openShift?.carrierId
                                            ?: current.cardTap?.carrierId,
                                        roles = roles.map { it.role },
                                        tapTimestamp = System.currentTimeMillis()
                                    )
                                )
                            }
                        } else {
                            val isPassengerAnon = roles.any {
                                it == ru.asop.nfc.AsopCardType.PASSENGER_ANONYMOUS
                            }
                            val identity = outcome.identity

                            // 1. Льгота: у персональной VCM1 entity.id = userId — напрямую,
                            // fallback cardId → asop_cards → userId.
                            var benefitId: String? = null
                            if (!isPassengerAnon) {
                                benefitId = identity.entity?.id?.toString()
                                    ?.takeIf { it.isNotBlank() }?.let { lookupBenefitForUser(it) }
                                    ?: identity.cardId.toString().let { lookupBenefitForCard(it) }
                            }

                            // 2. Списание — ТОЛЬКО через открытую сессию (без reconnect).
                            var tripsDebited = 0
                            var declined = false
                            var writeFailed = false
                            if (benefitId == null) {
                                if (identity.tripsLeft > 0) {
                                    val updated = result.session?.updateTrips(identity.tripsLeft - 1) == true
                                    if (updated) {
                                        tripsDebited = 1
                                    } else {
                                        declined = true
                                        writeFailed = true
                                    }
                                } else {
                                    declined = true
                                }
                            }
                            android.util.Log.i("SessionFlowVM",
                                "passenger tap: benefitId=$benefitId tripsLeft=${identity.tripsLeft} " +
                                    "tripsDebited=$tripsDebited declined=$declined writeFailed=$writeFailed")

                            // Деталь результата для водителя/пассажира: льгота (с остатком
                            // поездок на карте — даже если списания не было) или остаток поездок.
                            val benefitName = benefitId?.let { lookupBenefitName(it) }
                            val detail = when {
                                benefitName != null ->
                                    if (identity.tripsLeft > 0) "Льгота: $benefitName. Поездок на карте: ${identity.tripsLeft}"
                                    else "Льгота: $benefitName"
                                tripsDebited > 0 -> "Осталось поездок: ${identity.tripsLeft - tripsDebited}"
                                writeFailed -> "Ошибка записи на карту"
                                else -> "Нет поездок на карте"
                            }

                            recordTripPayment(
                                cardId = identity.cardId.toString(),
                                tapUserId = identity.entity?.id?.toString(),
                                isPassengerAnon = isPassengerAnon,
                                tripsDebited = tripsDebited,
                                declined = declined,
                                writeFailed = writeFailed,
                                benefitId = benefitId,
                                validationDetail = detail,
                                tripsBefore = identity.tripsLeft,
                                tripsAfter = if (tripsDebited > 0) identity.tripsLeft - tripsDebited else null
                            )
                        }
                    }
                    is ru.asop.nfc.Vcm1CardAuth.Outcome.Failed -> {
                        android.util.Log.w("SessionFlowVM",
                            "VCM1 auth failed: uid=${outcome.uidHex}, status=${outcome.status}, " +
                                "details=${outcome.details}")
                        ru.asop.terminal.nfc.TonePlayer.errorBeep()
                        val failTime = System.currentTimeMillis()
                        _state.update {
                            it.copy(
                                cardStep = CardStep.NFC_ERROR,
                                errorMessage = outcome.details,
                                validationResult = false,
                                validationResultTime = failTime,
                                validationDetail = outcome.details
                            )
                        }
                        kotlinx.coroutines.delay(resultDisplayMs)
                        _state.update {
                            if (it.validationResultTime == failTime) {
                                it.copy(validationResult = null, validationResultTime = 0L, validationDetail = null)
                            } else it
                        }
                    }
                }
            } finally {
                result.session?.close()
            }
        }
    }
    private suspend fun lookupUserFullName(userId: String): String? {
        return try {
            val rowJson = referenceRowDao.rawUserByIdRow(userId) ?: return null
            val obj = JSONObject(rowJson)
            val first = obj.optString("firstName", "")
            val last = obj.optString("lastName", "")
            if (first.isNotEmpty() && last.isNotEmpty()) "$first $last" else first.ifEmpty { null }
        } catch (e: Exception) { null }
    }

    /** Подпись ТС из справочника vehicles (reference_rows) по UUID. */
    private suspend fun lookupVehicleLabel(vehicleId: String): String? {
        return lookupLabelFromTable("vehicles", vehicleId, "name", "registrationNumber", "plateNumber")
    }

    /** Подпись маршрута/пути из справочника по UUID. */
    private suspend fun lookupPathLabel(pathId: String): String? {
        return lookupLabelFromTable("paths", pathId, "name", "code", "routeName")
    }

    /**
     * Промпт 016: сумма банковской оплаты проезда (fare-decision). Берётся тариф
     * `asop_tariff_rates` для пути открытого рейса (`pathId`), иначе любой активный
     * тариф с ценой. Не найдено → [BANK_FARE_PLACEHOLDER] (0.0 = платёж не запускается).
     */
    private suspend fun lookupBankFare(pathId: String?): Double {
        val row = pathId?.let { referenceRowDao.findTariffForPath(it) }
            ?: referenceRowDao.findAnyActiveTariff()
        if (row == null) return BANK_FARE_PLACEHOLDER
        return runCatching {
            org.json.JSONObject(row).optDouble("price", BANK_FARE_PLACEHOLDER)
        }.getOrDefault(BANK_FARE_PLACEHOLDER)
    }

    /** Ищет payload-строку по id в reference_rows и возвращает первое непустое поле-метку. */
    private suspend fun lookupLabelFromTable(table: String, id: String, vararg fields: String): String? {
        return try {
            val row = referenceRowDao.getActiveByTable(table).firstOrNull { row ->
                val json = org.json.JSONObject(row.payloadJson)
                json.optString("id") == id || json.optString("pathId") == id || json.optString("vehicleId") == id
            } ?: return null
            val obj = org.json.JSONObject(row.payloadJson)
            fields.firstNotNullOfOrNull { f ->
                val v = obj.optString(f)
                v.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) { null }
    }

    private fun extractFirstCarrierId(rowJson: String): String? {
        val rx = Regex("\"carrierId\"\\s*:\\s*\"([^\"]+)\"")
        return rx.find(rowJson)?.groupValues?.getOrNull(1)
    }

    init { observeSessions() }

    @Suppress("unused")
    private fun touchFlows(): List<Flow<*>> = listOf(_state)
}
