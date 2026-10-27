# КРС-приложение и handover терминал ↔ KRS

> Промпт 020 / 020.1. Последнее обновление: 2026-10-27.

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
- `KrsHandoverManager.start()` генерирует 32-байтный `token`.
- `KrsDataHostApduService` переводится в `Ready(token)`.
- `KrsBluetoothServer.start()` начинает слушать RFCOMM на UUID `A0B0C0D0-0000-1000-8000-00805F9B34FB` с таймаутом 30 с.

### 2. KRS-app читает HCE

`KrsNfcReader.readTerminalInfo()`:
- `SELECT AID A000000527200101`
- `GET BT INFO` → JSON: `deviceNamePrefix`, `port`, `token`, `tripId`, `routeId`.

### 3. KRS-app подключается по Bluetooth

`KrsBluetoothClient.connectAndReceive()`:
- Ищет терминал по `deviceNamePrefix` (`ASOP-TERM-*`) в bonded devices / discovery.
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
- Payload шифруется AES-GCM ключом `SHA-256(token)`.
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
- `ASOP_AUDIT_INSPECTIONS` — акты проверок.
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

### Жизненный цикл

Задание: `DRAFT → ASSIGNED → OPEN → IN_PROGRESS → CLOSED`. `CANCELLED` — из любого активного.

Бригада: `FORMING → ACTIVE → COMPLETED`. `CANCELLED` — из любого активного.

`closeTask` автоматически закрывает активную бригаду.

## Web-admin

Страница `/audit-tasks`:
- Вкладки «Задания», «Бригады», «Акты проверок».
- Форма задания: dropdown `carrierId`, `assignedAuditServiceId`, `routeId`, мультиселект `pathIds`.
- Форма бригады: dropdown `taskId`, `foremanUserId`, добавление контролёров.
- Детализация актов проверок.

## Сборка

```bash
# Backend (полный clean build — обязателен при изменении shared/*)
./gradlew clean build

# Android-terminal
./gradlew :android-terminal:app:clean :android-terminal:app:assembleDebug

# Android-krs
cd frontend/android-krs && ./gradlew :app:assembleDebug

# Web-admin
cd frontend/web-admin && npm run build
```

## Smoke-test

См. `doc/smoke-tests.md` → раздел «Scenario: KRS Handover (prompt 020.1)».

## Ограничения и TODO

- Подпись контролёра — HMAC-SHA256 dev-ключ; в production заменить на подпись российской карты Микрон.
- Вход по карте использует dev/zero ASOP-ключ.
- KRS-app авторизуется API-key, не JWT/mTLS.
- Не реализованы отчёты по проверкам КРС.
- Требуется физический тест на Feitian F20 (HCE + FTSDK reader).
