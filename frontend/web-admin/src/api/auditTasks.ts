import apiClient from './client';
import type { AuditBrigade, AuditBrigadeMember, AuditTask } from '../types/reference';

export const getAuditTasks = (params?: { status?: string; regionId?: string; carrierId?: string }) =>
  apiClient.get<AuditTask[]>('/audit/tasks', { params }).then((r) => r.data);

export const getAuditTask = (id: string) =>
  apiClient.get<AuditTask>(`/audit/tasks/${id}`).then((r) => r.data);

export const createAuditTask = (data: Partial<AuditTask>) =>
  apiClient.post<AuditTask>('/audit/tasks', data).then((r) => r.data);

export const updateAuditTask = (id: string, data: Partial<AuditTask>) =>
  apiClient.put<AuditTask>(`/audit/tasks/${id}`, data).then((r) => r.data);

export const deleteAuditTask = (id: string) =>
  apiClient.delete(`/audit/tasks/${id}`);

export const assignAuditTask = (id: string) =>
  apiClient.put<AuditTask>(`/audit/tasks/${id}/assign`, {}).then((r) => r.data);

export const openAuditTask = (id: string) =>
  apiClient.put<AuditTask>(`/audit/tasks/${id}/open`, {}).then((r) => r.data);

export const closeAuditTask = (id: string) =>
  apiClient.put<AuditTask>(`/audit/tasks/${id}/close`, {}).then((r) => r.data);

export const getAuditBrigades = (taskId?: string) =>
  apiClient.get<AuditBrigade[]>('/audit/brigades', taskId ? { params: { taskId } } : undefined).then((r) => r.data);

export const createAuditBrigade = (data: Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] }) =>
  apiClient.post<AuditBrigade>('/audit/brigades', data).then((r) => r.data);

export const activateAuditBrigade = (id: string) =>
  apiClient.put<AuditBrigade>(`/audit/brigades/${id}/activate`, {}).then((r) => r.data);

export const closeAuditBrigade = (id: string) =>
  apiClient.put<AuditBrigade>(`/audit/brigades/${id}/close`, {}).then((r) => r.data);
