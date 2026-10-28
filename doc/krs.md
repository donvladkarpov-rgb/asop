# КРС-приложение и handover терминал ↔ KRS

> Промпт 020 / 020.1. Последнее обновление: 2026-10-28.

## Общая схема

Android-приложение для контролёров КРС (`frontend/android-krs`) получает данные рейса с терминала (`frontend/android-terminal`) по **NFC + Bluetooth Classic handover** и выполняет offline-проверки пассажирских карт.

```
Android KRS (controller)  ←── NFC APDU ──►  Android Terminal (Feitian F20)
       │                                        │
       └──── Bluetooth RFCOMM (AES-GCM) ────────┘
```

## Технологии карт

**Только VCM1 (MIFARE Classic)** — DESFire и российская карта Микрон вынесены в отдельные будущие промпты.

## Вход в KRS-app

- Первый запуск и смена сотрудника — экран `LoginScreen.kt`.
- Контролёр прикладывает свою карту КРС (VCM1).
- Считываются `cardId` и `entityUuid` (== `controllerUserId`).
- Identity сохраняется в `EncryptedSharedPreferences`.
- Доступен logout из Home.

**Важно:** для чтения карты на входе используется dev/zero ASOP-ключ. В production необходима защищённая доставка ключей в KRS-app (например, отдельный JSON-pull или включение ключей в payload после первого handover).

## Handover: пошагово

### 1. Терминал открывает handover

Drawer → «Передать данные КРС»:
- `KrsHandoverManager.start()` проверяет, что на терминале открыт рейс (`currentTrip != null`). Без открытого рейса handover не стартует.
- Генерируется 32-байтный `token`; токен регистрируется в replay-store (TTL 2 мин).
- `KrsDataHostApduService` переводится в `Ready(token)`.
- `KrsBluetoothServer.start()` начинает слушать RFCOMM на UUID `A0B0C0D0-0000-1000-8000-00805F9B34FB` с таймаутом 30 с.

### 2. KRS-app читает HCE

`KrsNfcReader.readTerminalInfo()`:
- `SELECT AID A000000527200101`
- `GET BT INFO` → JSON: `deviceNamePrefix`, `port`, `token`, `tripId`, `routeId`.

### 3. KRS-app подключается по Bluetooth

`KrsBluetoothClient.connectAndReceive()`:
- Ищет терминал по `deviceNamePrefix` (`ASOP-TERM-*`) сначала в bonded devices, затем запускает `BluetoothAdapter.startDiscovery()` и ждёт `ACTION_FOUND` до 10 с.
- На Android 12+ запрашивает runtime-разрешения `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`; на Android 6–11 — `ACCESS_FINE_LOCATION`.
- Подключается по RFCOMM UUID `A0B0C0D0-0000-1000-8000-00805F9B34FB`.
- Отправляет зашифрованный auth-JSON: `taskId`, `controllerUserId`, `controllerCardId`, `controllerRole`, `signature`, `timestamp`.

### 4. Терминал авторизует

`KrsHandoverManager.verifyAuth()`:
1. `taskId` не пустой.
2. Роль ∈ `{KRS_CONTROLLER, KRS_FOREMAN, KRS_ADMIN}`.
3. `|now - timestamp| < 60_000` мс.
4. HMAC-SHA256 dev-ключ: `controllerUserId:controllerCardId:controllerRole:taskId:timestamp`.
5. Задание `OPEN`/`IN_PROGRESS`.
6. Бригада задания `ACTIVE`.
7. Контролёр найден в `asop_audit_brigade_members` (кроме `KRS_ADMIN`).
8. Роль члена бригады ⊇ запрошенной роли.
9. `currentTrip.pathId ∈ task.pathIds`.
10. `controllerCardId` не в `asop_blacklists`.

### 5. Передача payload

- `KrsPayloadBuilder.buildPayload()` формирует JSON: `trip`, `shift`, `payments`, `blacklistsSnapshot`, `benefitsSnapshot`, `asopKeyMaterial`.
- Сессионный ключ выводится HKDF-SHA256 из `token` (info = `asop-krs-handover`).
- Payload шифруется AES-GCM полученным ключом.
- Терминал защищён от replay токена: каждый 32-байтный `token` регистрируется с TTL 2 мин, повторное использование отклоняется.
- KRS-app получает и сохраняет в Room `trip_snapshots`.

## Offline-проверка пассажира

`PassengerCheckUseCase.checkVcm1()`:
1. Чёрный список по `cardId`/`uid` → `BLACKLIST`.
2. VCM1 `tripsLeft > 0` → `OK`.
3. VCM1 `tripsLeft == 0` → `NO_PAYMENT`.
4. Fallback для банковских/неизвестных карт — поиск в `payments` по `cardId`/`uid`/`maskedPan`.

Результат сохраняется в Room `checks` (`synced = false`).

## Синхронизация inspections

`Repository.syncChecks()`:
- Группирует pending checks по `taskId`.
- Отправляет чанками ≤50 штук на `POST /api/v1/public/audit/inspections`.
- При успехе помечает `synced = 1`.

## Backend

### Схема

- `ASOP_AUDIT_TASKS` — задания КРС.
- `ASOP_AUDIT_TASK_PATHS` — пути задания (prompt 020.1, вынесено из JSON).
- `ASOP_AUDIT_BRIGADES` — бригады.
- `ASOP_AUDIT_BRIGADE_MEMBERS` — члены бригад.
- `ASOP_AUDIT_INSPECTIONS` — акты проверок (без прямой ссылки на задание).
- `ASOP_AUDIT_INSPECTION_TASKS` — связь M2M актов проверок с заданиями (prompt 020.2).
- `ASOP_AUDIT_INSPECTION_DETAILS` — детали проверенных пассажиров (prompt 020.1, вынесено из JSONB `metadata`).

### API

- `audit-service` (8089):
  - `GET/POST/PUT/DELETE /api/v1/audit/tasks`
  - `PUT /api/v1/audit/tasks/{id}/open`, `/close`
  - `GET/POST /api/v1/audit/brigades`
  - `PUT /api/v1/audit/brigades/{id}/activate`, `/close`
  - `GET/POST /api/v1/audit/inspections`
  - Delta: `/api/v1/audit/tasks/delta`, `/brigades/delta`, `/brigade-members/delta`
- Gateway:
  - `/api/v1/sync/audit/**` — mTLS (терминал).
  - `/api/v1/public/audit/**` — API-key (KRS-app).

### Жизненный цикл и валидация

Задание: `DRAFT → ASSIGNED → OPEN → IN_PROGRESS → CLOSED`. `CANCELLED` — из любого активного.
- `createTask()` всегда создаёт задание в `DRAFT`; переданный в запросе статус игнорируется.
- `updateTask()` меняет статус только через `setTaskStatus()`, поэтому обход жизненного цикла через PUT `/tasks/{id}` невозможен.

Бригада: `FORMING → ACTIVE → COMPLETED`. `CANCELLED` — из любого активного.

`closeTask` автоматически закрывает активную бригаду.

`createInspection()` проверяет:
- передан хотя бы один `taskId`;
- все указанные задания находятся в статусе `OPEN` или `IN_PROGRESS`;
- `controllerUserId` является действующим членом бригады одного из заданий либо имеет роль `KRS_ADMIN`;
- сохраняет M2M-ссылки в `ASOP_AUDIT_INSPECTION_TASKS`.

## Web-admin

Раздел «КРС» в Sidebar содержит:
- `/krs/services` — справочник служб КРС (`ASOP_AUDIT_SERVICES`).
- `/krs/contracts` — договоры с КРС (`ASOP_CONTRACTS.CONTRACTOR_TYPE = 'KRS'`, ссылка на службу через `AUDIT_SERVICE_ID`).
- `/krs/users` — привязка пользователей к службам КРС.
- `/krs/tasks` — операционные задания КРС.
  - Форма задания:
    - выбор `issuerType` = `CARRIER`/`ORGANIZER`;
    - при `CARRIER` — dropdown `carrierId`, при `ORGANIZER` — dropdown `organizerId`;
    - dropdown `assignedAuditServiceId`, `routeId`, мультиселект `pathIds`;
    - поле «Статус» убрано из формы, переходы выполняются через кнопки Открыть/Закрыть.
- `/krs/brigades` — бригады КРС.
  - Форма бригады:
    - dropdown `taskId`;
    - бригадир фильтруется по роли `KRS_FOREMAN`;
    - контролёры фильтруются по роли `KRS_CONTROLLER`;
    - при добавлении контролёра можно указать `deviceSerial` (ANDROID_ID).
- `/krs/inspections` — акты проверок (только просмотр/detalization).

## Сборка

```bash
# Backend (полный clean build — обязателен при изменении shared/*)
./gradlew clean build

# Android-terminal
./gradlew :android-terminal:app:clean :android-terminal:app:assembleDebug

# Android-krs (сборка из корня репозитория, т.к. android-krs включён в root settings.gradle.kts)
./gradlew :android-krs:app:assembleDebug

# Web-admin
cd frontend/web-admin && npm run build
```

## Smoke-test

См. `doc/smoke-tests.md` → раздел «Scenario: KRS Handover (prompt 020.1)».

## Исправления и улучшения (prompt 020.1 follow-up)

1. **Backend `AuditService.listTasks()`** — убран in-memory fallback, используется `findByDeletedAtIsNull()`.
2. **Жизненный цикл заданий** — `createTask()` всегда `DRAFT`; `updateTask()` меняет статус только через `setTaskStatus()`.
3. **Android-krs в root settings** — `frontend/android-krs` включён в корневой `settings.gradle.kts`, сборка работает из корня: `./gradlew :android-krs:app:assembleDebug`.
4. **Bluetooth discovery** — реальный `BroadcastReceiver` на `ACTION_FOUND`, runtime-разрешения, fallback на bonded devices.
5. **`AuditTaskDeltaDto.pathIds`** — добавлен `@Column("path_ids")` для корректного маппинга.
6. **HCE-сервис** — убран лишний `foregroundServiceType="dataSync"`.
7. **Криптография handover** — HKDF-SHA256 вместо прямого SHA-256 токена; replay-защита токена (TTL 2 мин).
8. **Web-admin формы** — фильтрация бригадиров/контролёров по ролям, `deviceSerial`, поддержка `issuerType`.
9. **Валидация `createInspection()`** — проверка статуса задания и членства контролёра в бригаде.
10. **Guard handover** — передача данных возможна только при открытом рейсе.

## Исправления и доработки (2026-10-28)

1. **Список бригад в web-admin** — добавлен `GET /api/v1/audit/brigades` с опциональным `?taskId=...` (`AuditApi.listBrigades`, `AuditService.listBrigades`, `AuditBrigadeRepository.findByDeletedAtIsNull`). Устранена ошибка 405 на странице «Бригады КРС».

2. **Глобальные фильтры для справочников КРС** — левый фильтр региона/перевозчика теперь работает на страницах «Службы КРС», «Договоры КРС», «Пользователи КРС»:
   - `GET /api/v1/audit-services?regionId=&carrierId=` — фильтр по региону через `organizer_territories`/`territories` (ORGANIZER) и `carriers.region_id` (CARRIER).
   - `GET /api/v1/contracts?regionId=` — фильтр по региону для всех `contractorType`, включая `KRS` (через `audit_services`).
   - `GET /api/v1/user-krs?regionId=&carrierId=` — фильтр по региону/перевозчику через службу КРС.
   - Frontend (`KrsServicesPage`, `KrsContractsPage`, `KrsUsersPage`, `ContractsPage`) передаёт параметры глобального фильтра в запросы.

3. **Создание задания/бригады/акта** — устранён `Internal Server Error`:
   - В `AuditService.createTask`, `createBrigade`, `createInspection` и при обновлении путей в `updateTask` новые сущности вставляются через `R2dbcEntityTemplate.insert()` вместо `ReactiveCrudRepository.save()`, т.к. заранее сгенерированный UUID заставлял Spring Data делать UPDATE.
   - Из `AuditTaskPathEntity` убраны поля `createdAt`/`updatedAt`, которых нет в таблице `ASOP_AUDIT_TASK_PATHS`.

4. **Фильтрация комбиков на «Пользователи КРС»** — dropdown «Пользователь» теперь фильтруется по `regionId`/`carrierId` из глобального фильтра; dropdown «КРС» уже фильтровался ранее.

## Ограничения и TODO

- Подпись контролёра — HMAC-SHA256 dev-ключ; в production заменить на подпись российской карты Микрон.
- Подпись payload терминалом — не реализована; в production payload следует подписывать/верифицировать отдельно (см. TODO в `KrsHandoverManager`).
- Вход по карте использует dev/zero ASOP-ключ.
- KRS-app авторизуется API-key, не JWT/mTLS.
- Не реализованы отчёты по проверкам КРС.
- Требуется физический тест на Feitian F20 (HCE + FTSDK reader).
