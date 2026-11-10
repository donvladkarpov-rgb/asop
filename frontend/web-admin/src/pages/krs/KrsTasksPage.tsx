import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as api from '../../api/auditTasks';
import { getCarriers } from '../../api/carriers';
import { getRoutes, getPaths } from '../../api/routes';
import { getAuditServices } from '../../api/routes';
import { getOrganizers } from '../../api/reference';
import { useGlobalFilter } from '../../contexts/GlobalFilterContext';
import type { Path } from '../../api/routes';
import type { AuditTask } from '../../types/reference';
import type { AuditService } from '../../api/routes';

function errMsg(e: any, fallback: string): string {
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || fallback;
}

function fmtDate(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : d.toLocaleString('ru-RU');
}

export function KrsTasksPage() {
  const qc = useQueryClient();
  const { regionId: globalRegionId, carrierId: globalCarrierId } = useGlobalFilter();
  const { data, isLoading, error } = useQuery({
    queryKey: ['audit-tasks', globalRegionId, globalCarrierId],
    queryFn: () => api.getAuditTasks({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: carriers } = useQuery({ queryKey: ['carriers', globalRegionId], queryFn: () => getCarriers(globalRegionId || undefined) });
  const { data: services } = useQuery({ queryKey: ['audit-services', globalRegionId, globalCarrierId], queryFn: () => getAuditServices({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined }) });
  const { data: routes } = useQuery({ queryKey: ['routes', globalRegionId], queryFn: () => getRoutes({ regionId: globalRegionId || undefined }) });
  const { data: paths } = useQuery({ queryKey: ['paths', globalRegionId], queryFn: () => getPaths({ regionId: globalRegionId || undefined }) });
  const { data: organizers } = useQuery({ queryKey: ['organizers', globalRegionId], queryFn: () => getOrganizers(globalRegionId || undefined) });
  const [edit, setEdit] = useState<Partial<AuditTask> | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const invalidate = () => qc.invalidateQueries({ queryKey: ['audit-tasks'] });
  const createMut = useMutation({
    mutationFn: api.createAuditTask,
    onSuccess: () => { invalidate(); setShowForm(false); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка создания')),
  });
  const updateMut = useMutation({
    mutationFn: ({ id, data }: { id: string; data: Partial<AuditTask> }) => api.updateAuditTask(id, data),
    onSuccess: () => { invalidate(); setEdit(null); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка обновления')),
  });
  const deleteMut = useMutation({
    mutationFn: api.deleteAuditTask,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка удаления')),
  });
  const assignMut = useMutation({
    mutationFn: api.assignAuditTask,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка')),
  });
  const openMut = useMutation({
    mutationFn: api.openAuditTask,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка')),
  });
  const closeMut = useMutation({
    mutationFn: api.closeAuditTask,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка')),
  });

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div className="page-header">
        <h1>Задания КРС</h1>
      </div>
      <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 12 }}>
        <button className="btn-primary" onClick={() => { setEdit({}); setShowForm(true); setFormError(null); }}>+ Добавить задание</button>
      </div>
      {(showForm || edit) && (
        <TaskForm
          initial={edit}
          error={formError}
          carriers={carriers || []}
          organizers={organizers || []}
          services={services || []}
          routes={routes || []}
          paths={paths || []}
          onSave={(d) => edit?.id ? updateMut.mutate({ id: edit.id, data: d }) : createMut.mutate(d)}
          onCancel={() => { setShowForm(false); setEdit(null); setFormError(null); }}
        />
      )}
      <table className="data-table">
        <thead>
          <tr><th>№</th><th>Статус</th><th>Перевозчик</th><th>Маршрут</th><th>Пути</th><th>Служба КРС</th><th>Описание</th><th>Обновлено</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((t) => (
            <tr key={t.id}>
              <td>{t.taskNumber}</td>
              <td>{t.status}</td>
              <td>{carriers?.find(c => c.id === t.carrierId)?.carrierName || t.carrierId?.slice(0, 8) || '—'}</td>
              <td>{routes?.find(r => r.id === t.routeId)?.routeNumber || t.routeId?.slice(0, 8) || '—'}</td>
              <td>{t.pathIds?.length ? `${t.pathIds.length} пут.` : '—'}</td>
              <td>{services?.find(s => s.auditServiceId === t.assignedAuditServiceId)?.serviceName || t.assignedAuditServiceId?.slice(0, 8) || '—'}</td>
              <td>{t.description || '—'}</td>
              <td>{fmtDate(t.updatedAt)}</td>
              <td style={{ display: 'flex', gap: 8 }}>
                {t.status === 'DRAFT' && <button className="btn-primary btn-sm" onClick={() => assignMut.mutate(t.id)}>Назначить</button>}
                {t.status === 'ASSIGNED' && <button className="btn-primary btn-sm" onClick={() => openMut.mutate(t.id)}>Открыть</button>}
                {t.status === 'OPEN' && <button className="btn-secondary btn-sm" onClick={() => closeMut.mutate(t.id)}>Закрыть</button>}
                <button className="btn-secondary btn-sm" onClick={() => { setEdit(t); setFormError(null); }}>✎</button>
                <button className="btn-danger btn-sm" onClick={() => { if (confirm('Удалить задание?')) deleteMut.mutate(t.id); }}>✕</button>
              </td>
            </tr>
          ))}
          {(!data || data.length === 0) && <tr><td colSpan={9} style={{ textAlign: 'center', color: '#9ca3af' }}>Нет записей</td></tr>}
        </tbody>
      </table>
    </div>
  );
}

function TaskForm({
  initial,
  onSave,
  onCancel,
  error,
  carriers,
  organizers,
  services,
  routes,
  paths
}: {
  initial?: Partial<AuditTask> | null;
  onSave: (d: Partial<AuditTask>) => void;
  onCancel: () => void;
  error?: string | null;
  carriers: { id: string; carrierName: string }[];
  organizers: { id: string; organizerName?: string; shortName?: string }[];
  services: AuditService[];
  routes: { id: string; routeNumber?: string }[];
  paths: Path[];
}) {
  const [form, setForm] = useState<Partial<AuditTask>>(initial || { issuerType: 'CARRIER', status: 'DRAFT' });
  const [selectedPathIds, setSelectedPathIds] = useState<Set<string>>(new Set(form.pathIds || []));

  const togglePath = (pathId: string) => {
    const next = new Set(selectedPathIds);
    if (next.has(pathId)) next.delete(pathId);
    else next.add(pathId);
    setSelectedPathIds(next);
    setForm({ ...form, pathIds: Array.from(next) });
  };

  const filteredPaths = form.routeId
    ? paths.filter(p => p.routeId === form.routeId)
    : paths;

  return (
    <div className="form-card" style={{ marginBottom: 20 }}>
      {error && <div className="form-error" style={{ marginBottom: 12 }}>{error}</div>}
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px' }}>
        <label>№ задания <input value={form.taskNumber || ''} onChange={(e) => setForm({ ...form, taskNumber: e.target.value })} /></label>
        <label>Тип инициатора
          <select value={form.issuerType || 'CARRIER'} onChange={(e) => {
            const issuerType = e.target.value as 'CARRIER' | 'ORGANIZER';
            setForm({ ...form, issuerType, carrierId: undefined, organizerId: undefined });
          }}>
            <option value="CARRIER">Перевозчик</option>
            <option value="ORGANIZER">Организатор</option>
          </select>
        </label>
        {form.issuerType === 'ORGANIZER' ? (
          <label>Организатор
            <select value={form.organizerId || ''} onChange={(e) => setForm({ ...form, organizerId: e.target.value || undefined })}>
              <option value="">—</option>
              {organizers.map((o) => <option key={o.id} value={o.id}>{o.organizerName || o.shortName || o.id}</option>)}
            </select>
          </label>
        ) : (
          <label>Перевозчик
            <select value={form.carrierId || ''} onChange={(e) => setForm({ ...form, carrierId: e.target.value || undefined })}>
              <option value="">—</option>
              {carriers.map((c) => <option key={c.id} value={c.id}>{c.carrierName}</option>)}
            </select>
          </label>
        )}
        <label>Служба КРС
          <select value={form.assignedAuditServiceId || ''} onChange={(e) => setForm({ ...form, assignedAuditServiceId: e.target.value })}>
            <option value="">—</option>
            {services.map((s) => <option key={s.auditServiceId} value={s.auditServiceId}>{s.serviceName || s.auditServiceId}</option>)}
          </select>
        </label>
        <label>Маршрут
          <select value={form.routeId || ''} onChange={(e) => {
            const routeId = e.target.value || undefined;
            setForm({ ...form, routeId, pathIds: [] });
            setSelectedPathIds(new Set());
          }}>
            <option value="">—</option>
            {routes.map((r) => <option key={r.id} value={r.id}>{r.routeNumber || r.id}</option>)}
          </select>
        </label>
        <label style={{ gridColumn: '1 / span 2' }}>Пути (множественный выбор)</label>
      </div>
      <div style={{ maxHeight: 160, overflowY: 'auto', border: '1px solid #e5e7eb', borderRadius: 6, padding: 8, marginTop: 4 }}>
        {filteredPaths.map((p) => (
          <label key={p.id} style={{ display: 'flex', alignItems: 'center', gap: 8, padding: '4px 0' }}>
            <input
              type="checkbox"
              checked={selectedPathIds.has(p.id)}
              onChange={() => togglePath(p.id)}
            />
            {p.pathName || p.id}
          </label>
        ))}
        {filteredPaths.length === 0 && <div style={{ color: '#9ca3af' }}>Нет путей</div>}
      </div>
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px', marginTop: 12 }}>
        <label style={{ gridColumn: '1 / span 2' }}>Описание <textarea value={form.description || ''} onChange={(e) => setForm({ ...form, description: e.target.value })} rows={2} /></label>
      </div>
      <div style={{ display: 'flex', gap: 8, marginTop: 16 }}>
        <button className="btn-primary" onClick={() => onSave(form)}>Сохранить</button>
        <button className="btn-secondary" onClick={onCancel}>Отмена</button>
      </div>
    </div>
  );
}
