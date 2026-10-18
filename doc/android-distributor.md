# android-distributor — приложение дистрибьютора карт

Приложение для выдачи/пополнения транспортных карт (VCM1) на Android-терминалах (Feitian F20, Samsung и др.). Standalone Gradle-сборка в `frontend/android-distributor/`.

## Сборка и установка

```bash
cd frontend/android-distributor
./gradlew :app:clean :app:assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

Приложение использует `includeBuild("../android-nfc")` для общей NFC/VCM1-библиотеки `ru.asop.nfc:asop-nfc-lib:0.1.0`.

## Первичная настройка (регион + дистрибьютор)

При первом запуске, пока в `SyncStore` не выбран `cardsDistributorId`, показывается `DistributorSetup`:

1. `GET /api/v1/sync/distributor/regions` — список регионов.
2. `GET /api/v1/sync/distributor/cards-distributors?regionId=...` — дистрибьюторы региона.
3. Пользователь выбирает пару, приложение сохраняет её в `SyncStore`.

Эти два endpoint'а **permitAll** в gateway (`SecurityConfig` Order(1)), потому что у дистрибьютора ещё нет mTLS-сертификата.

## Регистрация терминала-дистрибьютора

`ProvisionSyncManager.registerAndSync()`:

1. `serial = ANDROID_ID`.
2. `paymentProviderId = "${PAYMENT_PROVIDER_ID}-${serial.takeLast(6)}"` — уникальный provider на терминал, иначе `uq_distributor_terminals_provider_id` падает с 422.
3. `POST /api/v1/distributor-terminals/cert-sign` (open HTTPS + HMAC) — 4-hop saga через crypto-service → terminal-service.
4. Пolling `GET /api/v1/events/{eventId}` до `COMPLETED`.
5. `POST /api/v1/sync/distributor/register` (mTLS) — upsert `ASOP_DISTRIBUTOR_TERMINALS`.
6. JSON-pull `keys/delta`, `tariffs/delta`, `fiscalizers/delta`, `distributor-fiscalizers/delta` → `SyncStore`.

## Пополнение карты

Флоу: карта дистрибьютора (auth) → ввод суммы/способа → банковская карта или наличные → запись поездок на MIFARE пассажира → фискальный чек.

### Банковская карта (F20)

Дистрибьютор не общается с банком напрямую, а ходит в локальное приложение `ru.asop.payment` (`android-payment`) по loopback HTTP:

```
android-distributor
  → broadcast ru.asop.payment.ACTION_START_SERVER  // поднять фоновый сервер app-payment без UI
  → POST http://127.0.0.1:8790/pay (HMAC-SHA256 по timestamp)
  → app-payment: FTSDK NFC/EMV, online-авторизация (мок или ВТБ)
  → APPROVED → distributor пишет tripsLeft на MIFARE
  → app-payment: POST /api/v1/payment/report (offline-capable)
```

**Важно:** broadcast используется вместо `startActivity`, чтобы app-payment не переключалось на передний план. Receiver `PaymentServerBootReceiver` в app-payment объявлен с `exported=true` и защищён permission `ru.asop.permission.START_PAYMENT_SERVICE` (signature-level). Дистрибьютор декларирует `<uses-permission android:name="ru.asop.permission.START_PAYMENT_SERVICE" />`.

После broadcast дистрибьютор ждёт 600 мс, затем делает `POST /pay`; при неудаче retry 3×.

### Наличные

Сразу переход к записи поездок на MIFARE, без обращения к app-payment.

## Иконки OMEGA

Иллюстрации взяты из `frontend/design/Концепты/*.png`:

| PNG | Где используется |
|-----|------------------|
| `ilScan.png` | Первый экран «Приложите карту дистрибьютора» |
| `ilNfc.png` | Экран «Приложите транспортную карту» |
| `State circle.png` | (резерв) ожидание NFC |
| `Status icon.png` | Успех операции |
| `ilError.png` | Ошибки |

Иконки показываются без фоновых цветных кругов.

## BuildConfig (local.properties)

- `gateway.host` → `GATEWAY_BASE_URL` (default `10.0.2.2`)
- `cert.sign.api.key` / `cert.sign.hmac.secret` → `CERT_SIGN_API_KEY` / `CERT_SIGN_HMAC_SECRET`
- `distributor.cards.distributor.id` → `DISTRIBUTOR_CARDS_DISTRIBUTOR_ID` (default сид Крыма)
- `payment.provider.id` → `PAYMENT_PROVIDER_ID` (default `MOCK`)
