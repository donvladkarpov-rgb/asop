# ASOP Platform (asop-platform)

**Стек:** Kotlin 2.0.21, Spring Boot 3.3.5 (WebFlux), PostgreSQL 14 + PostGIS, Kafka 3.7.1, Redis 7 (event store), Keycloak 25.0.4, Bouncy Castle 1.78.1, Gradle 8.10.2.

## Build

**ТОЛЬКО ПОЛНАЯ СБОРКА ВСЕХ МОДУЛЕЙ.** Incremental builds запрещены — приводят к скрытым regress'ам
в compile (pre-existing сломанные файлы маскируются incremental кэшем KSP/kapt и не отлавливаются
до случайной `clean build`).

```bash
./gradlew clean build              # ПЕРЕД любыми изменениями которые трогают shared/* модули
./gradlew clean :backend:session-service:build :backend:gateway-service:build  # точечный clean+build для одной фичи: ПОЛНЫЙ clean, сборка только затронутых модулей (зависимости подтянутся сами)
./gradlew :android-terminal:app:clean :android-terminal:app:assembleDebug  # Android — допустимо (только свой модуль, никаких shared deps в kotlin); селекторы вложенных билдов — по имени директории, НЕ по пути (:android-terminal, не :frontend:android-terminal)
```

**Что НЕЛЬЗЯ использовать:**
- `./gradlew assembleDebug` без `clean` (Android для уже broken SyncApi.kt — incremental пропустит)
- `./gradlew compileKotlin` без `clean` (pre-existing ошибки CardActivationViewModel.kt маскируются incremental кэшем)
- `./gradlew compileDebugKotlin` только с `-x :app:kaptDebugKotlin` (KSP cache stale → "Storage is already registered")

**Если combo `clean + assembleDebug` не дает pass — НЕ устанавливать APK. Откатить изменения, исправить ошибки полностью, повторить с нуля.**

## Critical config

- **JVM memory**: Gradle needs `-Xmx4g`, Kotlin daemon `-Xmx2g` (already in `gradle.properties`). Without this, build OOMs on 30+ modules.
- **`org.gradle.configuration-cache=false`** — breaks Kotlin compilation (ClasspathSnapshotProperties). Do not enable.
- **No backend tests** — `./gradlew test` runs zero backend tests. Android — 2 unit-теста (VCM1).
- **CI workflow**: `.github/workflows/ci.yml` — backend `clean build`, Android `assembleDebug`, web-admin typecheck.
- **Postgres connections (важно)**: в `docker-compose.yml` у `postgres` — `command: ["postgres", "-c", "max_connections=200"]`; глобальный пул R2DBC задан через якорь `x-jvm-opts` (`-Dspring.r2dbc.pool.initial-size=1 -Dspring.r2dbc.pool.max-size=5`), Keycloak — `KC_DB_POOL_MAX_SIZE=10`. Без этих лимитов 12 сервисов с дефолтным пулом R2DBC (`initial/max-size=10`) = 120 коннектов > `max_connections=100` → Postgres отдаёт `FATAL: sorry, too many clients already` → Keycloak не может взять коннект и token endpoint отвечает **500** → gateway `RootAuthController` мапит на **401** (симптом: «не могу авторизоваться с терминала для активации root-админа — 401»). Диагностика: `docker compose logs keycloak | grep 'too many clients'` + `SELECT count(*) FROM pg_stat_activity`.
- **asop_keys пуст после fresh start**: `KeyRotationScheduler` генерирует ключи только по cron (default `0 0 3 * * *` — 3 AM). На свежей БД (`down -v`) до первого срабатывания `asop_keys` пуст → терминал не получает `terminal_keys` → активация карты ломается: целевая карта «Карта не идентифицирована» (нет ключей для identify, а карта непустая), а запись новой карты — «нет 3DES-ключей в terminal_keys». Лечение: сгенерировать ключ вручную — web-admin «Ключи и параметры» → «Сгенерировать ключ», либо `POST /api/v1/asop-keys` (admin-service, в dev-режиме crypto возвращает фиксированный dev-ключ `AAECAwQFBgc…` = байты `00..17`), затем дельта-синк на терминале («Загрузить справочники» → «Дельта сейчас»).
  - **Dev-сеяние ключа в сид (промпт 018)**: в `seed-data.sql` добавлен `INSERT INTO ASOP_KEYS (…, 'AAECAwQFBgc…')` — dev-ключ **в открытом виде** (не RSA-шифротекст, т.к. server-key перегенерируется при `down -v`). Чтобы он доехал до терминала, `ServerKeyService.decryptKey` в dev-режиме (`asop.crypto.server-key.dev-mode-enabled=true`) пасскроуит его как есть (`if (devModeEnabled && cipherBase64 == devKeyBase64) return cipherBase64`).
  - **PROD-вывод**: (1) строку сида с dev-ключом **убрать** — она кладёт публично известный ключ `00..17` в боевой пул и компрометирует все карты; (2) пасскроу в `decryptKey` в проде **безвреден** (защищён `devModeEnabled=false`), но для чистоты его тоже можно удалить. В проде ключи ротируются только через `KeyRotationScheduler`/`POST /api/v1/asop-keys`.

## Target device

**Feitian F20** (FTSafe) — целевое устройство для `android-terminal`. Android-POS терминал для перевозчиков, дистрибьюторов, диспетчеров, водителей.

- **Модель:** Feitian F20 Smart Mobile POS, PCI PTS 5.1, сертификаты EMV L1/L2
- **SoC:** Quad-core 4×A53@2.0 GHz, 2 GB RAM / 32 GB ROM
- **ОС:** Android 14 (опц. Android 10)
- **NFC:** 13.56 МГц, ISO/IEC 14443 (Type A&B), ISO 18092, Felica, Mifare — поддерживает DESFire EV1/EV2/EV3 (ISO 14443-4). **EMV-доступ ПОДТВЕРЖДЁН РАБОЧИМ (2026-09-21):** лицензионное ядро FTSDK `Emv` доступно стороннему приложению — `Emv.searchCard(2)` (cardType=2=`CARD_TYPE_RF`) детектит МИР-карту с обменом ATS; `Emv.startEMV` стартует (`startTransaction`, TransData задаётся). **PAN карта отдаёт только внутри полной EMV-транзакции** (`SELECT→GPO→READ RECORD` в `startEMV`), а НЕ через `getCardData("5A")`/`GET DATA` вне транзакции (отвечает «данные недоступны»). Сырой `NfcReader.openCardEx(0,…)` даёт `error=89` (`ERR_OP_TIMEOUT`) — там тоже нужен корректный cardType=2/RF, а не 0/IC. **Секретные ключи (MAC/SKI/DEA от ВТБ) нужны только для онлайн-авторизации, НЕ для чтения PAN**. **Полный флоу `startEMV` доведён (порт `EmptyEventHandler` из легаси `feitian-hardware`):** ядро — интерактивная стейт-машина, приложение ОБЯЗАНО отвечать на колбэки (`respondEvent`/`setTLV("1F3E"/"1F10"/"1F6A")`/`setIssuerOnlineResponseData`), иначе флоу виснет на `cbWaitCard`. Передав полный `TransRequest` (`setCardType(2)`, `setReadRecordCallback(true)`, `setEnableAppSelectCallback(false)`, `setAdditionalTlvData("1F300101")`, `setMaxTimeoutEMVThreadWait(30)`) + `onSearchCard`→`searchCard(N, cb)` → карта найдена (`[found:2]`), preprocessing и выбор приложения идут. **Блокер до PAN через ядро — пустая AID-таблица** (`Valid AID Num: 0` → «Contactless Application Not Allowed», `cbEndProcess ErrCode 17/23`): нужна загрузка `EMVCL_AppParameters` от эквайера (`manageEmvclAppParameters(ADD, tlv)` — МИР/RUPAY AID + capabilities + TAC, в логе `RupayICS=07582F`). **Причина rc=5 (2026-09-22)**: `manageEmvclAppParameters(ADD)` = `rc=5` «System internal error» **равномерно для МИР/RUPAY/Mastercard/Visa** (`CMirBean`/`CRupayBean`/`CMastercardBean`/`CVisaBean` — не формат и не карта), это гейт `com.ft.apipermission.provider` (`ApiPermissionCheckUtil.checkApiPermission`, `CERT_TYPE`, `isMiuraSubCert`): инъекция конфига эквайера — только аккредитованному приложению (`setAddAppWhitelist` не помогает, `addAppSignCertificate`→false). **МИР обслуживает ядро RUPAY** (ядра MIR нет; KernelID МИР=`0D`; схемный бин — `CRupayBean`, НЕ `CEmvAidBean`/`CMirBean`), терминальные дефолты — `setDefaultAppParameters` (`DefaultParamsBean`) до ADD. **Обход без ядра (2026-09-22, РАБОТАЕТ)**: публичные данные карты читаются сырыми APDU через `NfcReader.openCardEx(2)` + `sendApduCustomer` (SELECT PPSE → SELECT AID → GPO → READ RECORD): PAN/masked PAN/срок/держатель/label/track2. GPO МИР требует **values-only PDOL** (`83 <len> <значения БЕЗ tag/len>`, иначе `6700`/`6985`). Реализация `EmvCardReader.kt` (+`EmvclParamsLoader`/`AsopApiPermission`), endpoints `GET /probe/card`, `/probe/emv`, `/probe/startemv`, `/probe/emvcard`, `/probe/kernel/{id}`, `/probe/whitelist`, `/probe/signcert`, `/probe/emvfiles` (loopback 8790). `PayProcessor` (`PO_C_MOCK_EMV`) теперь читает реальную карту (`EmvCardReader.read`) и отдаёт фактический `CardInfo` (maskedPan/panLast4/bin/expiry/holdername); фолбэк — заглушка.
- **Экран:** 5.5" HD IPS LCD 720×1440 multi-touch
- **Связь:** 4G, Wi-Fi 5, BT 5.0, GPS (GPS+BDS+GLONASS+Galileo)
- **Принтер:** термо 58 мм, 80 мм/с
- **Прочее:** MSR, IC (ISO 7816), PSAM, камера 8 MP, отпечаток пальца, USB-C (OTG)
- **Сайт:** https://www.ftsafe.com/payment/f20/

## Architecture

**Gateway → Kafka → Services** (async, CQRS-подобная). Gateway не пишет в БД, только валидирует и пушит команды в Kafka, возвращает `202 Accepted`.

### Gateway routing patterns

Gateway обрабатывает запросы двумя способами:

1. **Async writes (POST/PUT/DELETE с явным контроллером)** — команда уходит в Kafka, gateway возвращает `202 Accepted` + `X-Event-Id`. Пример: `CarrierController` / `CarrierCommandService`. keycloakId передаётся в Kafka headers (`X-Keycloak-Id`). **Gateway не содержит бизнес-логики** — только авторизация/аутентификация/проксирование. Терминал сам передаёт business context (`carrierId`, `regionId`, `timezone`) в теле sync-командных запросов, gateway пробрасывает их в Kafka headers `X-Carrier-Id`/`X-Region-Id`/`X-Timezone` (Event DTOs в `asop-kafka-contracts` не меняются — контекст идёт только в headers).

2. **Sync proxy (GET + остальные запросы)** — `ProxyController` пересылает запросы в backend-сервисы через `WebClient`. Маппинг ресурсов (`users`, `carriers`, `cards`, etc.) → base URL сервиса определён в `ServiceRegistry`. Для local dev `ASOP_ENV=local` (default → `localhost`), для Docker `ASOP_ENV=docker` (→ Docker hostnames).

3. **Event tracking** — после отправки команды в Kafka `EventService` сохраняет статус `PENDING` в **Redis** (key `asop:event:{eventId}`, TTL 24 ч, реактивный `ReactiveStringRedisTemplate` + Jackson-сериализация `EventStatus`). Состояние переживает рестарт gateway. Фронт поллит `GET /api/v1/events/{eventId}`:
  - `202 Accepted` пока PENDING
  - `200 OK` с `resultData` когда COMPLETED (cert saga — JSON с PEM)
  - `422 Unprocessable Entity` с `errorMessage` когда FAILED
  - `404 Not Found` если eventId неизвестен

  Для cert-sign saga (`asop.terminal.cert.events`) Gateway-consumer обновляет EventService (`COMPLETED`/`FAILED`). Для остальных команд пока сервисы не публикуют события — статус остаётся PENDING в течение TTL 24 ч. Раньше хранилище было `ConcurrentHashMap` в памяти (TTL 30 мин, терялось при рестарте). Все `createPending`/`complete`/`fail` теперь реактивные (`Mono<Void>`); продюсеры/консьюмеры Kafka переключены на `.then()`/`.subscribe()`.

### Cert signing saga (choreographed, 4 hops)

Первая регистрация терминала — **открытый HTTPS endpoint без JWT/mTLS** (chicken-and-egg). Доступ ограничен **HMAC-SHA256** (см. ниже). Поток:

```
Android → POST /api/v1/terminals/cert-sign (HTTPS plain, headers X-API-Key/X-Timestamp/X-Signature)
       → 202 + X-Event-Id
       ↓
Gateway CertSignHmacFilter → валидация HMAC → Kafka asop.terminal.cert.commands (X-Event-Id header)
       ↓
crypto-service @KafkaListener → выпускает X.509 через Intermediate CA
                            → Kafka asop.terminal.cert.issued (X-Event-Id пробрасывается)
       ↓
terminal-service @KafkaListener → ensureTerminal (findByTerminalSerial → insert если новый)
                              → TransactionalOperator.transactional:
                                markAllAsNotCurrent(terminalId)
                                R2dbcEntityTemplate.insert(TerminalCertEntity IS_CURRENT=true)
                              → Kafka asop.terminal.cert.events (CertStored | CertSignFailed)
       ↓
Gateway CertEventConsumer → EventService.complete(eventId, resultData=CertStoredResult JSON)
                          или fail(eventId, reason)
       ↓
Android polling GET /api/v1/events/{eventId} → 200 + resultData → MtlsManager.storeCertificateChain()
```

**HMAC на cert-sign** (`config/CertSignHmacFilter.kt` gateway + `network/CertSignHmacInterceptor.kt` Android): WebFilter на `POST /api/v1/terminals/cert-sign` валидирует `X-API-Key` + `X-Timestamp` + `X-Signature`. Подпись — **HMAC-SHA256(hex) только по timestamp** (бади не подписывается из-за WebFlux body consumption в WebFilter). Ключи/секреты/rate-limit из `asop.cert-sign-api-keys` (env `ASOP_CERT_SIGN_API_KEYS`), формат `key:hmac_secret:rate_limit`, default `asop-terminal-cert-key:9f8e...3210:10`. `|now-ts|>300с` → 401, неверный key → 403, rate-limit (sliding window 60с) → 429. Android-ключи — `CERT_SIGN_API_KEY`/`CERT_SIGN_HMAC_SECRET` BuildConfig (из `local.properties` `cert.sign.api.key`/`cert.sign.hmac.secret`).

Подробности — `doc/context.md` раздел 9.

### Gateway files

- `config/ServiceRegistry.kt` — маппинг `resource` → `https://service:port/api/v1/{resource}`. Включает все `/delta` ресурсы: organizer-territories → admin-service, card-mifares/card-banks/card-tariffs/blacklists/user-benefits/tariff-rates → card-service. Плюс `reports` → card-service:8086 (отчёт-реестр + отчёт по сменам + сводный по льготам, см. «Отчёты»).
- `config/WebClientConfig.kt` — `WebClient` bean для proxy (SSL truststore из `/tmp/certs/truststore.p12`, hostname verification отключён)
- `controller/ProxyController.kt` — catch-all `/api/v1/{resource}/**` для GET + необработанных запросов
- `controller/EventController.kt` — `GET /api/v1/events/{eventId}`
- `controller/CertCommandController.kt` — `POST /api/v1/terminals/cert-sign` (open HTTPS, async)
- `config/CertSignHmacFilter.kt` — WebFilter на `POST /api/v1/terminals/cert-sign`: валидация HMAC (X-API-Key/X-Timestamp/X-Signature) + rate-limit, ключи из `asop.cert-sign-api-keys`
- `service/CertCommandService.kt` — producer `CertSignRequested` в `asop.terminal.cert.commands`
- `kafka/CertEventConsumer.kt` — consumer `asop.terminal.cert.events` → `EventService.complete/fail`
- `kafka/CommandEventConsumer.kt` — consumer всех 7 domain event topics → `EventService.complete/fail`
- `ru.asop.common.event.EventService` (класс живёт в asop-common) — Redis-backed event store (`ReactiveStringRedisTemplate`, key `asop:event:{eventId}`, TTL 24 ч, реактивные `Mono<Void>` для createPending/complete/fail). **Без `@Service`**: bean объявляется через `EventServiceConfig` (`@Bean`) в gateway-service и orchestrator-service — единственных сервисах с `spring-boot-starter-data-redis-reactive`. Иначе любой сервис, сканирующий `ru.asop`, падал бы при старте (`No qualifying bean of type ReactiveStringRedisTemplate`).
- `model/EventStatus.kt` — `EventState` (PENDING, COMPLETED, FAILED) + `EventStatus` (с `resultData: String?`)

**Terminal async command controllers** (все под mTLS `/api/v1/sync/**`):
- `controller/SessionCommandController.kt` — open/close session → Kafka
- `controller/TransactionCommandController.kt` — complete transaction → Kafka
- `controller/CardCommandController.kt` — register/block card → Kafka
- `controller/DebtCommandController.kt` — create/recover debt → Kafka
- `controller/FiscalCommandController.kt` — request fiscal receipt → Kafka
- `controller/AuditCommandController.kt` — create audit task → Kafka
- `controller/GpsCommandController.kt` — report GPS position → Kafka
- `controller/DeltaReferenceController.kt` — `POST /api/v1/sync/references/delta` + `/full` (async), `GET .../{eventId}/meta` + `.../chunks/{n}` + `.../download` (sync, Redis + MinIO-прокси)
- `service/DeltaCommandService.kt` — producer `DeltaSyncCommand`/`FullSyncCommand` в `asop.delta.commands`/`asop.delta.full.commands` (carrierId/regionId/lastVersion — из request терминала, без резолва на gateway)

**Terminal command services** (gateway → Kafka producers):
- `service/SessionCommandService.kt` — SessionOpenedEvent/SessionClosedEvent → `asop.session.commands`
- `service/TransactionCommandService.kt` — TransactionCompletedEvent → `asop.transaction.commands`
- `service/CardCommandService.kt` — CardRegisteredEvent/CardBlockedEvent → `asop.card.commands`
- `service/DebtCommandService.kt` — DebtCreatedEvent/DebtRecoveredEvent → `asop.debt.commands`
- `service/FiscalCommandService.kt` — FiscalReceiptRequestedEvent → `asop.fiscal.commands`
- `service/AuditCommandService.kt` — AuditTaskCreatedEvent → `asop.audit.commands`
- `service/GpsCommandService.kt` — GpsPositionReported → `asop.gps.commands`

### JWT issuer

В Docker Keycloak (`KC_HOSTNAME=localhost`) выдаёт токены с `iss: http://localhost:8180/realms/asop`, но сервисы внутри Docker обращаются к Keycloak по `http://keycloak:8080`. Из-за этого стандартный валидатор Spring Security отвергает токены.

**Решение**: кастомный `ReactiveJwtDecoder` (см. `JwtDecoderConfig.kt` в gateway-service и user-service), который:
- Использует JWKS с `jwk-set-uri` для проверки подписи
- Не проверяет `iss` (accept any issuer)
- Проверяет `exp` и `nbf` вручную

Применён в gateway-service и user-service. Для других сервисов нужно добавить при запуске.

### Module structure (31 modules in `settings.gradle.kts`)

```
:backend:shared:asop-common          # BaseEntity, DomainEvent, ErrorCode, KafkaTopic, util
:backend:shared:asop-dto             # пусто (DTO перенесены в API-модули)
:backend:shared:asop-kafka-contracts # Kafka event classes
:backend:shared:asop-proto           # Protobuf схемы delta/full-sync
:backend:shared:watermark-processor  # per-terminal seq watermark (промпт 012)
:backend:shared:api:{domain}-api     # Controller interfaces + DTO (13 модулей, включая tid-api)
:backend:{domain}-service            # Spring Boot apps (13 сервисов, вкл. orchestrator-service)
```

TID-стек (новый `tid-api` + реализация в `carrier-service` — `TidEntity/TidRepository/TidService/TidController`): sync-CRUD для пулов TID. **TID привязан к ДОГОВОРУ, не к перевозчику**: `ASOP_TIDS.CONTRACT_ID` → `ASOP_CONTRACTS` (FK `fk_tids_contract`), причём договор обязан быть `CONTRACTOR_TYPE='BANK'` и актуальным (`STATUS='ACTIVE'` + `START_DATE <= now <= COALESCE(END_DATE, ∞)`) — валидация в `TidService.create/update` (IllegalArgumentException → 400). `ASOP_CONTRACTS.CONTRACTOR_TYPE` ∈ `ORGANIZER` (перевозочный) | `BANK` (эквайринг) | `CARDS_DISTRIBUTOR` | `KRS` (контрольно-ревизионная служба); для ORGANIZER/BANK обязателен `CARRIER_ID`, для CARDS_DISTRIBUTOR — `CARDS_DISTRIBUTOR_ID`, для KRS — `AUDIT_SERVICE_ID` (CHECK `chk_contracts_contractor`, валидация в `ContractService.create/update`). Актуальность договора = STATUS + даты действия. **Триггер `trg_contracts_bump_tids`** (AFTER UPDATE OF STATUS/START_DATE/END_DATE): bump'ает VERSION всех тидов договора — дельта автоматически привозит терминалам обновлённый признак `isValid` (договор протух → его TID-ы протухли). **Дельта `/api/v1/tids/delta`**: JOIN contracts, payload `tidId/contractId/carrierId/tidValue/status/isValid` — договоры на терминал НЕ синкаются. Proto `TidsRow` + `contract_id = 12`, `is_valid = 13` (backend + Android копии идентичны). Android `ReferenceRowDao.observeValidTidsByCarrier` — TID-picker при старте рейса показывает только `isValid=true` (LIKE `%"isValid": true%` по payload_json). Gateway `ServiceRegistry` маппит `tids` → carrier-service:8087 (sync-proxy).

### Ключи ASOP_KEYS и параметры АСОП (промпт 006)

**Доставка ключей — вариант Б** (по mTLS в составе дельты/полной выкачки, БЕЗ ECIES). Терминальный EC-ключ `PURPOSE_SIGN|VERIFY` неэкспортируемый, Android Keystore не гарантирует ECDH (TEE/StrongBox OEM-реализации) — ECIES отклонён. Plaintext 24 байта ключа приходит на терминал по mTLS, терминал перешифровывает его локальным Keystore-AES-ключом (`terminal_keys`, ТОЛЬКО зашифрованное значение).

- **`ASOP_KEYS`** (глобальный пул ротируемых ключей, admin-service): `KEY_ID UUIDv7`, `KEY_MATERIAL TEXT` — ключ произвольной длины, зашифрован публичным ключом сервера (base64). Сейчас генерируются 24-байтные 3K3DES для DESFire; MIFARE Classic использует первые 6 байт (Key A) и байты 6-11 (Key B). Физически НЕ удаляется — только soft-delete (DELETED_AT). Триггеры/индексы в v001. `PurgeJob` исключает `asop_keys` из purge.
- **crypto-service server-key**: RSA-2048 PKCS12 (`./data/server-key.p12`), `POST /api/v1/keys/decrypt` (cipher → plaintext base64), `POST /api/v1/keys/generate` (возвращает keyId+cipher), `GET /api/v1/keys/public`. Encrypt/decrypt RSA/ECB/OAEPWithSHA-256AndMGF1Padding. **Dev-режим**: `asop.crypto.server-key.dev-mode-enabled` (env `DEV_ASOP_KEY_MODE_ENABLED`) + фиксированный dev-ключ `DEV_ASOP_KEY_BASE64` (24 байта hex `000102...171617`, base64 `AAECAwQFBgcICQoLDA0ODxAREhMUFRYX`) — в dev-режиме `generate` всегда возвращает фиксированный ключ.
- **admin-service endpoints** (через gateway proxy, sync): `GET/POST/DELETE /api/v1/asop-keys` (POST = generate через crypto + insert; DELETE = soft), `GET /api/v1/asop-keys/delta` (DeltaSupport), `GET/POST/PUT/DELETE /api/v1/config-params`, `GET /api/v1/config-params/base` (base-строка scope=NULL), `GET /api/v1/config-params/resolved`.
- **`ASOP_CONFIG_PARAMS`** — иерархия перекрытия: base (все scope NULL) → region → organizer → carrier → distributor → krs. `params` JSONB (в модели `String`, сериализуется ObjectMapper). Серверная, на терминалы НЕ синкается. Base-строка задаёт параметры ротации/фильтра ключей для orchestrator.
- **orchestrator**: `MasterRegistry.GLOBAL_TABLES["asop_keys"]` → admin `asop-keys`. `KeyService` — decrypt-трансформ (blob → crypto decrypt → plaintext в proto `key_material`), серверный фильтр «N лет» (CREATED_AT >= now - N, N из base-конфига `keys.retentionYears`, default 5). `KeyRotationScheduler` (`SchedulingConfigurer` + динамический CronTrigger): периодически `POST /api/v1/asop-keys` (admin) для ротации, cron/enabled из base-конфига (`keys.rotationCron`/`rotationEnabled`), default cron `0 0 3 * * *`. Trigger читает base-конфиг с **timeout 10 сек** (`.block(Duration.ofSeconds(10))`) — при недоступности admin-service fallback на дефолтный cron из `application.yml` (не null — иначе шедулер умрёт). `rotationCron` и `rotationEnabled` независимы (cron не зависит от enabled).
- **proto ×2** (`backend/shared/asop-proto` + `android-terminal/app/src/main/proto`, идентичны): `AsopKeysRow { key_id, key_material(bytes), created_at(int64 epoch), deleted_at(int64, 0 если активен), version }`, `AsopKeysFile { repeated AsopKeysRow rows }`, поле `asop_keys` в `DeltaChunk` (номер 43). `AsopKeysFile` кладётся в ZIP полной выкачки вместо generic camel (`protoClassName` в `FullSyncService`).
- **Android**: `TerminalKeyEntity` (KEY_ID PK, KEY_MATERIAL_ENC, CREATED_AT, DELETED_AT, VERSION) в `AppDatabase` **v5**. В `ReferenceSyncStore.applyChunk/applyFile` ветка `tableName == "asop_keys"` → сохраняется в `terminal_keys`, перешифрованный локальным Keystore-AES-ключом (`TerminalKeyCryptor`, AndroidKeyStore AES-GCM, PURPOSE_ENCRYPT|DECRYPT, неэкспортируемый). НЕ в `reference_rows` (иначе ломается watermark `maxVersion()`). Записи c DELETED_AT физически удаляются. Порядок KEY_ID DESC (UUIDv7, свежие первыми). Для MIFARE Classic: первые 6 байт = Key A, байты 6-11 = Key B.

  **Детали `TerminalKeyCryptor`:**
  - Алиас: `asop_terminal_keys_aes`, алгоритм AES-256/GCM/NoPadding, IV 12 байт, tag 128 бит
  - **Генерация**: lazy — при первом вызове `encrypt()`/`decrypt()`, т.е. при первом прибытии `asop_keys` через дельту/полную выкачку
  - **Не зависит от mTLS**: отдельный PURPOSE (`ENCRYPT|DECRYPT` против `SIGN|VERIFY`), отдельный алиас. Перевыпуск сертификата не затрагивает AES-ключ. Переживает: переустановку приложения (тот же signing key), `fallbackToDestructiveMigration()`, смену сертификата
  - Удаляется только при очистке данных приложения или factory reset. Ротация не предусмотрена (в текущей версии)
  - **Живёт в общей lib `asop-nfc-lib` (`frontend/android-nfc`, composite build)**: терминал подключает как `implementation("ru.asop.nfc:asop-nfc-lib:0.1.0")`. `android-nfc` включается на уровне ROOT (sibling composite, рядом с `frontend/android-terminal`) — НЕ через `includeBuild("../android-nfc")` в terminal/distributor: вложенный includeBuild внутри включённого билда ломает типобезопасные accessors Gradle 8.10 (`RootProjectAccessor.getAsopNfcLib()` defined twice). Сборка Android — из корня репо. Биндится через Hilt-модуль `AppModule.provideTerminalKeyCryptor()` (`@Provides @Singleton`) — в lib класс без `@Inject`. См. «Общая NFC/VCM1-библиотека» в разделе Frontend.
- **web-admin**: страницы `AsopKeys` (`/asop-keys`) и `ConfigParams` (`/config-params`), раздел «Ключи и параметры» в Sidebar, api `asopKeys.ts`/`configParams.ts`, типы в `types/reference.ts`.

Service → API dependency: `implementation(project(":backend:shared:api:{domain}-api"))`.
API → asop-common dependency via `api(platform(...))` pattern.


### Баланс поездок карт (промпт 014+)

**`ASOP_CARD_MIFARES.TRIPS_LEFT` / `TRIPS_SYNCED_AT`** — остаток поездок карты на сервере.

- **Android**: каждая операция с картой шлёт транзакцию на сервер (`asop.transaction.commands`) с metadata `{tripsBefore, tripsAfter, tripsAt(epoch ms), anonymous}`:
  - **Пополнение** (`TopUpViewModel.reportTopUpTransaction`): type `…0802` 'Пополнение карты', result `…0901`, `sessionId=null` (вне рейса). Отправляется и для анонимных карт — сервер должен знать их остатки. Ошибка очереди не рушит UX (карта уже пополнена).
  - **Списание** (`SessionFlowViewModel.recordTripPayment`): type `…0803`, metadata дополнена tripsBefore/tripsAfter/tripsAt/anonymous.
- **card-service** `TransactionCommandConsumer.updateTripsBalance`: `TRIPS_LEFT ← metadata.tripsAfter`, last-wins по `tripsAt` (время операции НА ТЕРМИНАЛЕ, не приёма): `UPDATE … WHERE TRIPS_SYNCED_AT IS NULL OR :tripsAt > TRIPS_SYNCED_AT` — **запаздывающие транзакции не перетирают свежий баланс**. Проверено e2e: пополнение(10, час назад) → списание(9, сейчас) → запоздалое пополнение(2, час назад) → баланс остался 9.
- `sessionId` nullable по всей цепочке (Android DTO → gateway-api DTO → event → ASOP_TRANSACTIONS.SESSION_ID) — пополнение вне рейса.
- **web-admin** Cards: колонка «Поездок» (TRIPS_LEFT из JOIN).
- **Дельта карт на терминал — ТОЛЬКО ПЕРСОНАЛЬНЫЕ** (`user_id IS NOT NULL`): cards, card-mifares, card-banks, card-tariffs `/delta`. Анонимные карты на терминал не синкаются (валидация офлайн, остаток — на карте, история транзакций — на сервере). Проверено: без userIdsIn в дельте 16 карт, все персональные.
- **Налэбл-фильтры персональных карт**: `DeltaSyncCommand.auditServiceId/cardsDistributorId` → orchestrator `fetchDelta` query-параметры → `admin-users/delta` (user_krs / user_cards_distributors) → userIdsIn → дельты карт. Фильтры региона/перевозчика — как раньше.

### Активация карт на терминале (промпт 005)

14 типов карт АСОП (персонал/пассажиры), иерархия root → region → organizer → carrier/distributor/krs → dispatcher → driver/foreman/controller. Матрица авторизации 14×14 (`CardActivationMatrix` на Android, `AUTHORIZATION_MATRIX` в `CardActivationService`). Self-авторизация разрешена (кроме root).

- **Роли** (`ASOP_ROLES`): 9 новых — `REGION_ADMIN`, `ORGANIZER_ADMIN`, `KRS_ADMIN`, `CARRIER_DISPATCHER`, `DISTRIBUTOR_DISPATCHER`, `KRS_DISPATCHER`, `KRS_FOREMAN`, `KRS_CONTROLLER`, `PASSENGER_ANONYMOUS`. `ASOP_CARD_MIFARES.CARD_ROLE` CHECK = 14 значений.
- **cardIdentity** (canonical JSON, compact, фиксированный порядок ключей): `cardId` (UUIDv7), `uid` (hex), `regionId`/`organizerId`/`carrierId`/`cardsDistributorId`/`auditServiceId`/`userId` (UUID или пусто), `roles` (JSON-массив строк). Сохраняется на карту в ASOP-приложении (AID `0xA05A01`): File 0 = protobuf CardIdentity (binary), File 1 = base64 RSA-PSS-подпись canonical JSON (canonical JSON используется только для подписи/верификации; на карту пишется proto).
- **crypto-service**: `POST /api/v1/smart-cards/sign` — подпись canonical JSON приватным ключом server-key (RSA-PSS-SHA256, `PSSParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,32,1)`). `ServerKeyService.sign(bytes)`/`verify(bytes, sig)`.
- **card-service**: `POST /api/v1/cards/activate` — проверка авторизации по матрице + верификация подписи + upsert по cardId (409 при дубликате UID, roles перезаписываются полностью). `CardActivationService`, `CardController`, `ExceptionHandler` (`@RestControllerAdvice`), `TransactionConfig` (`TransactionalOperator`). **`CARD_TYPE_ID` для MIFARE — фиксированный seed `00000000-0000-0000-0000-000000000403` (`MIFARE_DESFIRE`)** — сидится в v001 (`INSERT INTO ASOP_CARD_TYPES`), без него `fk_cards_type_id` падает при активации. `CardActivationService.insertNew` НЕ ставит `validFrom`/`validUntil` (оба NULL — иначе `chk_cert_dates` требует `VALID_UNTIL > VALID_FROM`).
- **gateway**: `POST /api/v1/sync/smart-cards/sign` (mTLS → crypto), `POST /api/v1/sync/cards/activate` (mTLS → card-service), `POST /api/v1/sync/auth/root` (Keycloak password grant, проверка SUPER_ADMIN, `RootAuthController`). ServiceRegistry: `smart-cards` → crypto:8081. Keycloak: `directAccessGrantsEnabled=true` в `BootstrapService.ensureOidcClient()`.
- **audit-service**: `AuditServiceController` (CRUD + `/delta`, DeltaSupport), `AuditServiceEntity` (ASOP_AUDIT_SERVICES), SecurityConfig `permitAll` (внутреннее доверие, orchestrator без JWT). `MasterRegistry.GLOBAL_TABLES["asop_audit_services"]` → audit `audit-services`. Proto `AuditServicesRow`/`AuditServicesFile`, поле `asop_audit_services = 44` в `DeltaChunk`.
- **Android**: `DesfireCardWriter` (ChangeKey 0xC4, CreateApplication 0xCA, CreateStdDataFile **0x6D**, WriteData **0x8D**, ReadData 0xBD — НЕ 0xCD/0x3D!), `AsopCardType` (enum 14 типов + матрица), `CardActivationScreen`/`CardActivationViewModel`, пункт «Активация карт» в drawer. Порядок: сервер → карта (при ошибке сервера карта не трогается). Reader mode держится включённым на всех шагах активации. UUIDv7 через `uuid-creator:6.0.0`. **Список пользователей при активации**: needsCarrier-роли (DRIVER, CARRIER_ADMIN, CARRIER_DISPATCHER) — ВСЕГДА только пользователи, привязанные к перевозчику терминала в админке (`asop_user_carriers`, client-side фильтр в `filteredUsers`; root/SUPER_ADMIN bypass на carrier-роли НЕ действует); для остальных ролей при root-логине / SUPER_ADMIN операторской карте фильтр отключён — для MVP показываются ВСЕ локальные пользователи. **Carrier-фильтр применяется ТОЛЬКО к needsCarrier-ролям** (`carrierFilterActive = needsCarrier && carrierId != null`): пассажирские/льготные карты привязаны к РЕГИОНУ (`asop_user_regions`), а НЕ к перевозчику — раньше `matchesCarrier` шёл по всем картам и отсекал льготников (у них нет `asop_user_carriers`), хотя они есть в регионе (баг «нет Марии М в списке пассажирской активации», 2026-09-22). **Carrier-роли: регион/перевозчик в форме — read-only InfoField** (из регистрации терминала, организатор скрыт — не значим), выбирается только пользователь. Регион/перевозчик автозаполняются из регистрации терминала (`terminalCarrierId`/`terminalRegionId` из SyncPreferences).
- **ChangeKey**: цепочка fallback — session-key encryption (3K3DES → 2K3DES), и только последним fallback'ом plaintext для клон-карт (оригинальная NXP его отклоняет). Session key: RndA+RndB → ключ → encrypt newKey+CRC32.

### Key services

| Path | Port | Role |
|------|------|------|
| `gateway-service` | 8080 | API Gateway: JWT + mTLS, Kafka producer, proxy для регионов/перевозчиков (GET permitAll) |
| `crypto-service` | 8081 | Root CA, X.509 cert issuance |
| `user-service` | 8082 | Users + Keycloak bootstrap |
| `terminal-service` | 8084 | Terminal management |
| `session-service` | 8085 | Sessions/shifts (tree hierarchy) |
| `card-service` | 8086 | Cards (MIFARE, bank) |
| `carrier-service` | 8087 | Carriers, contracts, TIDs (R2DBC) |
| `debt-service` | 8088 | Card debts |
| `audit-service` | 8089 | Inspections (КРС) |
| `fiscal-service` | 8090 | Fiscalization (OFD) |
| `admin-service` | 8091 | Справочники (Regions, Territories, Organizers) |
| `route-service` | 8092 | Routes, fare zones, transport stops, vehicles, paths, schedule (R2DBC) |
| `orchestrator-service` | 8094 | Delta/full-синхронизация справочников: Kafka consumer `asop.delta.commands`/`asop.delta.full.commands`, опрос мастер-сервисов `/delta`, Protobuf-чанки 50 КБ в Redis, ZIP в MinIO, purge-job (soft-delete старше 6 мес) |

### Gateway dual auth

- **Chain 1** (`@Order(1)`): mTLS for `/api/v1/terminals/**`, `/api/v1/sync/**`. Principal = `CN` from X.509 cert. Исключения внутри `/api/v1/sync/**`: `POST /api/v1/terminals/cert-sign` → `permitAll` (open HTTPS, без JWT и mTLS — chicken-and-egg при первой регистрации терминала), и `GET /api/v1/sync/distributor/regions` + `GET /api/v1/sync/distributor/cards-distributors` → `permitAll` (дистрибьютор ещё не имеет сертификата на момент выбора региона/дистрибьютора). **GET/PUT/POST к `/api/v1/terminals` и `/api/v1/terminals/{id}` — `authenticated()` (mTLS)**: любой анонимный доступ к списку терминалов/деталим/WRITE запрещён (устройство device-id' leaks). Только cert-sign (первичная подпись ключа) — open HTTPS.
- **Chain 2** (`@Order(2)`): JWT (Keycloak) for everything else. JWKS cached locally via кастомный `ReactiveJwtDecoder` (см. `JwtDecoderConfig`). `GET /api/v1/regions/**` и `GET /api/v1/carriers/**` — `permitAll` (терминал запрашивает справочники через mTLS-соединение, gateway не валидирует JWT для публичных GET-справочников). **`GET /api/v1/terminals/**` — НЕ permitAll** (терминалы — приватный справочник, device-id, leakage недопустим; web-admin читает через JWT, терминал через mTLS по своему id).
- **terminal-service SecurityConfig**: `permitAll` для `/api/v1/terminals/**`, БЕЗ `.oauth2ResourceServer` (terminal-service внутри Docker доверяет gateway, JWT не валидирует). defense-in-depth через gateway mTLS/JWT — терминалы достаются из внешнего мира только через gateway (chain-1 mTLS / chain-2 JWT).
- **card-service SecurityConfig**: `permitAll` (внутреннее доверие как у admin/route/user/carrier). Без этого orchestrator получал бы 401 при прямом опросе `/delta` (у него нет JWT). Внешний доступ — только через gateway (chain-2 JWT).
- `X509PrincipalExtractor` is from `org.springframework.security.web.authentication.preauth.x509`, not `web.server.authentication`. It's a synchronous interface (returns `Any`, not `Mono<Any>`).

### Frontend

- **`frontend/web-admin/`**: Vite + React + TypeScript + react-router + TanStack Query + oidc-client-ts
  - В Docker контейнере — nginx, HTTPS (порт 3443, сертификат от crypto-service). Основной канал — HTTPS 3443; также проброшен HTTP 3000:80 (dev convenience, в production закрыть).
  - В dev mode (`npm run dev`) — Vite dev server на `http://localhost:5173`, проксирует `/api` → `http://localhost:8080`.
  - **`frontend/android-terminal/`**: Android (Kotlin + Jetpack Compose + Hilt + Room + WorkManager) — приложение для терминала. mTLS auth через X.509 сертификат crypto-service.
  
  **Иконки OMEGA:** иллюстрации экранов берутся из `frontend/design/Концепты/*.png` как PNG-ассеты (не векторные подделки): `ilScan.png` — Welcome/регистрация терминала и первый экран дистрибьютора; `ilNfc.png` — NFC-авторизация/активация и экран «Приложите транспортную карту» в дистрибьюторе; `State circle.png` — валидация пассажиров/ожидание карты; `Status icon.png` — успех; `ilError.png` — ошибки. Фоновые цветные круги убраны — иконки показываются без кругов на фоне экрана (кроме `State circle.png`/`Status icon.png`, где круг встроен в сам PNG дизайна).
  
  **Навигация (drawer):** `ModalNavigationDrawer` с пунктами, открывается через hamburger-иконку в TopAppBar:
  - "Сертификат" — диалог подтверждения перевыпуска → `MtlsManager.resetKeyAndCert()` + `CertificateService.provision(androidId)`.
  - "Регистрация" — **доступна всегда** (даже после успешной регистрации). Если `terminalId == null` — навигация на `provisioning` (cert-sign, далее автоматом на `registration`); если `terminalId != null` — сразу на `registration` (update существующего).
  - "Привязать перевозчика" — `AssignCarrierScreen` через `PUT /api/v1/terminals/{id}/carrier`.
  - "Загрузить справочники" — `AlertDialog` с числом строк в `reference_rows` и активных дельта-заданий; кнопки "Дельта сейчас" (`WorkScheduler.requestDeltaSync`) и "Полная выкачка" (`enqueueFullDump`).
  - Пункты drawer — ВСЕ реализованы (заглушек нет): «Сертификат», «Регистрация», «Прочитать карту», «Активация карт», «Пополнить карту», «Открыть/Закрыть смену», «Открыть/Закрыть рейс», «Привязать перевозчика», «Загрузить справочники» (дельта/полная выкачка), «Запустить/Остановить дельта-выкачку».
  
  **Экран регистрации (обновлён):** После cert-sign пользователь выбирает регион (dropdown из `GET /api/v1/regions`), перевозчика (dropdown из `GET /api/v1/carriers?regionId=...`), часовой пояс (device default), модель (опц.), инвентарный номер (обяз.). Все поля передаются в `TerminalRegisterRequest.timezone`/`carrierId`.
  
  **Экран привязки перевозчика:** `AssignCarrierScreen` — выбор региона → выбор перевозчика → сохранение через `PUT /api/v1/terminals/{id}/carrier`.

  **Офлайн-буферизация:** Все write-команды (session open/close, transaction, card register/block, debt create/recover, fiscal receipt, audit task, GPS position) сначала сохраняются в Room (`PendingEventEntity`, статус `PENDING`). Фоновые `WorkManager` workers (`SyncWorker` каждые 15 мин, `EventPollWorker` каждые 5 мин) отправляют их на gateway через `SyncApi` (mTLS). После получения `202 + X-Event-Id` статус меняется на `SENDING`. Polling `GET /api/v1/events/{eventId}` через `EventPollWorker` отслеживает COMPLETED/FAILED.

  **Дедуп отправки (2026-10-06):** `PendingEventPoller` шлёт one-shot `SyncWorker` каждые 500 мс — раньше анонимный `enqueue` плодил параллельные воркеры и одно событие уходило на сервер дважды (дубли транзакций). Теперь: (1) poller ставит unique-work `sync_pending_events_immediate` c `ExistingWorkPolicy.KEEP` (отдельное имя от цепочки `WorkScheduler.SYNC_WORK_NAME`, которая живёт по REPLACE+delay); (2) атомарный claim перед HTTP — `PendingEventDao.claimForSend` (UPDATE … WHERE status='PENDING', вернёт 0 → другой воркер уже взял, skip), `releaseClaim` при транзиентной ошибке (откат в PENDING + retry, только пока `gateway_event_id IS NULL`), `reclaimStale` в начале `doWork` (claim без ответа сервера старше 10 мин = процесс убит mid-send → возврат в PENDING). `markSending` ставит `gateway_event_id` уже после успешной отправки.

  **Общая NFC/VCM1-библиотека** (`frontend/android-nfc/asop-nfc-lib`, group `ru.asop.nfc`, v0.1.0, composite build) — общие классы NFC/VCM1 для `android-terminal` и `android-distributor`: `AsopCardType` (+`CardActivationMatrix`, `allRolesForBitmask`, `highestSetBitRole`, `bitmaskForEntityRoles`), `EntityType`/`EntityRef` (clean-break: только USER/NONE), `CardIdentityVcm1` (VCM1 encode/decode, magic, tripsLeft), `Vcm1CardAuth` (`read`/`readWithSession` + `Session.updateTrips` в той же mfc-сессии — F20 требование), `MifareClassicVcm1` (detectState/write/writeTripsLeft, multiPassWrite, factory-keys), `TerminalKeyCryptor` (AES-GCM Keystore, без Hilt-аннотаций). Подключение: `implementation("ru.asop.nfc:asop-nfc-lib:0.1.0")`; композит `android-nfc` включён на уровне корневого `settings.gradle.kts` (`includeBuild("frontend/android-nfc")`, sibling с терминалом) — см. «Ключи ASOP_KEYS» выше. **Миграция терминала (2026-09-19)**: дубли `ru.asop.terminal.activation.{AsopCardType,EntityType,CardIdentityVcm1}` + `nfc/Vcm1CardAuth` + `db/TerminalKeyCryptor` удалены, usage переключен на `ru.asop.nfc.*`; `TerminalKeyCryptor` биндится через `AppModule.provideTerminalKeyCryptor()` (`@Provides @Singleton`, в lib без `@Inject`). **Осталось в терминале** (терминал-специфичное): `nfc/MifareClassicCardWriter` (SAC1-легаси + `readVcm1` + `DetectResult`/matchedKey), `nfc/MifareClassicReader`, `nfc/DesfireCardReader`, `cardIdentity` UI/VMs. Тесты VCM1 (`Vcm1CardAuthTest`, `CardIdentityVcm1Test`) — зелёные. Плюс `maven-publish` в `asop-nfc-lib/build.gradle.kts` публикует release-компонент как `ru.asop.nfc:asop-nfc-lib:0.1.0` (в `frontend/android-terminal/settings.gradle.kts` добавлен `mavenLocal()` как fallback-репозиторий — основной путь всё равно композит).

  **Компоненты:**
  - `AppDatabase` (Room, version 6): 8 сущностей — базовые 6 (`PendingEventEntity`, `SessionEntity`, `TransactionEntity`, `SyncMetaEntity`, `DeltaSyncJobEntity`, `ReferenceRowEntity`) + `TerminalKeyEntity` (ключи АСОП) + `TripPaymentEntity` (валидации пассажиров)
  - `ReferenceRowEntity` — **generic-таблица справочников** `reference_rows` (tableName, rowId, payloadJson, updatedAt, deletedAt), composite PK `(table_name, row_id)`. Вместо ~40 отдельных entities — одна таблица, JSON payload. Индексы: table_name, updated_at, deleted_at. `fallbackToDestructiveMigration()`.
  - `SyncMetaEntity` — `sync_meta` (id=0, lastVersion, lastSyncAt) — глобальный VERSION-водяной знак дельта-синка на терминале (lastVersion = обработанный `asop_delta_version_seq`).
  - `DeltaSyncJobEntity` — `delta_sync_jobs` (eventId PK, status PENDING/COMPLETED/FAILED, totalChunks, errorMessage, completedAt).
  - `SyncPreferences` (DataStore): terminalId, sessionId, lastSyncTime
  - `SyncApi` (Retrofit): 16 endpoints под `/api/v1/sync/**` (mTLS): 10 базовых async + `smart-cards/sign`, `cards/activate`, `cards/activate-vcm1`, `cards/by-uid`, `auth/root`, `terminals/{id}/event-watermark`
  - `GatewayApi` (Retrofit): terminal CRUD + reference data (regions/carriers) + `GET /api/v1/events/{eventId}`
  - `SyncWorker`: отправка PENDING событий на gateway (15 min periodic, one-shot on network restore)
  - `EventPollWorker`: polling SENDING событий (5 min periodic, `retryCount >= 20` → FAILED)
  - `DeltaSyncWorker`: дельта-запрос справочников (1 час periodic, one-shot через `WorkScheduler.requestDeltaSync`) → `POST /api/v1/sync/references/delta` → `DeltaSyncJobEntity` PENDING
  - `DeltaChunkPollWorker`: polling COMPLETED дельта-заданий (5 min periodic), скачивает чанки `GET /api/v1/sync/references/{eventId}/chunks/{n}` (application/x-protobuf), `ReferenceSyncStore.applyChunk` — атомарный накат в `reference_rows` + обновление `sync_meta` (MAX updated_at). JOB_TTL 24ч (просроченные удаляются).
  - `WatermarkSyncWorker`: периодический (60 мин) репорт event-watermark терминала
  - `FullDumpDownloadWorker`: полная выкачка (one-shot), поллит `GET /api/v1/events/{eventId}` (10с×60), качает ZIP по `s3Url` → `ZipInputStream` → `.pb` файлы → `applyFile`
  - `ReferenceSyncStore`: парсинг protobuf (`ru.asop.proto.v1.*File`), `applyChunk(DeltaChunk)` + `applyFile(fileName, byte[])`, `db.withTransaction` + sync_meta. **Protobuf НЕ lite**: `JsonFormat.printer()` + descriptor reflection (`Message`/`Descriptors`) отсутствуют в `protobuf-javalite`, поэтому в `app/build.gradle.kts` оставлены `protobuf-java` + `protobuf-java-util` (не трогать).
  - `WorkScheduler`: периодические DeltaSync 60м + DeltaChunkPoll 5м, one-shot delta, `enqueueFullDump`
  - `ReferenceSyncViewModel`: pendingDeltaCount, activeReferenceCount, `requestDeltaSync`/`requestFullSync`
  - `GpsTrackingService`: foreground service, `FusedLocationProviderClient`, 30s interval, batch threshold 10 → trigger sync
  - `NetworkMonitor`: `ConnectivityManager.NetworkCallback` → one-shot sync on network restore
  - `CertificateService`: ECC P-256 keypair generation, `POST /cert-sign`, event polling, PEM store. После успешного получения сертификата загружает публичный RSA-PSS ключ сервера (`GET /api/v1/keys/public` → GatewayApi) и сохраняет в SyncPreferences (`serverPublicKey`). `terminalSerial` = `Settings.Secure.ANDROID_ID` (через `TerminalViewModel.getAndroidId(application)`). Смена ANDROID_ID = новый терминал.
  - `SignatureVerifier` (`@Singleton`): верификация RSA-PSS-SHA256 подписи cardIdentity. Загружает публичный ключ из SyncPreferences, парсит proto CardIdentity из File 0, строит canonical JSON (тот же порядок ключей, что у сервера), верифицирует подпись из File 1. Используется в CardReadScreen для операций чтения карты. Не вызывается при активации новых карт.
  - `SyncViewModel` + обновлённый `MainScreen`: sync status card, pending badge, GPS toggle, manual sync button
  - **Экран ожидания пассажиров (TAP_PASSENGER, OpenTripScreen)**: шапка с контекстом рейса — «Маршрут: №X Имя» (`resolveTripContext`: path→route JOIN по reference_rows, fallback pathLabel) и «Водитель: ФИО» (openedByUserId → asop_users); деталь льготной карты включает остаток: «Льгота: X. Поездок на карте: N» (даже когда списания не было). Возврат на экран пассажирских тапов после drawer-навигации: drawer → «Открыть рейс» — auto-switch при открытом рейсе (не закрывает его повторно)
  - `TerminalNavHost`: `startDestination = "welcome"` — всегда сначала показывается `WelcomeScreen` (без auto-навигации). Если `terminalId != null` → кнопка «Войти» → `main`; иначе → «Настроить сертификат» → `provisioning`. `LaunchedEffect` при старте молча вызывает `loadTerminal(tid)` (если `certificateReady && tid != null`), но НЕ навигирует — пользователь сам шлaп на «Войти». При `certificateReady && terminalId == null` → экран `registration`.
  - **Registration guard (`ui/TerminalRegistrationGuard.kt`)**: `RequireTerminalRegistration(isRegistered, onNavigateToCertificate?, title, message, buttonLabel) { content }` — если не зарегистрирован, показывает full-screen warning с кнопкой (без auto-навигации), иначе рендерит `content`. Применяется к `open-shift`, `card-activation`, `top-up`. **open-shift** — два branch: `terminalId == null` → warning+кнопка (к сертификату); терминал зарегистрирован но нет интернета (`ConnectivityManager` NET_CAPABILITY_INTERNET) → warning без кнопки. **НЕ** применяется к `open-trip`/`close-shift`/`close-trip` (offline OK, см. промпт 011).
  - `WelcomeScreen` (`ui/WelcomeScreen.kt`): full-screen старт, «Добро пожаловать»/«Терминал не зарегистрирован», кнопка «Войти»/«Настроить сертификат».
  - `RegistrationScreen`: серийный номер (`ANDROID_ID`) — read-only; пользователь вводит регион (dropdown), перевозчика (dropdown), часовой пояс (device default), модель (опц.), инвентарный номер (обяз.). После успешной регистрации `TerminalViewModel.registerTerminal` сохраняет `response.terminal.id` через `SyncPreferences.setTerminalId(...)`. В запросе передаются `carrierId`, `timezone`, `terminalId`.
  - **Полный сброс локального состояния при повторной регистрации** (`service/LocalStateResetter.kt`, `wipeLocalState=true` в `registerTerminal`): вызывается ПОСЛЕ успешного ответа сервера (иначе сброс при упавшей сети снёс бы данные терминалу впустую). Порядок: `WorkManager.cancelAllWork()` (с ожиданием завершения отмены — иначе воркер успеет записать данные после очистки) → `PendingEventPoller.stop()` → `GpsTrackingService.stop()` → одна транзакция Room (`withTransaction`) чистит `pending_events`, `sessions`, `transactions`, `trip_payments`, `delta_sync_jobs`, `terminal_keys` и `sync_meta` → `poller.start()` + `WorkScheduler.startWorkers()`. Watermark = 0 → следующая дельта забирает **все** справочники заново. Случай «после `down -v` сервер откатился на 1891, а терминал хранил watermark 3801» → вечные 0 чанков дельты + очередь SENDING/FAILED на 10+ тыс. событий, из-за чего `FullDumpDownloadWorker` не доходил до опроса события. Свежая регистрация (`terminalId == null`, путь из `welcome`/`provisioning`) сбрасывает молча; из drawer (терминал уже зарегистрирован) — только после `AlertDialog`-подтверждения. Метки «Регион/Перевозчик» на главном экране резолвятся из `reference_rows`, поэтому `TerminalViewModel` пересчитывает их через `combine(regionId, carrierId, referenceRowDao.observeActiveCount())`, а в `resolveReferenceName` `CancellationException` пробрасывается вручную (иначе `runCatching` глушит отмену и метка залипает на «—»).

  **Permissions:** `INTERNET`, `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_LOCATION`, `NFC`
  
  **Целевое устройство:** Feitian F20 — см. раздел «Target device» выше.

  **NFC DESFire-зонды** (`nfc/DesfireCardReader.kt` + `nfc/DesfireAuthProbe.kt`, экран «Прочитать карту» в drawer):
  - Только **read-only** команды — ни одной пишущей (нет ChangeKey/CreateApplication/WriteData/FormatPICC). Не портит проверяемые карты, включая боевые с реальными ключами. Неудачная auth ничего не «сжигает» — состояние сессии исчезает при снятии карты с поля.
  - **Native опкоды DESFire** (ВАЖНО: ранее DeepSeek использовал неверные опкоды и сделал неверные выводы о карте-клоне — см. ниже): `GetVersion` 0x60, `GetFreeMemory` 0x6E, `GetApplicationIDs` 0x6A, `GetCardUID` 0x51, `SelectApplication` **0x5A** (не 0x6C = GetValue!), `GetKeySettings` **0x45** (не 0x6F = GetFileIDs!), `GetKeyVersion` 0x64, `AuthenticateAES` **0xAA** (не 0x1A = AuthenticateISO/3K3DES!), `AuthenticateISO` 0x1A, `GetCardCertificate` 0x65 (EV2/EV3), `Read_Sig` 0x3C (EV2/EV3), `GetMoreFrames` 0xAF, статус-байты 0x00=OK / 0xAF=more / 0x1C=IllegalCommandCode / 0x40=NoSuchKey / 0xAE=AuthError / 0x7E=LengthError / 0x9D=PermissionDenied/NoSuchApp / 0xC1=FileNotFound / 0x0C=NoChanges / 0x9E=OutOfEeprom / 0xFD=AuthRequired.
  - **Genuinity-эвристика** (`genuinityReasons`): оригинал NXP = vendor 0x04, subtype 0x01-0x03 (EV1/EV2/EV3), hwMajor ≤ 9, protocolCode 0x01 (ISO14443-A), на неизвестную команду (0x77) отвечает 0x1C (Illegal Command Code). **Код памяти НЕ признак клона** — `0x1A` = `2^(0x1A>>1)` = 8 КБ (корректное значение); утверждения про «64 МБ» были следствием ошибки декодера (`2^code` вместо `2^(code>>1)`). Клон-признаки: hwMajor=51, protocolCode=0x05, 0x77 → 0x7E (Length Error вместо Illegal Command Code), GetVersion(60) ≠ GetVersion(60 00) по фреймингу, hwSubtype ≠ swSubtype (EV1 HW + EV3 SW — клон склеил поля).
  - **ECC-тест** (окончательный): `GetCardCertificate (0x65) → 0x1C` = карта не EV2/EV3, ECC-ядра нет → GenerateKeyNew (0xC4 ECC P-256) и асимметричная аутентификация невозможны. `Read_Sig (0x3C) → 0x0C` подтверждает.
  - **AES-зонд**: `AuthenticateAES(0xAA, keyNo)` для keyNo 0..3. 0x1C = AES-ядра нет; 0xAE = команда известна, но auth не пройдена (ключ не того типа / не существует). Если key 0 = 3K3DES (подтверждено рукопожатием 0x1A), то 0xAE для key 0 — ожидаемо (ключ не AES-типа), не признак отсутствия AES. Для key 1..3: `0xAF + 16 байт` = **AES-ядро есть**, ключ существует (16 байт = AES-блок); step2 → 0xAE = ключ не дефолтный нулевой. **Полный handshake**: step1 `AA KeyNo → AF <16>=E_K(RndB)`, step2 `AF <32>=E_K(RndA‖RotL(RndB))`, card → `E_K(RotL(RndA))`. Использовать `unwrapFrame` (не `readResponse`!) — 0xAF здесь = «auth in progress», не «fetch more frames».
  - **Урок DeepSeek**: первая фактура «SelectApplication → 0x7E / GetKeySettings → 0x9D / AuthenticateAES → 8 байт мусора» была основана на неверных опкодах (0x6C/0x6F/0x1A вместо 0x5A/0x45/0xAA). Реальные результаты: SelectApplication → 0x00, GetKeySettings → 00 0F 01, 0x1A → 0xAF + 8 байт (корректный 3K3DES challenge, рукопожатие пройдено). Финальный вывод «карта не подходит для ECC» остаётся верным (GetCardCertificate → 0x1C), но 4 из 5 промежуточных доказательств были ошибочными. Утверждение «в карте нет AES» **также неверно** — AES-ядро есть (0xAA на key1/2/3 → 0xAF + 16 байт challenge), но ключи не дефолтные нулевые (step2 → 0xAE).
  - **Тестовая карта-клон** (куплена в интернете, UID 04421332A02290): Non-genui по NXP TagInfo, клон под EV3 8K. **3K3DES работает** (рукопожатие 0x1A проходит, key0=0x00). **AES-ядро есть** (0xAA на key1/2/3 → 0xAF + 16 байт challenge), но ключи не дефолтные (handshake step2 → 0xAE). SelectApplication/GetKeySettings/GetKeyVersion работают. ECC **нет** (GetCardCertificate → 0x1C, Read_Sig → 0x0C). Для ASOP ECC-MVP **не подходит**; для AES-CMAC MVP — **возможно**, если узнать ключи key1/2/3 (установлены производителем клона); для 3DES MVP — **работает** на key0. Риск: нестабильность клона (поле теряется при долгой сессии transceive). Рекомендация: оригинальные NXP DESFire EV3 у авторизованного дистрибьютора.
  - **Активация карт** (`ui/screen/CardActivationScreen.kt` + `CardActivationViewModel.kt`, `nfc/DesfireCardWriter.kt`, `ru.asop.nfc.AsopCardType` из asop-nfc-lib, пункт «Активация карт» в drawer, промпт 005): считывает 14 типов карт АСОП (персонал/пассажиры, `requiresRoot` для Admin/SuperAdmin), root-логин через `POST /api/v1/sync/auth/root` (Keycloak password grant) или авторизация «картой-ключом» (перебор `terminal_keys` + нулевой — роль из `roles` identity, проверка `CardActivationMatrix.canAuthorize`). Целевая карта: нулевой мастер-ключ = новая карта, иначе чтение identity (working key). Затем формы (регион/организатор/перевозчик/дистрибьютор/КРС/ФИО-поиск по `reference_rows`, каскад по региону: carriers→`regionId`, organizers→`organizer_territories`+`territories`, users→`user_regions`) → `POST /api/v1/sync/smart-cards/sign` (RSA-PSS-SHA256 canonical JSON) + `POST /api/v1/sync/cards/activate` (регистрация на сервере) → прошивка `DesfireCardWriter.writeIdentity` (новая: ChangeKey slot0 → createApp ASOP AID 0xA05A01 → createStd file 0/1 → writeData 0x8D) или `reflashComplete` (existing). Прошивочные опкоды: `CreateStdDataFile` 0x6D, `WriteData` 0x8D, `AuthenticateISO` 0x1A — НЕ 0xCD/0x3D/0x3C.
- **MIFARE Classic активация** (`nfc/MifareClassicCardWriter.kt`, `CardActivationViewModel.kt`, промпт 008 VCM1 → промпт 009 clean-break): авто-детект технологии (`MifareClassic.get(tag) != null` → CLASSIC; `IsoDep.get(tag) != null` → DESFire; иначе UNSUPPORTED). Для Classic используется Android tech API `MifareClassic` (CRYPTO1 auth, `readBlock`/`writeBlock`/`authenticateSectorWithKeyA/B`). **Формат VCM1 на карте** (промпт 008, clean-break от SAC1): только sector 1 (3 data-блока 48 байт), без RSA-PSS подписи. Legacy-формат **SAC1** сосуществует в `MifareClassicCardWriter` (sectors 1–15, proto CardIdentity + сырая 256-байтная RSA-PSS подпись) для карт до clean-break. **Layout**: block 0 [4 bytes "VCM1" magic + 2 bytes bitmask UInt16 LE + 2 bytes tripsLeft UInt16 LE + 8 bytes reserved]; block 1 [16 bytes cardId UUID v7 binary MSB-first]; block 2 [16 bytes entityUuid binary ИЛИ zeros для PASSENGER_ANONYMOUS]. **Bitmask**: 14-bit (1<<ordinal для AsopCardType). Single-slot: only-1 entity UUID хранится для highest-set-bit role. **Промпт 009 multi-role restriction**: bitmask может содержать несколько битов, **только если все они соответствуют одному** `primaryEntityType` (напр. DRIVER + CARRIER_DISPATCHER оба → CARRIER — ОК; DRIVER + KRS_FOREMAN — ЗАПРЕТ, сервер throws `multi-role cards require same entityType`). **Identity-область**: только sector 1 (3 data + 1 trailer = 4 writes); sectors 2–15 NO-OP; sector 0 не трогаем (manufacturer). **Трейлер**: `KeyA(6) | AccessBits(4) | KeyB(6)` access bits `FF 07 80 69`. **Ключи**: из `terminal_keys` (24-байтный 3DES), Key A = `keyMaterial[0..5]`, Key B = `keyMaterial[6..11]`. **Сервер** (clean-break): `POST /api/v1/sync/cards/activate-vcm1` с `vcm1`-полем в `CardActivateRequest`. Card master-cardId: `(ASOP_CARD_MIFARES.UID → серверный cardId)` — server override clientside cardId если UID уже зарегистрирована. Терминал делает re-write block 1 с serverCardId при `cardIdOverridden=true`. **Промпт 009 entityType enum**: после clean-break только `"userId"` или `"none"` (`EntityType.USER`, `EntityType.NONE` — другие значения enum удалены). Routing по carrier/region/КРС выполняется через JOIN `ASOP_CARD → ASOP_USERS → ASOP_USER_REGIONS/CARRIERS/ORGANIZERS` по `USER_ID`, не по колонкам `ASOP_CARDS.REGION_ID/CARRIER_ID/...` (которые остаются NULL для VCM1-карт, только для backward-compat с DESFire legacy). **ASOP_CARD_MIFARES.IDENTITY_JSON** для VCM1: `{"format":"VCM1","formatVersion":1,"bitmask":N,"activatedAt":"...","entity":{"type":"userid","id":"..."}}` или без `entity` для PASSENGER_ANONYMOUS. **IDENTITY_SIGNATURE** = NULL (VCM1-flow). **Без подписи**: server-side `(uid, cardId)` whitelist при последующих sync-командах (transaction, GPS, etc.) обеспечивает protection. **PASSENGER (опц. region filter)**: dropdown `regionId` показывается, но не обязателен; без выбора пользователи системы не фильтруются по региону. **PASSENGER_ANONYMOUS**: единственная роль без userId, entity=null (16 zero bytes на карте). **DESFire-flow нетронут**: маршрутизация по `CardTech` в `CardActivationViewModel` идентифицирует tech один раз, дальше dispatch в `provisionDesfireCard` (legacy signature) или `provisionClassicCard` (VCM1). **Sync-команды** теперь опционально несут `cardId` (последнее tap-значение из `SyncPreferences.lastCardId`) для server-side whitelist, без breaking existing payloads (nullable field). **Промпт 009 фикс bind chain (важно)**: `DatabaseClient.bind()` / `bindNull()` возвращает **новый immutable spec** — обязательно сохранить результат в `specWithUser`, иначе kazvin: «No parameter specified for [userId]» → 500. В `updateCardEntityForVcm1` теперь явно `specWithUser = if (uid != null) specWithUser.bind("userId", uid) else specWithUser.bindNull("userId", UUID::class.java)` перед `.fetch().rowsUpdated()`. **Defense-in-depth** `userIdExists(UUID)` в `CardActivationService` проверяет существование userId в `ASOP_USERS` перед записью в VCM1-карту. Без этого можно записать orphan userId (напр. user удалён из БД после restart) → JOIN `ASOP_CARD → ASOP_USERS` возвращает 0 строк → routing/transactions ломаются.

  **Full dump = атомарная ЗАМЕНА справочников** (`ReferenceSyncStore.applyFullDump`): все .pb парсятся → в одной транзакции `clearAll` reference_rows → накат чанками → watermark = MAX(version) свежих строк. Мёртвые строки прошлых выкачок не остаются. **Сценарий «watermark впереди сервера»**: после `down -v` (пересоздание БД) терминалы со старым watermark (версии старой БД) получают от дельты 0 чанков навсегда — лечится только «Полной выкачкой» (она сбрасывает watermark на актуальный серверный MAX). Диагностика: orchestrator-лог `Delta command received: lastVersion=X` при серверном `asop_delta_version_seq` < X.

  **Sync flow:**
  ```
  Offline:  UI → Room (PendingEvent PENDING)
            GPS → Room (PendingEvent PENDING)
  Online:   NetworkCallback → SyncWorker → POST /sync/** → 202 + eventId → SENDING
            EventPollWorker → GET /events/{eventId} → 200 COMPLETED / 422 FAILED

  Delta:    DeltaSyncWorker (60m) → POST /sync/references/delta → DeltaSyncJob PENDING
            DeltaChunkPollWorker (5m) → GET .../{eventId}/meta + /chunks/{n} → applyChunk → reference_rows + sync_meta
  Full:     FullDumpDownloadWorker → GET /events/{eventId} (10с×60) → ZIP по s3Url → applyFile
  ```

- **`frontend/android-test/`**: проверочное Android-приложение (Kotlin + Compose, тот же debug-ключ), НЕ содержит mTLS/SyncApi — только сверка `reference_rows` через ContentProvider `android-terminal` (permission `ru.asop.terminal.provider.READ`). Кнопки: «Тест дельта инкремента 1/2», «Получить все данные».
  - **Ethalon JSON**: `assets/expected-1.json` (~746 КБ) — в git; `expected-2.json` (~40 МБ) и `expected-all.json` (~47 МБ) — **gitignored** (не пушить!).
  - **Регенерация ethalon** (после каждого дельта-состояния БД):
    ```bash
    # ожидаемое состояние БД после seed-data.sql + seed-data-delta-1.sql:
    docker exec -i -e PGPASSWORD=asop docker-postgres-1 bash < infrastructure/docker/generate-ethalon.sh \
      > frontend/android-test/app/src/main/assets/expected-1.json
    # после + seed-data-delta-2.sql → expected-2.json; после + seed-data-delta-3.sql → expected-all.json
    ```
  - Сборка: `cd frontend/android-test && ./gradlew :app:assembleDebug` (APK `app/build/outputs/apk/debug/app-debug.apk`). Чистый Kotlin-модуль — классы в `app/build/tmp/kotlin-classes/debug/`, директории `javac/` не будет.
- В Vite dev mode (`npm run dev`) проксирует `/api` → `http://localhost:8080` (gateway)
- `useCommand` hook — паттерн 202 + polling для команд записи
- API-клиент через axios, BASE=`/api/v1`, авторизация через Bearer token из oidc-client-ts
- Страницы: Login, Callback (OIDC), Dashboard, Users, Terminals, Cards, Carriers, TIDs, CardsDistributors, Contracts, Regions, Territories, Organizers, Routes, FareZones, TransportStops, Vehicles, Paths, Schedule, Sessions (иерархия смен/рейсов + валидации), UserBenefits (назначение льгот пользователям: фильтр по региону, поиск по имени), LiveMap (Карта ТС, `/live-map`), RouteEditor (Редактор маршрута, `/route-editor`), TripRegistrationsReport («Реестр поездок», `/reports/trip-registrations`), ShiftReport («Отчёт по сменам», `/reports/shifts`), ShiftListReport («Список смен», `/reports/shift-list`), BenefitReport («Сводный, льготники», `/reports/benefit-trips`) — см. «Отчёты»
- **`frontend/passenger-app/`**: пассажирское Android-приложение (Kotlin + Compose + osmdroid + Hilt + Moshi + Retrofit) — публичный контур `/api/v1/public/**` с API-ключом; live-карта ТС и остановки. Подробно — раздел `GPS-трекинг, live-карта и пассажирское приложение` ниже.
- **`frontend/android-distributor/`** (standalone Gradle-сборка, `namespace ru.asop.distributor`, `includeBuild("../android-nfc")`, БЕЗ Hilt — ручной DI через `AppGraph`): приложение дистрибьютора карт (выдача/пополнение VCM1), sibling-композит `android-nfc`. Серверный контур — **прямые mTLS `/api/v1/sync/distributor/**`** (НЕ orchestrator delta, НЕ proto):
  - `POST /api/v1/sync/distributor/register` → terminal-service `POST /api/v1/distributor-terminals/register` — идемпотентный upsert `ASOP_DISTRIBUTOR_TERMINALS` по `TERMINAL_SERIAL` (201 create / 200 update / 400 новый serial без `cardsDistributorId`+`paymentProviderId`; `terminalNumber` default = serial).
  - `GET /api/v1/sync/distributor/regions` и `GET /api/v1/sync/distributor/cards-distributors` — **permitAll** в gateway (Order(1) mTLS-цепочка), потому что дистрибьютор ещё не имеет mTLS-сертификата на момент первичной настройки.
  - `GET /api/v1/sync/distributor/keys/delta` → admin `GET /api/v1/asop-keys/delta`; `GET /api/v1/sync/distributor/tariffs/delta` → card `GET /api/v1/tariff-rates/delta` — JSON-keyset pull (тот же `versionSince`, что у оркестратора). Ошибка мастера → 502.
  - `asop_keys`/`asop_tariff_rates` — GLOBAL_TABLES, distributor тянет целиком (scope-фильтрация не нужна). `ASOP_DISTRIBUTOR_TERMINALS` не delta: нет VERSION/DELETED_AT.
  - **Идентичность — отдельный distributor cert-sign** (2026-09-20): `POST /api/v1/distributor-terminals/cert-sign` (open HTTPS + HMAC `X-API-Key`/`X-Timestamp`/`X-Signature`, `CertSignHmacFilter` допускает оба пути `…/terminals/cert-sign` и `…/distributor-terminals/cert-sign`; `SecurityConfig` Order(3) permitAll для POST). `CertSignRequest`/`CertSignRequested`/`CertIssued` получили флаги `distributor`/`cardsDistributorId`/`paymentProviderId` (греют дверь и в `render-модуль`). Сага: gateway `CertCommandService.publishDistributor` → Kafka `asop.terminal.cert.commands` → crypto (>distributor passthrough) → `asop.terminal.cert.issued` → terminal-service `CertCommandService.handleDistributor` upsert'тит `ASOP_DISTRIBUTOR_TERMINALS` (НЕ `ASOP_TERMINALS`, НЕ `ASOP_TERMINAL_CERTS`) и эмитит `CertStored` с `certId = UuidUtils.newId()` (сервер-side сертификат не хранится). **ВАЖНО**: `uq_distributor_terminals_provider_id` (UNIQUE `PAYMENT_PROVIDER_ID`) — на каждую строку нужен уникальный provider. Дистрибьютор формирует `paymentProviderId = "${PAYMENT_PROVIDER_ID}-${serial.takeLast(6)}"` (`ProvisionSyncManager.providerId`), иначе повторная регистрация другого терминала/приложения с тем же base-провайдером падает с 422.
  - `SyncStore` (DataStore: serial, distributor_terminal_id, last_keys_version, last_tariffs_version, keys_json, tariffs_json, synced_at_ms), `ProvisionSyncManager` (certify → poll 4-hop → register → delta → merge). `KeyProvider`/`TariffProvider` переписаны на `sync_store` (defaultFare = min(price) live-записи с carrierId/zoneId/pathId = null → fallback 30.0). **Гэп (dev OK, prod TODO)**: прямой `keys/delta` отдаёт `KEY_MATERIAL` = RSA-шифротекст (базиться публичным ключом сервера), а `KeyProvider` пытается AES-GCM-дешифровать через `TerminalKeyCryptor` → `decrypt key … failed` и `candidateKeys()` откатывается на `DEV_KEY(24) + ZERO_KEY(6)`. В dev-режиме `DEV_KEY` (`AAECAwQFBgc…` = 00..17) совпадает с dev-ключом crypto, поэтому тап работает; для prod нужен RSA→AES-GCM-трансформ (как `KeyService` оркестратора) до `mergeKeys`.
  - BuildConfig: `GATEWAY_BASE_URL` (`gateway.host` из `local.properties`, default `10.0.2.2`), `CERT_SIGN_API_KEY`/`CERT_SIGN_HMAC_SECRET` (dev-дефолты = gateway `asop.cert-sign-api-keys`), `DISTRIBUTOR_CARDS_DISTRIBUTOR_ID` (default сид Крыма `00000000-0000-0000-0000-112000000300`), `PAYMENT_PROVIDER_ID` (default `MOCK`). Moshi — рефлексия (`KotlinJsonAdapterFactory`), без kapt/codegen.
  - Отдельный док: `doc/payment-plan.md` → «Статус Фазы 5».

- **`frontend/android-payment/`** (`ru.asop.payment`, app-payment — банковская плата на F20, отдельный APK): свои `cert/CertManager` (алиас `asop_payment_cert`), `cert/AsopKeyManager`, `network/CertSignHmacInterceptor`, `network/ProvisioningManager`, `network/AcquirerReportClient`. **mTLS переиспользует distributor cert-sign** (крёст решение): `POST /api/v1/distributor-terminals/cert-sign` с `distributor=true` + свой `PAYMENT_PROVIDER_ID=MOCK-PAY` и **префикс serial `PAY-<ANDROID_ID>`** (чтобы `findByTerminalSerial` не слил в одну строку с distributor — тот же `ANDROID_ID` из-за общего debug-ключа) → вторая строка `ASOP_DISTRIBUTOR_TERMINALS`. После COMPLETED цепочка PEM кладётся в `CertManager`, ставится `DistributionConfig.setPaired(true)`. `AcquirerReportClient` постит `POST /api/v1/payment/report` по клиентскому сертификату (OkHttp + `AsopKeyManager`, trust-all MVP); до pairing — `DEFERRED` (store-and-forward). Запуск provisioning — `PaymentApp.onCreate` (бэкграунд-поток). BuildConfig: `CERT_SIGN_API_KEY`/`CERT_SIGN_HMAC_SECRET`/`DISTRIBUTOR_CARDS_DISTRIBUTOR_ID`/`PAYMENT_PROVIDER_ID`(default `MOCK-PAY`); OkHttp добавлен в deps (раньше не было Retrofit/OkHttp — только org.json). **Стабильность (2026-10-06/18)**: (1) FGS `service/PaymentServerService.kt` (тип `specialUse`, НЕ `dataSync` — у того на targetSdk 35 лимит 6 ч/сутки; `START_STICKY`, нотификация `payment_server`) стартует из `PaymentApp.onCreate` и удерживает `LocalPaymentServer` живым против **App Freezer** Android 12+ (замороженный процесс не `accept()`ит `/pay` → «Нет связи с app-payment»); при запрете background-FGS — fallback на прямой `server.start()`; в Manifestе `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` вместо `FOREGROUND_SERVICE_DATA_SYNC`. (2) **Background bootstrap (2026-10-18)**: `PaymentClient` перед `POST /pay` шлёт **broadcast** `ru.asop.payment.ACTION_START_SERVER` (explicit, `package=ru.asop.payment`). В app-payment `PaymentServerBootReceiver` получает его и поднимает `LocalPaymentServer` + `PaymentServerService` без Activity/UI, не переключая задачу на передний план. Дистрибьютор ждёт 600 мс и делает `POST /pay` по loopback; retry 3× при неудаче. Manifest: receiver `exported=true` с permission `ru.asop.permission.START_PAYMENT_SERVICE` (signature-level); дистрибьютор декларирует `<uses-permission android:name="ru.asop.permission.START_PAYMENT_SERVICE" />`. (3) **ANR-фикс**: весь I/O (FTSDK bind, EMV, Room) из main thread перенесён в `Dispatchers.IO` (`handleHandoff` через `lifecycleScope.launch`, `PoCViewModel.refresh/pay` через `withContext`) — раньше `runBlocking` на main блокировал input dispatch; кнопка «Выполнить платёж» блокируется на время платежа (`processing`). (3) `CardProbe`: negative-cache `FAIL_COOLDOWN_MS=60с` после полной неудачи bind (на устройствах без FTSDK — Samsung — callback не приходит вообще, каждый вызов ждал бы полный таймаут) + latch 10 с (main) / 12 с (bind-поток) вместо 25/20 с.
- **Глобальный фильтр** (правая панель `GlobalFilterPanel`, контекст `GlobalFilterContext`, persist в localStorage `asop.globalFilter`): регион/перевозчик/дистрибьютор. Применяется на ВСЕХ страницах со scope-данными — server-side через query-параметры list-endpoint'ов (`regionId`/`carrierId`/`cardsDistributorId`): carriers, tids, terminals, cards, contracts, organizers, services, admin-users, user-roles, user-carriers, user-regions + все 11 ресурсов route-service (`listFiltered` в GenericRouteRepository: REGION_ID_TABLES — прямой фильтр, CARRIER_ID_TABLES — carrier_id ИЛИ carriers-региона, path-benefits/contract-routes — JOIN). Sessions/UserBenefits/ConfigParams/BenefitSteps — client-side. Локальные фильтры региона (Territories/Benefits/Services) ограничены глобальным (effectiveRegion). Глобальные справочники (regions, roles, card-types, tariff-types, session/event/transaction-types, vehicle-types/models, asop-keys) фильтром не затрагиваются. Латентный баг /services?regionId (бэкенд игнорировал параметр) исправлен.
- Язык UI: русский (для переключения на английский нужен i18n — react-intl/i18next)

### Kafka topic naming

Pattern: `asop.{domain}.{commands|events}` — see `KafkaTopic` object in `asop-common`. For example: `asop.carrier.commands`, `asop.session.events`, `asop.terminal.cert.commands` (gateway→crypto), `asop.terminal.cert.issued` (crypto→terminal), `asop.terminal.cert.events` (terminal→gateway). Delta sync: `asop.delta.commands` (gateway→orchestrator, `DeltaSyncCommand`), `asop.delta.full.commands` (gateway→orchestrator, `FullSyncCommand`).

### Delta sync flow (incremental reference data)

```
Android → POST /api/v1/sync/references/delta (mTLS, body {terminalId, lastVersion}) → 202 + X-Event-Id
       ↓
Gateway DeltaReferenceController → TerminalResolver (terminalId → carrierId → regionId)
                                 → DeltaCommandService → Kafka asop.delta.commands
       ↓
orchestrator-service DeltaCommandConsumer → опрашивает мастер-сервисы GET /api/v1/{resource}/delta (keyset: versionSince)
                                         → Protobuf rows (asop-proto) → чанки 50 КБ в Redis asop:event:{id}:chunk:{n} + meta
                                         → EventService.complete(eventId, {totalChunks,totalBytes})
       ↓
Android поллит GET /api/v1/events/{eventId} → 200 → GET /api/v1/sync/references/{eventId}/meta (totalChunks)
       → GET /api/v1/sync/references/{eventId}/chunks/{n} (application/x-protobuf) → атомарный накат в Room

Full: POST /api/v1/sync/references/full → asop.delta.full.commands → orchestrator собирает ZIP .pb файлов
      → MinIO asop-sync bucket (anonymous download) → complete({s3Url}) → Android качает ZIP по s3Url.
```

**Master-service `/delta` endpoint'ы** (sync GET, поддерживают `versionSince`, `includeDeleted`, `limit`, фильтры `carrierId`/`regionId`/`userIdsIn`):
- admin-service (8091): regions, territories, organizers, organizer-territories, roles, card-types, tariff-types, session-types, event-types, transaction-types, transaction-results, services, benefits, benefit-steps (через `DeltaSupport` + `R2dbcEntityTemplate`). **Промпт 010**: territories — direct `Criteria.where("region_id")`; organizers через `OrganizerDeltaQuery` (DatabaseClient + EXISTS через `organizer_territories→territories.region_id`); organizer-territories через `OrganizerTerritoryDeltaQuery` (JOIN `territories.region_id`); benefit-steps через `BenefitStepDeltaQuery` (JOIN `benefits.region_id`).
- carrier-service (8087): carriers, tids, contracts, cards-distributors (`DeltaSupport`)
- route-service (8092): 13 ресурсов через `GenericRouteRepository.findDelta`. **Промпт 010**: `ResourceInfo.regionJoinClause` добавлен, `findDelta` использует JOIN для `contract-routes` (`JOIN ASOP_ROUTES`) и `path-benefits` (`JOIN ASOP_PATHS→ASOP_ROUTES`). SELECT через explicit `selectColumns` ASOP_TABLE.column чтобы избежать ambiguity.
- user-service (8082): admin-users (с UNION-фильтром по user-carriers/user-regions), user-roles, user-carriers, user-regions (camelCase алиасы через DatabaseClient). **Промпт 010**: user-roles через explicit JOIN `ASOP_USERS` + EXISTS `ASOP_USER_REGIONS` в `UserRoleController`. **Region-каскад через перевозчиков**: пользователь «в регионе» если он в `user_regions` региона ИЛИ привязан к любому перевозчику региона (`user_carriers → carriers.region_id`) — во всех трёх endpoint'ах (admin-users/user-roles/user-carriers /delta). Иначе терминал, привязанный к carrier A, не видел пользователей нового carrier B того же региона (пустой dropdown при активации карты). **Важно (user-carriers /delta)**: orchestrator для FILTERED_TABLES шлёт ОБА параметра (carrierId терминала + regionId); в user-carriers они объединяются через **OR** (carrier терминала ∪ перевозчики региона) — AND вырождает фильтр в «только carrier терминала» и связки user↔carrier других перевозчиков региона не доезжают до терминала. **Семантика list vs delta (web-admin)**: plain `GET /admin-users?regionId&carrierId&cardsDistributorId` (UserAdminService.list) — **строгий AND** без escape-hatch'а для админ-ролей (фильтр-панель сужает список); `/delta` — OR + глобальные админ-роли (терминал региона видит всех своих + root-админа). **Авто-привязки при создании (UsersAdminPage)**: create с глобальным фильтром шлёт `regionIds/carrierIds/cardsDistributorIds` из фильтра — `writeAssociations` создаёт привязки вместе с пользователем. **Update профиля трогает ТОЛЬКО профиль** (имя/инициалы/телефон): привязки и Keycloak-роли НЕ перезаписываются (раньше update молча сносил все привязки через clearAssociations + removeAllRoles). **Баги-фиксы create**: (1) `insertBatch` — `DatabaseClient.bind()` возвращает новый immutable spec, результат bind'ов обязателен к сохранению (иначе «No parameter specified for [v2_0]»); (2) в `keycloak_id` раньше писался email вместо реального UUID из Keycloak (writeUserToDb до createUser) — теперь БД пишется после создания Keycloak-пользователя с настоящим keycloakId; (3) `KeycloakAdminService.updateUser` меняет email/username только при явном email (смена username при каждом update → 400 от Keycloak). **Уникальный телефон**: partial unique index `uq_users_phone ON asop_users (PHONE) WHERE PHONE IS NOT NULL AND PHONE <> '' AND DELETED_AT IS NULL` — уникальность только среди живых (soft-deleted телефон освобождается); duplicate → 409 «Пользователь с таким телефоном уже существует» (user-service `config/ExceptionHandler.kt` — DataIntegrityViolation по именам констрейнтов → 409, IllegalArgumentException → 400). То же в user-roles: list с regionId — region-каскад (user_regions ∪ carriers-региона). **User-roles list ведётся ОТ ASOP_USERS (LEFT JOIN)**: пользователи без ролей видны с пустой roleId («— без роли») — чтобы роль можно было назначить из UI. **Единая концепция ролей**: роли — одно множество; карта — носитель части ролей. При активации VCM1-карты `CardActivationService.syncUserRolesFromCard` **аддитивно** дописывает роли из bitmask в `ASOP_USER_ROLES` (ON CONFLICT оживляет soft-deleted; роли НЕ снимаются — у человека может быть несколько ролей из разных источников; PASSENGER_ANONYMOUS не синкается). Роль DRIVER, назначенная через карту, видна в web-admin «Роли пользователей» как обычная роль. **Привязки пользователя**: перевозчики — несколько (PK user_id+carrier_id), регионы — несколько (PK user_id+region_id), дистрибьюторы карт — несколько (`ASOP_USER_CARDS_DISTRIBUTORS`, PK user_id+cards_distributor_id), КРС — несколько (`ASOP_USER_KRS`, PK user_id+audit_service_id, КРС = ASOP_AUDIT_SERVICES). Таблицы добавлены в v001 + soft-delete/delta-триггеры; CRUD: `user-service` `UserDistributorController` (`/api/v1/user-distributors`) и `UserKrsController` (`/api/v1/user-krs`) — list/create/delete + `/delta` (без region/carrier-фильтра, таблицы маленькие); create идемпотентен (ON CONFLICT оживляет soft-deleted). Gateway: `user-distributors`/`user-krs` → user-service. web-admin: страницы «Дистрибьюторы пользователей» / «КРС пользователей». **Семантика «админ везде где торчит»**: роль задаёт тип админства, привязки задают scope — DISTRIBUTOR_ADMIN с 3 дистрибьюторами админит все 3; фильтр `GET /admin-users?cardsDistributorId` находит пользователей по user_cards_distributors (строгий AND вместе с region/carrier). Терминальный delta-sync user_distributors/user_krs пока НЕ настроен (proto/MasterRegistry) — web-admin only.
- card-service (8086): cards, card-mifares, card-banks, card-tariffs, blacklists, user-benefits, tariff-rates (фильтр `userIdsIn` через `@Query`; для mifares/banks/tariffs/blacklists — JOIN ASOP_CARDS на user_id; tariff-rates без user-фильтра)

**Промпт 010 важные тех.детали:**
- Custom `@Query` returning `Flux<Entity>` плохо мапится с Spring Data R2DBC — для сложных JOIN лучше делать explicit DatabaseClient + `.map { row -> ... }.asUuid(value)` (R2DBC PostgreSQL driver отдаёт UUID типом, не String).
- `.bind("name", null_value)` падает — нужно `if (v != null) spec.bind(...) else spec.bindNull(name, Class::javaObjectType)`.
- Все WHERE используют префикс таблицы (`ASOP_TABLE.column >= `) во избежание ambiguity при JOIN.
- Когда ResourceInfo имеет `regionJoinClause != null` и regionId != null, `findDelta` подставляет JOIN вместо `region_id = :regionId`.
- 7 таблиц теперь реально фильтруются: `asop_territories` (direct), `asop_organizers` (EXISTS), `asop_organizer_territories` (JOIN territories), `asop_benefit_steps` (JOIN benefits), `asop_contract_routes` (JOIN routes), `asop_user_roles` (JOIN users+EXISTS user_regions), `asop_path_benefits` (JOIN paths→routes).

### MinIO

- `minio` (9000 API / 9001 console) + `minio-init` (создаёт bucket `asop-sync`, `mc anonymous set download`) в docker-compose. Образы: `minio/minio:RELEASE.2024-10-13T13-34-11Z` (старый `2024-09-07` тег не существует) + `minio/mc:latest`. Healthcheck minio использует inline `mc alias set health ... && mc ready health`; minio-init ретраит коннект до 30 раз перед `mc mb`.
- Оркестратор грузит `full_{eventId}.zip` в `asop-sync`; gateway `GET /api/v1/sync/references/{eventId}/download` проксирует стрим из MinIO по `resultData.s3Url` (терминал качает ZIP через gateway mTLS, наружу MinIO не выставляется)
- Ключи: `S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET` (defaults `http://minio:9000`, `asop`, `asop-secret`, `asop-sync`)

## Key conventions

- **All IDs** = UUID v7 via `UuidCreator.getTimeOrderedEpoch()` (`UuidUtils.newId()`)
- **REST prefix**: `/api/v1/{resource}`
- **Gateway returns**: `202 Accepted` + `X-Event-Id` header + `AcceptedResponse` body (with `eventId`, `topic`, `acceptedAt`, `locationHint`)
- **API modules** contain only interfaces + DTOs, no implementation. Package: `ru.asop.api.{domain}`.
- **Service packages**: `ru.asop.{domain}` (e.g. `ru.asop.gateway`, `ru.asop.crypto`)
- **Liquibase migrations**: единый changelog в `infrastructure/db-migrations/` → `migrations/v001-init.yaml` → `v001-init.sql` (67 таблиц + функции + seed roles). Выполняется отдельным Docker-контейнером `liquibase:4.27` после `postgres:healthy`. Сервисы НЕ содержат Liquibase/DataSource/JDBC (только R2DBC).
- **Liquibase «один changeset на стадию разработки»**: на этапе разработки (dev) используют **только ОДИН changeset** `id: v001-init` — без v002+, без новых changeset'ов. Правки схемы вносятся в тело этого единственного changeset, а не добавлением новых changeSet. **Внутри `v001-init` может быть сколько угодно `changes`** — в частности несколько `sqlFile`-блоков (schema, functions/triggers, seed), каждый со своим файлом. Это позволяет дробить большой DDL на части без плодящихся changeset'ов. Production-статирование (не в этой фазе) — отдельный фикс changelog'а, при разработке так не делают.
- **asop_schema.sql** — первичный источник DDL, из него копируется `v001-init.sql` (исполняемый Liquibase changeset). Не монтируется в init скрипты.
- **idempotent FK**: PostgreSQL **НЕ поддерживает** `ALTER TABLE ... ADD CONSTRAINT IF NOT EXISTS` (синтаксическая ошибка `syntax error at or near "NOT"`!). Использовать обёртку `DO $body$ BEGIN ... EXCEPTION WHEN duplicate_object THEN NULL; END $body$;`. `IF NOT EXISTS` валиден только для `ADD COLUMN`/`CREATE TABLE`/`CREATE INDEX`.
- **Liquibase quirks**: `$$` → `$body$` (dollar quoting), `splitStatements: false` для sqlFile (JDBC сам разбивает), `relativeToChangelogFile: true` во всех include.
- **v002-terminal-certs влит в v001**: DDL для ASOP_TERMINAL_CERTS перенесён из v002 в v001-init.sql.
  При обновлении с версии, где v002 был отдельным changeset, Liquibase упадёт с checksum mismatch.
  Решение — docker compose down -v (полное пересоздание БД).
- **Save bug**: `ReactiveCrudRepository.save()` с не-null UUID делает UPDATE. Использовать `R2dbcEntityTemplate.insert()`.
- **TransactionalOperator** для реактивных транзакций (Spring `@Transactional` НЕ работает в WebFlux). `transactionalOperator.transactional(mono)` оборачивает цепочку в R2DBC-транзакцию. Использовать когда несколько R2DBC-операций должны быть атомарны (например, `markAllAsNotCurrent` + `insert` в cert saga).
- **Partial UNIQUE index** для "не более одного активного сертификата на терминал": `CREATE UNIQUE INDEX uq_tc_current_per_terminal ON ASOP_TERMINAL_CERTS (TERMINAL_ID) WHERE IS_CURRENT = true`. Защищает от race condition при параллельной ротации сертификатов.
- **InnValidator** lives in `asop-common`, used in gateway for carrier creation
- **CertSignRequest** DTO для endpoint'а: `{ terminalSerial, terminalNumber?, terminalModel?, carrierId?, terminalId?, publicKeyBase64 }`. Обязательные: `terminalSerial`, `publicKeyBase64`. Все остальные — optional, при первом запуске терминал регистрируется автоматически в `ensureTerminal` с `carrierId=null` если не передан.
- **Crypto DN bug**: `X500Name(cert.subjectX500Principal.name)` в `RootCaService.signCertificate()` переупорядочивает DN компоненты (через RFC2253), что ломает PKIX chain validation на byte-level сравнении. Фикс: `X500Name.getInstance(ASN1Sequence.getInstance(cert.subjectX500Principal.encoded))`.
- **SAN missing bug**: `provision.sh` не передавал `dnsNames` в JSON если `$DNS_NAMES == $SERVICE_NAME`, из-за чего сертификаты выпускались без SAN. Java 17+ требует SAN для hostname verification. Фикс: всегда передавать `dnsNames` в JSON.
- **Hostname verification**: В WebClient gateway отключена (`SslProvider.DefaultConfigurationType.NONE`) из-за сертификатов без SAN. Для production нужно исправить — выпускать корректные сертификаты с SAN.
- **route-service ExceptionHandler**: `@RestControllerAdvice` в `route-service/config/ExceptionHandler.kt` мапит `IllegalArgumentException` → 400 (невалидный UUID в path variable) и `IllegalStateException` → 400 (missing required fields в `fromRequest`). Все 10 service используют `parseId()` хелпер для безопасного UUID parsing.
- **route-service columnExprs NULLIF**: Для PostGIS полей в `RouteTableRegistry.kt` используется `NULLIF(:param, '')` — фронт шлёт пустую строку вместо null, и `ST_GeomFromGeoJSON('')` падает с `unexpected end of data`. `NULLIF` превращает `''` в `NULL`, PostGIS функции это переживают.
- **provision.sh SIGTERM**: bash как PID 1 контейнера не пересылает SIGTERM дочернему процессу. Фикс: `run_jvm()` функция с `trap 'kill -TERM $child' TERM` + `wait $child` на промежуточных попытках, `exec "$@"` на финальной.
- **Keystore fallback paths**: Все `application.yml` используют `/tmp/certs/{service-name}.p12` как fallback для `KEYSTORE_PATH` (не `/certs/service.p12`). crypto-service — edge case (`./data/server.p12`).
- **crypto-service не должен использовать self-signed**: из-за него другие сервисы падали с `PKIX path building failed` при синхронных HTTPS-вызовах (`/api/v1/smart-cards/sign` из card-service в промпте 005). Spring Boot читает `server.ssl.key-store` в `onRefresh` **до** создания бинов, поэтому `RootCaService.init` не успевает сгенерировать Intermediate-CA-signed leaf. Решение: `provision.sh` для crypto-service строит всю цепочку в bash **до** старта JVM — Root CA (self-signed, `CA:TRUE`) → Intermediate CA (подписан Root, `CA:TRUE`) → `server.p12` (leaf, EC P-256, подписан Intermediate). Java `loadRootCa()/loadIntermediateCa()/ensureServerCert()` видят существующие файлы и просто загружают их. **Важно**: у Intermediate CA обязательно `basicConstraints=critical,CA:TRUE` (иначе JVM: «TrustAnchor ... is not a CA certificate»). `SERVER_KEYSTORE_PATH` в compose — **без** `file:`-префикса (Java `File()` его не понимает, `file:/data/server.p12` создавал каталог `./file:`). Изменение CA инвалидирует все ранее выданные сертификаты (Kafka, остальные сервисы) — нужен полный `down -v`.
- **admin-service/route-service mem_limit**: 512m (128m недостаточно — OOM-killer; orchestrator — 1g).
- **web-admin Dockerfile**: `npm ci --legacy-peer-deps` (конфликт typescript 6.x vs openapi-typescript 7.x peer dep).
- **start.ps1**: PowerShell-скрипт для wave-based запуска Docker из Windows (Git Bash не видит Docker Desktop — unix socket). `--build` обязателен после пересборки JARs.
- **CertCommandConsumer subscribe**: `.subscribe(onNext, onError)` с error handler — без него ошибка публикации в Kafka проглатывалась, терминал зависал в PENDING навсегда.
- **ASOP_CONTRACTS**: колонка `ATTRIBUTES JSONB` (nullable) — для произвольной абстрактной информации по договору. `CONTRACTOR_TYPE` = с кем заключён договор перевозчика: `ORGANIZER` (организатор перевозок) | `BANK` (эквайринг — на такие договоры вешаются TID) | `CARDS_DISTRIBUTOR` | `KRS` (контрольно-ревизионная служба — ссылка на `ASOP_AUDIT_SERVICES` через `AUDIT_SERVICE_ID`); CHECK `chk_contracts_contractor` требует `CARRIER_ID` для ORGANIZER/BANK, `CARDS_DISTRIBUTOR_ID` для CARDS_DISTRIBUTOR и `AUDIT_SERVICE_ID` для KRS. Актуальность договора = `STATUS='ACTIVE'` + `START_DATE <= now <= COALESCE(END_DATE, ∞)`. `ContractUpdateRequest` имеет флаги `clearCarrierId`/`clearCardsDistributorId`/`clearAuditServiceId` (Boolean) чтобы различить "не передано" (не менять) от "обнулить". Валидация типов/сторон дублируется в `ContractService.create/update` (IllegalArgumentException → 400) до удара по DB CHECK.
- **Carrier-service ExceptionHandler**: `@RestControllerAdvice` ловит `IllegalArgumentException`/`IllegalStateException` (валидация) и `DataIntegrityViolationException` (DB CHECK/FK нарушения) → 400.

## Seed data (справочники для дельты/полной выкачки)

Справочники заполняются скриптами `infrastructure/docker/seed-data*.sql`, которые накатываются **последовательно** в таком порядке:

```bash
for f in seed-data.sql seed-data-delta-1.sql seed-data-delta-2.sql seed-data-delta-3.sql; do
  docker compose -f infrastructure/docker/docker-compose.yml \
    exec -T postgres psql -U asop -d asop < infrastructure/docker/$f
done
```

- `seed-data.sql` — базовые справочники (3 региона `...0101/0102/0103`, 3 перевозчика `...1401/1402/1403` ⊆ регион `...0103`, организаторы, пользователи, карты). Регион для смока: `...0103` (Республика Крым), перевозчик: `...1403` (ГУП «Крымавтотранс»).
- `seed-data-delta-1/2/3.sql` — инкременты дельты (1–2К, 100–200К, 10–20К строк) в регионе `...0103`/перевозчике `...1403`.
- **`chk_card_role`**: seed-скрипты раньше писали `CARD_ROLE='PASSENGER_BENEFIT'`, которой нет в CHECK (14 ролей из промпта 005) → `violates check constraint chk_card_role`. Исправлено на `'PASSENGER'` во всех трёх delta-скриптах.
- **Идемпотентность**: все INSERT'ы имеют `ON CONFLICT DO NOTHING` (для tariff-rates добавлен в delta-2). При повторе скрипта ошибок нет.
- После накатки проверяется дельта (`POST /api/v1/sync/references/delta` → 458 чанков / ~21 МБ) и полная выкачка (`POST /api/v1/sync/references/full` → ZIP 5.2 МБ, 44 `.pb` файла, `regions.pb`/`carriers.pb` непусты).
- **`seed-data-report-demo.sql`** (вне этой последовательности) — идемпотентные демо-данные отчётов: 2 терминала `DEMO-REPORT-TERM-%`, 2 смены, 4 рейса, 16 транзакций (8×`…0801` с банковской оплатой, 4× наличные `…0801` без эквайринга, 4×`…0803`, включая отклонённую `…0902`), 3 банковских платежа. Накат: `psql -U asop -d asop < infrastructure/docker/seed-data-report-demo.sql`.

## Endpoints (реализовано)

### Gateway (порт 8080, HTTPS)
| Метод | Путь | Описание | Тип |
|-------|------|----------|-----|
| GET/POST/PUT/DELETE | `/api/v1/{resource}/**` | Proxy в backend-сервисы (кроме явных обработчиков) | sync |
| POST | `/api/v1/carriers` | Создание перевозчика (Kafka) | async |
| POST | `/api/v1/terminals/cert-sign` | Подписать X.509 сертификат терминала (open HTTPS, kafka, 4-hop saga) | async |
| GET | `/api/v1/events/{eventId}` | Статус async-команды (PENDING 202 / COMPLETED 200 / FAILED 422) | sync |
| POST | `/api/v1/sync/sessions/open` | Открыть сессию (mTLS terminal) | async |
| PUT | `/api/v1/sync/sessions/{id}/close` | Закрыть сессию (mTLS terminal) | async |
| POST | `/api/v1/sync/transactions` | Завершить транзакцию (mTLS terminal) | async |
| POST | `/api/v1/sync/cards/register` | Зарегистрировать карту (mTLS terminal) | async |
| POST | `/api/v1/sync/cards/{id}/block` | Блокировать карту (mTLS terminal) | async |
| POST | `/api/v1/sync/debts` | Создать долг (mTLS terminal) | async |
| PUT | `/api/v1/sync/debts/{id}/recover` | Погасить долг (mTLS terminal) | async |
| POST | `/api/v1/sync/fiscal/receipts` | Запросить фискальный чек (mTLS terminal) | async |
| POST | `/api/v1/sync/audit/tasks` | Создать задание КРС (mTLS terminal) | async |
| POST | `/api/v1/sync/gps/positions` | Отправить GPS-координату (mTLS terminal) | async |
| POST | `/api/v1/sync/references/delta` | Запросить дельта-синхронизацию справочников (mTLS terminal) | async |
| POST | `/api/v1/sync/references/full` | Запросить полную выгрузку справочников (mTLS terminal) | async |
| GET | `/api/v1/sync/references/{eventId}/meta` | Метаданные выгрузки (totalChunks/totalBytes/s3Url) из Redis (mTLS terminal) | sync |
| GET | `/api/v1/sync/references/{eventId}/chunks/{n}` | Protobuf-чанк из Redis `asop:event:{eventId}:chunk:{n}` (mTLS terminal) | sync |
| GET | `/api/v1/sync/references/{eventId}/download` | ZIP полной выгрузки (прокси MinIO по `s3Url`, `application/zip`) (mTLS terminal) | sync |

**Terminal async flow:** все async endpoint'ы доступны только через mTLS (chain Order 1, `/api/v1/sync/**`). Gateway возвращает 202 + X-Event-Id. Android терминал поллит `GET /api/v1/events/{eventId}` до COMPLETED/FAILED.

### User-service (порт 8082, только через gateway)
| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/users/password/change` | Смена пароля (pass-through identity) |

### Terminal-service (порт 8084, mTLS через gateway)
| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/terminals/register` | Регистрация/обновление терминала (sync upsert, `TerminalRegisterResponse { terminal, operationStatus, errorMessage? }`). `TerminalService.resolveTerminal`: если `terminalId != null` и найден — update; иначе `findByTerminalSerial` (обычный кейс после cert-saga) — update; иначе insert нового (`UuidUtils.newId()`, `status = WAREHOUSE`). `terminalSerial` = `ANDROID_ID` устройства. Сертификат при регистрации НЕ пересохраняется (он уже лежит в `ASOP_TERMINAL_CERTS` после cert-saga). Передаются `carrierId`, `timezone`. |
| GET | `/api/v1/terminals/{id}` | Получить терминал |
| PUT | `/api/v1/terminals/{id}/status` | Изменить статус терминала |
| PUT | `/api/v1/terminals/{id}/carrier` | Привязать/отвязать перевозчика (`TerminalCarrierAssignRequest { carrierId }`) |

### Carrier-service (порт 8087, через gateway sync proxy)
| Метод | Путь | Описание | Тип |
|-------|------|----------|-----|
| GET | `/api/v1/carriers?regionId=UUID` | Список перевозчиков (с фильтром по региону) | sync |
| POST | `/api/v1/carriers` | Создание перевозчика (Kafka async, `CarrierCommandService`) | async |
| GET | `/api/v1/carriers/{id}` | Получить перевозчика | sync |
| PUT | `/api/v1/carriers/{id}` | Редактировать перевозчика | sync |
| DELETE | `/api/v1/carriers/{id}` | Удалить перевозчика | sync |
| GET/POST/PUT/DELETE | `/api/v1/tids[/{id}]?carrierId=UUID&regionId=UUID` | CRUD TID (фильтры через JOIN банковских договоров; create/update — только на актуальный BANK-договор) | sync |
| GET/POST/PUT/DELETE | `/api/v1/cards-distributors[/{id}]` | CRUD дистрибьюторов карт (R2DBC) | sync |
| GET/POST/PUT/DELETE | `/api/v1/contracts[/{id}]` | CRUD договоров (R2DBC, `ATTRIBUTES JSONB`, оба `carrierId`/`cardsDistributorId` могут быть null) | sync |

### Route-service (порт 8092, через gateway)
| Метод | Путь | Описание |
|-------|------|----------|
| GET/POST/PUT/DELETE | `/api/v1/fare-zones/**` | Тарифные зоны (с GeoJSON полигонами) |
| GET/POST/PUT/DELETE | `/api/v1/transport-stops/**` | Остановки транспорта |
| GET/POST/PUT/DELETE | `/api/v1/routes/**` | Маршруты |
| GET/POST/PUT/DELETE | `/api/v1/paths/**` | Маршруты следования |
| GET/POST/PUT/DELETE | `/api/v1/vehicles/**` | Транспортные средства |
| GET/POST/PUT/DELETE | `/api/v1/schedule/**` | Расписание |
| GET/POST/PUT/DELETE | `/api/v1/path-transport-stops/**` | Остановки на маршруте |
| GET/POST/PUT/DELETE | `/api/v1/path-services/**` | Услуги на маршруте |
| GET/POST/PUT/DELETE | `/api/v1/path-discounts/**` | Скидки на маршруте |
| GET/POST/PUT/DELETE | `/api/v1/path-benefits/**` | Льготы на маршруте |

### Card-service (порт 8086, отчёты через gateway)
| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/reports/trip-registrations` | Отчёт-реестр операций регистрации проезда (29 колонок, 5 уровней итогов GROUPING SETS, offset/limit) |
| GET | `/api/v1/reports/shifts` | Отчёт по сменам (20 колонок, итоги организатор/перевозчик/маршрут/смена) |
| GET | `/api/v1/reports/benefit-trips` | Сводный по льготам (8 колонок, зерно регион+категория, итоги 2 уровней) |
| GET | `/api/v1/reports/shift-list` | Список смен (25 колонок: строка на смену, разбивка оплат БК/МФК/ТК/Нал + итоги) |

Все четыре — sync GET через gateway (`ServiceRegistry["reports"]` → card-service:8086). Полное описание — раздел «Отчёты».

## Auth workflow (pass-through identity)

```
Client                     Gateway                         Service
  │                         │                                │
  │ POST /password/change   │                                │
  │ Authorization: JWT      │                                │
  │────────────────────────>│                                │
  │                         │ JWT validation (JWKS, exp/nbf) │
  │                         │ extract sub (keycloakId)       │
  │                         │                                │
  │                         │ POST /password/change          │
  │                         │ X-Keycloak-Id: <sub>          │
  │                         │ (без Authorization)            │
  │                         │──────────────────────────────>│
  │                         │                                │
  │                         │ resolve keycloakId → userId   │
  │                         │ process request                │
  │                         │<──────────────────────────────│
  │<────────────────────────│                                │
  │ 204 / 202 / 4xx / 5xx   │                                │
```

## Keycloak 25.0.4 bugs

При создании realm/users через Admin API:
1. **Realm**: нужно явно включать `resetPasswordAllowed=true`, `directGrantFlow="direct grant"`, `registrationAllowed=false`
2. **User**: credentials передавать **inline** в `UserRepresentation`, не через `resetPassword` API
3. **User**: обязательны **оба** поля `firstName` + `lastName`, иначе Direct Access Grant выдаёт "Account is not fully set up"

## Infrastructure

- **Docker Compose** in `infrastructure/docker/docker-compose.yml` — все 11 сервисов + Postgres + Kafka + Keycloak + Liquibase на общей сети `asop-net`
- **PostgreSQL 14** with PostGIS
- **Postgres user SUPERUSER**: `infrastructure/docker/postgres-superuser.sql` монтируется в `/docker-entrypoint-initdb.d/01-superuser.sql` — поднимает `asop` до SUPERUSER при первом старте (пустой volume). Нужен PurgeJob orchestrator'а (`SET session_replication_role = 'replica'` для физического удаления soft-deleted строк). Проверка: `SELECT rolsuper FROM pg_roles WHERE rolname='asop';` → `t`. `ALTER USER ... WITH SUPERUSER` внутри v001-init.sql НЕ сработает (Liquibase подключается как asop).
- **Keycloak 25.0.4** on port 8180, realm `asop`
- **Bootstrap** (`BootstrapService` in `user-service`): on `ApplicationReadyEvent`, checks `ASOP_USERS` — if empty, creates Keycloak realm + roles + admin user (`admin@asop.local`, temporary password from `BOOTSTRAP_ADMIN_PASSWORD`). Also creates public OIDC client `asop-admin` via `ensureOidcClient()` (redirectUris: `http://localhost:3000/*`). Records in `ASOP_USERS` + `ASOP_USER_ROLES`. Env vars: `BOOTSTRAP_ENABLED`, `BOOTSTRAP_ADMIN_PASSWORD`, `KEYCLOAK_URL`, `KEYCLOAK_ADMIN_PASSWORD`
  - **Keycloak 25.0.4 bug**: realm creation with bare `{realm: "asop", enabled: true}` breaks Direct Access Grant. Must include `resetPasswordAllowed: true`, `directGrantFlow: "direct grant"`, `registrationAllowed: false`, etc.
  - **Keycloak 25.0.4 bug**: `POST /users` без credentials + `PUT /reset-password` → "Account is not fully set up". Фикс: передавать credentials inline в `UserRepresentation`.
  - **Keycloak 25.0.4 bug**: пользователь без BOTH `firstName` и `lastName` → "Account is not fully set up". Оба поля обязательны.
- **Password change**: `POST /api/v1/users/password/change` через gateway → pass-through identity. Gateway извлекает `sub` из JWT, передаёт `X-Keycloak-Id` header в user-service. User-service не валидирует JWT (permitAll), читает `X-Keycloak-Id` из header, обновляет пароль в Keycloak Admin API. Запросы напрямую к user-service тоже разрешены (без JWT).

### Docker deploy (fresh start)

**Договорённость:** Docker стартует с нуля каждый раз. Все volumes удаляются между запусками.

```bash
# 1. Build JARs
./gradlew bootJar

# 2. Полный перезапуск с очисткой всех данных
docker compose -f infrastructure/docker/docker-compose.yml down -v
docker compose -f infrastructure/docker/docker-compose.yml up -d --build

# 3. Пересобрать и запустить конкретный сервис
docker compose -f infrastructure/docker/docker-compose.yml up -d --build user-service

# Просмотр логов
docker compose -f infrastructure/docker/docker-compose.yml logs -f gateway-service
```

**Что происходит при старте:**
1. `crypto-service` стартует, не находит Root CA / Intermediate CA → генерирует новые
2. `certs-init` запускается, ждёт crypto-service, генерирует EC P-256 keypair для kafka + keycloak, запрашивает сертификаты, собирает truststore
3. Каждый сервис через `provision.sh` генерирует свой keypair, получает сертификат от crypto-service, собирает PKCS#12 keystore
4. Liquibase накатывает миграции (67 таблиц + функции + seed roles)
5. user-service при пустой `ASOP_USERS` создаёт realm + admin в Keycloak

**Важно:** `down -v` удаляет `crypto_data`, `certs_data`, `postgres_data` — всё пересоздаётся с нуля. Без `-v` старые CA и сертификаты остаются, и новые сервисы не смогут подключиться (старый truststore не совпадает с новыми сертификатами).

### Docker single-service rebuild

```bash
# Пересобрать образ и перезапустить один сервис
docker compose -f infrastructure/docker/docker-compose.yml up -d --build user-service

# При этом зависимости (kafka, postgres, keycloak, crypto) не перезапускаются
```

Each service has its own `Dockerfile` in `backend/{service}/Dockerfile` (eclipse-temurin:21-jre). Liquibase migrations for Docker mounted from `infrastructure/db-migrations/` into `/db-migrations/` inside the liquibase container.

### Тестовые данные

Пока скриптов нет. Будут заполняться специальными скриптами после успешного запуска всех сервисов. Следить за `infrastructure/docker/todo.md`.

### Windows запуск

Git Bash не видит Docker Desktop (unix socket `/var/run/docker.sock` не существует на Windows). Для запуска из PowerShell используйте `infrastructure/docker/start.ps1` — wave-based скрипт, аналог `start.sh`. `--build` обязателен после пересборки JARs (стартовые волны 6-9 включают `--build` для application-сервисов).

## Crypto (crypto-service)

- Root CA in PKCS#12 (`./data/root-ca.p12`), auto-generated on first start
- Intermediate CA in PKCS#12 (`./data/intermediate-ca.p12`), persisted (not regenerated on restart)
- ECC P-256 via Bouncy Castle, all signing via Intermediate CA
- `MediaType.APPLICATION_PEM_CERTIFICATE_VALUE` not available in Spring 6.1 — use `"application/x-pem-file"`
- Endpoints: `POST /api/v1/terminals/register`, `POST /api/v1/smart-cards/issue`, `GET /api/v1/terminals/root-ca(/{format})`, `POST /api/v1/certificates/server`, `GET /api/v1/certificates/ca-chain`
- `ServerCertRequest.dnsNames` — список DNS-имён для SAN (Subject Alternative Name) в серверном сертификате
- **Kafka consumer**: `@KafkaListener("asop.terminal.cert.commands")` в `CertCommandConsumer.kt` — выпускает X.509 через `TerminalCertService.issueTerminalCertificate()` и публикует `CertIssued` в `asop.terminal.cert.issued` с пробросом `X-Event-Id` header. CA chain (intermediate + root PEM bundle) включается в `CertIssued.caChain` для последующего сохранения рядом с сертификатом на стороне terminal-service.

## Full TLS setup

Весь трафик между gateway и внутренними сервисами шифруется. Схема сертификатов:

```
Root CA (self-signed, persisted)
└── Intermediate CA (signed by Root CA, persisted)
    ├── gateway.p12, user-service.p12, card-service.p12, ...
    ├── keycloak.p12 (HTTPS на порту 8443)
    └── kafka.p12 (SSL listener на порту 9093)
```

### Генерация сертификатов

В Docker сертификаты генерируются автоматически при каждом `docker compose up`:
1. `certs-init` — для инфраструктурных сервисов (kafka, keycloak)
2. `provision.sh` (entrypoint каждого сервиса) — для application-сервисов

Оба скрипта:
- Ждут crypto-service
- Запрашивают CA chain, собирают truststore
- Генерируют EC P-256 keypair
- Запрашивают подписанный сертификат у crypto-service (с SAN)
- Собирают PKCS#12 keystore

For local dev (without Docker) there's `infrastructure/docker/certs/generate-certs.sh`.

### Сертификация всегда включена

SSL включён всегда, переменная `SSL_ENABLED` больше не используется. Все сервисы слушают HTTPS, Kafka использует SSL (9093), Keycloak использует HTTPS (8443).

### Gateway mTLS для терминалов

Gateway настроен с `client-auth: want` — запрашивает, но не требует клиентский сертификат.
- Если терминал предъявляет сертификат → аутентификация через X509 (SecurityConfig, Order 1)
- Если нет (браузер) → аутентификация через JWT (Order 2)
- Truststore gateway содержит Root CA crypto-service — валидация терминальных сертификатов через цепочку до Intermediate CA

### Kafka SSL

- Kafka слушает SSL (9093) — PLAINTEXT отключён
- Сертификат Kafka подписан Intermediate CA, SAN: kafka
- Endpoint identification algorithm отключён для внутренней сети
- Каждый сервис конфигурируется через `spring.kafka.ssl.*`

### Keycloak proxy через gateway

Keycloak проксируется через gateway, чтобы браузер всегда обращался к одному origin (избежать CORS/origin errors):

```
Browser → nginx/vite → Gateway (/realms/**) → Keycloak (internal)
```

- nginx `location /realms/` → `proxy_pass https://gateway-service:8080` (with `Host $http_host`, `X-Forwarded-Proto $scheme`)
- nginx `location /resources/` → `proxy_pass https://keycloak:8443` (статический контент темы логина Keycloak)
- Gateway: `KeycloakProxyController` catch-all `/realms/**` → forward to Keycloak (`http://keycloak:8080`)
  - `X-Forwarded-Host` берётся из `X-Forwarded-Host` header → `Host` header → `request.uri.host` (preserves port)
  - `X-Forwarded-Proto` аналогично
  - Issuer в OIDC ответах = `https://{forwarded-host}/realms/asop` (например `https://localhost:3443/realms/asop`)
- Gateway: `SecurityConfig` → `pathMatchers("/realms/**").permitAll()`
- Keycloak: `KC_PROXY=edge`, `KC_HOSTNAME=localhost`, `KC_HTTPS_PORT=8443`

## Reference docs

- `doc/context.md` — full project guide
- `doc/auth.md` — auth architecture
- `doc/todo.md` — задачи и техдолг (в т.ч. раздел 17 — надёжность офлайн-очереди терминала)
- `doc/presentation-siyanie/README.md` — презентация «Сияние Pro» (HTML/PDF/PPTX + видео)
- `infrastructure/db-migrations/asop_schema.sql` — database schema

## Сессии водителя (промпт 011)

Иерархия через `ASOP_SESSIONS.PARENT_SESSION_ID`:

```
ASOP_SESSIONS (session_type=SHIFT, parent=NULL) — смена водителя
   └─ ASOP_SESSIONS (session_type=TRIP, parent=shift) — рейс
        └─ ASOP_TRANSACTIONS (session_id=trip.id) — валидации пассажиров
```

**Сессионные типы** (`infrastructure/docker/seed-data.sql`):
- `SHIFT` (`00000000-0000-0000-0000-000000000601`) — рабочая смена
- `BREAK` (`00000000-0000-0000-0000-000000000602`) — перерыв
- `TRIP` (`00000000-0000-0000-0000-000000000603`) — рейс внутри смены

**Новые transaction-type/result для MVP без списания**:
- `transactionType='Валидация (без списания)'` (`…0803`)
- `transactionResult='Зафиксировано (без списания)'` (`…0903`)

**Backend** (`backend/session-service/...`):
- `SessionEntity` теперь содержит `tidId, openedByUserId, closedByUserId, cardId, attributes` (column `ATTRIBUTES JSONB` хранит `carrierId/regionId/timezone`).
- `SessionService.canClose(sessionId, requesterUserId)` — матрица авторизации промпт 011 §4: DRIVER + CARRIER_DISPATCHER + ORGANIZER_ADMIN + REGION_ADMIN + ADMIN/SUPER_ADMIN с cascade через `asop_user_carriers` / `asop_user_regions`.
  - **Роль — колонка `ASOP_ROLES.ROLE_NAME`** (НЕ `role_code` — такой колонки нет, SQL падал `column r.role_code does not exist`). Также в таблице НЕТ роли `ADMIN` — только `SUPER_ADMIN` (root).
  - **Root-проверка отдельным запросом и НЕ зависит от линков**: в `isRequesterInSessionScope` сначала проверяется role `ADMIN`/`SUPER_ADMIN` независимо от `requester_scope`. Иначе root-админ без `asop_user_carriers`/`asop_user_regions` давал пустой CTE → 0 строк → «Requester is not authorized» (реальный E2E-баг: закрытие смены админ-картой падало именно так). Carrier/region scope — второй запрос через `requester_scope` CTE (только для non-root).
- `SessionCommandConsumer.handleSessionOpened(event, eventId)`:
  - ON CONFLICT (SESSION_ID) DO NOTHING → client-generated UUIDv7 = idempotency при retry offline.
  - 409 Conflict guard на `(parent_session_id, status=IN_PROGRESS)` — один TRIP на смену.
  - INSERT записывает все новые поля: `tidId, openedByUserId, cardId, closedByUserId, attributes`.

**Gateway / Kafka events** (`backend/gateway-service/...` + `shared/asop-kafka-contracts/...`):
- `SessionCommandService.openSession` теперь передаёт `parentSessionId, tidId, pathId, vehicleId, openedByUserId, cardId, attributes`.
- `SessionClosedEvent.closedByUserId` фиксируется через `principal.name` (UUID) → server-side persistence.

**Android terminal**:
- `db/entity/SessionEntity.kt` — расширено до 17 полей (включая `session_type_code`/`session_type_id` columns с явными `@ColumnInfo`). Один shift per terminal max (UI guard + server 409).
- `db/entity/TripPaymentEntity.kt` (new) — Room `trip_payments` для каждого `tap` пассажирской карты внутри TRIP.
- `db/dao/SessionDao.kt` — `getCurrentOpenShift()`, `getCurrentOpenTrip(parentId)`, `observeCurrentOpenShift()`, `observeCurrentOpenTrip()`.
- `db/dao/TripPaymentDao.kt` (new) — `getPendingSync()`, `markSynced()`, `observeForTrip()`.
- `db/AppDatabase.kt` — version 5 → 6 (`fallbackToDestructiveMigration()` для MVP).
- `db/dao/ReferenceRowDao.kt` — `rawUserByIdRow()`, `rawUserCarriersFor()`, `firstUserCarrierRow()` для offline card-auth без сетевого запроса.
- `network/models/SyncModels.kt::SessionOpenRequest` — добавлены `tidId, openedByUserId, cardId, carrierId, attributes`.
- `ui/screen/SessionFlowViewModel.kt` — shared VM для Open/Close shift + trip + tap-passenger:
  - `onCardTappedForAuth()` верифицирует DRIVER/CARRIER_DISPATCHER роль через `bitmask` → резолвит carrier через `reference_rows`.
  - `confirmOpenShift/Close/Shift/Trip` создает `PendingEventEntity` (PENDING) → SyncWorker.
- `ui/screen/SessionFlowScreen.kt` (shared) + `OpenShiftScreen.kt`/`CloseShiftScreen.kt`/`OpenTripScreen.kt`/`CloseTripScreen.kt` — 4 новых экрана. Цветовая индикация (зелёный/янтарный/серый) по текущему состоянию смены/рейса.
- `ui/screen/MainScreen.kt` — постоянный informer внизу экрана (ShiftTripInformer) показывает текущее состояние SHIFT/TRIP.
- `ui/TerminalNavHost.kt` — drawer-ы «Открыть/закрыть смену/рейс» теперь навигируют на реальные экраны.
- `service/GpsTrackingService.kt` — GPS привязывается к **SHIFT.id** (не к TRIP):
  - `getCurrentOpenShift()` + `getCurrentOpenTrip(parent)` через SessionDao.
- `util/JsonUtil.kt` (new) — Moshi singleton wrapper, используется SessionFlowViewModel для `payload` сериализации.

**Offline идемпотентность**:
- Клиент генерирует `UUIDv7` для каждого `sessionId/tripPaymentId` через `UuidCreator.getTimeOrderedEpoch()`.
- Server `INSERT … ON CONFLICT (SESSION_ID) DO NOTHING` — повторный SyncWorker retry на reconnect не создаёт дубликатов.
- Карта UUID хранится в `SyncPreferences.setLastCardId()` после каждого tap (`prompt 008` consistent).

**Не нужно**: изменения Proto (`schema.proto` уже содержит все session-поля), изменения MasterRegistry (sessions не в delta-sync), изменения AGENTS.md по таб-filter (это `промпт 010`).

**Известные ограничения MVP**:
- TID/Vehicle/Route/Path pickers в `OpenTripScreen.kt` оставлены как hint-card, финальный каскад-picker вынесен в отдельный flow (Phase 4.2.b).
- Trip payments идут в `transaction-service` отдельным session=TRIP.id, не в `ASOP_CARD_REGISTER` — не нужно регистрировать пассажирскую карту как Driver card.

## Дизайн-система «Сияние Pro» (промпт 022)

Тёмный UI терминала по макету `frontend/design/terminal/Сияние Pro/` (SVG-борды + 9 анимированных
SVG с CSS-`@keyframes`). Реализовано **отдельным скоупом**, глобальная светлая OMEGA-тема не
тронута — остальные экраны (регистрация, активация карт, пополнение, КРС) остались светлыми.

**Пакет `ui/siyanie/`:**

| Файл | Назначение |
|------|-----------|
| `SiyanieTokens.kt` | палитра из `fill`/`stop-color` SVG (`#010208`, `#2F6BFF`, `#22D3FF`, `#10C98A`, `#FF2D55`, `#6B4BFF`, `#9CD8FF`), наборы тонов (`SiyanieGlow.Blue/Green/Red`), размеры (поле/кнопка 56dp, радиус 28) |
| `SiyanieTheme.kt` | локальная `MaterialTheme` (dark colorScheme + типографика). Применяется только внутри трёх сценариев |
| `GlowBackdrop.kt` | фон: радиальные свечения, диагональные «авроры», 4 световых кольца + вращающийся пунктир, зерно тайловой `BitmapShader`-текстурой. **Без `Modifier.blur`/`RenderEffect`** — на F20 Android 10 (API 29) их нет |
| `StatusEmblem.kt` | 5 эмблем (NFC, галка, звезда, крестик, повтор) + PROCESSING; вращение кольца 720°/2с, орбиты ∓90°/2с, пульс волн NFC, pop-in 0.84→1 c `cubic-bezier(0.45,1.45,0.8,1)` |
| `SiyanieComponents.kt` | градиентная кнопка, ghost-кнопка, поля-пилюли, капсула «Осталось поездок», нижний лист выбора, строки статистики |
| `PassengerTapView.kt` | пассажирский экран (8 состояний) + анимированная стрелка из `arrow_up.svg` (толстая обводка stroke 20, 10 подпрыгиваний по 7px за 8 с) |
| `SiyanieDriverFlow.kt` | открытие маршрута (карта → параметры → «Всё верно?» → старт) и закрытие (итоги → «Маршрут закрыт») |

**Тайминги** сняты из CSS-экспорта SVG: все слои живут в 2-секундном цикле `linear`.
В CSS цикл односторонний (`0% → 100%` без `alternate`), поэтому в Compose для «дышащих»
свойств используется пинг-понг (иначе каждые 2 с рывок в начало); риплы — односторонним циклом
со сдвигом фаз (у `ripple_2` в SVG есть явный reset на 50%).

**Кадры 720×1280** совпадают с экраном F20 (density 320 → 360×640 dp), поэтому размеры в dp =
px/2 из макета. Реальное устройство рапортует `wm size = 720x1280` (не 1440, как в спецификации).

**Терминология (решение владельца, 2026-12-11):** в пользовательских текстах «смена/рейс» →
«маршрут» (Открытие маршрута, «Маршрут ещё не открыт», Новый маршрут, Начать маршрут,
Закрыть маршрут, Маршрут закрыт). Внутренние сущности (`SHIFT`/`TRIP`, `session_type_code`)
не переименовывались.

**Поведение:**

- **Пассажирский экран** (`TAP_PASSENGER`): 8 состояний выводятся из `validationResult` +
  `validationDetail` (`"Льгота: …"`, `"Осталось поездок: N"`, `"Нет поездок"`,
  `"Ошибка записи"`) и `bankPayment` (amount/phase). QR-блок подписан **«Фискальный чек»**
  и кодирует `state.fiscalQr.url` (страница чека ОФД), а не платёжную ссылку; показывается
  только когда чек реально есть.
- **Карта водителя в режиме маршрута** — это сигнал закрытия: в `handlePassengerTap`
  сохраняется `cardTap` (uid, userId, ФИО, роли) и ставится `closeRouteRequested`; `OpenTripScreen`
  открывает экран «Закрыть маршрут» **в той же ViewModel**, поэтому второй tap не нужен,
  кнопка сразу активна. «Продолжить маршрут» возвращает в ожидание карт.
- **Закрытие смены закрывает маршрут**: `confirmCloseShift` берёт открытый TRIP из Room
  (`sessionDao.getCurrentOpenTrip(shift.id)`), а не из `state.openTrip` — иначе при быстром
  заходе на экран состояние ещё не приезжало и маршрут оставался открытым.
- **Меню и главный экран зависят от состояния**: смена закрыта → только «Открыть смену»;
  смена открыта → «Открыть маршрут» + «Закрыть смену»; маршрут открыт → «Перейти к маршруту» +
  «Закрыть смену». На карточке «Смена» — кнопка, соответствующая состоянию.
- **Информер внизу главного** показывается только если что-то открыто; при открытых смене и
  маршруте — только строка маршрута (`ShiftTripInformer`, ранний `return` при `shift == null && trip == null`).
- **Экранный режим**: `MainActivity.hideSystemNavigation()` прячет навигационную панель
  (`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`) и повторяет скрытие в `onWindowFocusChanged` — терминал
  работает в киоск-режиме, кнопки появляются свайпом от нижнего края.
- **Экран «Закрыть смену»** (светлый, вне дизайна): кнопки вынесены в фиксированную нижнюю зону,
  промпт карты — компактная эмблема 72dp вместо иллюстрации 180dp. Раньше кнопка уезжала за
  нижнюю границу 720×1280 и до неё нельзя было добраться.
- `SyncPreferences` получил `terminal_number` (пишется при регистрации) — для карточки
  «Терминал № …» в шапке сценариев; названия перевозчика/региона резолвятся из `reference_rows`.

**USB на F20:** прошивка по умолчанию поднимает только `adb`-функцию (`getprop sys.usb.state` →
`adb`), поэтому ПК видит «только зарядку» и не предлагает MTP. Включается
`adb root && adb shell setprop persist.sys.usb.config mtp,adb` (persist переживает перезагрузку).

**Презентация:** `doc/presentation-siyanie/` — 5 слайдов, тёмная тема: `index.html` (интерактив,
видео), `siyanie-pro.pdf`, `siyanie-pro.pptx` (PowerPoint, видео на слайде 5), генераторы
`make_video.py` / `make_loop.py` / `make_pptx.py`, ассеты (кадры макета + реальные скриншоты F20).
Сборка: `python3 make_pptx.py`, `python3 make_video.py`.

**Офлайн-очередь: доставка (фикс 2026-12-15, §17):**
`SyncWorker` больше не сжигает `retry_count` на сетевых/временных ошибках
(`releaseClaimNoRetry`, 4xx кроме 408/429 → `ServerRejectedException` → сразу `FAILED`,
5xx/таймаут/IOException → без счётчика); `EventPollWorker` не инкрементит счётчик на `IOException`;
`reclaimStale` не инкрементит; при появлении сети `NetworkMonitor` делает
`reviveFailed()` (`FAILED → PENDING`, `retry_count=0`, чистит `gateway_event_id`) и запускает
sync + дельту. Осталось (см. `doc/todo.md` §17): батч-эндпоинт и purge. Серверные 422 по FK
(карта отсутствует в `ASOP_CARDS`) — не проблема очереди: событие ретраится при каждом появлении
сети, уйдёт после починки данных на сервере.

### Регистрация терминала и офлайн (фикс 2026-12-13)

Критический баг: после перезагрузки терминал «терял регистрацию», а карты переставали работать.

Причина — `TerminalViewModel.loadTerminal()` вызывался на старте (Wi-Fi ещё не поднялся) и в
`catch (Exception)` делал `syncPreferences.clearTerminalId()`. Дальше цепочка: `terminal_id` пуст →
Welcome показывает «Требуется настройка» → регистрация идёт с `wipeLocalState = true` →
`LocalStateResetter` чистит `terminal_keys` и `reference_rows` → карты не идентифицируются.

Правила, которые теперь действуют (не ломать):

- `loadTerminal()` — **только чтение**. Сетевые ошибки (`ConnectException`, timeout, TLS) не трогают
  регистрацию: состояние `UiState.Error("Нет связи с сервером — работаем с локальными данными")`,
  приложение продолжает работать офлайн.
- HTTP 404 от terminal-service — тоже **без автосброса**: `UiState.Error("Терминал не найден на
  сервере — при необходимости перерегистрируйте его")`. Решение о перерегистрации принимает оператор.
- `registerTerminal(wipeLocalState = true)` чистит локальную базу **только если терминал уже был
  зарегистрирован** (`savedTerminalId != null`). Первичная регистрация не может снести
  `terminal_keys`/справочники.

Диагностика, если симптом вернётся: `strings /data/data/ru.asop.terminal/files/datastore/sync_preferences.preferences_pb
| grep terminal_id` — если ключа нет, значит его опять кто-то стёр (искать вызовы `clearTerminalId()`).

Инфраструктурное: при `docker compose up` Kafka может упасть с `KeeperException$NodeExistsException`
(висячий ephemeral-узел в ZooKeeper после ребута) — лечится `docker compose restart zookeeper` и
повторным `up -d`. Если `crypto-service` стартовал раньше Kafka, его `CertCommandConsumer` сдаётся
(«Kafka not reachable … listener will not start») — нужен `restart crypto-service`.

### Работа терминала без интернета (фикс 2026-12-15)

Требование: зарегистрированный терминал работает **полностью офлайн** — загружается, открывает
смену/маршрут, принимает MIFARE и банковские карты. Интернет обязателен только для первичной
регистрации терминала и **активации карт** (там сервер подписывает identity).

Что было не так: в `TerminalNavHost` маршрут `open-shift` проверял `NET_CAPABILITY_INTERNET` и
показывал «Нет подключения к интернету» — после ребута без Wi-Fi смену нельзя было открыть.

Теперь:

- **`open-shift`** — гейт только по `terminalId != null` (регистрация), без проверки сети.
  Зарегистрированный терминал открывает смену офлайн.
- **`card-activation`** — гейт по `terminalId != null && online`, где `online` — реактивный
  `rememberIsOnline()` (`ConnectivityManager.registerDefaultNetworkCallback` + `NET_CAPABILITY_INTERNET`).
  Без сети экран показывает «Нет подключения к интернету / Активация карты возможна только при
  подключении к интернету» и открывается сам, как только Wi-Fi появился. Дополнительно
  `CardActivationViewModel.runActivation()` всё равно проверяет `hasNetwork()` перед sign/activate.
- **`NetworkMonitor`** на `onAvailable` / `onCapabilitiesChanged(INTERNET)` (троттлинг 3 с)
  догоняет сервер: `enqueueOneShotSync()` (отправка накопленных `pending_events`) +
  `enqueueOneShotDelta(lastVersion = sync_meta.lastVersion)` — инкрементальная дельта, а не
  полная (если watermark нет — сервер отдаст всё). Периодические цепочки WorkManager
  (`SyncWorker`/`EventPollWorker`/`DeltaSyncWorker`/`WatermarkSyncWorker`) и `PendingEventPoller`
  и так имеют `Constraints(NetworkType.CONNECTED)` — при появлении сети срабатывают сами.
- **Главный экран офлайн**: `loadTerminal()` при недоступном сервере оставляет `UiState.Error`,
  а карточка «Терминал» показывает кэш из `SyncPreferences`/`reference_rows` (регион, перевозчик,
  серийный, инвентарный номер из `terminal_number`) + серую пометку «Нет связи с сервером —
  работаем с локальными данными» вместо красной ошибки.
- Банковская оплата (`PaymentHandoff`) — локальный контур (broadcast + `127.0.0.1:8790`
  app-payment), сеть не требуется.

## Терминальные профили (промпт 021)

Конфигурируемые интервалы Android-воркеров через справочник `ASOP_TERMINAL_PROFILES`, доставляемый дельтой/полной выкачкой (как `asop_keys`/`audit_services`).

- **DB** (`ASOP_TERMINAL_PROFILES`): `PROFILE_ID UUIDv7 PK`, `PROFILE_NAME TEXT`, `PROFILE_PARAMS JSONB` (в модели String, сериализуется ObjectMapper), `IS_BASE BOOLEAN`, `VERSION` (nextval `asop_delta_version_seq`), soft-delete. Базовый профиль — **ровно один активный** (уникальный частичный индекс `uq_asop_terminal_profiles_single_base`). Seed базового профиля: `00000000-0000-0000-0000-000000000501`, `ON CONFLICT DO NOTHING`.
- **admin-service** `TerminalProfileController` (`/api/v1/terminal-profiles`): CRUD + `/delta` (DeltaSupport). При сохранении с `IS_BASE=TRUE` — `clearOtherBases()` (raw SQL: `UPDATE … SET IS_BASE=FALSE, VERSION=nextval('asop_delta_version_seq') WHERE IS_BASE=TRUE AND DELETED_AT IS NULL AND PROFILE_ID <> :id`). Удаление базового → `IllegalArgumentException` → 400. `TerminalProfileResponse.profileParams` — JSON map.
- **gateway** `ServiceRegistry`: `terminal-profiles` → admin:8091; `distributor-terminals` → terminal-service:8084.
- **terminal-service**: `TerminalRegisterRequest/TerminalResponse/TerminalEntity` получили `profileId`. При регистрации без явного `profileId` резолвится базовый активный профиль (`resolveProfileId`: `Mono<Optional<UUID>>` — `defaultIfEmpty(Optional.empty())` работает, `defaultIfEmpty(null)`/`collectList` в Kotlin не компилируются из-за nullability-инференса). Опциональный профиль привязки через `ASOP_DISTRIBUTOR_TERMINALS` (`DistributorTerminalController` CRUD, status fallback WAREHOUSE).
- **Proto** (`schema.proto`, backend + Android идентичны): `DeltaChunk.asop_terminal_profiles = 45`, `TerminalProfilesRow { profile_id, profile_name, profile_params(string), is_base, version, created_at/deleted_at/updated_at(int64) }`, `TerminalProfilesFile`. Генерация строк/файлов — автогенерик `ProtoRowMapper`/`FullSyncService` (camel-имя), спец-кода синка нет — профили попадают в generic `reference_rows`/ZIP как обычный справочник.
- **Android** (`worker/TerminalProfileProvider.kt`): читает строку `asop_terminal_profiles` с rowId=profile_id из `reference_rows`; `params()` каждый цикл парсит `payload_json -> profileParams` (вложенная строка JSON), фолбэк — `TerminalProfileParams.DEFAULTS`. Ключи интервалов (мс): `syncIntervalMs`=10000, `eventPollIntervalMs`=5000, `deltaSyncIntervalMs`=10000, `deltaPollIntervalMs`=5000, `watermarkIntervalMs`=30000.
- **WorkScheduler** — self-rescheduling one-shot цепочки вместо PeriodicWorkRequest (min-interval 15 мин не подходит): воркер в конце `doWork()` ставит себе следующий `OneTimeWorkRequest` через `enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, next)` + `setInitialDelay(interval)` и возвращает `Result.success()`. **KEEP внутри `doWork()` не работает** (текущий RUNNING-инстанс считается existing) — только REPLACE. `OneTimeWorkRequestBuilder<T>` reified — generic-хелпер не компилируется, нужны инлайновые билдеры (syncRequest/pollRequest/deltaRequest/deltaPollRequest/watermarkRequest).
  - Цепочки: `sync_pending_events`, `poll_pending_events`, `delta_sync`, `delta_chunk_poll`, `watermark_sync` (constraints `NetworkType.CONNECTED`).
  - `startWorkers()` (аналог прежнего `schedulePeriodicSync`) — immediate REPLACE всех 5 цепочек + не-unique one-shot sync/poll; вызывается из `AsopTerminalApp.onCreate`.
  - Сохранены: `enqueueOneShotSync()/delay`, `enqueueOneShotPoll()`, `enqueueOneShotDelta()`, `enqueueForcedDeltaChunkPoll()`, `enqueueFullDump()`, `stopDeltaJobs()/startDeltaJobs()`, `WATERMARK_WORK_NAME = "watermark_sync"` (публичная константа).
  - Дельта-цепочки: при `deltaJobsEnabled=false` воркер в начале `doWork` **не резолудит себя** (цепочка умирает) — иначе `stopDeltaJobs()` не работает; forced runs сохраняют `Result.retry()`.
  - `PendingEventPoller` (500 мс, в памяти) по-прежнему шлёт не-unique one-shot SyncWorker при PENDING — мгновенный отклик; цепочка обеспечивает ритм.
- **web-admin** `pages/Terminals.tsx` — вкладки: «Перевозчики» (список терминалов + колонка «Профиль»), «Дистрибьюторы» (CRUD `distributor-terminals`, фильтр по дистрибьютору), «Профили» (CRUD `terminal-profiles`: JSON-редактор params + чекбокс «Базовый профиль», удаление базового заблокировано). API: `api/terminalProfiles.ts`, `api/distributorTerminals.ts`; типы `TerminalProfile`/`DistributorTerminal` в `types/reference.ts`, `Terminal.profileId` в `types/index.ts`.

## Фискализация (промпт 017)

Регистрация расчётов в ОФД через фискального посредника. Серверный контур + Android-часть (QR чека у терминала и дистрибьютора) готовы; не реализованы monthly-отчёты (`ASOP_FISCAL_MONTHLY_REPORTS`) и поллинг статуса чека с терминала. Подробно — `doc/context.md` раздел 8 «Фискализация (промпт 017)» и `doc/smoke-tests.md` «Smoke Test: Фискализация».

### DB (7 таблиц)

- **`ASOP_FISCALIZERS`** — глобальный словарь ОФД/посредников: `FISCALIZER_ID` UUIDv7 PK, `FISCALIZER_CODE VARCHAR(50) UNIQUE` (= code адаптера, напр. `BIFIT`), `FISCALIZER_NAME`, `BASE_API_URL VARCHAR(500)` (база для построения URL чека), `IS_ACTIVE`, `VERSION`/`DELETED_AT` (delta-справочник). Индекс `idx_fiscalizers_active ... WHERE IS_ACTIVE`.
- **`ASOP_CARRIER_FISCALIZERS`** — привязка перевозчика: `CARRIER_FISCALIZER_ID` PK, `CARRIER_ID`, `FISCALIZER_ID`, `CONTRACT_ID` (NOT NULL, FK `ASOP_CONTRACTS`), `CUSTOM_API_URL` (перекрывает `BASE_API_URL`), `IS_PRIMARY`/`IS_ACTIVE`, `SETTINGS JSONB`, `VERSION`/`DELETED_AT`. UNIQUE `(CARRIER_ID, FISCALIZER_ID)`, partial `idx_cf_primary`. **Дельта филтруется** по carrier/region.
- **`ASOP_DISTRIBUTOR_FISCALIZERS`** — то же для дистрибьютора карт (`CARDS_DISTRIBUTOR_ID`, UNIQUE `(CARDS_DISTRIBUTOR_ID, FISCALIZER_ID)`). **В orchestrator-delta НЕ входит** — тянется дистрибьюторским JSON-pull'ом.
- **`ASOP_FISCALIZER_TOKENS`** — токены доступа: `TOKEN_ID` PK, `CARRIER_FISCALIZER_ID` XOR `DISTRIBUTOR_FISCALIZER_ID` (CHECK `chk_ft_link`; FK только на carrier), `TOKEN_ENCRYPTED BYTEA` (AES-GCM), `TOKEN_HINT`, `VALID_FROM`/`VALID_UNTIL` (CHECK `chk_ft_dates`), `STATUS ∈ ACTIVE|EXPIRED|REVOKED`. **Без `VERSION`/`DELETED_AT`** — на терминал/дистрибьютор НЕ синкаются (административный ресурс). Индекс активных `idx_ft_active`.
- **`ASOP_FISCAL_RECEIPTS`** — чеки: `RECEIPT_ID` PK (он же Idempotency-Key = клиентский UUIDv7 терминала/дистрибьютора, см. ниже), `TRANSACTION_ID` **nullable** (FK `ASOP_TRANSACTIONS`; NULL для дистрибьюторских чеков и терминальных до резолва), `ACQ_REFERENCE VARCHAR(100)` (ссылка эквайрера — общий ключ дедупа с авто-контуром, индекс `idx_fr_acq`), `AMOUNT NUMERIC(10,2)` (сумма чека — для Z-отчётов дистрибьютора/терминала), `CARRIER_ID`/`CARDS_DISTRIBUTOR_ID`/`CARRIER_FISCALIZER_ID`/`DISTRIBUTOR_FISCALIZER_ID` nullable, `SOURCE ∈ TERMINAL|DISTRIBUTOR`, `PAYMENT_TYPE` (default CARD), `RECEIPT_NUMBER`/`FISCAL_SIGN`, `STATUS ∈ PENDING|SENT|CONFIRMED|RETRY|FAILED|CANCELLED`, `ATTEMPT_COUNT`/`MAX_ATTEMPTS` (default 10), `LAST_ATTEMPT_AT`/`NEXT_RETRY_AT`, `LAST_ERROR_MESSAGE`, `RECEIPT_DATA`/`REQUEST_PAYLOAD`/`RESPONSE_DATA JSONB`, `FISCAL_URL`, `CONFIRMED_AT`.
- **`ASOP_FISCAL_RECEIPT_ATTEMPTS`** — журнал попыток: `ATTEMPT_ID` PK, `RECEIPT_ID` FK CASCADE, `ATTEMPT_NUMBER` (UNIQUE `(RECEIPT_ID, ATTEMPT_NUMBER)`), `TOKEN_ID` (FK → `ASOP_FISCALIZER_TOKENS.TOKEN_ID`, **= фактический TOKEN_ID**, НЕ linkId), `REQUEST_PAYLOAD`/`RESPONSE_PAYLOAD`, `HTTP_STATUS`, `SUCCESS`, `ERROR_MESSAGE`, `ATTEMPTED_AT`, `DURATION_MS`.
- **`ASOP_FISCAL_MONTHLY_REPORTS`** — структура есть, функционально не реализована.

Триггеры `VERSION`/soft-delete — через DO-блоки в `v001-init.sql` (единый changeset). Seed: `seed-data.sql` — BIFIT (`aa6c31f0-…`) + привязка к carrier `…1403` (`2a01bb62-…`) + токен (`fd4a6ea4-…`, `TOKEN_HINT='seed'`).

### admin-service (CRUD + `/delta`)

`FiscalizerController` (`/api/v1/fiscalizers`), `CarrierFiscalizerController` (`/api/v1/carrier-fiscalizers`), `DistributorFiscalizerController` (`/api/v1/distributor-fiscalizers`), `FiscalizerTokenController` (`/api/v1/fiscalizer-tokens`). Фискализаторы/carrier/distributor — DeltaSupport; токены — только list/get/post/put/delete. Токен шифруется `util/TokenCipher` (AES-GCM, отдельный util и в fiscal-service). **Привязка токена меняется и при обновлении**: `FiscalizerTokenController.update` принимает `carrierFiscalizerId`/`distributorFiscalizerId` — если пришла хотя бы одна не-null ссылка, токен перепривязывается (валидация `chk_ft_link`: ровно одна из двух); если обе null/опущены — прежняя привязка сохраняется (сам токен при пустом `token` не трогается). В web-admin форма токена показывает в списке «Привязка» имена перевозчика/дистрибьютора (не только фискализатора) и позволяет менять связь при редактировании.

### gateway

- `ServiceRegistry`: `fiscalizers`/`carrier-fiscalizers`/`distributor-fiscalizers`/`fiscalizer-tokens` → admin:8091; `fiscal` → fiscal-service:8090.
- `FiscalCommandController` — `POST /api/v1/sync/fiscal/receipts` (mTLS async, **общий для терминала и дистрибьютора**) → `FiscalCommandService.requestReceipt` (пробрасывает клиентский `receiptId ?: new UUIDv7`, `transactionId` (nullable), `carrierId`, `sessionId`, `cardsDistributorId`, `source` (default `TERMINAL`), `acqReference`/`rrn`, `regionId`/`timezone` в Kafka headers; `X-Event-Seq` для watermark) → Kafka `asop.fiscal.commands`.
- `DistributorSyncController` — `fiscalizers`/`distributor-fiscalizers` delta для дистрибьюторских приложений (JSON-pull, прямые mTLS `/api/v1/sync/distributor/**`).

### Android (терминал + дистрибьютор): офлайн-QR чека (промпт 017)

- **Терминал** (feitian, `android-terminal`): банковская оплата проезда (EMV-handoff в `SessionFlowViewModel.recordBankPayment`) **дополнительно** ставит в офлайн-очередь `PendingEventEntity` c `eventType=FISCAL_RECEIPT` (peer-событие к транзакции, отдельный `receiptId` UUIDv7) и показывает QR фискального чека **~3 с** (`FiscalQrState` в State VM, `FiscalQrImage` в `OpenTripScreen`, ZXing-рендер без сети). `fiscalUrl` строится **офлайн** из справочников дельты: `FiscalQrResolver` (`asop_carrier_fiscalizers` → `asop_fiscalizers`, ключи camelCase из payload_json; страница чека = `baseApiUrl` (хост ОФД) + `/processing-api/receipts/{receiptId}`, фолбэк при отсутствии справочников — шаблон `https://fp.bifit.com/processing-api/receipts/{receiptId}` — пример URL из prompt_017.md). DAO: `ReferenceRowDao.findActiveCarrierFiscalizerRow` / `findFiscalizerRowById` (LIKE по payload_json).
- **NFC-блок**: во время handoff'а **и** показа QR (`State.nfcBlocked = bankPayment?.handingOff == true || fiscalQr != null`) терминальный reader и воркер `NfcTagBus`-опроса приостановлены — чужой tap не закроет QR и не помешает app-payment.
- **Дистрибьютор** (`android-distributor`, standalone): `DistributorSyncApi` получил `fiscalizersDelta`/`distributorFiscalizersDelta` (`/api/v1/sync/distributor/*` mTLS) + `requestFiscalReceipt` (тот же `/api/v1/sync/fiscal/receipts`). `SyncStore` хранит `fiscalizers_json`/`distr_fiscalizers_json` + курсоры версий; `ProvisionSyncManager` пулит их (distributor-fiscalizers — с фильтром `cardsDistributorId` из BuildConfig); `FiscalizerProvider.resolveUrl(cardsDistributorId, receiptId)` строит fiscalUrl. `TopUpViewModel` после **успешной записи поездок** (`scanMifareWrite`, `written=true`) шлёт `FiscalReceiptRequest(source=DISTRIBUTOR, transactionId=null, cardsDistributorId=…, acqReference…)` и показывает QR ~3 с (`state.fiscalQr`), тапы в это время игнорируются (`MainActivity.onTagDiscovered`). Чек в fiscal-service создаётся и шлётся в ОФД **даже при недоступности сервера** — QR оптимистичный, ошибка не ломает флоу (логируется).
- **Дедуп терминал vs авто-контур**: `FiscalReceiptService.handleRequested` дедуплицирует по приоритету `receiptId → transactionId → acqReference`; `PaymentReceiptConsumer` (авто-чек по payment-событию) проверяет `findByTransactionId` → `findByAcqReference` перед созданием. Кто бы ни пришёл первым — чек один.

### fiscal-service (порт 8090)

- **Входы**: `FiscalCommandConsumer` (`asop.fiscal.commands`, `FiscalReceiptRequestedEvent`) и `PaymentReceiptConsumer` (`asop.payment.events`, авто-по-оплате; создаёт чек и сразу шлёт `source=TERMINAL`).
- **`FiscalReceiptService.handleRequested`**: **дедуп по приоритету** `receiptId` (клиентский UUIDv7, `findById`) → `transactionId` → `acqReference` (`findByAcqReference`), `switchIfEmpty`-цепочкой; иначе `resolveContext` → `insertReceipt` → `send`. `insertReceipt` пишет `template.insert(FiscalReceiptEntity)` (не `save()` — non-null UUID) с `ACQ_REFERENCE`.
- **`FiscalCommandConsumer` (статусы событий)**: при финальном `CANCELLED` публикует `FAILED` в `asop.fiscal.events`, при успехе/`RETRY` — `COMPLETED` c payload `{receiptId, status}` (событие = факт обработки команды, не результат ОФД).
- **`resolveContext`**: если `carrierId != null` или `cardsDistributorId != null` — берёт их напрямую; иначе (TERMINAL + `sessionId`) — `FiscalContextResolver.resolve(sessionId)`: `ASOP_SESSIONS.TID_ID → ASOP_TIDS → ASOP_CONTRACTS (contractor_type=BANK, ACTIVE, в датах) → ASOP_CARRIER_FISCALIZERS (is_active, ORDER BY is_primary DESC LIMIT 1)`.
- **`resolveAdapter`**: `carrierMono` (`findActive(carrierId)`) → `distributorMono` (`findActive(cardsDistributorId)`), иначе ошибка. `buildResolved` берёт `FiscalizerAdapterRegistry.get(fiscalizerCode)` (Map `providerCode → adapter`), `baseUrl = customApiUrl ?: baseApiUrl`, токен через `FiscalizerTokenRepository.findActiveForLink(linkId)` → `TokenCipher.decrypt`, `defaultIfEmpty(empty)`. Дистрибьюторский чек (`transactionId=null`, `source=DISTRIBUTOR`) идёт по `distributorMono` без резолва транзакции.
- **`post`**: `webClient.post().uri(base + adapter.registrationPath())`, header `Connector-Token: String(token)`, `Idempotency-Key: receiptId`, body = JSON из `adapter.buildRequest(ctx)` (= `receiptData` as-is для Bifit). `parseResponse` → success (`status in 200..299`) → `finishAttempt` (CONFIRMED/RETRY/CANCELLED + запись в attempts).
- **Ретраи**: `retryDue()` → `FiscalReceiptRepository.findDueForRetry(now, now-1мин)` (**PENDING старше 1 мин ИЛИ просроченный RETRY**), backoff = `min(retryInterval * 2^(attempt-1), 3600с)`; при `ATTEMPT_COUNT >= MAX_ATTEMPTS` → `CANCELLED`. `FiscalRetryScheduler` (`@Scheduled(fixedDelay)`, `fiscal.retry-enabled`).
- **`GET /api/v1/fiscal/receipts/{receiptId}/status`** (fiscal-api `FiscalApi`) → `FiscalReceiptStatusDto { receiptId, status, fiscalUrl, receiptNumber, confirmedAt }`.
- **Адаптеры** (`adapter/`): `FiscalizerAdapter` (default `registrationPath() = /processing-api/protected/documents/registration/receipts/token`), `BifitAdapter` (`providerCode="BIFIT"`, `buildRequest` пробрасывает `fiscalContext`, `parseResponse` читает `receiptNumber`/`number` + `fiscalSign`/`fs`/`fn`, `receiptUrl = baseUrl + /processing-api/receipts/{id}` с фолбэком на `https://fp.bifit.com/processing-api/receipts/{id}`), `FiscalizerAdapterRegistry` (Map по `providerCode`).
- **Конфиг**: `fiscal.max-attempts` (10), `fiscal.retry-interval-ms` (30000), `fiscal.retry-enabled`, `fiscal.token-secret`. Свой `WebClientConfig`.
- **Dev mock-ОФД**: контейнер `mock-fiscal` (`python:3.12-alpine`, `infrastructure/docker/mock-fiscal/server.py`, plain HTTP 8089) в docker-compose; seed `BIFIT.BASE_API_URL = http://mock-fiscal:8089` → чек реально доходит до `CONFIRMED` (сценарий регистрации чека + `/health`). **Хранит кассовый чек в памяти по `receiptId`** (Idempotency-Key из header'а регистрации) и **показывает его по URL страницы чека** `GET /processing-api/receipts/{receiptId}` (те же пути, что у Bifit — prompt_017.md), 404 если чек не найден; dev-индекс сохранённых чеков — `GET /receipts`. Т.к. QR (и `FISCAL_URL` в БД) строятся из `baseApiUrl`, в dev они указывают на mock-ОФД. Старый `MockFiscalController` из тестов удалён вместе с мёртвым `FiscalService.kt`. Для prod нужен реальный URL Bifit вместо заглушки.

### orchestrator / proto / web-admin

- **`MasterRegistry`**: `asop_carrier_fiscalizers` → admin `carrier-fiscalizers` (**filtered** — `FILTERED_TABLES`), `asop_fiscalizers` → admin `fiscalizers` (**global**). `asop_distributor_fiscalizers`/`asop_fiscalizer_tokens`/`asop_fiscal_receipts`/attempts — **в дельте НЕ участвуют**.
- **proto** (`schema.proto`, backend + Android идентичны): `DeltaChunk.asop_fiscalizers = 46`, `asop_carrier_fiscalizers = 47`; `FiscalizersRow`/`CarrierFiscalizersRow` + `FiscalizersFile`/`CarrierFiscalizersFile` (автогенерик `ProtoRowMapper`/`FullSyncService`, camel-имя в ZIP).
- **web-admin**: страница «Фискализация» (`/fiscalization`, `pages/Fiscalization.tsx`, `api/fiscalization.ts`, типы в `types/reference.ts`), пункт в Sidebar; CRUD фискализаторов/связей/токенов.
- **События**: `FiscalReceiptRequestedEvent` (+ новые поля `sessionId`/`cardsDistributorId`/`source`) в `asop.fiscal.commands`; `CommandResult` в `asop.fiscal.events` (gateway `CommandEventConsumer` → `EventService`).

### Известные пробелы (не реализовано)

- **Distributor receipt flow** end-to-end: реализован (QR + `source=DISTRIBUTOR`), но e2e-прогон на железе не выполнен.
- **`ASOP_FISCAL_MONTHLY_REPORTS`** — структура есть, агрегация не реализована.
- **`GET /fiscal/receipts/{id}/status`** — JWT-only (терминал по mTLS не достучится): QR терминала оптимистичен, поллинг статуса чека не реализован.
- **Dev**: mock-ОФД (`mock-fiscal` контейнер) закрывает регистрацию чека до `CONFIRMED` и показывает чек по URL (`/processing-api/receipts/{receiptId}`), чеки в памяти (теряются при рестарте контейнера); для prod нужен реальный URL Bifit (seed `BIFIT.BASE_API_URL`) вместо `http://mock-fiscal:8089`.

## GPS-трекинг, live-карта и пассажирское приложение (промпт 014/015+)

Полный контур: терминал → gateway → Kafka → session-service (запись) → API `/tracking/live` (snap-to-route) → web-admin LiveMap **и** пассажирское Android-приложение (osmdroid).

### Цепочка записи координат (session-service)

```
Android GpsTrackingService (foreground, mock/FusedLocation) → POST /sync/gps/positions (mTLS, X-Event-Seq)
→ gateway GpsCommandController → EventService PENDING + Kafka asop.gps.commands (headers X-Event-Id/X-Terminal-Seq/X-Carrier-Id/X-Region-Id/X-Timezone)
→ session-service GpsCommandConsumer (группа session-service-v5):
    KalmanFilterRegistry.getFilter(terminalKey) → GpsPositionFilter.filter(lat,lon) → (smoothedLat, smoothedLon)  [alpha=0.6, экспоненциальное сглаживание]
    watermark.applyInOrder(terminalId, seq, ...) → APPLIED/ALREADY_APPLIED → CommandResult COMPLETED в asop.gps.events (gateway CommandEventConsumer → EventService complete/fail)
    INSERT ASOP_GPS_TRACKING (ST_GeogFromText WKT, STATUS='MOVING', SESSION_ID=shift.id)
@Scheduled 30 мин → filterRegistry.cleanup() (idle >30 мин)
```

**Watermark-ordering** (`X-Terminal-Seq` из HTTP `X-Event-Seq`): `terminalId == null` → применяется сразу без watermark; иначе APPLIED / ALREADY_APPLIED / DEFERRED (PENDING_WATERMARK) — порядок событий терминала сохранён (промпт 012).

**Условие записи точки на терминале**: включён тумблер «Геопозиция», открыта смена (SHIFT) и рейс (TRIP) с ТС+путём. `vehicleId = trip?.vehicleId ?: shift?.vehicleId`, `pathId — аналогично`; если оба null → точка молча отбрасывается. `SESSION_ID = shift.id` (НЕ trip.id) — GPS-привязка к смене, `vehicleId/pathId` из открытого TRIP. Интервал: `LOCATION_INTERVAL_MS=5_000` / fastest 3 c, batch ≥10 → trigger sync. Debug GPS через `MockRoutePlayer` (`isDebugGps` default true).

### Snap-to-route (session-service `gps/GpsRouteSnapper.kt`)

- `snap(pathId, lat, lon, maxDistanceMeters=300.0): Mono<SnappedPoint>` — проекция точки на полилинию `ASOP_PATHS.ROUTE_OBJECT` (jsonb GeoJSON `LineString`, `[lon,lat]`).
- Кэш геометрии `ConcurrentHashMap<UUID, CachedGeometry>` **TTL 5 мин** + re-entrancy guard (in-flight расшарен).
- `parseLineString` → `[lat,lon]`; `projectPointToSegment` — локальная equirectangular аппроксимация (`DEG_TO_M_LAT=111_320`, `DEG_TO_M_LON=78_800`); `haversineMeters` (`EARTH_RADIUS_M=6_371_000`). Если лучшая дистанция > maxDistanceMeters → null (без снапа).
- `snap()` возвращает `Mono.empty()` при `pathId == null` или пустой геометрии (`mapNotNull`). **`TrackingService.getLiveVehicles` компенсирует это `.defaultIfEmpty(dto(null))`** — иначе `flatMap` терял ТС из ответа (live API возвращал `[]` для путей без геометрии). Vehicle всегда присутствует с raw-координатами, `snapped` null при отсутствии снапа.

### Live-API (session-service `controller/TrackingController.kt`, `service/TrackingService.kt`)

- `GET /api/v1/tracking/live?regionId&carrierId&vehicleId&freshSec` (default **freshSec=600**):
  CTE `latest` `DISTINCT ON (g.VEHICLE_ID)` с `RECORDED_AT > NOW() - freshSec`, `ST_Y/ST_X(GPS_COORD::geometry)`, JOIN `ASOP_VEHICLES` (VEHICLE_NUMBER/VEHICLE_NAME), LEFT JOIN `ASOP_PATHS` (PATH_NAME/ROUTE_ID), LEFT JOIN `ASOP_VEHICLE_TYPES` (TYPE_NAME). Фильтры: `v.CARRIER_ID=:carrierId`, регион через `CARRIER_ID IN (SELECT CARRIER_ID FROM ASOP_CARRIERS WHERE REGION_ID=:regionId)`. `flatMap` → `findSnapped(pathId, lat, lon)`.
  `LiveVehicleDto`: `vehicleId, vehicleNumber, vehicleName, vehicleType, latitude, longitude, snappedLatitude?, snappedLongitude?, speedKmh?, recordedAt, pathId?, pathName?, routeId?, sessionId?`.
- `GET /api/v1/tracking/vehicle/{vehicleId}/track?minutes` (default 15) → `TrackPointDto` (все точки за N минут ASC, каждая снапнута).
- session-service `SecurityConfig`: `pathMatchers("/api/v1/tracking/**").permitAll()` (публичный — auth делает gateway).

### Gateway публичный контур + proxy

- `config/ApiKeyHmacFilter.kt` — WebFilter `/api/v1/public/**`: `X-API-Key` (иначе 401), в keyCache (403), sliding-window rate-limit (default 60/мин → 429). Если `X-Timestamp`+`X-Signature` → HMAC-SHA256 по `"" + timestamp`, `|now-ts|>300с` → 401. Конфиг `asop.api-keys`/env `ASOP_API_KEYS`, формат `key:hmac_secret:rate_limit`.
  Default: `asop-passenger-prod-key-2026:a1b2...e1f2:60`.
- `controller/PublicProxyController.kt` — `/api/v1/public/**`: `sub.startsWith("tracking")` → session-service:8085, `starts("stops")` → route-service:8092, иначе 404. Пробрасывает query-string, снимает `public/`.
- `SecurityConfig` gateway: **новая chain `@Order(0)`** `publicPassengerFilterChain` для `/api/v1/public/**` (`permitAll`, auth в WebFilter).
- `ServiceRegistry`: `tracking` → session-service:8085, `stops` → route-service:8092 (и для JWT-proxy web-admin).

### web-admin LiveMap + редактор маршрута

- `pages/LiveMapPage.tsx` — Leaflet, OSM-тайлы, центр `[44.95,34.11]` zoom 12; `useQuery(['liveVehicles'], getLiveVehicles({freshSec:120}), refetchInterval:3000)`. `VehicleLayer`: плавное перемещение маркеров CSS `transition: transform 4.5s linear`, цвет по `vehicleType` (Автобус #2563eb, Троллейбус #16a34a, Трамвай #dc2626, Маршрутное такси #f59e0b, else #6b7280). Попап: №ТС/тип/имя/pathName/скорость/запись. Фильтры: «По маршруту (snapped)» (`showSnapped` → snappedCoord vs rawCoord), поиск по №, типы ТС, удаление устаревших маркеров. Follow-vehicle (клик → pan, debounce 2.5 c).
- `pages/routes/RouteEditorPage.tsx` — редактор геометрии пути: `RouteDrawer` (клик=вершина, пунктир-превью, Enter/«Готово (линия)» завершает — **dblclick убран**), Ctrl+click удаляет вершину. `densifyPolyline(points, DENSE_STEP_METERS=40)` — пересэмплинг ~40 м. `save()`: `routeObject = JSON.stringify({type:'LineString', coordinates: dense.map(([lat,lon])=>[lon,lat])})` (GeoJSON `[lon,lat]`), `updatePath`. Показ «Вершин (кликов)» + «Точек в базе (шаг 40 м)». `finishedRef` всегда `false` на загрузке (можно продлевать).
- `api/tracking.ts` — `getLiveVehicles({regionId?,carrierId?,vehicleId?,freshSec?})`, `getVehicleTrack(vehicleId,minutes=15)`.
- Sidebar: «Мониторинг»/«Карта ТС» (`/live-map`), «Маршруты и Пути»/«Редактор маршрута» (`/route-editor`).

### Пассажирское приложение (`frontend/passenger-app`, `ru.asop.passenger`)

- Kotlin + Compose + **osmdroid 6.1.18** + Hilt + Moshi + Retrofit. `applicationId="ru.asop.passenger"`, minSdk 26 / targetSdk 35.
- Base URL `https://192.168.1.6:8080` (BuildConfig `GATEWAY_BASE_URL` из `local.properties` `gateway.host`, default `10.0.2.2`); **отладка отключает SSL-проверку** (trustAllCerts) — production вернуть.
- `network/PassengerApi.kt`: `GET public/tracking/live`, `public/tracking/vehicle/{id}/track`, `public/stops/bbox(?southWest&northEast)`, `public/stops/{stopId}/routes`.
- `network/HmacInterceptor.kt` — добавляет `X-API-Key`/`X-Timestamp`/`X-Signature` (ключ/секрет захардкожены в `AppModule.kt`).
- `ui/MapScreen.kt`: `TileSourceFactory.MAPNIK`, zoom 15; `displayVehicles = vehicles.filter { snappedLatitude != null && snappedLongitude != null }` — **скрывает ТС без снапа** (не на маршруте). Маркер на `snappedLatitude ?: latitude`; **интерполяция 4.5 c** (coroutine, 30 шагов). Трек выбранного ТС — polyline (синий, 6px). Экранные состояния `MapScreenState`: MAP_ONLY/STOP_SELECTED/ROUTE_SELECTED/VEHICLE_SELECTED. FAB → `loadStops(bbox)`.
- `model/PassengerViewModel.kt`: polling `getLiveVehicles(freshSec=120)` каждые **3 c**.
- Остановки (route-service `controller/StopsBboxController.kt` `/api/v1/stops/bbox`), маршруты остановки (`StopRoutesController.kt` `/api/v1/stops/{stopId}/routes`) — публичные, SNap через gateway.

### Mock GPS (терминал)

- `gps/MockRoutePlayer.kt` — `ROUTE_FILE = "mock_route_301.json"` (assets), список `RoutePoint(lat,lon,speed,delayMs)`; зацикливание `currentIndex = (currentIndex+1) % points.size`; emit через `Handler(Looper.getMainLooper())`.
- `assets/mock_route_301.json` — 356 точек по маршруту 301 (`...222000006700`), `delayMs=5000`, `speed=40`, цикл ~29.7 мин. Геометрия сидится в `seed-data.sql` (`UPDATE ASOP_PATHS SET ROUTE_OBJECT = '{"type":"LineString","coordinates":[...356...]}'::jsonb WHERE PATH_ID='00000000-0000-0000-0000-222000006700'`).
- `SyncPreferences.KEY_DEBUG_GPS` (`isDebugGps`, default true dev): debug → MockRoutePlayer → `handleMockLocation`, иначе `FusedLocationProviderClient` (PRIORITY_HIGH_ACCURACY).
- Старый `mock_route_simferopol.json` (100 точек, путь `...222000008400`) — геометрия в `infrastructure/docker/seed-route-geometries.sql` (не используется).

### DDL `ASOP_GPS_TRACKING` (asop_schema.sql)

```
POSITION_ID UUID PK      VEHICLE_ID UUID NOT NULL   PATH_ID UUID NOT NULL
SESSION_ID  UUID NULL     GPS_COORD GEOGRAPHY(POINT,4326)
RECORDED_AT TIMESTAMPTZ   SPEED_KMH NUMERIC(5,2)     STATUS VARCHAR(30) DEFAULT 'MOVING'
PK (POSITION_ID, RECORDED_AT); PARTITION BY RANGE (RECORDED_AT)
FK: fk_gps_vehicle→ASOP_VEHICLES (CASCADE), fk_gps_path→ASOP_PATHS, fk_gps_session→ASOP_SESSIONS
Индексы: idx_gps_vehicle_time (VEHICLE_ID, RECORDED_AT DESC), idx_gps_geo GIST(GPS_COORD)
```

### Константы/дефолты (quick ref)

- `LOCATION_INTERVAL_MS=5_000`, `LOCATION_FASTEST_INTERVAL_MS=3_000`, `GPS_BATCH_SIZE=10` (терминал)
- `freshSec` дефолт **600** (бэкенд), web-admin и пассажир поллят с **freshSec=120** каждые **3 c**
- `maxDistanceMeters=300.0` (snap), геометрия-kкэш **TTL 5 мин**
- `DENSE_STEP_METERS=40` (редактор маршрута)
- Интерполяция маркеров **4.5 c** (web-admin CSS transition / пассажир coroutine)
- API-key default `asop-passenger-prod-key-2026:a1b2...e1f2:60`

## Отчёты (reports)

Шесть sync GET в **card-service** через gateway (`ServiceRegistry["reports"]` → `card-service:8086`), все без Kafka. Страницы web-admin: «Реестр поездок» `/reports/trip-registrations`, «Отчёт по сменам» `/reports/shifts`, «Список смен» `/reports/shift-list`, «Z отчёт» `/reports/z-report`, «Z отчёт (дистрибьюторы)» `/reports/distributor-z-report`, «Сводный, льготники» `/reports/benefit-trips` (пункт «Отчёты» в Sidebar).

**Реестр операций регистрации проезда** (`TripRegistrationReportRepository`, ~29 колонок): организация/перевозчик/маршрут/смена/рейс, ТС, терминал, водитель, карта, льгота, тариф, форма оплаты, сумма, RRN. Фильтры — query-параметры `dateFrom/dateTo` + scope (region/carrier/organizer/route/terminal/…), offset/limit; итоги 5 уровней через `GROUPING SETS` (при offset>0 агрегаты остаются по полной выборке).

**Отчёт по сменам** (`ShiftReportRepository`, 20 колонок): смена → первый рейс (`ORDER BY t.STARTED_AT`, не `CREATED_AT` — у дочерних транзакций CREATED_AT не гарантирован), счётчики транзакций, безнал/наличные, доли (`failedSharePct`/`cashlessSharePct` приходят уже в процентах, фронт `formatPct` без ×100). Итоги 4 уровней (организатор → перевозчик → маршрут → смена). **Наличные** = нет банк-платежа + результат `…0901` + `METADATA->>'tripsDebited'=0` и `'tripsAfter'=0` (валидации `…0803` без списания не считаются оплатой); сумма `metadata.amount → t.AMOUNT`. **Soft-deleted смены НЕ фильтруются** (`sh.DELETED_AT IS NULL` убрано — история операций должна сохраняться), «Сумма безнал (без скидки)» всегда NULL (источник не надёжен).

**Сводный по льготам** (`BenefitReportRepository`, 8 колонок: № п/п, регион, код, категория, поездок, без ставки, возмещение/поездку, сумма): зерно — (регион, категория), итоги 2 уровней через `GROUPING SETS` (регион → категория), grand-итог из строк если не обрезаны, иначе из totals уровня 1. Льготная поездка: тип `…0801`/`…0803` + `INNER JOIN ASOP_SESSIONS` (только рейс), `metadata.declined <> true`; льгота — `metadata.benefitId` терминала (Android пишет его в metadata), fallback серверный `ASOP_TRANSACTION_CARDS(PAYER) → ASOP_CARDS.USER_ID → свежий ASOP_USER_BENEFITS` (по демо-данным fallback даёт 13 из 18 поездок). **Возмещение = тариф × доля скидки**: тариф — `ASOP_TARIFF_RATES.PRICE` через LATERAL с приоритетом PATH_ID рейса → CARRIER_ID → «любой активный» (MVP-fallback, `TODO(prod): убрать ветку ELSE` — иначе считается по чужому тарифу); доля — `ASOP_BENEFIT_STEPS.DISCOUNT_SHARE`, ступень по числу льготных поездок **пользователя** за отчётный период (`user_trips` CTE — `metadata.tripsAfter` у льготных поездок null, остаток неприменим). `tripsWithoutRate` — поездки без ставки (нет активного тарифа или нет шагов): входят в `tripsCount`, дают 0 к сумме (иначе сумма молча обнуляется). Дата — `metadata.tripsAt` (epoch ms), fallback `STARTED_AT`. Фильтры: `dateFrom/dateTo` + `regionId`/`carrierId`/`benefitId` + limit/offset (default 1000, `dateTo < dateFrom` → 400). **Регион группы = `bn.REGION_ID`** (льгота привязана к региону), имя — `COALESCE(MUNICIPAL_DIVISION, ADMIN_DIVISION)`: **`ASOP_REGIONS` не имеет колонки `REGION_NAME`** (ранее SQL падал `column rg.region_name does not exist`). Группировка/сортировка — регион → код категории.

**Список смен** (`ShiftListReportRepository`, 25 колонок = 23 из внешнего CSV + ТК кол-во/сумма): строка на смену — перевозчик, ID смены, ФИО водителя (тот же формат, что в реестре), начало/конец/длительность (`HH:MM:SS`, NULL у открытых смен — они включаются), SN терминала, ГРЗ, тип ТС, маршрут, организатор, территории организатора (`string_agg(DISTINCT COALESCE(MUNICIPAL_DIVISION, ADMIN_DIVISION), ', ')`), тип маршрута (`ROUTE_CATEGORY` → городской/пригородный/межгородный/экспресс, NULL → «—»), начало/конец маршрута (первый/последний рейс смены, fallback — время смены) и четыре группы оплат (кол-во/сумма) + итого. **Вселенная поездок**: типы `…0801`/`…0803`, результаты `…0901`/`…0903`, `metadata.declined != true`. **Bucket-приоритет: `is_bank` → БК; иначе льгота → МФК; иначе `ride_like` (`tripsAfter`/`tripsBefore`/`tripsDebited>0`) → ТК; иначе Нал** (решение 2026-10-07: оплата по эквайрингу от льготника остаётся БК — 3 демо-строки). Суммы: БК — `COALESCE(bp.AMOUNT, metadata.amount, AMOUNT)`; МФК — компенсация тариф × доля скидки (LATERAL `ASOP_TARIFF_RATES` PATH→CARRIER→иначе + ступень `ASOP_BENEFIT_STEPS` по числу льготных поездок пользователя за период); ТК — тариф × кол-во; Нал — `COALESCE(metadata.amount, AMOUNT)`. Льгота: `metadata.benefitId` (UUID regex) → fallback назначения (`ASOP_TRANSACTION_CARDS(PAYER) → ASOP_CARDS → ASOP_USER_BENEFITS`), как в «Сводном, льготниках». Период фильтрует СМЕНЫ по `STARTED_AT`, транзакции берутся по рейсам смены целиком. Фильтры — те же, что в «Отчёте по сменам» (регион/организатор/перевозчик/маршрут/путь/ТС/терминал/водитель); `dateTo < dateFrom` → 400. Итоги — один объект `ShiftListTotals` по ПОЛНОМУ набору (не зависит от limit/offset), сортировка: организатор → перевозчик → маршрут → начало смены. **При сборке фильтров обязателен `WHERE TRUE`** (`conditions()` возвращает `WHERE TRUE AND …`) — без него SQL падает `syntax error at or near "AND"`.

**Карта в реестре — формат `СХЕМА:*ПОСЛ4`** (как в «Сменах и рейсах»): схема из `METADATA->>'paymentSystem'` терминала с нормализацией (`Visa→VISA`, `MasterCard→MASTERCARD`, `UnionPay→UNIONPAY`, `МИР→МИР`), иначе BIN (`2200–2204→МИР`, `4→VISA`, `51–55`/`2221–2720→MASTERCARD`, `34/37→AMEX`, иначе `Карта`); последние 4 — `metadata.cardLast4` → `ASOP_CARD_BANKS.PAN_LAST4` → `ASOP_BANK_PAYMENTS.PAN_LAST4`. Если нет ни схемы, ни last4 — колонка NULL (НЕ `******`); МИФЕР — hex UID карточки.

**Связка «платёж ↔ транзакция» (дедуп, 2026-10-06):**
- `payment-service PaymentService.resolveTransactionLink` при `POST /api/v1/payment/report`: если `transactionId` не передан, матчит первый (`ORDER BY CREATED_AT ASC`) `ASOP_TRANSACTIONS` с `METADATA->>'acqReference' = ACQUIRER_REFERENCE` и заполняет `transactionId`/`sessionId`. Если транзакция ещё не пришла — остаётся NULL.
- Fallback в отчётном SQL (реестр и смены, LATERAL-джойн `ASOP_BANK_PAYMENTS`): платёж привязывается по `TRANSACTION_ID`, либо — когда он NULL — по `ACQUIRER_REFERENCE = metadata.acqReference` **только к ПЕРВОЙ транзакции** с этим acq (`NOT EXISTS` по более ранней) → репорт-дубликаты транзакций не задвоят оплату, а платёж не теряется до прихода `/sync/transactions`. Сортировка: прямое совпадение `TRANSACTION_ID` приоритетнее acq-fallback.

**Z отчёт** (`ZReportRepository`, кассовый Z-отчёт терминала): тот же SQL, что «Список смен», но категории оплат переименованы по семантике Z-отчёта — **Наличные** (= CASH), **Банковская карта** (= BK), **МФК (МайФер Карта)** (= ТК, `ride_like`/списание поездок с мифера), **Льгота** (= МФК/`benefit_id`, любая льгота с гос. возмещением), плюс итог **«Билетов»** (= сумма четырёх). Структура: сводка по сменам (`rows`) + детализация по маршрутам/рейсам (`segments`, агрегация по `trip_id`). Ответ `ZReportResponse { title, dateFrom/dateTo, totalRows, limit, offset, totals, rows, segments }`; `ZReportRow`/`ZReportSegment`/`ZReportTotals` — колонки категорий `cash/bank/mifare/benefit` (+ вычисляемые `totalCount/totalSum`). Фильтры — полный набор (как у «Списка смен»). Веб: страница с двумя таблицами («Сводка по сменам» + «Детализация по маршрутам») и итогами; Excel-выгрузка — листы «Смены»/«Маршруты»/«Итоги».

**Z отчёт (дистрибьюторы)** (`DistributorZReportRepository`, реестр фискальных чеков дистрибьюторов): строка = один чек `ASOP_FISCAL_RECEIPTS.SOURCE='DISTRIBUTOR'` (JOIN `ASOP_CARDS_DISTRIBUTORS`). Колонки: дистрибьютор (название+ИНН), № чека, ФП (`FISCAL_SIGN`), дата/время (`CREATED_AT`), сумма (`AMOUNT`), способ оплаты (**наличные** = `ACQ_REFERENCE IS NULL`, **банковская карта** = `IS NOT NULL`), статус. Итоги `DistributorZReportTotals { receiptsCount, cashCount/cashSum, bankCount/bankSum, totalSum }`. Фильтры: период + `cardsDistributorId`. Веб: страница с одной таблицей + итоги; Excel — листы «Чеки»/«Итоги». **Важно**: сумма чека хранится в `ASOP_FISCAL_RECEIPTS.AMOUNT` (добавлена в этой фиче — до неё `RECEIPT_DATA` содержал только description, amount терялся).

Веб: `api/reports.ts` + `api/reports-shifts.ts` + `api/reports-benefit.ts` + `api/reports-shift-list.ts` + `api/reports-z-report.ts` + `api/reports-distributor-z.ts`, страницы в `pages/reports/` (`TripRegistrationReportPage`/`ShiftReportPage`/`BenefitReportPage`/`ShiftListReportPage`/`ZReportPage`/`DistributorZReportPage`), общее `columns.ts` (`REPORT_COLUMNS`/`SHIFT_REPORT_COLUMNS`/`BENEFIT_REPORT_COLUMNS`/`SHIFT_LIST_REPORT_COLUMNS`/`Z_REPORT_COLUMNS`/`Z_REPORT_SEGMENT_COLUMNS`/`DISTRIBUTOR_Z_REPORT_COLUMNS`, `formatPct`) и `excelXml.ts` (SpreadsheetML-выгрузка, листы «Строки»+«Итоги», `downloadExcelXml`/`downloadShiftExcelXml`/`downloadBenefitExcelXml`/`downloadShiftListExcelXml`/`downloadZReportExcelXml`/`downloadDistributorZReportExcelXml`). Все шесть страниц: `filters-panel`/`filters-row`/`field`, кнопка «Построить отчёт» + «Выгрузить в Excel», `report-summary`/`report-totals`, `applied`-состояние не сбрасывается при смене фильтров (авто-refetch после первого построения). Демо-данные — `infrastructure/docker/seed-data-report-demo.sql`.

## КРС-приложение (промпт 020 / 020.1 / 020.2)

Android-приложение для контролёров КРС (`frontend/android-krs`, standalone Gradle-сборка, composite `android-nfc`, **включён в корневой `settings.gradle.kts`** как `includeBuild("frontend/android-krs")`) получает данные рейса с терминала по **WiFi (UDP beacon + TCP + AES-GCM)** и выполняет offline-проверки пассажирских карт.

**Промпт 020.1** — рефакторинг: VCM1-only, вход по карте КРС-сотрудника, исправлены критические баги handover, backend-таблицы `ASOP_AUDIT_TASK_PATHS`/`ASOP_AUDIT_INSPECTION_DETAILS`, DB-фильтрация, валидация статусов.

**Промпт 020.2** — рефакторинг: `ASOP_CONTRACTS` связана с `ASOP_AUDIT_SERVICES` через `AUDIT_SERVICE_ID` при `CONTRACTOR_TYPE='KRS'`; `ASOP_AUDIT_INSPECTIONS` больше не содержит `TASK_ID`, связь M2M через `ASOP_AUDIT_INSPECTION_TASKS`; web-admin — отдельный раздел «КРС» со справочниками и операциями.

### Архитектура handover

```
Android KRS (controller)  ←── UDP beacon ──►  Android Terminal (Feitian F20)
       │                                       │
       └────────── TCP + AES-GCM ──────────────┘
```

- **Терминал** (`frontend/android-terminal`):
  - `krs/KrsWifiServer` — WiFi handover server: рассылает UDP beacon (`ASOP-TERM:<token>:<ip>:<port>`), принимает TCP-соединение, выполняет HMAC-SHA256 auth по `taskId` и роли контролёра, отправляет JSON payload с рейсом/оплатами (AES-GCM, сессионный ключ через **HKDF-SHA256** из `token`).
  - `krs/KrsHandoverManager` — перед стартом проверяет, что на терминале **открыт рейс**; генерирует 32-байтный `token` и регистрирует его в replay-store (TTL 2 мин). `verifyAuth()` проверяет `taskId`, роль, HMAC-SHA256 dev-подпись (±60 с), членство в бригаде конкретного задания (`ACTIVE`), `currentTrip.pathId ∈ task.pathIds`, чёрный список `controllerCardId`.
  - `krs/KrsPayloadBuilder` — формирует payload из текущего `TRIP` + `SHIFT` + `trip_payments` + legacy `transactions`, включая `blacklistsSnapshot`, `benefitsSnapshot`, `asopKeyMaterial`.
  - `ui/screen/KrsHandoverScreen` — экран прогресса в drawer «Передать данные КРС».
- **KRS-приложение** (`frontend/android-krs`):
  - `ui/screen/LoginScreen.kt` — вход по NFC-tap карты контролёра (VCM1), identity сохраняется в `EncryptedSharedPreferences`.
  - `nfc/ControllerCardReader` — чтение своей карты КРС (VCM1).
  - `nfc/PassengerCardReader` — чтение пассажирских VCM1-карт (sector 1, `cardId`, `bitmask`, `tripsLeft`, `entityUuid`).
  - `bt/KrsWifiClient` — получает UDP beacon, подключается по TCP, расшифровывает payload.
  - `data/PassengerCheckUseCase` — offline-логика: blacklist → payment по `cardId`/`uid` → льгота по `userId` из карты → VCM1 `tripsLeft > 0` → fallback по `payments`.
  - `data/Repository` — `EncryptedSharedPreferences` для identity, offline проверки + chunked upload inspections на сервер (≤50 checks за запрос).
  - `db/AppDatabase` — Room: `checks`, `trip_snapshots`.
  - UI: Login / Home / Check / Tasks (OMEGA-стиль).

### Backend

- `audit-service`: CRUD `audit-tasks`, `audit-brigades`, `audit-brigade-members`, `audit-inspections`; delta endpoints `/api/v1/audit/tasks/delta`, `/api/v1/audit/brigades/delta`, `/api/v1/audit/brigade-members/delta`.
- `carrier-service`: договоры с `CONTRACTOR_TYPE='KRS'` привязаны к `ASOP_AUDIT_SERVICES` через `AUDIT_SERVICE_ID`; валидация в `ContractService.create/update`.
- Схема:
  - `ASOP_CONTRACTS.AUDIT_SERVICE_ID` — nullable FK на `ASOP_AUDIT_SERVICES`, обязателен при `CONTRACTOR_TYPE='KRS'`.
  - `ASOP_AUDIT_TASK_PATHS` — пути задания (вынесены из JSON `pathIds`).
  - `ASOP_AUDIT_INSPECTIONS` — акты проверок (без `TASK_ID`).
  - `ASOP_AUDIT_INSPECTION_TASKS` — связь M2M актов с заданиями.
  - `ASOP_AUDIT_INSPECTION_DETAILS` — детали проверенных пассажиров (вынесены из `metadata` JSONB).
- `AuditService`: DB-фильтрация `listTasks` (без загрузки всех строк в память), валидация переходов статусов заданий/бригад (`createTask()` всегда `DRAFT`, `updateTask()` меняет статус только через `setTaskStatus()`), валидация `createInspection()` (хотя бы один `taskId`, все задания `OPEN`/`IN_PROGRESS`, контролёр — член бригады или имеет роль `KRS_ADMIN`), транзакционное сохранение путей, M2M-ссылок и деталей.
- `AuditCommandConsumer`: слушает `asop.audit.commands`, вызывает `AuditService.createTask()`, публикует `CommandResult` в `asop.audit.events`.
- Proto: `AuditTasksRow`, `AuditBrigadesRow`, `AuditBrigadeMembersRow` + `DeltaChunk` поля 48/49/50.
- `MasterRegistry`: `asop_audit_tasks`/`brigades`/`brigade_members` → audit-service.
- Gateway: `AuditSyncController` (`/api/v1/sync/audit/**`, mTLS) + `PublicProxyController` (`/api/v1/public/audit/**`, API-key) для KRS-app.

### Web-admin

Отдельный раздел «КРС» в Sidebar:
- `/krs/services` — справочник служб КРС (`pages/krs/KrsServicesPage.tsx`, `api/routes.ts`).
- `/krs/contracts` — договоры с КРС (`pages/krs/KrsContractsPage.tsx`, `api/contracts.ts`): только `CONTRACTOR_TYPE='KRS'`, ссылка на службу через `auditServiceId`.
- `/krs/users` — привязка пользователей к службам КРС (`pages/krs/KrsUsersPage.tsx`, `api/routes.ts`).
- `/krs/tasks` — операционные задания КРС (`pages/krs/KrsTasksPage.tsx`, `api/auditTasks.ts`):
  - форма задания: выбор `issuerType` (`CARRIER`/`ORGANIZER`), зависимый dropdown `carrierId`/`organizerId`, dropdown `routeId`, мультиселект `pathIds`, dropdown `assignedAuditServiceId`; статус меняется только кнопками Открыть/Закрыть.
- `/krs/brigades` — бригады КРС (`pages/krs/KrsBrigadesPage.tsx`, `api/auditTasks.ts`):
  - dropdown `taskId`, бригадир фильтруется по роли `KRS_FOREMAN`, контролёры — по роли `KRS_CONTROLLER`, при добавлении контролёра указывается `deviceSerial`.
- `/krs/inspections` — акты проверок, только просмотр/detalization (`pages/krs/KrsInspectionsPage.tsx`, `api/auditInspections.ts`).

Старые пути `/audit-tasks` и `/user-krs` удалены из Sidebar и роутов.

### Исправления и доработки (2026-10-28)

- `GET /api/v1/audit/brigades` — список бригад с опциональным `?taskId=...` для страницы «Бригады КРС» (устранён 405).
- Глобальный фильтр слева работает на справочниках КРС: backend-фильтры по `regionId`/`carrierId` для `/api/v1/audit-services`, `/api/v1/contracts` (включая `KRS`), `/api/v1/user-krs`; frontend-страницы `KrsServicesPage`, `KrsContractsPage`, `KrsUsersPage` и общая `ContractsPage` передают параметры фильтра.
- Исправлено создание заданий/бригад/актов: `R2dbcEntityTemplate.insert()` вместо `ReactiveCrudRepository.save()` для новых сущностей; `AuditTaskPathEntity` приведена к схеме БД (убраны `created_at`/`updated_at`).
- На странице «Пользователи КРС» dropdown «Пользователь» тоже фильтруется глобальным фильтром.

### Исправления и доработки (2026-11-10)

- **Handover КРС переведён на WiFi**: терминал (`KrsWifiServer`) шлёт UDP beacon, KRS (`KrsWifiClient`) подключается по TCP; убраны HCE и Bluetooth Classic (Feitian F20 не поддерживает HCE, Bluetooth discoverability нестабилен).
- `docker-compose.yml`: `keycloak` `mem_limit` увеличен до 2048m (Keycloak 25 OOM при старте).
- `audit-service`: при создании бригады бригадир (`KRS_FOREMAN`) автоматически добавляется в `ASOP_AUDIT_BRIGADE_MEMBERS`.
- `KrsPayloadBuilder` теперь включает в payload `trip_payments` (МИФЕР + банковские оплаты) наряду с legacy `transactions`; для банковских оплат сохраняется UID карты.
- `PassengerCheckUseCase`: проверка по `cardId`/`uid` из оплат, затем льгота по `userId` карты, затем остаток поездок `tripsLeft`; чтение карты и проверка в KRS выполняются в `Dispatchers.IO`.

### Сборка

```bash
./gradlew clean build                                            # backend
./gradlew :android-terminal:app:clean :android-terminal:app:assembleDebug
./gradlew :android-krs:app:assembleDebug                         # из корня репозитория
cd frontend/web-admin && npm run build
```

### Ограничения MVP

- Подпись контролёра в KRS — HMAC-SHA256 dev-ключ (`krs-dev-sign-key`), в проде нужна подпись российской карты Микрон / mTLS.
- Подпись payload терминалом — не реализована; в production payload следует подписывать/верифицировать отдельно.
- Авторизация KRS-app — API-key (как passenger-app), не JWT/mTLS.
- Для чтения карты КРС на входе используется dev/zero ASOP-ключ; в проде нужна защищённая доставка ключей в KRS-app.
- Не реализованы отчёты по проверкам КРС.
- Проверка банковских карт в KRS работает только если UID карты сохранён в `trip_payments` терминала; в проде требуется надёжная связка PAN/UID.
