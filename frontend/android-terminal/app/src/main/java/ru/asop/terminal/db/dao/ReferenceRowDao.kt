package ru.asop.terminal.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import ru.asop.terminal.db.entity.ReferenceRowEntity

@Dao
interface ReferenceRowDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<ReferenceRowEntity>)

    /** Payload одной строки справочника по PK — для резолва имён (регион/перевозчик) офлайн. */
    @Query(
        """
        SELECT payload_json FROM reference_rows
        WHERE table_name = :tableName AND row_id = :rowId AND deleted_at IS NULL
        LIMIT 1
        """
    )
    suspend fun rawPayloadById(tableName: String, rowId: String): String?

    /** Полная выкачка: очистка справочников перед атомарной заменой (мёртвые строки
     *  прошлых выкачок/другой БД не должны оставаться). */
    @Query("DELETE FROM reference_rows")
    suspend fun clearAll()

    @Transaction
    suspend fun applyBatch(rows: List<ReferenceRowEntity>) {
        if (rows.isEmpty()) return
        upsertAll(rows)
    }

    @Query("SELECT * FROM reference_rows WHERE table_name = :tableName AND deleted_at IS NULL ORDER BY updated_at")
    fun observeTable(tableName: String): Flow<List<ReferenceRowEntity>>

    @Query("SELECT * FROM reference_rows WHERE table_name = :tableName AND deleted_at IS NULL")
    suspend fun getActiveByTable(tableName: String): List<ReferenceRowEntity>

    @Query("SELECT COUNT(*) FROM reference_rows WHERE deleted_at IS NULL")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT MAX(version) FROM reference_rows")
    suspend fun maxVersion(): Long?

    @Query("DELETE FROM reference_rows WHERE table_name = :tableName")
    suspend fun deleteByTable(tableName: String)

    /**
     * Промпт 011: lookup carrier_id для userId через таблицу user_carriers
     * (joined into asop_user_carriers delta + applyChunk — payload JSON содержит {"userId":"...","carrierId":"..."}).
     */
    @Query("SELECT payload_json FROM reference_rows WHERE table_name = 'asop_user_carriers' AND deleted_at IS NULL AND payload_json LIKE '%' || :userId || '%' LIMIT 1")
    suspend fun findUserCarrierRowRaw(userId: String): String?

    /**
     * SELECTs first carrier_id for given user from asop_user_carriers rows.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_user_carriers'
          AND deleted_at IS NULL
          AND payload_json LIKE '%' || :userId || '%'
        LIMIT 1
    """)
    suspend fun rawUserCarriersFor(userId: String): String?

/**
     * Full name for user via asop_users row.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_users'
          AND row_id = :userId
          AND deleted_at IS NULL
          LIMIT 1
    """)
    suspend fun rawUserByIdRow(userId: String): String?

    /**
     * Промпт 011: первый привязанный carrier для user (lookup через asop_user_carriers payload).
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_user_carriers'
          AND deleted_at IS NULL
          AND row_id LIKE :userId || '|%'
        LIMIT 1
    """)
    suspend fun firstUserCarrierRow(userId: String): String?

    /**
     * Промпт 017 §10: активная привязка фискализатора к перевозчику (asop_carrier_fiscalizers).
     * payload JSON: {"carrierFiscalizerId":"...","carrierId":"...","fiscalizerId":"...",
     * "customApiUrl":"...","isPrimary":true,"isActive":true,...}.
     * Используется [ru.asop.terminal.payment.FiscalQrResolver].
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_carrier_fiscalizers'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"carrierId": "' || :carrierId || '"%'
          AND payload_json LIKE '%"isActive": true%'
        LIMIT 1
    """)
    suspend fun findActiveCarrierFiscalizerRow(carrierId: String): String?

    /**
     * Промпт 017 §10: справочник фискализаторов (asop_fiscalizers) по fiscalizerId.
     * payload JSON: {"fiscalizerId":"...","fiscalizerCode":"BIFIT","baseApiUrl":"..."}.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_fiscalizers'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"fiscalizerId": "' || :fiscalizerId || '"%'
        LIMIT 1
    """)
    suspend fun findFiscalizerRowById(fiscalizerId: String): String?

    /**
     * Промпт 011: TID-пулы для перевозчика. payload JSON содержит
     * `{"tidId":"...","carrierId":"...","tidValue":"...","status":"UNUSED","isValid":true}`.
     * Сортировка на клиенте по payloadJson.tidValue (Room не знает schema payload_json).
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_tids'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"carrierId": "' || :carrierId || '"%'
    """)
    fun observeTidsByCarrier(carrierId: String): Flow<List<String>>

    /**
     * Актуальные TID перевозчика (isValid=true — банковский договор ACTIVE и в
     * пределах дат действия). Для TID-picker'а при старте рейса: протухший договор
     * деактивирует его TID-ы, терминал их не показывает.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_tids'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"carrierId": "' || :carrierId || '"%'
          AND payload_json LIKE '%"isValid": true%'
    """)
    fun observeValidTidsByCarrier(carrierId: String): Flow<List<String>>

    /**
     * Промпт 011: транспортные средства перевозчика. payload содержит
     * `{"vehicleId":"...","carrierId":"...","modelId":"...","registrationNumber":"..."}`.
     * Сортировка по registrationNumber делается на клиенте.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_vehicles'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"carrierId": "' || :carrierId || '"%'
    """)
    fun observeVehiclesByCarrier(carrierId: String): Flow<List<String>>

    /**
     * Промпт 011: все маршруты (роутинг по гео-зоне — на сервере, тут просто список).
     * Сортировка по routeNumber делается на клиенте.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_routes'
          AND deleted_at IS NULL
    """)
    fun observeAllRoutes(): Flow<List<String>>

    /**
     * Промпт 011: пути следования маршрута. payload содержит `{pathId, routeId, pathName, ...}`.
     * Сортировка по pathName делается на клиенте.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_paths'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"routeId": "' || :routeId || '"%'
    """)
    fun observePathsByRoute(routeId: String): Flow<List<String>>

    // ===== Промпт 014: поиск льготы пассажира (cardId → user → benefit) =====

    /** userId из asop_cards по cardId. payload: {"cardId":..., "userId":...}. */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_cards'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"cardId": "' || :cardId || '"%'
        LIMIT 1
    """)
    suspend fun findUserIdByCardId(cardId: String): String?

    /** Активные назначения льгот пользователя (del нулевые) — список payload_json. */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_user_benefits'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"userId": "' || :userId || '"%'
    """)
    suspend fun findUserBenefits(userId: String): List<String>

    /** payload льготы по benefitId (asop_benefits: {benefitId, benefitName, ...}). */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_benefits'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"benefitId": "' || :benefitId || '"%'
        LIMIT 1
    """)
    suspend fun findBenefitById(benefitId: String): String?

    // ===== Промпт 016: тариф для банковской оплаты проезда (fare-decision) =====

    /**
     * Тариф по пути следования открытого рейса. payload `asop_tariff_rates`:
     * `{"tariffRateId":"...","tariffTypeId":"...","carrierId":"...","pathId":"...","price":53.00,"isActive":true}`.
     */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_tariff_rates'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"pathId": "' || :pathId || '"%'
          AND payload_json LIKE '%"isActive": true%'
        ORDER BY updated_at DESC
        LIMIT 1
    """)
    suspend fun findTariffForPath(pathId: String): String?

    /** Fallback: любой активный тариф перевозчика с ценой (если для пути не найден). */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_tariff_rates'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"isActive": true%'
          AND payload_json LIKE '%"price":%'
        ORDER BY updated_at DESC
        LIMIT 1
    """)
    suspend fun findAnyActiveTariff(): String?

    // ===== Промпт 020.1: KRS handover =====

    /** Бригада по taskId. payload: {brigadeId, taskId, foremanUserId, brigadeStatus, ...}. */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_audit_brigades'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"taskId": "' || :taskId || '"%'
        LIMIT 1
    """)
    suspend fun findBrigadeByTaskId(taskId: String): String?

    /** Член бригады по brigadeId + userId. payload: {memberId, brigadeId, userId, role, ...}. */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_audit_brigade_members'
          AND deleted_at IS NULL
          AND payload_json LIKE '%"brigadeId": "' || :brigadeId || '"%'
          AND payload_json LIKE '%"userId": "' || :userId || '"%'
        LIMIT 1
    """)
    suspend fun findBrigadeMember(brigadeId: String, userId: String): String?

    /** Чёрный список: проверить cardId или uid. */
    @Query("""
        SELECT payload_json
        FROM reference_rows
        WHERE table_name = 'asop_blacklists'
          AND deleted_at IS NULL
          AND (payload_json LIKE '%"cardId": "' || :cardId || '"%' OR payload_json LIKE '%"uid": "' || :uid || '"%')
        LIMIT 1
    """)
    suspend fun findBlacklistEntry(cardId: String, uid: String): String?
}
