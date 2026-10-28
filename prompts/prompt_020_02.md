# Prompt 020.2: КРС — перестроение справочников, договоров и инспекций

## Дата
2026-10-28

## Статус
**Рефакторинг MVP промптов 020 / 020.1.** Переделываем разделение таблиц КРС на справочные и рабочие, связываем службы КРС с договорами, приводим web-admin к единой навигации и оставляем рабочие инспекции только в KRS-app.

**Область карточных технологий:** в этом промпте продолжаем работать только с **VCM1 (MIFARE Classic)**. DESFire и российская карта Микрон — отдельные будущие промпты.

---

## 1. Что нужно переделать (summary)

1. Связать **ASOP_AUDIT_SERVICES** с **ASOP_CONTRACTS** через `AUDIT_SERVICE_ID` в `ASOP_CONTRACTS`.
2. Добавить `CONTRACTOR_TYPE='KRS'` для договоров с контрольно-ревизионными службами.
3. В **web-admin** создать единый раздел **«КРС»** в Sidebar:
   - **Справочники** (заполняются админом): Службы КРС, Договоры КРС, Пользователи КРС.
   - **Рабочие формы** (заполняются диспетчером/админом): Задания КРС, Бригады КРС.
   - **Мониторинг** (только просмотр, данные из KRS-app): Инспекции КРС.
4. Перевести инспекции и их детали на M2M-модель: убрать `TASK_ID` из `ASOP_AUDIT_INSPECTIONS`, связь заданий с инспекциями хранить только в `ASOP_AUDIT_INSPECTION_TASKS`.
5. KRS-app создаёт только инспекции + детали + связи с заданиями; задания/бригады берёт из backend/delta/handover.

---

## 2. Изменения в БД

### 2.1. ASOP_CONTRACTS

Добавить nullable FK на службу КРС:

```sql
ALTER TABLE ASOP_CONTRACTS ADD COLUMN AUDIT_SERVICE_ID UUID;
ALTER TABLE ASOP_CONTRACTS ADD CONSTRAINT fk_contracts_audit_service
    FOREIGN KEY (AUDIT_SERVICE_ID) REFERENCES ASOP_AUDIT_SERVICES (AUDIT_SERVICE_ID);
CREATE INDEX idx_contracts_audit_service ON ASOP_CONTRACTS (AUDIT_SERVICE_ID)
    WHERE AUDIT_SERVICE_ID IS NOT NULL;
```

Обновить `CONTRACTOR_TYPE` и CHECK:
- Новое значение `CONTRACTOR_TYPE`: `'ORGANIZER' | 'BANK' | 'CARDS_DISTRIBUTOR' | 'KRS'`.
- CHECK `chk_contracts_contractor` обновить:
  - `KRS` → обязательно `AUDIT_SERVICE_ID IS NOT NULL`, `CARRIER_ID IS NULL`, `CARDS_DISTRIBUTOR_ID IS NULL`.
  - `ORGANIZER`/`BANK` → `CARRIER_ID IS NOT NULL`.
  - `CARDS_DISTRIBUTOR` → `CARDS_DISTRIBUTOR_ID IS NOT NULL`.

### 2.2. ASOP_AUDIT_INSPECTIONS

Удалить колонку `TASK_ID` (связь переезжает в M2M):

```sql
ALTER TABLE ASOP_AUDIT_INSPECTIONS DROP COLUMN TASK_ID;
```

Оставить:
- `INSPECTION_ID`, `BRIGADE_ID`, `CONTROLLER_USER_ID`, `PATH_ID`, `PATH_NAME`, `SESSION_ID` (опц.), `INSPECTION_START`, статусы, счётчики, суммы, `CREATED_AT`, `UPDATED_AT`, `DELETED_AT`, `VERSION`.

### 2.3. ASOP_AUDIT_INSPECTION_TASKS (M2M)

Оставить как есть:
- `INSPECTION_TASK_ID` PK.
- `INSPECTION_ID` FK → `ASOP_AUDIT_INSPECTIONS` ON DELETE CASCADE.
- `TASK_ID` FK → `ASOP_AUDIT_TASKS`.
- Soft-delete + delta-триггер.

### 2.4. ASOP_AUDIT_SERVICES

Добавить soft-delete/delta уже есть. Дополнительно убедиться, что `ISSUER_TYPE` корректно работает с `ORGANIZER`/`CARRIER`.

### 2.5. Delta/proto

- В `ContractsRow` добавить `string audit_service_id = 15;`.
- В `DeltaChunk` поле `asop_contracts` уже есть; обновить генерацию в `carrier-service`, чтобы `auditServiceId` маппился в proto.
- `ASOP_AUDIT_SERVICES` уже в delta (поле 44). Обеспечить, чтобы `assignedAuditServiceId` в заданиях/бригадах резолвился на терминал/KRS.

---

## 3. Backend

### 3.1. carrier-service — договоры КРС

**`ContractEntity`:**
- Добавить `auditServiceId: UUID?`.

**`ContractCreateRequest` / `ContractUpdateRequest`:**
- Добавить `auditServiceId: UUID?`.
- Добавить `contractorType = 'KRS'`.

**`ContractService`:**
- Валидация: если `contractorType == 'KRS'`, то `auditServiceId != null`, `carrierId == null`, `cardsDistributorId == null`.
- В `create()`/`update()` сохранять `auditServiceId`.
- `list()` с фильтром по `auditServiceId` (для страницы «Договоры КРС»).

**`ContractController`:**
- `GET /api/v1/contracts?auditServiceId=...` — фильтр по службе КРС.
- Остальные CRUD операции сохраняют `auditServiceId`.

### 3.2. audit-service — инспекции через M2M

**`AuditInspectionEntity`:**
- Удалить `taskId`.

**`AuditInspectionCreateRequest`:**
- Заменить `taskId: String` на `taskIds: List<String>` (минимум 1 элемент).

**`AuditInspectionResponse`:**
- Добавить `taskIds: List<String>`.

**`AuditService.createInspection()`:**
1. Валидировать, что каждый `taskId` существует и задание в статусе `OPEN`/`IN_PROGRESS`.
2. Проверить, что `controllerUserId` — член бригады хотя бы одного из заданий (или `KRS_ADMIN`).
3. Создать `AuditInspectionEntity` без `taskId`.
4. В одной транзакции вставить записи в `ASOP_AUDIT_INSPECTION_TASKS` для каждого `taskId`.
5. Вернуть `AuditInspectionResponse` с `taskIds`.

**`AuditService.getInspectionWithDetails()`:**
- Загружать `taskIds` из `ASOP_AUDIT_INSPECTION_TASKS`.

**`AuditInspectionRepository`:**
- Удалить методы по `taskId` (если были).
- Добавить `findTaskIdsByInspectionId(inspectionId): Flux<UUID>`.

### 3.3. audit-service — задания и бригады (без изменений логики)

- `createTask()`, `updateTask()`, `openTask()`, `closeTask()`, `cancelTask()` — оставить.
- `createBrigade()`, `activateBrigade()`, `closeBrigade()` — оставить.
- Добавить, если отсутствует, `GET /api/v1/audit/brigades?taskId=...` для фильтра бригад по заданию.

### 3.4. Gateway / ServiceRegistry

- Проверить, что `/api/v1/contracts` проксируется в `carrier-service`.
- Проверить, что `/api/v1/audit-services`, `/api/v1/user-krs`, `/api/v1/audit/**` проксируются в `audit-service`.

---

## 4. Web-admin

### 4.1. Sidebar

Создать единый раздел **«КРС»** с подпунктами:
- **Службы КРС** → `/krs/services`
- **Договоры КРС** → `/krs/contracts`
- **Пользователи КРС** → `/krs/users`
- **Задания КРС** → `/krs/tasks`
- **Бригады КРС** → `/krs/brigades`
- **Инспекции КРС** → `/krs/inspections`

Убрать старый пункт «Задания КРС» из верхнего уровня Sidebar.

### 4.2. Страница «Службы КРС»

- Переиспользовать/адаптировать существующий `AuditServiceController`.
- CRUD: код, название, тип инициатора (`ORGANIZER`/`CARRIER`), организатор/перевозчик, контакты.
- Показывать связанный договор (по `CONTRACTS.AUDIT_SERVICE_ID`).

### 4.3. Страница «Договоры КРС»

- Новая страница `/krs/contracts`.
- Создание договора с `contractorType='KRS'`.
- Выбор службы КРС из `ASOP_AUDIT_SERVICES`.
- Поля: номер договора, даты, статус, комиссия, атрибуты.
- Использовать тот же `Contract` тип, но с `auditServiceId`.

### 4.4. Страница «Пользователи КРС»

- Перенести существующую `UserKrsPage.tsx` в `/krs/users`.
- Привязка пользователя к службе КРС (`ASOP_USER_KRS`).

### 4.5. Страница «Задания КРС»

- Перенести/переименовать `AuditTasks.tsx` → `/krs/tasks`.
- Форма задания: выбор службы КРС (`assignedAuditServiceId`), тип инициатора, организатор/перевозчик, маршрут, пути, даты.
- Управление статусами через кнопки Открыть/Закрыть/Отменить.

### 4.6. Страница «Бригады КРС»

- Вынести вкладку «Бригады» из `AuditTasks.tsx` в отдельную страницу `/krs/brigades`.
- Форма: выбор задания, бригадир (KRS_FOREMAN), добавление контролёров (KRS_CONTROLLER) с `deviceSerial`.
- Кнопки Активировать/Закрыть.

### 4.7. Страница «Инспекции КРС»

- Только **readonly**.
- Список инспекций с фильтрами по заданию, бригаде, контролёру, дате.
- Детализация: список проверенных пассажиров из `ASOP_AUDIT_INSPECTION_DETAILS`.
- Убрать возможность создания/редактирования инспекций из web-admin.

---

## 5. Android KRS-app

### 5.1. InspectionCreateRequest

- Заменить `taskId: String` на `taskIds: List<String>`.
- При создании инспекции передавать все задания, по которым проводилась инспекция (обычно 1, но API допускает несколько).

### 5.2. Синхронизация инспекций

- `Repository.syncChecks()` отправляет `POST /api/v1/public/audit/inspections` с `taskIds`.
- При ошибке 400/422 помечать локальные записи как failed с сообщением.

### 5.3. Offline-логика

- Не менять. VCM1-проверки, blacklist, fallback по `payments` остаются.

### 5.4. Handover

- Не менять. Задания и бригады получаются с терминала в payload.

---

## 6. Android-terminal

- Не требует изменений, кроме обновления proto `ContractsRow` (если используется).
- Убедиться, что `KrsHandoverManager.verifyAuth()` по-прежнему проверяет `taskId` из auth и связь с заданием.

---

## 7. Seed data

- Обновить `infrastructure/docker/seed-data.sql`:
  - Добавить/обновить договор КРС с `CONTRACTOR_TYPE='KRS'` и `AUDIT_SERVICE_ID`.
  - Убедиться, что `ASOP_AUDIT_SERVICES` связана с этим договором.
- Убедиться, что seed не ломает CHECK-констрейнты после добавления `KRS`.

---

## 8. Build & test

```bash
# 1. Full clean build
./gradlew clean build

# 2. Docker fresh start
./gradlew bootJar
docker compose -f infrastructure/docker/docker-compose.yml down -v
docker compose -f infrastructure/docker/docker-compose.yml up -d --build

# 3. Seed
sleep 60
docker compose -f infrastructure/docker/docker-compose.yml exec -T postgres psql -U asop -d asop < infrastructure/docker/seed-data.sql

# 4. API smoke
./gradlew :backend:audit-service:build :backend:carrier-service:build :backend:gateway-service:build
curl -sk https://localhost:8080/actuator/health
curl -sk https://localhost:8080/api/v1/audit-services
curl -sk https://localhost:8080/api/v1/contracts?contractorType=KRS

# 5. Android
./gradlew :android-terminal:app:clean :android-terminal:app:assembleDebug
./gradlew :android-krs:app:clean :android-krs:app:assembleDebug
```

---

## 9. Acceptance criteria

- [ ] `ASOP_CONTRACTS` содержит `AUDIT_SERVICE_ID` (nullable FK) и `CONTRACTOR_TYPE='KRS'`.
- [ ] `ASOP_AUDIT_INSPECTIONS` не содержит `TASK_ID`; связь только через `ASOP_AUDIT_INSPECTION_TASKS`.
- [ ] Web-admin Sidebar содержит единый раздел «КРС» с 6 подпунктами.
- [ ] Справочники КРС (службы, договора, пользователи) редактируются в web-admin.
- [ ] Задания и бригады формируются в web-admin.
- [ ] Инспекции создаются только через KRS-app; web-admin показывает их readonly.
- [ ] KRS-app отправляет `taskIds` при создании инспекции.
- [ ] Backend валидирует статус заданий и членство контролёра в бригаде.
- [ ] `./gradlew clean build` проходит.
- [ ] Docker стартует, seed накатывается, gateway `/actuator/health` = UP.
- [ ] Android-terminal и Android-krs собираются.

---

## 10. Ограничения и следующие шаги

- Подпись контролёра остаётся HMAC-SHA256 dev-ключ; замена на российскую карту Микрон — отдельный промпт.
- DESFire-поддержка КРС — отдельный промпт.
- Отчёты по инспекциям — отдельный промпт.
