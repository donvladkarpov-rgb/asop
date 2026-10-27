import apiClient from './client';
import type { AuditInspection } from '../types/reference';

export const getAuditInspections = (params?: { taskId?: string; controllerUserId?: string }) =>
  apiClient.get<AuditInspection[]>('/audit/inspections', { params }).then((r) => r.data);

export const getAuditInspection = (id: string) =>
  apiClient.get<AuditInspection>(`/audit/inspections/${id}`).then((r) => r.data);
