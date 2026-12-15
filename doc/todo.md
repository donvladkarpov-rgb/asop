# TODO — ASOP Platform

_См. также `infrastructure/docker/todo.md` — задачи по Docker инфраструктуре._

## 1. Certificate Architecture ✅

Всё реализовано: crypto-service — единый CA, сертификаты выпускаются автоматически
через `certs-init` и `provision.sh`. Root CA + Intermediate CA в PKCS#12.

- [x] **Cert signing saga (4 hops)** — реализована через Kafka:
      `Gateway → asop.terminal.cert.commands → crypto-service → asop.terminal.cert.issued → terminal-service → asop.terminal.cert.events → Gateway EventService`
- [x] **`ASOP_TERMINAL_CERTS` таблица** — DDL влит в v001-init.sql (ранее v002), UNIQUE partial index `uq_tc_current_per_terminal`
- [x] **`UNIQUE` constraint на `ASOP_TERMINALS.TERMINAL_SERIAL`** — защита от дублей терминалов
- [x] **Android rewrite** — `CertificateService.kt` теперь идёт через Gateway + polling `GET /api/v1/events/{eventId}`
- [x] **CertCommandConsumer error handlers** — `.subscribe(onNext, onError)` с логированием ошибок публикации в Kafka

Детали по компрометации ключей — см. `infrastructure/docker/todo.md`.

## 2. Android Terminal (Offline Buffering) ✅

- [x] **Room DB**: `AppDatabase` с 3 сущностями (`PendingEventEntity`, `SessionEntity`, `TransactionEntity`) + 3 DAO
- [x] **SyncPreferences**: DataStore для terminalId, sessionId, lastSyncTime
- [x] **SyncApi**: 10 Retrofit endpoint'ов под `/api/v1/sync/**` (mTLS)
- [x] **GatewayApi**: terminal CRUD + `GET /api/v1/events/{eventId}`
- [x] **SyncWorker**: отправка PENDING событий на gateway (15 min periodic, one-shot on network restore)
- [x] **EventPollWorker**: polling SENDING событий (5 min periodic, `retryCount >= 20` → FAILED)
- [x] **GpsTrackingService**: foreground service, FusedLocationProviderClient, 30s interval, batch threshold 10
- [x] **NetworkMonitor**: ConnectivityManager.NetworkCallback → one-shot sync on reconnect
- [x] **Hilt-Work**: AsopTerminalApp implements Configuration.Provider
- [x] **SyncViewModel + MainScreen**: sync status card, pending badge, GPS toggle, manual sync button
- [x] **Все DTO выровнены с backend API контрактами** (AcceptedResponse, SessionOpenRequest, TransactionCompleteRequest, CardRegisterRequest, CardBlockRequest, DebtCreateRequest, FiscalReceiptRequest, AuditTaskCreateRequest, GpsPositionReport)

## 3. Integration Wiring ✅

- [x] **CommandEventConsumer** в gateway-service — слушает все 7 domain event topics, извлекает X-Event-Id, вызывает EventService.complete/fail
- [x] **application.yml** gateway — consumer config + все 7 event topic properties
- [x] **EventPollWorker** — обработка 404 (→ FAILED), MAX_POLL_RETRIES=20
- [x] **GpsTrackingService** — триггерит one-shot sync при batch threshold
- [x] **WorkScheduler** — schedulePeriodicSync вызывается из AsopTerminalApp.onCreate
- [x] **doc/smoke-tests.md** — 7 end-to-end сценариев с HTTP-трассировкой
- [x] **EventService → Redis** — `ReactiveStringRedisTemplate`, TTL 24 ч (было in-memory ConcurrentHashMap, 30 мин). Docker-service `redis:7-alpine` добавлен в `docker-compose.yml`. Gateway `depends_on.redis: service_healthy`, env `REDIS_HOST=redis`.
- [x] **Terminal registration upsert** (`POST /api/v1/terminals/register`, terminal-service) — `TerminalService.resolveTerminal`: findById(terminalId) → findByTerminalSerial → insert new. `TerminalRegisterResponse { terminal, operationStatus, errorMessage? }`.
- [x] **Android registration flow** — serial=read-only `ANDROID_ID` (`Settings.Secure.ANDROID_ID`); пользователь вводит только модель (опц.) и инвентарный номер (обязательно). После регистрации `TerminalViewModel.registerTerminal` сберегает `response.terminal.id` через `SyncPreferences.setTerminalId`. `TerminalNavHost` skip registration если `terminalId != null` && certReady.
- [x] **Schema fixes** — `ASOP_TERMINALS`: `TERMINAL_NUMBER` теперь nullable (инвентарный вводится вручную), добавлены `CREATED_AT`/`UPDATED_AT TIMESTAMPTZ DEFAULT now()`.

## 3.1. TIDs + Android drawer (sync-proxy справочники) ✅

- [x] **TID-стек (backend)** — новый модуль `:backend:shared:api:tid-api` (DTO `TidCreateRequest/TidUpdateRequest/TidResponse`, интерфейс `TidApi` с `listTids(@RequestParam carrierId)`). Реализация в `carrier-service`: `TidEntity/TidRepository/TidService/TidController` (sync-CRUD, R2DBC, `R2dbcEntityTemplate.insert()` для новых). Gateway `ServiceRegistry` маппит `tids` → carrier-service:8087 (sync-proxy через `ProxyController`, без Kafka).
- [x] **TIDs в web-admin** — `src/pages/Tids.tsx` (sync `useMutation`, не async), `src/api/tids.ts`, type `Tid` в `types/reference.ts`. Sidebar: пункт "TID (пулы)" в `contractorItems` рядом с "Перевозчики". Filter dropdown по перевозчику. Форма создания/редактирования inline card (carrierId обязателен, tidValue обязательно, опционально terminalId для привязки).
- [x] **Android drawer** — `ModalNavigationDrawer` (hamburger-иконка в TopAppBar). Пункты: "Сертификат" (диалог перевыпуска → `MtlsManager.resetKeyAndCert()` + `provision(androidId)`), "Регистрация", "Привязать перевозчика". `TerminalNavHost` обёрнут в ModalNavigationDrawer + Scaffold, новый route `assign-carrier`.
- [x] **`MtlsManager.resetKeyAndCert()`** — чистит alias AndroidKeyStore + SharedPreferences `asop_terminal_cert`. Нужен для принудительного перевыпуска.
- [x] **`PUT /api/v1/terminals/{id}/carrier`** — `TerminalCarrierAssignRequest { carrierId: UUID? }` (null = отвязать), `TerminalService.assignCarrier(id, carrierId)`. Реализован по варианту 1 из промпта (отдельный endpoint, не `register`).
- [x] **Timezone в DTO** — `TerminalRegisterRequest.timezone: String?` и `TerminalResponse.timezone: String?`. `TerminalService.register` прокидывает в `entity.copy(timezone = request.timezone ?: entity.timezone)` и в insert нового. Android DTO зеркально.
- [x] **Carrier filter по regionId** — `CarrierApi.listCarriers(@RequestParam regionId: UUID?)`, `CarrierRepository.findByRegionId(regionId)`, `CarrierService.findAll(regionId)`.
- [x] **Gateway SecurityConfig** — `GET /api/v1/regions/**` и `GET /api/v1/carriers/**` → `permitAll` (терминал под mTLS читает справочники, **sync-proxy через ProxyController**, без Kafka/Redis — EventService зарезервирован для async write-команд).
- [x] **Android registration UI** — `RegistrationScreen`: dropdown регион → dropdown перевозчик (фильтр по regionId, доступен только после выбора региона) → read-only timezone (device default, `TimeZone.getDefault().id`) → модель (опц.) → инвентарный номер (обязательно). Кнопка дизейблится пока не выбраны region/carrier/inventory.
- [x] **`AssignCarrierScreen`** — dropdown регион → dropdown перевозчик (filter по regionId) → "Сохранить" → `PUT /api/v1/terminals/{id}/carrier`. Текущий carrier пред-выбран. Отображает timezone устройства (read-only) — передаётся на сервер при регистрации, но при assignCarrier не требуется.
- [x] **Reference data на Android** — `GatewayApi` дополнен `@GET listRegions()`, `@GET listCarriers(@Query("regionId") regionId: String?)`, `@PUT assignCarrier(...)`. Новые Moshi-модели `RegionResponse`/`CarrierResponse` в `network/models/ReferenceModels.kt`. `TerminalViewModel.loadReferenceData()` / `loadCarriersForRegion(regionId)` для подгрузки справочников.

## 4. Frontend: Admin UI

- [ ] **Страницы**:
  - [ ] `SessionsPage` — список смен
  - [ ] `CarrierDetailPage` — просмотр/редактирование перевозчика
  - [ ] `UserDetailPage` — просмотр пользователя

- [x] **Дистрибьюторы карт** (`CardsDistributorsPage`) — полный CRUD + выбиралка договоров ✅
- [x] **Договоры** (`ContractsPage`) — полный CRUD, форма с валидацией XOR (carrierId | cardsDistributorId), `ATTRIBUTES JSONB` ✅
- [x] **Перевозчики** (`CarriersPage`) — список + редактирование (создание через async Kafka) ✅
- [x] **3 пункта в Sidebar** — Перевозчики, Дистрибьюторы карт, Договоры (отдельными пунктами) ✅

- [ ] **CRUD формы**:
  - [ ] Создание пользователя
  - [ ] Редактирование терминала
  - [ ] Выпуск карты

- [x] **Смена пароля**:
  - [x] Форма смены пароля в профиле
  - [x] `POST /api/v1/users/password/change`

## 5. Keycloak 25 Совместимость

- [ ] **Prod: отключить Direct Access Grant**, оставить только OIDC Auth Code + PKCE
  - Сейчас в MVP используется Direct Access Grant для разработки
  - В production все клиенты должны идти через Authorization Code Flow

- [x] **Bootstrap фикс**:
  - Inline credentials в `UserRepresentation`
  - firstName + lastName обязательны
  - realm с полными настройками
  - ✅ Исправлено

## 6. Shared UserResolver

- [ ] **Создать shared UserResolver в `asop-common`**
  - Интерфейс: `fun resolveUserId(keycloakId: String): Mono<UUID>`
  - Возвращает `userId` (UUID) по keycloakId
  - Кеширование результата (Caffeine)
  - Используется всеми сервисами для resolve keycloakId → userId

## 7. JWT decoder для всех сервисов

- [ ] **Добавить JwtDecoderConfig или permitAll в сервисы:**
  - [ ] carrier-service
  - [x] terminal-service (SecurityConfig использует JWT ресурс-сервер, клиенты mTLS идут через Gateway)
  - [ ] session-service
  - [ ] card-service
  - [ ] debt-service
  - [ ] audit-service
  - [ ] fiscal-service

  Каждый сервис должен иметь либо `JwtDecoderConfig.kt` (как в gateway), либо `SecurityConfig` с `permitAll` (как в user-service).

## 8. Liquibase / Миграции

- [x] **user-service**:
  - Решено: Liquibase запускается отдельным контейнером, сервисы не содержат DataSource.
  - ✅ Не актуально

- [ ] **Другие сервисы** — включить Liquibase после добавления changelogs:
  - [ ] carrier-service
  - [ ] terminal-service
  - [ ] session-service
  - [ ] card-service
  - [ ] debt-service
  - [ ] audit-service
  - [ ] fiscal-service

## 9. PKI / Сертификаты

- [x] **DN encoding bug** — `X500Name(name)` в crypto-service переупорядочивает компоненты DN, PKIX chain validation падает. Фикс: `X500Name.getInstance(ASN1Sequence.getInstance(encoded))`.
- [x] **SAN in certs** — provision.sh всегда передаёт `dnsNames` в JSON при запросе сертификата.
- [ ] **Production SSL**: отключить `defaultConfiguration(NONE)` в gateway WebClient и включить hostname verification.
- [ ] **Production: выпускать сертификаты с SAN из provision.sh** — сейчас gateway работает с отключенной проверкой.

## 10. i18n / Многоязычность

- [ ] **Добавить i18n (react-intl или i18next)**
  - [ ] Создать файлы переводов: ru.json, en.json
  - [ ] Заменить все строки на вызовы `intl.formatMessage()`
  - [ ] Добавить переключатель языка в сайдбар/хедер
  - [ ] Перевести на английский (en.json)
  - [ ] Язык по умолчанию: русский
  - [ ] Сохранять выбор языка в localStorage

## 11. Прочее

- [x] **Dockerfile bug** ✅
- [x] **Gateway SSL всегда включён** ✅ (SSL_ENABLED больше не используется)
- [x] **cert-managed crypto-service** ✅ (через provision.sh entrypoint)
- [x] **route-service добавлен** ✅ (порт 8092, 10 контроллеров, GenericRouteRepository)
- [x] **vehicles перенесены в route-service** ✅ (из carrier-service)
- [x] **provision.sh SIGTERM fix** ✅ (trap handler для graceful shutdown)
- [x] **start.ps1** ✅ (PowerShell wave-based запуск для Windows)
- [x] **3 бага route-service/crypto-service** ✅ (created_at, subscribe error handler, UUID validation + ExceptionHandler)
- [x] **Keystore fallback paths** ✅ (унифицированы во всех application.yml)
- [ ] **Ключи/сертификаты: план на production**
  - Сейчас в dev: `docker compose down -v` → fresh CA + certs каждый раз
  - В production: ключи будут в HSM / Kubernetes Secrets, не в volumes
  - Нужно разработать `recover-certs.sh` для перевыпуска всех сертификатов
  - Детали: `infrastructure/docker/todo.md`
- [ ] **Скрипты тестовых данных** — `infrastructure/docker/todo.md`

## 12. Delta Sync (инкрементальная дельта-синхронизация) ✅

- [x] **Schema migration** — soft-delete: `UPDATED_AT NOT NULL DEFAULT NOW()` + `DELETED_AT TIMESTAMPTZ` + B-tree индексы на ~42 таблицах через DO-блоки в `v001-init.sql` (свежая миграция с нуля, старая удалена). `ALTER COLUMN ... SET DEFAULT NOW()` синхронизирован с `asop_schema.sql`.
- [x] **VERSION cursor** — глобальный sequence `asop_delta_version_seq` + `trg_fn_delta_version()` (INSERT/UPDATE/DELETE → `VERSION = nextval(...)`). Все 42 справочные таблицы имеют `VERSION BIGINT`. **Дельта-курсор — VERSION, а не UPDATED_AT** (монотонный глобальный sequence, не зависит от таймзоны).
- [x] **Keyset pagination** — мастера сортируют `ORDER BY VERSION ASC`, фильтр `VERSION > versionSince`; оркестратор переспрашивает страницы (`versionSince` = последний VERSION) до пустой.
- [x] **BEFORE DELETE триггеры** — generic `trg_fn_soft_delete()` (single-PK) + `trg_fn_soft_delete_2col()` (composite-PK) + `trg_fn_touch_updated()` для AUTO UPDATED_AT на UPDATE.
- [x] **Postgres SUPERUSER** — `infrastructure/docker/postgres-superuser.sql` монтируется в `/docker-entrypoint-initdb.d/01-superuser.sql`; `asop` = SUPERUSER (нужен для `SET session_replication_role='replica'` в PurgeJob).
- [x] **Новый модуль `:backend:shared:asop-proto`** — `schema.proto` с ~41 row messages + `DeltaChunk` + `XxxFile` messages. `protobuf-gradle-plugin:0.9.4` + `protobuf-java:3.25.5`.
- [x] **Новый модуль `:backend:orchestrator-service`** (порт 8094) — Spring Boot 3.3.5 WebFlux, Kafka consumer `asop.delta.commands`/`asop.delta.full.commands`, WebClient к мастер-сервисам, Redis chunk storage, S3 SDK (MinIO), PurgeJob (hourly, `session_replication_role='replica'`), `EventServiceConfig` (shared `EventService` без `@Service`). `mem_limit: 1g` (512m OOM).
- [x] **Master-service /delta endpoints** — все ~42 таблицы имеют `@GetMapping("/delta")` с query-параметрами `versionSince`/`includeDeleted`/`limit`/`carrierId`/`regionId`/`userIdsIn`. admin-service (14), carrier-service (4), route-service (13), user-service (4 — UNION user_carriers ∪ user_regions + camelCase алиасы), card-service (7 — JOIN ASOP_CARDS для userIdsIn, tariff-rates без user-фильтра → в GLOBAL_TABLES).
- [x] **userIdsIn батчинг** — URL ограничен ~4 КБ (Reactor Netty `max-initial-line-length`); оркестратор шлёт userIds батчами по 80 (`USER_IDS_BATCH`) в DeltaSyncService и FullSyncService.
- [x] **WebClient URIs** — scheme/host/port из `MasterEndpoint` (раньше относительные path → `localhost:80`).
- [x] **ChunkingService O(n²) fix** — инкрементальный `bufferBytes` (serializedSize + 16 на строку) вместо ре-сериализации буфера на каждой добавке.
- [x] **Orchestrator Redis host** — явный `@Primary reactiveRedisConnectionFactory()` из `REDIS_HOST/REDIS_PORT` (Boot 3.x игнорирует `spring.redis.*`).
- [x] **EventService → asop-common** — перенесён из gateway в `ru.asop.common.event.EventService/EventStatus/EventState` (без `@Service`, bean через `EventServiceConfig` в gateway + orchestrator).
- [x] **Gateway DeltaReferenceController** — POST /sync/references/delta|full (async, mTLS), GET .../{eventId}/meta|chunks/{n}|download (sync, Redis + MinIO-прокси). DeltaCommandService producer. TerminalResolver (terminalId → carrierId → regionId).
- [x] **Kafka topics** — `asop.delta.commands` + `asop.delta.full.commands` добавлены в `KafkaTopic.kt`. DTOs `DeltaSyncCommand`/`FullSyncCommand` в `asop-kafka-contracts`.
- [x] **MinIO infrastructure** — `minio` (9000/9001) + `minio-init` (bucket `asop-sync`, anonymous download) в docker-compose. Образы: `minio/minio:RELEASE.2024-10-13T13-34-11Z` + `minio/mc:latest`.
- [x] **Spring Boot compression** — `server.compression.enabled=true` на gateway (мими `application/x-protobuf`).
- [x] **Android** — Protobuf (`protobuf-java` + `protobuf-javalite` NOT used — `JsonFormat.printer()` reflection нужен). Room version 6, 8 entities (+ TerminalKeyEntity, TripPaymentEntity). `ReferenceSyncStore` (generic-накат через descriptor reflection). `DeltaSyncWorker` (60м periodic), `DeltaChunkPollWorker` (5м periodic), `FullDumpDownloadWorker` (one-shot). Drawer "Загрузить справочники" (AlertDialog with "Дельта сейчас" + "Полная выкачка").
- [x] **ContentProvider** — `ru.asop.terminal.provider` экспортирует `reference_rows`/`sync_meta` (permission `ru.asop.terminal.provider.READ`) для сверки из `android-test`.
- [x] **Seed-скрипты** — `seed-data-delta-1/2/3.sql` (bulk данные для трёх дельта-состояний) + `generate-ethalon.sh` (генерация ethalon JSON из Postgres, зеркалит логику мастеров /delta).
- [x] **android-test** — отдельное приложение (Kotlin + Compose), проверка синка через ContentProvider. `assets/expected-1.json` в git (~746 КБ); `expected-2.json` (~40 МБ) и `expected-all.json` (~47 МБ) gitignored (регенерируются `generate-ethalon.sh`).
- [x] **E2E validation** — реальный дельта-синк через Kafka: 627 чанков + meta в Redis, событие COMPLETED. Все 42 таблицы сверены с ethalon (canonicalized).
- [x] **Build verification** — `./gradlew build -x test` SUCCESS, `:app:assembleDebug` SUCCESS (android-terminal + android-test), `tsc -b` 0 ошибок. Docker: 20 контейнеров Up, `rolsuper=t`, soft-delete trigger works, orchestrator 42 tables, Kafka consumers assigned. seed-data.sql INSERTs OK.

## 13. GPS-трекинг, live-карта и пассажирское приложение ✅

Полный контур: терминал (mock/Fused) → gateway → Kafka → session-service → `ASOP_GPS_TRACKING` → snap-to-route → web-admin LiveMap `/live-map` + пассажирское Android-приложение (osmdroid). Подробно — `doc/gps.md`.

- [x] **session-service: приём GPS** — `GpsCommandConsumer` (группа `session-service-v5`): экспоненциальное сглаживание (`GpsPositionFilter`, alpha 0.6, per-terminal, `GpsPositionFilterRegistry` + cleanup 30 мин), watermark-ordering (`X-Terminal-Seq`: APPLIED/ALREADY_APPLIED/DEFERRED), INSERT `ASOP_GPS_TRACKING` (`ST_GeogFromText`, `STATUS='MOVING'`, `SESSION_ID=shift.id`), `CommandResult` → `asop.gps.events`.
- [x] **session-service: snap-to-route** — `gps/GpsRouteSnapper.kt`: `snap(pathId, lat, lon, maxDistanceMeters=300)`, кэш геометрии `ROUTE_OBJECT` TTL 5 мин, equirectangular-проекция + haversine.
- [x] **session-service: Live-API** — `TrackingController`/`TrackingService`: `GET /api/v1/tracking/live?regionId&carrierId&vehicleId&freshSec` (DISTINCT ON, JOIN vehicles/paths/vehicle-types, snapped поля) + `GET /api/v1/tracking/vehicle/{id}/track?minutes`. SecurityConfig `permitAll` на `/tracking/**`.
- [x] **gateway: публичный контур** — `ApiKeyHmacFilter` (X-API-Key + HMAC-SHA256 + rate-limit 60/мин), `PublicProxyController` (`/api/v1/public/**`: tracking→session, stops→route), `ServiceRegistry` `tracking`→session-service:8085, `stops`→route-service:8092, новая chain `@Order(0)` `/api/v1/public/**`.
- [x] **web-admin: LiveMap** — `LiveMapPage.tsx` (Leaflet, OSM, polling 3 c freshSec=120, CSS-интерполяция 4.5 c, цвет по типу ТС, фильтр raw/snapped, поиск, follow-vehicle). Sidebar «Мониторинг»/«Карта ТС».
- [x] **web-admin: RouteEditor** — `RouteEditorPage.tsx` (`RouteDrawer`: клик=вершина, Enter/«Готово» завершает, dblclick убран; `densifyPolyline` 40 м; `save()` пишет `ROUTE_OBJECT` GeoJSON `[lon,lat]`). Sidebar «Маршруты и Пути»/«Редактор маршрута».
- [x] **пассажирское приложение** — `frontend/passenger-app` (`ru.asop.passenger`, osmdroid + Hilt + Moshi + Retrofit): `MapScreen` (MAPNIK, скрывает ТС без снапа, интерполяция 4.5 c, трек, остановки/маршруты), `PassengerViewModel` (polling 3 c), `HmacInterceptor` (API-ключ + HMAC). Base URL `https://192.168.1.6:8080` (из `local.properties` `gateway.host`).
- [x] **route-service: публичные остановки** — `StopsBboxController` (`/api/v1/stops/bbox`, `ST_Centroid(ZONE_POLYGON)`), `StopRoutesController` (`/api/v1/stops/{id}/routes`).
- [x] **терминал: mock GPS** — `MockRoutePlayer` (`ROUTE_FILE="mock_route_301.json"`, 356 точек, `% points.size` цикл), `assets/mock_route_301.json`, `isDebugGps` (dev default true). GpsTrackingService `LOCATION_INTERVAL_MS=5_000`/fastest 3 c, требует открытый SHIFT+TRIP с ТС/путём, `SESSION_ID=shift.id`, batch≥10.
- [x] **DB/seed** — `ASOP_GPS_TRACKING` (GEOGRAPHY, индексы vehicle_time + GIST, партиционирование по RECORDED_AT); геометрия маршрута 301 (`...006700`, 356 точек) в `seed-data.sql` (`UPDATE ASOP_PATHS SET ROUTE_OBJECT`).
- [x] **E2E проверка** — on F20 debug-мок движется по 301 за ~5 с; `tracking/live` возвращает «ММ100777» с snap `(44.9441, 34.1255)`; web-admin LiveMap и пассажирское приложение показывают ТС по обеим точкам входа (count: 1, snapped).
- [x] **Баг-фикс live-API (live-карта пустая)** — `GpsRouteSnapper.snap()` использует `mapNotNull` и возвращал `Mono.empty()` при отсутствии геометрии пути/точки >300 м; `TrackingService.getLiveVehicles` через `flatMap` **терял ТС из ответа** (live API возвращал `[]` для путей без `ROUTE_OBJECT`). Фикс: `.defaultIfEmpty(dto(null))` после `findSnapped` — ТС всегда присутствует с raw-координатами, `snapped` null при отсутствии снапа. Также заполнена геометрия обратного пути `...6800` (реверс прямого `...6700`, 356 точек) — пассажирское приложение (фильтр `snapped != null`) показывает ТС по обеим точкам входа.

## 14. Оставшиеся GPS-доработки (планы)

- [ ] **ETA / прогноз прибытия** (движок светки расписания с движением — отдельная фаза, +3–5 дн.).
- [ ] **Push-уведомления** о приближении ТС.
- [ ] **Heading/bearing** — направление по двум последним точкам (+0,25 дн.).
- [ ] **Retention / партиционирование** `ASOP_GPS_TRACKING` по месяцам.
- [ ] **Self-hosted тайл-сервер + офлайн-кэш osmdroid** для продакшена (см. `doc/gps_maps.md`).

## 15. Отчёты (web-admin) ✅

Четыре отчёта в card-service через gateway (`ServiceRegistry["reports"]` → card-service:8086), без Kafka. Подробно — `AGENTS.md` раздел «Отчёты» и `doc/context.md` раздел «Отчёты (reports)».

- [x] **Реестр операций регистрации проезда** — `GET /api/v1/reports/trip-registrations` (29 колонок, итоги 5 уровней GROUPING SETS, dateFrom/dateTo + scope-фильтры + offset/limit), страница `/reports/trip-registrations` + SpreadsheetML-выгрузка.
- [x] **Отчёт по сменам** — `GET /api/v1/reports/shifts` (20 колонок, итоги 4 уровней), страница `/reports/shifts`; «морда» и фильтры перенесены с страницы реестра (class `filters-panel`/`filters-row`/`field`), исправлены dropdown'ы региона/организатора/перевозчика (в типах поля `id`, а не `regionId`/`carrierId`).
- [x] **Формат карты `СХЕМА:*ПОСЛ4`** в реестре — схема из `metadata.paymentSystem` → BIN, последние 4 из `metadata.cardLast4` → `ASOP_CARD_BANKS` → `ASOP_BANK_PAYMENTS`; без данных NULL; МИФЕР — hex UID.
- [x] **Дедуп «платёж ↔ транзакция»** — `PaymentService.resolveTransactionLink` (payment-service, матч по `acqReference`) + fallback в отчётном SQL (непривязанный платёж → только первая транзакция с этим acq). Проверено: 0 дублей групп, 22/22 платежа привязаны.
- [x] **Семантика наличных/первого рейса в отчёте смен** — `tripsDebited=0 AND tripsAfter=0`, первый рейс по `STARTED_AT`, soft-deleted смены включены.
- [x] **seed-data-report-demo.sql** — 16 транзакций (включая 4 наличных и отклонённую `…0902`), 3 банковских платежа.
- [x] **Сводный по льготам** — `GET /api/v1/reports/benefit-trips` (8 колонок, зерно регион+категория, итоги 2 уровней, возмещение = тариф × доля скидки, льгота из `metadata.benefitId` + серверный fallback по payer-карте), страница `/reports/benefit-trips` (`BenefitReportPage`, `api/reports-benefit.ts`, `BENEFIT_REPORT_COLUMNS`, `downloadBenefitExcelXml`). Проверено на демо: 2 категории / 18 поездок / 490.50; фикс `REGION_NAME` (колонки нет в `ASOP_REGIONS` → `COALESCE(MUNICIPAL_DIVISION, ADMIN_DIVISION)`).
- [x] **Список смен** — `GET /api/v1/reports/shift-list` (25 колонок = 23 из внешнего CSV + ТК кол-во/сумма; строка на смену, разбивка оплат БК/МФК/ТК/Нал + итого, открытые смены включаются), страница `/reports/shift-list` (`ShiftListReportPage`, `api/reports-shift-list.ts`, `SHIFT_LIST_REPORT_COLUMNS`, `downloadShiftListExcelXml`). Bucket-приоритет `is_bank` → льгота → `ride_like` → Нал (решение 2026-10-07: эквайринг льготника — БК). Проверено на демо: 5 смен, БК 22/1364, МФК 14/384.5, ТК 6/372, Нал 0, Итого 42/2120.5 (42 = 47 строк реестра − 4 `metadata.declined=true` − 1 результат `…0902`).
- [ ] **Дальнейшее** — сверка/возвраты по платежам в UI, выгрузка в XLSX (сейчас SpreadsheetML `.xml`), drill-down «строка отчёта → карточка транзакции».

## 16. Фискализация (промпт 017) — реализовано (QR терминала и дистрибьютора + dev mock-ОФД с показом чека по URL), осталось: monthly-отчёты + поллинг статуса чека

Регистрация расчётов в ОФД через фискального посредника (Bifit). Подробно — `AGENTS.md` раздел «Фискализация» и `doc/context.md` раздел 8 «Фискализация (промпт 017)».

- [x] **DB** — `ASOP_FISCALIZERS` (словарь, `VERSION`/`DELETED_AT`), `ASOP_CARRIER_FISCALIZERS` (связь перевозчика, `CUSTOM_API_URL`/`IS_PRIMARY`/`SETTINGS`), `ASOP_DISTRIBUTOR_FISCALIZERS` (дистрибьютор), `ASOP_FISCALIZER_TOKENS` (AES-GCM, `TOKEN_HINT`, XOR-CHECK carrier/distributor), `ASOP_FISCAL_RECEIPTS` (nullable `TRANSACTION_ID`, `ACQ_REFERENCE` + `idx_fr_acq`), `ASOP_FISCAL_RECEIPT_ATTEMPTS`, `ASOP_FISCAL_MONTHLY_REPORTS` (заглушка). Триггеры VERSION/soft-delete.
- [x] **admin-service** — `FiscalizerController`/`CarrierFiscalizerController`/`DistributorFiscalizerController`/`FiscalizerTokenController` (CRUD + `/delta`), `TokenCipher` (AES-GCM).
- [x] **gateway** — `FiscalCommandController` (`POST /sync/fiscal/receipts`, mTLS async, общий для терминала и дистрибьютора), `FiscalCommandService` (проброс receiptId/transactionId|carrierId/sessionId/cardsDistributorId/source/acqReference/rrn), `ServiceRegistry` (`fiscalizers`/`carrier-fiscalizers`/`distributor-fiscalizers`/`fiscalizer-tokens` → admin:8091), `DistributorSyncController` (delta fiscalizers).
- [x] **fiscal-service** — `FiscalCommandConsumer` + `PaymentReceiptConsumer` (авто-по-оплате), `FiscalReceiptService` (`R2dbcEntityTemplate.insert`, дедуп по приоритету receiptId→transactionId→acqReference), `FiscalContextResolver` (`session.tidId → TID → BANK-договор → ASOP_CARRIER_FISCALIZERS`), `FiscalizerAdapterRegistry` (`BifitAdapter.registrationPath()`), `FiscalRetryScheduler` (PENDING>1м ИЛИ просроченный RETRY, до `MAX_ATTEMPTS`), `FiscalCommandConsumer` шлёт `CommandResult` `COMPLETED`/`FAILED` (CANCELLED).
- [x] **orchestrator** — `MasterRegistry`: `asop_fiscalizers` (global) + `asop_carrier_fiscalizers` (filtered). Proto: `DeltaChunk.asop_fiscalizers=46`, `asop_carrier_fiscalizers=47`.
- [x] **web-admin** — страница «Фискализация» (`/fiscalization`): CRUD фискализаторов/связей/токенов, `api/fiscalization.ts`.
- [x] **Android-терминал** — банковская оплата проезда (`recordBankPayment`) ставит в офлайн-очередь `FISCAL_RECEIPT` (отдельный `receiptId` UUIDv7) и показывает QR ~3 с (`FiscalQrResolver` из дельты, ZXing); NFC заблокирован во время handoff'а и показа QR.
- [x] **Android-дистрибьютор** — `fiscalizersDelta`/`distributorFiscalizersDelta` (JSON-pull в `ProvisionSyncManager` → `SyncStore`), `FiscalizerProvider.resolveUrl`, после успешной записи поездок — `FiscalReceiptRequest(source=DISTRIBUTOR, transactionId=null, cardsDistributorId, acqReference)` + QR ~3 с; тапы игнорируются.
- [x] **Dev-инфраструктура** — контейнер `mock-fiscal` (`python:3.12-alpine`, 8089, `/health` + регистрация чека) в docker-compose; seed `BIFIT.BASE_API_URL = http://mock-fiscal:8089` → чек доходит до `CONFIRMED`. **Чек сохраняется в памяти mock-ОФД по `receiptId` и показывается по URL страницы чека** `GET /processing-api/receipts/{receiptId}` (те же пути, что у Bifit — prompt_017.md; 404 если не найден); dev-индекс — `GET /receipts`.
- [x] **Техдолг** — удалены мёртвые `FiscalService.kt`/`FiscalReceiptResponse.kt`; `FiscalCommandConsumer` публикует `COMPLETED` при успехе/`RETRY` и `FAILED` при финальном `CANCELLED`; URL чека (QR и `FISCAL_URL`) строится из `baseApiUrl` фискализатора (в dev указывает на mock-ОФД).
- [ ] **`ASOP_FISCAL_MONTHLY_REPORTS`** — структура есть, агрегация не реализована.
- [ ] **Поллинг статуса чека с терминала** — `GET /fiscal/receipts/{id}/status` JWT-only; QR оптимистичен.

## 17. Надёжность офлайн-очереди терминала (проверено 2026-12-11, к реализации)

Проверка вопроса «сохраняются ли данные сессии при долгом офлайне, выгрузке приложения и
перезагрузке терминала». Что подтверждено (тест reboot на F20: `pending_events` 29 FAILED +
26 SENT, `max(seq)=293`, `sessions=4`, `trip_payments=38`, `sync_meta.lastVersion=1917` —
всё идентично до/после перезагрузки; после загрузки воркеры сами продолжили работу):

- [x] **Хранение переживает reboot/kill** — события в Room `pending_events` (`payload` JSON,
      `event_type`, `seq`, `status`, `retry_count`), сессии в `sessions`, валидации в
      `trip_payments`, счётчик `seq` в DataStore (`next_event_seq`). Не в памяти.
- [x] **Цепочки WorkManager перезапускаются** — `AsopTerminalApp.onCreate → workScheduler.startWorkers()`
      (REPLACE unique one-shot chains), после ребута в логе `SyncWorker → SUCCESS`,
      `DeltaSyncWorker: Delta requested: lastVersion=1917`.
- [x] **Офлайн не сжигает попытки** — все воркеры (`syncRequest`/`pollRequest`/`deltaRequest`/
      `deltaPollRequest`/`watermarkRequest`) и `PendingEventPoller` создаются с
      `Constraints(NetworkType.CONNECTED)`: без сети попыток нет.

Дыры, которые надо закрыть (НЕ реализовано — ждёт решения):

- [x] **Сетевые ошибки больше не сжигают попытки (2026-12-15).** `SyncWorker`: IOException /
      timeout / 5xx / 408 / 429 → `releaseClaimNoRetry` без инкремента `retry_count`; 4xx (кроме
      408/429) → `ServerRejectedException` → сразу `FAILED` (и очередь не блокируется —
      `continue`); битый payload → `FAILED`. `EventPollWorker`: `IOException` при опросе не
      инкрементит; `reclaimStale` не инкрементит. Проверено: при выключенном gateway события
      остаются `PENDING` с `retry_count=0`.
- [x] **Реанимация FAILED при появлении сети.** `NetworkMonitor.triggerCatchUp()` →
      `PendingEventDao.reviveFailed()` (`FAILED → PENDING`, `retry_count=0`, `error_message=NULL`,
      `gateway_event_id=NULL`) + `enqueueOneShotSync()` + инкрементальная дельта. Проверено на
      терминале: 483 события (18 PENDING + 465 FAILED) ушли после включения Wi-Fi, 401 доставлено
      (`SENT` 70 → 471); остались 82 `FAILED` — серверные 422 по FK `ASOP_TRANSACTION_CARDS`
      (карты из старой БД; при каждом появлении сети ретраятся и уйдут после починки данных).
- [ ] **Кнопка «Повторить отправку» в меню** — не делали (реанимация автоматическая).
- [ ] **Нет чанков/батча для событий.** `SyncWorker.sendEvent` шлёт **один HTTP-запрос на
      событие**, в порядке `seq ASC` (`/sync/transactions`, `/sync/sessions/open|close`,
      `/sync/fiscal/receipts`, ...). Чанки есть только у справочников (дельта/ZIP). Для
      сессии с тысячами тапов это медленно (≈10k запросов = 15–30 мин; WorkManager ограничивает
      воркер 10 минутами, дальше очередь реcумится с места остановки). План: батч-эндпоинт
      `/api/v1/sync/transactions/batch` (gateway + Kafka + card-service) с чанками по 50–100
      событий, порядок сохранять по `seq`.
- [ ] **Нет purge на терминале.** `PendingEventDao.deleteOldEvents()` объявлен, но не
      вызывается: `SENT` (26 шт. уже висят) и `FAILED` копятся бесконечно. План: `SENT`
      старше 7 дней удалять, `FAILED` хранить с лимитом (например, 30 дней / 10k строк).
- [ ] **Серверные отказы не переигрываются.** Сейчас 29 FAILED — это 422 по FK
      `fk_tc_card` (карты активированы в старой БД, в новой их нет). После починки данных
      на сервере такие события нужно уметь переотправить (см. пункт про реанимацию FAILED).

## 18. «Сияние Pro» — тёмный UI терминала (сделано 2026-12-11)

Рестайл трёх сценариев по макету `frontend/design/terminal/Сияние Pro/`. Подробности — `AGENTS.md`
раздел «Дизайн-система «Сияние Pro»» и `doc/context.md` раздел 15.

- [x] **Дизайн-система** `ui/siyanie/`: токены из SVG, локальная тёмная тема, `GlowBackdrop`
      (без blur — Android 10), `StatusEmblem` с таймингами CSS-экспорта, компоненты
      (кнопки/пилюли/нижние листы/капсула), `PassengerTapView`, `SiyanieDriverFlow`.
- [x] **Пассажирский экран**: 8 состояний (ожидание, «Оплата…», «Оплачено», «Льгота прошла»,
      «Осталось поездок: N», «Нет поездок», «Ещё раз», ошибка), QR подписан «Фискальный чек».
- [x] **Открытие маршрута**: карта водителя → параметры (маршрут → направление → транспорт →
      терминал оплаты) → «Всё верно?» → «Начать маршрут».
- [x] **Закрытие маршрута**: карта водителя в режиме маршрута сохраняет `cardTap` и открывает
      экран итогов в той же ViewModel — один tap подтверждает закрытие; «Продолжить маршрут»
      возвращает в ожидание карт.
- [x] **Закрытие смены закрывает маршрут** (открытый TRIP читается из Room, а не из state).
- [x] **Меню и главный экран зависят от состояния**; информер внизу — только при открытой
      смене/маршруте, маршрут приоритетнее.
- [x] **Киоск-режим**: системная навигационная панель скрыта, появляется свайпом снизу.
- [x] **Терминология**: «смена/рейс» → «маршрут» в пользовательских текстах.
- [x] **Экран «Закрыть смену»**: кнопки в фиксированной нижней зоне + компактная эмблема
      (раньше кнопка уезжала за экран 720×1280).
- [x] **Презентация** `doc/presentation-siyanie/`: HTML + PDF + PPTX (видео на слайде 5),
      генераторы `make_video.py` / `make_loop.py` / `make_pptx.py`.
- [ ] **Дальше**: рестайл остальных экранов (регистрация, активация карт, пополнение, КРС,
      главный/drawer) в ту же тёмную тему; шрифт — подобрать гарнитуру из макета
      (сейчас системный); заменить свои микро-анимации на записанные тайминги из прототипа Figma.

## 19. Фикс: потеря регистрации терминала при перезагрузке (2026-12-13, сделано)

- [x] **`loadTerminal()` больше не стирает `terminal_id`** — ни при сетевых ошибках
      (`ConnectException`/timeout, когда Wi-Fi ещё не поднялся после ребута), ни при 404.
      Ошибка показывается в UI, локальные данные и офлайн-очередь сохраняются.
- [x] **Сброс локальной базы только при явной перерегистрации**: `wipeLocalState` применяется
      лишь если терминал уже был зарегистрирован (`savedTerminalId != null`), поэтому первичная
      регистрация больше не может снести `terminal_keys`/справочники.
- [x] Причина бага: `clearTerminalId()` в `catch (Exception)`, из-за чего после ребута терминал
      показывал «Требуется настройка» → перерегистрация с `wipeLocalState` → карты перестают
      идентифицироваться.
- [ ] **Инфраструктурный техдолг**: `crypto-service` сдаётся, если Kafka недоступна на старте
      («cert-sign listener will not start») — нужен ретрай подписки; Kafka после ребута может
      падать на `NodeExists` в ZooKeeper (лечится `restart zookeeper`).

## 20. Фикс: работа терминала без интернета (2026-12-15, сделано)

- [x] **Убран интернет-гейт на `open-shift`** — зарегистрированный терминал открывает смену
      без сети (раньше показывал «Нет подключения к интернету»).
- [x] **Активация карт — только онлайн**: реактивный гейт `rememberIsOnline()` на экране
      `card-activation` + проверка `hasNetwork()` в `CardActivationViewModel.runActivation()`.
- [x] **`NetworkMonitor` догоняет сервер**: при появлении интернета — `enqueueOneShotSync()`
      + инкрементальная дельта с `lastVersion` из `sync_meta` (троттлинг 3 с).
- [x] **Главный экран офлайн**: карточка «Терминал» показывает кэш из `SyncPreferences` и
      `reference_rows` (регион/перевозчик/серийный/инвентарный номер) вместо красной ошибки.
- [ ] **Осталось (см. §17)**: `FAILED`-события (на терминале уже 465) не переигрываются —
      нужна реанимация `FAILED → PENDING` при появлении сети и отказ от `MAX_RETRIES=5` для
      сетевых ошибок.
