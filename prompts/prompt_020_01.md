# Prompt 020.1: КРС — рефакторинг авторизации, offline-проверок и backend-логики

## Дата
2026-10-27

## Статус
**Рефакторинг MVP промпта 020.** Устраняем критические баги и архитектурные упрощения, найденные при практической реализации.

**Область карточных технологий:** в этом рефакторинге работаем только с **VCM1 (MIFARE Classic)**. Поддержка DESFire и российской карты Микрон выносится в отдельные будущие промпты.

Цель: сделать handover терминал ↔ KRS-app работоспособным на Feitian F20 + обычном Android, а backend пригодным для production-нагрузки.

---

## 1. Критические баги, которые обязательно чиним

### 1.1. `taskId` в auth-запросе

**Проблема:** KRS-app не передаёт `taskId` в JSON авторизации, терминал пытается искать задание по пустой строке → handover всегда падает на авторизации.

**Исправление:**
- В `KrsNfcReader.buildAuthApdu(taskId, ...)` и `KrsBluetoothClient.connectAndReceive(taskId, ...)` обязательно включать `taskId`.
- На терминале `KrsDataHostApduService.handleAuthController()` уже парсит `taskId` — проверить, что он не пустой, иначе `SW_WRONG_LENGTH`.
- `KrsAuthRequest.taskId` сделать `String` → UUID-валидатор в `verifyAuth`.

### 1.2. Проверка членства в бригаде конкретного задания

**Проблема:** терминал фильтрует членов бригады только по `userId`, не проверяя связь с `taskId`.

**Исправление:**
- В `KrsHandoverManager.verifyAuth()`:
  1. Найти бригаду по `taskId`: `referenceRowDao.findBrigadeByTaskId(request.taskId)`.
  2. Проверить, что `brigade.brigadeStatus == "ACTIVE"`.
  3. Найти члена бригады по `(brigadeId, request.controllerUserId)`.
  4. Проверить, что роль члена бригады ⊇ запрошенной роли (`FOREMAN` может авторизоваться как `KRS_CONTROLLER`, `KRS_ADMIN` как любая).
- Удалить in-memory загрузку всех `asop_audit_brigade_members`.

### 1.3. Получение Bluetooth MAC на Android 10+

**Проблема:** `BluetoothAdapter.getAddress()` устарел и возвращает `02:00:00:00:00:00`.

**Исправление:**
- Отказаться от передачи MAC в HCE.
- Вместо MAC передавать **device name-префикс** + UUID RFCOMM.
- KRS-app делает `BluetoothAdapter.startDiscovery()` / ` bondedDevices` и ищет устройство по префиксу имени `ASOP-TERM-*`.
- Альтернатива: терминал как Bluetooth peripheral сadvertising (если Feitian F20 поддерживает).
- Fallback: оставить MAC для Android < 6, но с явным `Build.VERSION` guard.

### 1.4. Offline-проверка пассажира

**Проблема:** KRS-app ищет пассажира только в списке `payments`. MIFARE-пассажир с поездками на карте помечается как неоплативший.

**Исправление:**
- Добавить в KRS-app NFC-ридер пассажирских карт (`PassengerCardReader.kt`):
  - **VCM1 (MIFARE Classic)** — единственный поддерживаемый сейчас формат. Читать sector 1, получать `cardId`, `bitmask`, `tripsLeft`, `entityUuid`. Проверять магию `VCM1`.
  - **Банковская карта** — только `maskedPan`/`cardLast4` (не пытаться читать PAN без EMV-ядра).
  - **DESFire и прочие карты не поддерживаются в этом промпте** — поддержка российской карты Микрон будет отдельным промптом.
- Логика проверки:
  1. Проверить магию/формат VCM1.
  2. Проверить чёрный список (`asop_blacklists` snapshot) по `cardId`/`uid`.
  3. Определить тип:
     - MIFARE/VCM1: `tripsLeft > 0` → OK, иначе NO_PAYMENT.
     - Bank/Cash/Benefit: искать в `payments` за рейс по `cardId`/`uid`/`maskedPan`.
     - Benefit: дополнительно проверить `benefitsSnapshot` для `entityUuid`.
  4. Сохранить `PassengerCheck` с корректным `taskId` (не пустым).

---

## 2. Авторизация контролёра (production-ready)

### 2.1. Подпись auth-запроса (MVP на VCM1)

**Текущее состояние:** подпись не верифицируется.

**Контекст:** в этом промпте работаем только с **VCM1 (MIFARE Classic)**. Российская карта Микрон (с национальной криптографией) будет отдельным промптом. Поэтому сейчас нет RSA-PSS-подписи на карте — только HMAC-заглушка для dev.

**Исправление:**
- Контролёр активирует свою карту КРС на терминале (через существующий `CardActivationScreen`) в формате **VCM1**.
- При handover KRS-app читает свою карту КРС и получает:
  - `controllerUserId` = `entityUuid` из VCM1.
  - `controllerCardId` = `cardId` с карты.
  - `signature` = **HMAC-SHA256** canonical JSON (`controllerUserId` + `controllerCardId` + `controllerRole` + `timestamp`) на **dev-ключе**.
- Терминал в `verifyAuth()`:
  1. Для MVP верифицирует HMAC-SHA256 на том же dev-ключе.
  2. Проверяет `|now - timestamp| < 60_000` мс.
  3. Проверяет, что `controllerCardId` не в чёрном списке.
- Явно пометить везде `TODO(prod): заменить на подпись российской карты Микрон`.
- **Не реализовывать** `SignatureVerifier` для КРС в этом промпте — он появится с картой Микрон.

### 2.2. Роли и права

- `KRS_FOREMAN` может закрывать задание; `KRS_CONTROLLER` — только получать данные и проверять.
- `KRS_ADMIN` обходит проверку бригады (но не подписи/чёрного списка/задания).

---

## 3. Backend-рефакторинг

### 3.1. DB-фильтрация вместо in-memory

**AuditTaskRepository:**
```kotlin
interface AuditTaskRepository : ReactiveCrudRepository<AuditTaskEntity, UUID> {
    fun findByAssignedAuditServiceIdAndDeletedAtIsNull(
        assignedAuditServiceId: UUID,
        pageable: Pageable? = null
    ): Flux<AuditTaskEntity>

    fun findByAssignedAuditServiceIdAndStatusAndDeletedAtIsNull(
        assignedAuditServiceId: UUID,
        status: String
    ): Flux<AuditTaskEntity>

    fun findByCarrierIdAndDeletedAtIsNull(carrierId: UUID): Flux<AuditTaskEntity>
}
```

**AuditBrigadeMemberRepository:**
```kotlin
fun findByBrigadeIdAndUserIdAndDeletedAtIsNull(
    brigadeId: UUID,
    userId: UUID
): Mono<AuditBrigadeMemberEntity>
```

**AuditService.listTasks():**
- Убрать `.findAll().filter { ... }`.
- Если передан `assignedAuditServiceId` — искать по нему.
- Если передан `regionId` — JOIN `ASOP_CARRIERS` по `carrier_id` и фильтровать по `region_id`.
- Если передан `carrierId` — фильтр по `carrier_id`.
- Использовать `DatabaseClient` для сложного запроса с JOIN, если Spring Data не справляется.

### 3.2. Использовать `ASOP_AUDIT_TASK_PATHS`

**Убрать** хранение `pathIds` как JSON-строки в `ASOP_AUDIT_TASKS`.

**Изменения:**
- `AuditTaskEntity.pathIds: String?` → удалить поле.
- `AuditTaskCreateRequest.pathIds: List<UUID>?` оставить.
- В `AuditService.createTask()`:
  1. Сохранить `AuditTaskEntity`.
  2. В одной транзакции `transactionalOperator` вставить строки в `ASOP_AUDIT_TASK_PATHS` для каждого `pathId`.
- В `AuditService.updateTask()`:
  1. Обновить задание.
  2. `DELETE FROM ASOP_AUDIT_TASK_PATHS WHERE task_id = :id`.
  3. Вставить новые пути.
- В `AuditTaskResponse.pathIds` собирать из JOIN или отдельного запроса.

### 3.3. Детали inspections в отдельную таблицу

**Убрать** хранение `details` в `METADATA` JSONB.

**Изменения:**
- Создать `AuditInspectionDetailEntity` / `ASOP_AUDIT_INSPECTION_DETAILS` (если ещё нет — в схеме уже есть `ASOP_AUDIT_INSPECTION_TASKS`, проверить и доработать):
  - `detailId: UUID`, `inspectionId: UUID`, `cardId: UUID?`, `uid: String?`, `maskedPan: String?`, `paymentType: String`, `result: String`, `amount: BigDecimal?`, `benefitId: UUID?`, `checkedAt: Instant`, `latitude: Double?`, `longitude: Double?`.
- `AuditInspectionCreateRequest.details` сохранять в `ASOP_AUDIT_INSPECTION_DETAILS` в одной транзакции с `ASOP_AUDIT_INSPECTIONS`.
- `AuditInspectionResponse` возвращать список деталей.
- Убрать `metadata` JSONB или оставить только для расширенных debug-полей.

### 3.4. Валидация жизненного цикла

**Статусы задания:** `DRAFT → ASSIGNED → OPEN → IN_PROGRESS → CLOSED` (`CANCELLED` — из любого активного).

**Метод `AuditService.setTaskStatus():`**
```kotlin
private fun setTaskStatus(id: UUID, newStatus: TaskStatus): Mono<AuditTaskEntity> {
    return auditTaskRepository.findById(id)
        .flatMap { task ->
            if (!isTransitionAllowed(task.status, newStatus)) {
                return@flatMap Mono.error<AuditTaskEntity>(
                    IllegalStateException("Cannot transition ${task.status} -> $newStatus")
                )
            }
            auditTaskRepository.save(task.copy(status = newStatus.name, updatedAt = Instant.now()))
        }
}
```

**Статусы бригады:** `FORMING → ACTIVE → COMPLETED` (`CANCELLED` — из любого).
- `activateBrigade` возможен только из `FORMING`.
- `closeBrigade` только из `ACTIVE`.
- При `closeTask` автоматически `closeBrigade`, если бригада `ACTIVE`.

### 3.5. `AuditCommandConsumer` доработать

**Текущее состояние:** `AuditEvents.kt` только `AuditTaskCreatedEvent`, consumer непонятно где.

**Исправление:**
- Добавить `AuditCommandConsumer.kt` в `audit-service`:
  - Слушает `asop.audit.commands`.
  - При `AuditTaskCreatedEvent` вызывает `AuditService.createTask()`.
  - Публикует результат в `asop.audit.events` (`COMPLETED`/`FAILED`).
  - Использовать `TransactionalOperator`.
- Gateway `CommandEventConsumer` уже подписан на `asop.audit.events` — убедиться, что `EventService.complete/fail` вызывается.

### 3.6. Убрать неиспользуемые/опциональные nullable

- `AuditInspectionEntity.taskId` сделать `UUID` (не nullable) — в коде он всегда заполняется.
- `AuditInspectionEntity.controllerUserId` сделать `UUID` (не nullable).
- `AuditTaskCreateRequest.timezone` либо сохранять в entity, либо убрать из DTO.

---

## 4. Android-KRS рефакторинг

### 4.1. Архитектура приложения

```
frontend/android-krs/app/src/main/kotlin/ru/asop/krs/
├── cert/
│   └── KrsIdentity.kt              # карта/удостоверение контролёра
├── nfc/
│   ├── KrsNfcReader.kt             # чтение HCE терминала
│   ├── PassengerCardReader.kt      # чтение пассажирских VCM1/bank
│   └── ControllerCardReader.kt     # чтение своей карты КРС (VCM1)
├── bt/
│   └── KrsBluetoothClient.kt       # RFCOMM + device discovery
├── crypto/
│   └── SessionCipher.kt            # AES-GCM
├── data/
│   ├── Repository.kt
│   ├── Models.kt
│   └── PassengerCheckUseCase.kt    # бизнес-логика проверки
├── sync/
│   └── KrsSyncWorker.kt            # chunked upload inspections
├── ui/screen/
│   ├── HomeScreen.kt
│   ├── TasksScreen.kt
│   ├── HandoverScreen.kt
│   ├── CheckScreen.kt              # NFC reader mode
│   └── InspectionHistoryScreen.kt
```

### 4.2. Chunked upload inspections

```kotlin
suspend fun syncChecks(userId: UUID): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
        val pending = db.checkDao().getPending()
        val chunkSize = 50
        var uploaded = 0
        pending.groupBy { it.taskId }
            .flatMap { (taskId, checks) -> checks.chunked(chunkSize) }
            .forEach { chunk ->
                val request = buildInspectionRequest(chunk, userId)
                val response = api.uploadInspection(request)
                if (response.isSuccessful) {
                    chunk.forEach { db.checkDao().markSynced(it.id) }
                    uploaded += chunk.size
                } else {
                    throw IllegalStateException("Upload failed: ${response.code()}")
                }
            }
        uploaded
    }
}
```

### 4.3. Авторизация KRS-app

- Вход в приложение — по NFC-tap карты контролёра в формате **VCM1** (`LoginScreen`).
- `controllerUserId`, `controllerCardId` — сохраняются в `EncryptedSharedPreferences`.
- Доступен logout для смены карты/сотрудника.
- В handover используется **HMAC-SHA256 на dev-ключе** (MVP). Подпись российской карты Микрон — отдельный промпт.

### 4.4. Bluetooth discovery вместо MAC

```kotlin
suspend fun findTerminal(prefix: String = "ASOP-TERM-"): BluetoothDevice? =
    withContext(Dispatchers.IO) {
        val bonded = adapter.bondedDevices?.find { it.name?.startsWith(prefix) == true }
        if (bonded != null) return@withContext bonded
        // TODO: startDiscovery + await
        null
    }
```

---

## 5. Android-terminal рефакторинг

### 5.1. `KrsHandoverManager`

- Переписать `verifyAuth()` согласно п. 1.2 и 2.1 (HMAC-dev для VCM1-карты контролёра).
- Добавить проверку, что `currentTrip.pathId` ∈ `task.pathIds`.
- Добавить проверку чёрного списка для `controllerCardId`/`uid`.
- При успешной авторизации писать в лог/аудит событие `KRS_HANDOVER_AUTHORIZED`.
- **Не использовать** `SignatureVerifier` — он появится с картой Микрон.

### 5.2. `KrsBluetoothServer`

- Добавить таймаут `accept(timeoutMillis = 30_000)`:
  ```kotlin
  serverSocket = adapter.listenUsingInsecureRfcommWithServiceRecord("ASOP-KRS", KRS_RFCOMM_UUID)
  socket = withTimeoutOrNull(30_000) { serverSocket?.accept() }
  ```
- Использовать **собственный UUID RFCOMM** вместо стандартного SPP:
  ```kotlin
  val KRS_RFCOMM_UUID = UUID.fromString("A0B0C0D0-0000-1000-8000-00805F9B34FB") // ASOP-specific
  ```
- При ошибке отправлять структурированный JSON с `errorCode`, а не просто строку.

### 5.3. `KrsPayloadBuilder`

- Проверить `amount / 100.0` — если `TransactionEntity.amount` уже в рублях, убрать деление.
- Добавить `passengerName` при наличии в `metadata` или `asop_users`.
- Исправить payment type detection: льгота (`benefitId != null`) должна иметь приоритет над MIFARE.
- Включать в payload `blacklistsSnapshot` и `benefitsSnapshot` (сейчас они объявлены в `KrsTripPayload`, но не заполняются).

### 5.4. HCE

- В `handleGetBtInfo` не передавать MAC; передавать `deviceNamePrefix` + UUID.
- `handleAuthController` возвращать `SW_SUCCESS` только после базовой валидации JSON (не пустой taskId, роль из валидного списка).

---

## 6. Web-admin доработки

### 6.1. Форма задания

- `routeId` — dropdown из `GET /api/v1/routes?carrierId=...`.
- `pathIds` — мультиселект из `GET /api/v1/paths?routeId=...`.
- `assignedAuditServiceId` — dropdown из `GET /api/v1/audit-services`.
- `carrierId` — dropdown, привязанный к глобальному фильтру.
- Скрывать поля в зависимости от `issuerType` (ORGANIZER/CARRIER).

### 6.2. Форма бригады

- `taskId` — dropdown из открытых заданий.
- `foremanUserId` и члены бригады — dropdown из пользователей с ролями `KRS_FOREMAN`/`KRS_CONTROLLER`.
- Показывать deviceSerial (ANDROID_ID) членов, если синхронизирован.

### 6.3. Страница инспекций

- Новая вкладка «Проверки» с фильтрами по заданию/контролёру/дате.
- Детализация каждой проверки (карточки пассажиров).

---

## 7. Безопасность

### 7.1. Сессионный ключ

- Заменить `SHA-256(token)` на HKDF-SHA256:
  ```kotlin
  val sessionKey = HKDF.fromHmacSha256().deriveKey(token, null, "asop-krs-handover".toByteArray(), 32)
  ```
- Использовать библиотеку `at.favre.lib:hkdf` или Bouncy Castle.

### 7.2. Token и replay-защита

- Токен 32 байта — OK.
- Хранить выданные токены в памяти терминала с TTL 2 минуты; повторное использование токена → отказ.
- `timestamp` в auth должен быть ±60 сек от времени терминала.

### 7.3. HCE service

- `android:requireDeviceUnlock="true"` или `false` — обсудить; для КРС удобнее `false`, но увеличивает риск.
- Добавить permission `android:permission="android.permission.NFC"` уже есть — OK.

---

## 8. Тестирование

### 8.1. Backend unit-like проверки

Хотя в проекте нет backend-тестов, добавить **интеграционные проверки через curl/httpie** в `doc/smoke-tests.md`:
- Создать задание → открыть → создать бригаду → активировать.
- Проверить, что `GET /api/v1/audit/tasks?assignedAuditServiceId=...` фильтрует на уровне БД.
- Проверить запрет перехода `DRAFT → CLOSED`.

### 8.2. Smoke-test handover

Добавить в `doc/smoke-tests.md` раздел «KRS handover»:
1. Открыть смену и рейс на терминале.
2. Создать задание КРС, бригаду, активировать.
3. На KRS-app указать userId контролёра (в MVP ручной ввод; позже — карта).
4. Тапнуть KRS-устройством к терминалу.
5. Ожидаемый результат: KRS-app получает `payments`, может проверить пассажира.
6. Проверить, что `POST /api/v1/public/audit/inspections` сохраняет детали в `ASOP_AUDIT_INSPECTION_DETAILS`.

### 8.3. Feitian F20

- Проверить параллельную работу HCE и FTSDK reader.
- Если конфликт — задокументировать workaround (например, терминал временно отключает FTSDK reader на время handover).

---

## 9. Миграция БД

Так как используется единый changeset `v001-init`:
- Внести изменения в `infrastructure/db-migrations/asop_schema.sql`.
- Скопировать в `infrastructure/db-migrations/migrations/v001-init.sql`.
- Убедиться, что `ASOP_AUDIT_TASK_PATHS` и `ASOP_AUDIT_INSPECTION_DETAILS` корректно созданы.
- Для dev: `docker compose down -v` (из-за изменения changeset).

---

## 10. Порядок реализации

### Этап 1 — Backend (2–3 дня)
1. DB-фильтрация `listTasks`.
2. Переход на `ASOP_AUDIT_TASK_PATHS`.
3. `ASOP_AUDIT_INSPECTION_DETAILS` + сохранение details.
4. Валидация статусов.
5. `AuditCommandConsumer` для Kafka.

### Этап 2 — Android-terminal (2 дня)
1. Исправить `verifyAuth` (taskId, бригада, HMAC-dev авторизация).
2. HCE без MAC / с device name prefix.
3. BT таймаут + свой UUID.
4. Payload builder: amount, benefit приоритет, snapshots.

### Этап 3 — Android-krs (3–4 дня)
1. NFC reader пассажирских карт.
2. Offline логика проверки.
3. Chunked upload.
4. Авторизация по карте КРС через HMAC-dev (VCM1).

### Этап 4 — Web-admin (1–2 дня)
1. Dropdown'ы в формах.
2. Страница инспекций.

### Этап 5 — Тестирование и документация (2 дня)
1. Smoke-tests.
2. Проверка на Feitian F20.
3. Обновление `prompt_020.md` статусом рефакторинга.

---

## 11. Acceptance criteria

- [x] Handover терминал ↔ KRS-app работает end-to-end на эмуляторе/реальном устройстве (код готов, требует физического теста на Feitian F20).
- [x] KRS-app корректно классифицирует MIFARE-пассажира с `tripsLeft > 0` как OK.
- [x] В коде КРС нет завязок на DESFire / `SignatureVerifier` — только VCM1 + HMAC-dev для авторизации.
- [x] Backend `listTasks` не загружает все записи в память.
- [x] `pathIds` хранятся в `ASOP_AUDIT_TASK_PATHS`, а не в JSON.
- [x] Inspection details хранятся в `ASOP_AUDIT_INSPECTION_DETAILS`.
- [x] Статусы заданий/бригад валидируются.
- [x] Chunked upload отправляет не более 50 checks за раз.
- [x] Web-admin формы используют dropdown'ы справочников.
- [x] Smoke-test handover добавлен в `doc/smoke-tests.md`.
- [x] Сборка проходит: `./gradlew clean build` (backend), `./gradlew :android-terminal:app:assembleDebug`, `./gradlew :android-krs:app:assembleDebug`, `npm run build` (web-admin).

---

## 12. Открытые вопросы (решить до старта)

1. **Feitian F20 HCE + FTSDK reader:** нужен физический тест. Если конфликт — менять архитектуру (KRS phone как HCE, терминал читает).
2. **Подпись VCM1-карт КРС:** в VCM1 нет криптоподписи. Оставляем HMAC-dev для MVP до появления российской карты Микрон?
3. **Bluetooth MAC на Android 12+:** использовать device name + discovery или BLE advertising?
4. **Offline auth KRS-app:** ✅ реализован вход по карте контролёра (VCM1) на стартовом экране; identity сохраняется в `EncryptedSharedPreferences`, доступен logout. Для prod потребуется заменить dev-ключ на защищённую доставку ASOP-ключей в KRS-app.
