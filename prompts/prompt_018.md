# ПРОМПТ 018: Регионализация дистрибьюторов карт (REGION_ID/ORGANIZER_ID на ASOP_CARDS_DISTRIBUTORS)

Цель: привязать дистрибьютора карт к региону (и опционально организатору перевозок) напрямую в `ASOP_CARDS_DISTRIBUTORS`, чтобы (1) фильтровать Z-отчёт дистрибьютора по региону/организатору, (2) регионализовать дельта-синк дистрибьюторов, (3) на Android-дистрибьюторе при регистрации сначала спрашивать регион.

## 1. Модель (решение)

- `REGION_ID` кладётся **прямо на дистрибьютора** (`ASOP_CARDS_DISTRIBUTORS`), **NOT NULL**.
- `ORGANIZER_ID` — nullable, одиночный (опционально).
- Один дистрибьютор (юрлицо/ИНН) в разных регионах = **несколько записей**, каждая для своего региона.
- Уникальность: `UNIQUE (INN, REGION_ID)` вместо `UNIQUE (INN)`.
- Следствие: Z-отчёт фильтруется **прямым JOIN** `ASOP_FISCAL_RECEIPTS.CARDS_DISTRIBUTOR_ID → ASOP_CARDS_DISTRIBUTORS.REGION_ID/ORGANIZER_ID` — без цепочки через договор.
- Дельта `asop_cards_distributors` становится **регион-фильтруемой** (уже числится в `MasterRegistry.FILTERED_TABLES`, но контроллер `listDelta` раньше игнорировал `regionId`).

## 2. Изменения по слоям

### 2.1 Схема (`infrastructure/db-migrations/asop_schema.sql` + `migrations/v001-init.sql`, единый changeset v001)
`ASOP_CARDS_DISTRIBUTORS`:
- `+ REGION_ID UUID NOT NULL` + FK → `ASOP_REGIONS`;
- `+ ORGANIZER_ID UUID` (nullable) + FK → `ASOP_ORGANIZERS`;
- индекс `idx_cards_distributors_region (REGION_ID)`;
- заменить `uq_cards_distributors_inn UNIQUE (INN)` → `UNIQUE (INN, REGION_ID)`.

### 2.2 Seed
- `seed-data.sql`: 6 дистрибьюторов → проставить `REGION_ID` (Москва `…0101`, СПб `…0102`, Крым `…0103`), `ORGANIZER_ID` опционально NULL.
- `seed-data-delta-1.sql` / `seed-data-delta-2.sql`: сгенерированные дистрибьюторы (Крым) → `REGION_ID = …0103`.
- `generate-ethalon.sh`: в колонки `asop_cards_distributors` добавить `region_id, organizer_id`.

### 2.3 carrier-service
- `CardsDistributorEntity` → `+ regionId: UUID`, `+ organizerId: UUID?`.
- DTO create/update/response → `regionId`, `organizerId` (+ `clearOrganizerId` в update).
- `CardsDistributorApi.listCardsDistributors(regionId?, organizerId?)`.
- `CardsDistributorController.listCardsDistributors` + `listDelta` — фильтр по `regionId` (по образцу `CarrierController.listDelta`).
- `CardsDistributorService.create/update/findAll` — работа с новыми полями + валидация.
- `CardsDistributorRepository.findByRegionId`.
- `ExceptionHandler` — маппинг дубликата `(inn, region_id)` → 409.

### 2.4 proto (`schema.proto` ×2: asop-proto + android-terminal)
`CardsDistributorsRow` → `+ region_id = 13`, `+ organizer_id = 14`. `ProtoRowMapper` генерик — без правок.

### 2.5 card-service (Z-отчёт дистрибьютора)
`DistributorZReportRepository.Filter` → `+ regionId`, `+ organizerId`; в `conditions()` добавить `cd.REGION_ID`/`cd.ORGANIZER_ID`. `DistributorZReportController` → проброс query-параметров.

### 2.6 web-admin
- `types/reference.ts` `CardsDistributor` → `+ regionId`, `+ organizerId?`.
- `api/cardsDistributors.ts` → `getCardsDistributors({ regionId?, organizerId? })`.
- `CardsDistributors.tsx` → форма (регион обязателен, организатор опц. каскадно), колонки региона/организатора.
- `GlobalFilterPanel.tsx` → каскад «регион → дистрибьютор».
- `Contracts.tsx` → дропдаун дистрибьютора с регионом (дизамбигуация одинаковых ИНН/имён).
- `DistributorZReportPage.tsx` + `api/reports-distributor-z.ts` → фильтры «Регион», «Организатор».

### 2.7 android-distributor
- Новые sync-эндпоинты gateway `DistributorSyncController`: `GET /api/v1/sync/distributor/regions`, `GET /api/v1/sync/distributor/cards-distributors?regionId=` (прокси на admin/carrier).
- `DistributorSyncApi` + модели (`RegionOption`, `DistributorOption`).
- `SyncStore` → хранение выбранного `cardsDistributorId`/`regionId`.
- `ProvisionSyncManager` → использовать выбранный дистрибьютор вместо `BuildConfig.DISTRIBUTOR_CARDS_DISTRIBUTOR_ID`.
- `MainActivity` → экран выбора «регион → дистрибьютор» перед первичной регистрацией (+ смена дистрибьютора).

### 2.8 android-terminal — без изменений
Дельта регионализуется на бэкенде; терминал читает `asop_cards_distributors` из `reference_rows` (карт-активация) и получит только дистрибьюторов своего региона. Лишние поля обратно совместимы.

## 3. Не меняется
`ASOP_DISTRIBUTOR_TERMINALS`, `ASOP_DISTRIBUTOR_FISCALIZERS`, `ASOP_USER_CARDS_DISTRIBUTORS`, `ASOP_FISCAL_RECEIPTS`, `ASOP_CONFIG_PARAMS.CARDS_DISTRIBUTOR_ID` — ссылаются на `CARDS_DISTRIBUTOR_ID` (id региона-записи), продолжают работать.

## 4. Решения
1. `REGION_ID` — строго NOT NULL.
2. Организатор — одиночный nullable; «1 регион = 1 запись» (без разбиения по организатору).
3. Список дистрибьюторов для Android-дистрибьютора — отдельный sync-proxy (`/api/v1/sync/distributor/cards-distributors`), не `permitAll`.
