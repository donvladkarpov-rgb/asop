# Prompt 020: Android-приложение для КРС (контрольно-ревизионная служба)

## Дата
2026-10-26

## Статус
**Реализован MVP backend + Android-terminal handover + Android KRS-app + web-admin страница.**

- Backend: `audit-service` CRUD заданий/бригад/инспекций, delta-sync `asop_audit_tasks`/`asop_audit_brigades`/`asop_audit_brigade_members`, gateway public proxy `/api/v1/public/audit/**` для KRS-app.
- Android-terminal: HCE-сервис `KrsDataHostApduService`, Bluetooth RFCOMM server, payload builder, экран `KrsHandoverScreen`, пункт drawer «Передать данные КРС».
- Android KRS: standalone-приложение `frontend/android-krs` с NFC reader, Bluetooth client, offline Room БД проверок, синхронизация инспекций на сервер.
- Web-admin: страница «Задания КРС» (`/audit-tasks`) с CRUD заданий/бригады.

Сборка: backend `clean build` ✓, `android-terminal:app:assembleDebug` ✓, `android-krs:app:assembleDebug` ✓, web-admin `npm run build` ✓.

Известные ограничения:
- Подпись контролёра в KRS — MVP-заглушка (HMAC-SHA256 dev-ключ), в проде нужна RSA-PSS или mTLS.
- Авторизация KRS-app — по API-key (как passenger-app), не по JWT/mTLS.
- Отчёты по проверкам КРС не реализованы.
- Не проверено на реальном Feitian F20 (риск параллельной работы HCE и FTSDK reader).

---

## 1. Бизнес-сценарий

1. Администратор КРС / организатора / root-админ создаёт в web-admin **задание на контроль проезда по маршруту**.
2. В задании формируется **бригада**: бригадир + контролёры (ревизоры).
3. Бригада выходит на линию.
4. Контролёр авторизуется на терминале по NFC и **в этой же NFC-сессии** выкачивает с терминала в своё KRS-приложение:
   - информацию по рейсу;
   - все оплаты на рейсе.
5. Проверки пассажирских карт выполняются в отдельном Android-приложении КРС (offline).
6. KRS-приложение отправляет результаты проверок на сервер чанками, когда появляется интернет.
7. Бригадир закрывает задание.
8. В web-admin формируются отчёты о проверках.

---

## 2. Технологические ограничения

- **NFC P2P / Android Beam deprecated** — не подходит для надёжной передачи.
- **HCE (Host Card Emulation)** на терминале — возможен, но передача 30–50 КБ чанками по APDU занимает 30–60 секунд и требует проверки на Feitian F20.
- **Bluetooth Classic RFCOMM handover** — оптимальный вариант: NFC используется для аутентификации и передачи BT MAC + session token, а данные идут по Bluetooth быстро и надёжно.
- Целевое устройство контролёра — **обычный Android с NFC**.
- Целевое устройство терминала — **Feitian F20**.

---

## 3. Выбранная архитектура

```
┌─────────────────┐                    ┌─────────────────────┐
│  Android KRS    │ ◄───── NFC ──────► │   Android Terminal  │
│  (controller)   │   (auth + bt info) │   (Feitian F20)     │
│                 │                    │                     │
│  1. Открывает   │                    │  1. HCE-сервис      │
│     "Получить   │                    │     эмулирует карту │
│     данные      │                    │                     │
│     с терминала"│                    │  2. Содержит MAC +  │
│                 │                    │     session token   │
│  2. Читает NFC  │                    │                     │
│     (APDU)      │                    │  3. Bluetooth       │
│                 │                    │     RFCOMM server   │
│  3. Подключается│ ◄── Bluetooth ───► │     ждёт соединения │
│     по Bluetooth│    (encrypted)     │                     │
│                 │                    │  4. Проверяет       │
│  4. Получает    │                    │     контролёра      │
│     trip +      │                    │  5. Отправляет      │
│     payments    │                    │     JSON с данными  │
└─────────────────┘                    └─────────────────────┘
```

---

## 4. Уточнённые UX-требования

### 4.1. Условие начала handover

- Handover срабатывает **только если на терминале открыт рейс** (`session_type = TRIP`, статус `IN_PROGRESS`).
- Если рейс не открыт, KRS-app при тапе показывает сообщение: **«Рейс не открыт. Передайте данные после открытия рейса»**.
- Терминал в режиме без открытого рейса **не активирует HCE-раздачу**.

### 4.2. Повторная передача

- При повторном тапе того же контролёра к тому же терминалу данные рейса **скачиваются заново полностью**.
- Старые данные этого рейса в KRS-app **перезаписываются** (wipe + insert), а не мерджатся.
- История уже выполненных проверок (inspections) **не удаляется**, но привязка к старому snapshot разрывается.
- Если задание уже закрыто — повторная передача невозможна.

### 4.3. Обратная связь устройств

Оба устройства во время handover должны давать пользователю понятную обратную связь:

1. **Успешный NFC-тап + аутентификация** — оба устройства издают короткий звуковой сигнал (beep/vibration).
2. **Экран прогресса** — на обоих устройствах показывается:
   - заголовок «Передача данных рейса»;
   - индикатор прогресса (NFC → Bluetooth → авторизация → передача → сохранение);
   - количество переданных оплат / общий объём.
3. **Успех** — второй звуковой сигнал, короткое сообщение «Данные получены» / «Данные переданы».
4. **Возврат** — через 1–1.5 секунды оба приложения автоматически возвращаются на исходные экраны:
   - KRS-app — на экран проверки пассажира для этого рейса;
   - терминал — на экран «Открытый рейс» / главный экран.

### 4.4. Дизайн

- Дизайн KRS-приложения должен **соответствовать последнему дизайну терминала** (OMEGA-редизайн).
- Использовать те же цвета, типографику, иконки, кнопки, InfoField, State-иконки.
- Иллюстрации брать из `frontend/design/Концепты/*.png`:
  - `ilNfc.png` — экраны NFC-взаимодействия;
  - `State circle.png` — ожидание/progress;
  - `Status icon.png` — успех;
  - `ilError.png` — ошибки.
- Экраны прогресса handover — full-screen с центральной анимацией/иконкой и индикатором.

---

## 5. Флоу передачи данных с терминала на KRS-приложение

### 5.1. Контролёр запускает приём в KRS-app

```kotlin
class ReceiveFromTerminalActivity : AppCompatActivity() {
    override fun onCreate() {
        nfcAdapter.enableReaderMode(
            this,
            callback,
            NfcAdapter.FLAG_READER_NFC_A or 
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null
        )
    }
}
```

### 5.2. Терминал активирует HCE-раздачу

Терминал показывает экран/диалог «Передать данные КРС» или автоматически переходит в режим HCE.

### 5.3. NFC APDU-обмен

```kotlin
class KrsDataHostApduService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        return when (parseApdu(commandApdu)) {
            SELECT_AID -> SUCCESS
            GET_BT_INFO -> buildBtInfoApdu()
            AUTH_CONTROLLER -> verifyAndStoreCredentials(commandApdu)
            else -> ERROR
        }
    }

    private fun buildBtInfoApdu(): ByteArray {
        val info = json {
            "terminalId" to terminalId
            "tripId" to tripId
            "btMac" to bluetoothAdapter.address
            "token" to sessionToken   // 32 bytes random
            "port" to btServerPort
        }
        return wrapResponse(info.toByteArray())
    }
}
```

### 5.4. KRS-app подключается по Bluetooth

```kotlin
val device = bluetoothAdapter.getRemoteDevice(btMac)
val socket = device.createRfcommSocketToServiceRecord(ASOP_KRS_UUID)
socket.connect()

val request = KrsAuthRequest(
    taskId = taskId,
    controllerUserId = userId,
    controllerCardId = cardId,
    controllerRole = role,
    signature = cardSignature,
    timestamp = now()
)

socket.outputStream.write(encrypt(request, sessionToken))
```

### 5.5. Терминал верифицирует и отправляет данные

```kotlin
val request = decrypt(input, sessionToken)
val isAuthorized = krsAuthService.authorize(request)

if (isAuthorized) {
    val payload = buildTripPayload(currentTrip)
    socket.outputStream.write(encrypt(payload, sessionToken))
}
```

### 5.6. KRS-app сохраняет данные в Room

```kotlin
database.auditTaskDao().updateTaskWithPayments(taskId, trip, payments)
```

### 5.7. UX-аспекты внутри флоу

- **Перед началом:** терминал проверяет, что открыт рейс. Если нет — handover не стартует, KRS-app показывает ошибку.
- **При успешном NFC-тапе:** оба устройства издают короткий beep + vibration.
- **Прогресс:** на обоих экранах показывается индикатор этапов:
  1. NFC-соединение
  2. Bluetooth-соединение
  3. Авторизация контролёра
  4. Передача данных (счётчик оплат / проценты / байты)
  5. Сохранение
- **При повторном тапе:** KRS-app удаляет предыдущий snapshot этого рейса и записывает новый (wipe + insert). Локальные inspections не трутся.
- **По завершении:** второй beep, экран успеха на 1–1.5 секунды, автоматический возврат:
  - KRS-app → экран проверки пассажира для текущего рейса;
  - терминал → экран открытого рейса.

---

## 6. Авторизация контролёра на терминале

### 6.1. Что передаёт KRS-app

```json
{
  "taskId": "uuidv7-задания",
  "controllerUserId": "uuidv7-пользователя",
  "controllerCardId": "uuidv7-карты",
  "controllerRole": "KRS_CONTROLLER | KRS_FOREMAN | KRS_ADMIN",
  "timestamp": 1729999999999,
  "signature": "base64-RSA-PSS-подпись"
}
```

Подпись берётся с самой карты КРС (активированной через `CardActivationScreen` в терминале) или формируется приватным ключом устройства.

### 6.2. Что проверяет терминал (offline)

```kotlin
class KrsTerminalAuthService(
    private val referenceRowDao: ReferenceRowDao,
    private val serverPublicKey: PublicKey
) {
    fun authorize(request: KrsAuthRequest): Boolean {
        // 1. Подпись сервера
        if (!verifySignature(request, serverPublicKey)) return false

        // 2. Роль
        require(request.controllerRole in listOf(KRS_CONTROLLER, KRS_FOREMAN, KRS_ADMIN))

        // 3. Задание и маршрут
        val task = referenceRowDao.findAuditTask(request.taskId)
        require(task != null)
        require(task.status in listOf(OPEN, IN_PROGRESS))
        require(task.routeId == currentTrip.routeId)
        require(currentTrip.pathId in task.pathIds)

        // 4. Членство в бригаде
        val member = referenceRowDao.findBrigadeMember(task.brigadeId, request.controllerUserId)
        require(member != null)

        // 5. Карта не в чёрном списке
        require(!blacklistRepository.contains(request.controllerCardId, request.uid))

        return true
    }
}
```

### 6.3. Справочники на терминале

Терминал должен получать по delta-sync:
- `asop_audit_tasks`
- `asop_audit_brigades`
- `asop_audit_brigade_members`
- `blacklists` (уже есть)
- `benefits`, `benefit-steps` (уже есть)

---

## 7. Формат данных (payload)

```kotlin
data class KrsTripPayload(
    val terminalId: UUID,
    val terminalSerial: String,
    val trip: KrsTripInfo,
    val shift: KrsShiftInfo,
    val payments: List<KrsPaymentInfo>,
    val blacklistsSnapshot: BlacklistsSnapshot,
    val benefitsSnapshot: BenefitsSnapshot,
    val generatedAt: Long,
    val signature: String  // RSA-PSS подпись терминала
)

data class KrsPaymentInfo(
    val transactionId: UUID,
    val timestamp: Long,
    val paymentType: PaymentType,  // MIFARE, BANK, CASH, BENEFIT
    val amount: BigDecimal,
    val result: TransactionResult, // OK, DECLINED
    val cardId: UUID?,
    val uid: String?,
    val maskedPan: String?,
    val benefitId: UUID?,
    val tripsLeftAfter: Int?,
    val passengerName: String?
)
```

Размер для 200 пассажиров: ~30–50 КБ JSON, ~10–20 КБ gzip.

---

## 8. Безопасность передачи

### 8.1. Сессионный ключ

```kotlin
val sessionKey = MessageDigest.getInstance("SHA-256").digest(token)
```

### 8.2. Шифрование Bluetooth-канала

```kotlin
fun encrypt(plaintext: ByteArray, sessionKey: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val iv = SecureRandom().generateSeed(12)
    cipher.init(
        Cipher.ENCRYPT_MODE,
        SecretKeySpec(sessionKey, "AES"),
        GCMParameterSpec(128, iv)
    )
    val ciphertext = cipher.doFinal(plaintext)
    return iv + ciphertext
}
```

### 8.3. Подпись данных терминалом

JSON с trip + payments подписывается приватным ключом устройства терминала (ECDSA P-256 из mTLS-keystore). KRS-app проверяет подпись перед сохранением.

---

## 9. Backend-изменения

| Задача | Сервис | Описание |
|--------|--------|----------|
| Delta-sync заданий КРС | orchestrator + audit-service | Добавить `asop_audit_tasks`, `audit_brigades`, `audit_brigade_members` в proto + MasterRegistry |
| CRUD заданий/бригад | audit-service | `POST/GET/PUT /api/v1/audit/tasks`, управление бригадой, закрытие задания |
| API приёмки проверок | audit-service | `POST /api/v1/audit/inspections` |
| API получения моих заданий | audit-service | `GET /api/v1/audit/tasks/my?userId=...` |
| Gateway endpoints | gateway-service | `GET /api/v1/sync/audit/tasks/my`, `POST /api/v1/sync/audit/inspections`, `PUT /api/v1/sync/audit/tasks/{id}/close` |
| Отчёты КРС | card-service или audit-service | Реестр проверок, задания, нарушения, эффективность контролёров |

---

## 10. Android-terminal: изменения

| Задача | Файл/модуль |
|--------|-------------|
| HCE-сервис | `nfc/KrsDataHostApduService.kt` |
| Bluetooth RFCOMM server | `bt/KrsBluetoothServer.kt` |
| Авторизация контролёра | `service/KrsTerminalAuthService.kt` |
| Формирование payload | `service/KrsPayloadBuilder.kt` |
| UI: раздача данных КРС | `ui/screen/KrsHandoverScreen.kt` |
| UI: экран прогресса + звук/vibration | `ui/screen/KrsHandoverProgressScreen.kt` + `util/SoundFeedback.kt` |
| Проверка открытого рейса | `service/KrsHandoverGuard.kt` — не начинать handover без `IN_PROGRESS` trip |
| Drawer-вход | добавить в `MainScreen` пункт «Передать данные КРС» (visible только при открытом рейсе) |

---

## 11. Android-krs: новое приложение

```
frontend/android-krs/
├── app/
│   ├── src/main/java/ru/asop/krs/
│   │   ├── KrsApplication.kt
│   │   ├── cert/
│   │   │   └── KrsCertManager.kt          # mTLS cert-sign
│   │   ├── network/
│   │   │   ├── KrsApi.kt                  # sync endpoints
│   │   │   └── CertSignHmacInterceptor.kt
│   │   ├── db/
│   │   │   ├── KrsDatabase.kt
│   │   │   ├── AuditTaskEntity.kt
│   │   │   ├── InspectionEntity.kt
│   │   │   └── ReferenceRowDao.kt
│   │   ├── nfc/
│   │   │   ├── TerminalHceReader.kt       # чтение HCE терминала
│   │   │   ├── PassengerCardChecker.kt    # проверка пассажирских карт
│   │   │   └── BankCardReader.kt          # чтение EMV-данных
│   │   ├── bt/
│   │   │   └── KrsBluetoothClient.kt      # RFCOMM client
│   │   ├── crypto/
│   │   │   └── SessionCipher.kt           # AES-GCM
│   │   ├── sync/
│   │   │   └── KrsSyncWorker.kt           # отправка inspections чанками
│   │   ├── ui/
│   │   │   ├── WelcomeScreen.kt
│   │   │   ├── TaskListScreen.kt
│   │   │   ├── ReceiveFromTerminalScreen.kt
│   │   │   ├── HandoverProgressScreen.kt
│   │   │   ├── HandoverSuccessScreen.kt
│   │   │   ├── HandoverErrorScreen.kt
│   │   │   ├── InspectionScreen.kt
│   │   │   └── InspectionHistoryScreen.kt
│   │   ├── util/
│   │   │   └── SoundFeedback.kt         # beep + vibration
│   │   └── viewmodel/
│   └── build.gradle.kts
└── settings.gradle.kts
```

---

## 12. Экраны KRS-приложения

1. **Welcome / Активация** — получение сертификата, активация приложения картой КРС.
2. **Список моих заданий** — задания, назначенные на контролёра.
3. **Получить данные с терминала** — NFC + Bluetooth handover.
4. **Экран прогресса handover** — индикатор этапов + звук/vibration.
5. **Экран успеха/ошибки** — короткий feedback + автовозврат.
6. **Проверка пассажира** — основной рабочий экран с NFC-ридером.
7. **История проверок** — локальные + синхронизированные.
8. **Закрыть задание** — только для бригадира.

---

## 13. Проверка пассажира в KRS-app (offline)

1. Пассажир прикладывает карту.
2. KRS-app читает:
   - VCM1 (MIFARE Classic) → cardId, roles, tripsLeft, entityUuid
   - DESFire → CardIdentity + подпись
   - Bank card → IsoDep → maskedPan, expiry
3. Проверки:
   - Подпись карты (`SignatureVerifier`).
   - Чёрный список (cardId/uid в `blacklistsSnapshot`).
   - Льгота (`benefitsSnapshot` для entityUuid).
   - Оплата:
     - MIFARE: `tripsLeft > 0`.
     - Bank/CASH/BENEFIT: поиск в `payments` списка за рейс.
4. Результат сохраняется в `InspectionEntity`.
5. При появлении сети — синхронизация чанками через `KrsSyncWorker`.

---

## 14. Web-admin: изменения

1. **КРС → Задания на контроль** — список, фильтры, статусы.
2. **Создание задания** — выбор маршрута/пути, времени, КРС, бригадира.
3. **Формирование бригады** — добавление контролёров, привязка устройств (ANDROID_ID).
4. **Закрытие задания** — бригадиром из приложения, web-admin видит статус.
5. **Отчёты КРС**:
   - Реестр проверок.
   - Задания (создано/закрыто/бригада/результаты).
   - Нарушения (NO_PAYMENT, UNKNOWN).
   - Эффективность контролёров.

---

## 15. Порядок реализации

### Этап 1 — Backend foundation (1 неделя)
1. Доработать `ASOP_AUDIT_TASKS` статусы и связи.
2. CRUD заданий/бригад в `audit-service`.
3. Добавить таблицы в delta-sync/proto.
4. Gateway endpoints.

### Этап 2 — Terminal handover (1.5–2 недели)
1. HCE-сервис на терминале.
2. Bluetooth RFCOMM server.
3. Авторизация + payload builder.
4. UI для раздачи данных.

### Этап 3 — KRS app foundation (1.5–2 недели)
1. Скелет `frontend/android-krs`.
2. mTLS cert-sign.
3. NFC reader + Bluetooth client.
4. Room DB + синхронизация.

### Этап 4 — KRS inspection flow (1.5–2 недели)
1. Проверка пассажирских карт (VCM1 + DESFire).
2. Offline проверка оплаты по скачанным данным.
3. Буферизация результатов.
4. UI экранов проверки.

### Этап 5 — Web-admin + reports (1 неделя)
1. Страницы заданий КРС.
2. Формирование бригады.
3. Отчёты.

### Этап 6 — Integration + testing (1 неделя)
1. E2E: создание задания → NFC+BT handover → проверка пассажира → отправка на сервер → отчёт.
2. Тестирование на обычном Android + Feitian F20.
3. Обработка edge cases (обрыв BT, повторный тап, чёрный список).

---

## 16. Риски и митигация

| Риск | Вероятность | Митигация |
|------|-------------|-----------|
| Feitian F20 не умеет HCE одновременно с ридером | Средняя | Прототипировать на первой неделе. Fallback: KRS phone как HCE, терминал читает MAC/token и сам открывает BT server. |
| Bluetooth pairing на разных Android | Средняя | Использовать insecure RFCOMM socket с шифрованием на уровне приложения. |
| Размер данных за рейс > 100 КБ | Низкая | Gzip + передавать только payments, справочники — через delta-sync. |
| Контролёр не в бригаде / задание неактивно | — | Проверять offline на терминале, отклонять с чёткой ошибкой. |
| Подделка данных терминала | — | Подпись payload приватным ключом терминала. |

---

## 17. Первый прототип (MVP за 2–3 дня)

1. **Терминал:** простой HCE-сервис, отдающий фиксированный JSON по APDU.
2. **KRS-app:** читает APDU, подключается по Bluetooth, получает JSON.
3. **Без авторизации** — только проверка канала.
4. **Данные:** stub `trip + 10 payments`.

Если прототип работает на F20 + обычном Android — масштабируем до полного флоу.

---

## 18. Открытые вопросы

1. Подтвердить возможность HCE на Feitian F20 параллельно с ридером FTSDK.
2. Определить, нужна ли активация KRS-приложения отдельной картой или достаточно mTLS устройства.
3. Уточнить формат отчётов КРС в web-admin.
4. Определить политику повторных попыток handover при обрыве Bluetooth.
