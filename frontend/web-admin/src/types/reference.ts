export interface Region {
  id: string;
  municipalDivision: string;
  adminDivision?: string;
  federalDistrict?: string;
  ifnsFlCode?: string;
  ifnsUlCode?: string;
  okatoCode?: string;
  oktmoCode?: string;
  oktmoBudgetCode?: string;
  fiasId?: string;
  registryRecordId?: string;
}

export interface Territory {
  id: string;
  regionId: string;
  municipalDivision: string;
  adminDivision?: string;
  federalDistrict?: string;
  ifnsFlCode?: string;
  ifnsUlCode?: string;
  okatoCode?: string;
  oktmoCode?: string;
  oktmoBudgetCode?: string;
  fiasId?: string;
  registryRecordId?: string;
}

export interface Organizer {
  id: string;
  organizerName: string;
}

export interface OrganizerTerritory {
  organizerId: string;
  territoryId: string;
  territoryName?: string;
  regionName?: string;
}

export interface Role {
  id: string;
  roleName: string;
}

export interface CardType {
  id: string;
  cardTypeName: string;
}

export interface TariffType {
  id: string;
  code: string;
  name: string;
  description?: string;
}

export interface SessionType {
  id: string;
  sessionTypeCode: string;
  sessionTypeName: string;
}

export interface EventType {
  eventType: string;
  eventTypeName: string;
}

export interface TransactionType {
  id: string;
  transactionTypeName: string;
}

export interface TransactionResult {
  id: string;
  transactionResultName: string;
}

export interface Service {
  id: string;
  serviceName: string;
  description?: string;
  priority: number;
  regionId: string;
}

export interface Benefit {
  id: string;
  benefitCode: string;
  benefitName: string;
  regionId: string;
  description?: string;
  isActive: boolean;
}

export interface Carrier {
  id: string;
  carrierName: string;
  inn: string;
  regionId: string;
}

export interface CardsDistributor {
  id: string;
  distributorName: string;
  inn: string;
  kpp?: string;
  legalAddress?: string;
  contactPhone?: string;
  contactEmail?: string;
  isActive: boolean;
  regionId: string;
  organizerId?: string | null;
  createdAt: string;
  updatedAt: string;
  contracts?: Contract[];
}

/** Фискализатор/ОФД (ASOP_FISCALIZERS) — глобальный справочник. */
export interface Fiscalizer {
  fiscalizerId: string;
  fiscalizerCode: string;
  fiscalizerName: string;
  baseApiUrl?: string | null;
  description?: string | null;
  isActive: boolean;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Настройки фискализации перевозчика (ASOP_CARRIER_FISCALIZERS). */
export interface CarrierFiscalizer {
  carrierFiscalizerId: string;
  carrierId: string;
  fiscalizerId: string;
  contractId: string;
  customApiUrl?: string | null;
  isPrimary: boolean;
  isActive: boolean;
  settings: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Настройки фискализации дистрибьютора карт (ASOP_DISTRIBUTOR_FISCALIZERS). */
export interface DistributorFiscalizer {
  distributorFiscalizerId: string;
  cardsDistributorId: string;
  fiscalizerId: string;
  contractId: string;
  customApiUrl?: string | null;
  isPrimary: boolean;
  isActive: boolean;
  settings: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Токен доступа к API фискализатора (ASOP_FISCALIZER_TOKENS). Plaintext не отдаётся. */
export interface FiscalizerToken {
  tokenId: string;
  carrierFiscalizerId?: string | null;
  distributorFiscalizerId?: string | null;
  tokenHint?: string | null;
  validFrom: string;
  validUntil: string;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface Contract {
  id: string;
  contractorType?: string;
  carrierId?: string;
  cardsDistributorId?: string;
  auditServiceId?: string;
  contractNumber: string;
  startDate: string;
  endDate?: string;
  status: string;
  commissionPercent?: number;
  attributes?: string;
  createdAt: string;
  updatedAt: string;
}

export interface Tid {
  id: string;
  contractId: string;
  carrierId: string;
  terminalId?: string;
  tidValue: string;
  status: 'UNUSED' | 'ASSIGNED' | 'REVOKED';
  assignedAt?: string;
  unassignedAt?: string;
  createdAt: string;
  updatedAt: string;
}

export interface BenefitStep {
  id: string;
  benefitId: string;
  stepOrder: number;
  tripThresholdFrom: number;
  tripThresholdTo?: number;
  discountShare: number;
  periodType: string;
}

export interface AsopKey {
  keyId: string;
  keyMaterial: string;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string;
  version?: number;
}

export interface ConfigParam {
  paramId: string;
  regionId?: string | null;
  organizerId?: string | null;
  carrierId?: string | null;
  cardsDistributorId?: string | null;
  krsId?: string | null;
  params: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Профиль настроек терминала (ASOP_TERMINAL_PROFILES), промпт 019. */
export interface TerminalProfile {
  profileId: string;
  profileName: string;
  profileParams: Record<string, unknown>;
  isBase: boolean;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Платёжный терминал дистрибьютора (ASOP_DISTRIBUTOR_TERMINALS). */
export interface DistributorTerminal {
  distributorTerminalId: string;
  cardsDistributorId: string;
  contractId?: string | null;
  terminalNumber: string;
  terminalSerial: string;
  terminalModel?: string | null;
  paymentProviderId: string;
  status: string;
  molUserId?: string | null;
  profileId?: string | null;
  softwareVersionId?: string | null;
  createdAt: string;
  updatedAt: string;
}

/** Задание КРС (ASOP_AUDIT_TASKS), промпт 020. */
export interface AuditTask {
  id: string;
  taskNumber: string;
  issuerType: 'ORGANIZER' | 'CARRIER';
  organizerId?: string | null;
  carrierId?: string | null;
  assignedAuditServiceId: string;
  routeId?: string | null;
  pathIds?: string[] | null;
  taskStartDate: string;
  taskEndDate?: string | null;
  status: 'DRAFT' | 'ASSIGNED' | 'OPEN' | 'IN_PROGRESS' | 'CLOSED' | 'CANCELLED';
  description?: string | null;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Бригада КРС (ASOP_AUDIT_BRIGADES), промпт 020. */
export interface AuditBrigade {
  id: string;
  taskId: string;
  foremanUserId?: string | null;
  brigadeStatus: 'FORMING' | 'ACTIVE' | 'COMPLETED' | 'CANCELLED';
  startedAt?: string | null;
  closedAt?: string | null;
  members?: AuditBrigadeMember[];
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Член бригады КРС (ASOP_AUDIT_BRIGADE_MEMBERS), промпт 020. */
export interface AuditBrigadeMember {
  id: string;
  brigadeId: string;
  userId: string;
  role: 'FOREMAN' | 'CONTROLLER';
  deviceSerial?: string | null;
  createdAt: string;
  updatedAt: string;
  deletedAt?: string | null;
  version?: number;
}

/** Детальная запись проверки пассажира (ASOP_AUDIT_INSPECTION_DETAILS), промпт 020.1. */
export interface AuditInspectionDetail {
  id: string;
  inspectionId: string;
  cardId?: string | null;
  uid?: string | null;
  maskedPan?: string | null;
  paymentType: string;
  result: string;
  amount?: number | null;
  benefitId?: string | null;
  checkedAt: string;
  latitude?: number | null;
  longitude?: number | null;
}

/** Акт проверки КРС (ASOP_AUDIT_INSPECTIONS), промпт 020.1. */
export interface AuditInspection {
  id: string;
  brigadeId: string;
  taskIds: string[];
  controllerUserId: string;
  pathId?: string | null;
  pathName?: string | null;
  inspectionStart: string;
  inspectionEnd?: string | null;
  passengersChecked: number;
  passengersPaid: number;
  passengersCompensated: number;
  passengersUnpaid: number;
  finesCount: number;
  totalAmount?: number | null;
  status: string;
  details: AuditInspectionDetail[];
  createdAt: string;
  updatedAt: string;
}
