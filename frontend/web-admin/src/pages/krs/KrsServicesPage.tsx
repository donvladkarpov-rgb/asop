import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getAuditServices, createAuditService, updateAuditService, deleteAuditService } from '../../api/routes';
import { getOrganizers } from '../../api/reference';
import { getCarriers } from '../../api/carriers';
import { useGlobalFilter } from '../../contexts/GlobalFilterContext';
import type { AuditService } from '../../api/routes';

function errMsg(e: any, fallback: string): string {
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || fallback;
}

export function KrsServicesPage() {
  const qc = useQueryClient();
  const { regionId: globalRegionId, carrierId: globalCarrierId } = useGlobalFilter();
  const { data, isLoading, error } = useQuery({
    queryKey: ['audit-services', globalRegionId, globalCarrierId],
    queryFn: () => getAuditServices({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: organizers } = useQuery({ queryKey: ['organizers', globalRegionId], queryFn: () => getOrganizers(globalRegionId || undefined) });
  const { data: carriers } = useQuery({ queryKey: ['carriers', globalRegionId], queryFn: () => getCarriers(globalRegionId || undefined) });
  const [edit, setEdit] = useState<Partial<AuditService> | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const invalidate = () => qc.invalidateQueries({ queryKey: ['audit-services'] });
  const createMut = useMutation({
    mutationFn: createAuditService,
    onSuccess: () => { invalidate(); setShowForm(false); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка создания')),
  });
  const updateMut = useMutation({
    mutationFn: ({ id, data }: { id: string; data: Partial<AuditService> }) => updateAuditService(id, data),
    onSuccess: () => { invalidate(); setEdit(null); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка обновления')),
  });
  const deleteMut = useMutation({
    mutationFn: deleteAuditService,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка удаления')),
  });

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div className="page-header">
        <h1>Службы КРС</h1>
      </div>
      <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 12 }}>
        <button className="btn-primary" onClick={() => { setEdit({}); setShowForm(true); setFormError(null); }}>+ Добавить службу</button>
      </div>
      {(showForm || edit) && (
        <ServiceForm
          initial={edit}
          error={formError}
          organizers={organizers || []}
          carriers={carriers || []}
          onSave={(d) => edit?.auditServiceId ? updateMut.mutate({ id: edit.auditServiceId, data: d }) : createMut.mutate(d as Omit<AuditService, 'auditServiceId'>)}
          onCancel={() => { setShowForm(false); setEdit(null); setFormError(null); }}
        />
      )}
      <table className="data-table">
        <thead>
          <tr><th>Код</th><th>Название</th><th>Тип инициатора</th><th>Сторона</th><th>Активна</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((s) => (
            <tr key={s.auditServiceId}>
              <td>{s.serviceCode}</td>
              <td>{s.serviceName}</td>
              <td>{s.issuerType}</td>
              <td>
                {s.issuerType === 'ORGANIZER'
                  ? organizers?.find(o => o.id === s.organizerId)?.organizerName || s.organizerId?.slice(0, 8) || '—'
                  : carriers?.find(c => c.id === s.carrierId)?.carrierName || s.carrierId?.slice(0, 8) || '—'}
              </td>
              <td>{s.isActive ? 'Да' : 'Нет'}</td>
              <td style={{ display: 'flex', gap: 8 }}>
                <button className="btn-secondary btn-sm" onClick={() => { setEdit(s); setFormError(null); }}>✎</button>
                <button className="btn-danger btn-sm" onClick={() => { if (confirm('Удалить службу?')) deleteMut.mutate(s.auditServiceId); }}>✕</button>
              </td>
            </tr>
          ))}
          {(!data || data.length === 0) && <tr><td colSpan={6} style={{ textAlign: 'center', color: '#9ca3af' }}>Нет записей</td></tr>}
        </tbody>
      </table>
    </div>
  );
}

function ServiceForm({
  initial,
  onSave,
  onCancel,
  error,
  organizers,
  carriers
}: {
  initial?: Partial<AuditService> | null;
  onSave: (d: Partial<AuditService>) => void;
  onCancel: () => void;
  error?: string | null;
  organizers: { id: string; organizerName?: string; shortName?: string }[];
  carriers: { id: string; carrierName: string }[];
}) {
  const [form, setForm] = useState<Partial<AuditService>>(initial || { issuerType: 'ORGANIZER', isActive: true });

  const validationError = (() => {
    if (!form.serviceCode?.trim()) return 'Введите код службы';
    if (!form.serviceName?.trim()) return 'Введите название службы';
    if (form.issuerType === 'ORGANIZER' && !form.organizerId) return 'Выберите организатора';
    if (form.issuerType === 'CARRIER' && !form.carrierId) return 'Выберите перевозчика';
    return null;
  })();

  return (
    <div className="form-card" style={{ marginBottom: 20 }}>
      {(error || validationError) && <div className="form-error" style={{ marginBottom: 12 }}>{error || validationError}</div>}
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px' }}>
        <label>Код <input value={form.serviceCode || ''} onChange={(e) => setForm({ ...form, serviceCode: e.target.value })} /></label>
        <label>Название <input value={form.serviceName || ''} onChange={(e) => setForm({ ...form, serviceName: e.target.value })} /></label>
        <label>Тип инициатора
          <select value={form.issuerType || 'ORGANIZER'} onChange={(e) => setForm({ ...form, issuerType: e.target.value as 'ORGANIZER' | 'CARRIER', organizerId: undefined, carrierId: undefined })}>
            <option value="ORGANIZER">Организатор</option>
            <option value="CARRIER">Перевозчик</option>
          </select>
        </label>
        <label>Активна
          <select value={form.isActive ? 'true' : 'false'} onChange={(e) => setForm({ ...form, isActive: e.target.value === 'true' })}>
            <option value="true">Да</option>
            <option value="false">Нет</option>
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
      </div>
      <div style={{ display: 'flex', gap: 8, marginTop: 16 }}>
        <button className="btn-primary" disabled={!!validationError} onClick={() => onSave(form)}>Сохранить</button>
        <button className="btn-secondary" onClick={onCancel}>Отмена</button>
      </div>
    </div>
  );
}
