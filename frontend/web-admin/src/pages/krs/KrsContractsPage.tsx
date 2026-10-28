import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getContracts, createContract, updateContract, deleteContract } from '../../api/contracts';
import { getAuditServices } from '../../api/routes';
import { useGlobalFilter } from '../../contexts/GlobalFilterContext';
import type { Contract } from '../../types/reference';
import type { AuditService } from '../../api/routes';

function errMsg(e: any, fallback: string): string {
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || fallback;
}

export function KrsContractsPage() {
  const qc = useQueryClient();
  const { regionId: globalRegionId, carrierId: globalCarrierId } = useGlobalFilter();
  const { data, isLoading, error } = useQuery({
    queryKey: ['contracts', 'KRS', globalRegionId, globalCarrierId],
    queryFn: () => getContracts({ contractorType: 'KRS', regionId: globalRegionId || undefined })
  });
  const { data: services } = useQuery({
    queryKey: ['audit-services', globalRegionId, globalCarrierId],
    queryFn: () => getAuditServices({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const [edit, setEdit] = useState<Partial<Contract> | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const invalidate = () => qc.invalidateQueries({ queryKey: ['contracts'] });
  const createMut = useMutation({
    mutationFn: createContract,
    onSuccess: () => { invalidate(); setShowForm(false); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка создания')),
  });
  const updateMut = useMutation({
    mutationFn: ({ id, data }: { id: string; data: Partial<Contract> }) => updateContract(id, data),
    onSuccess: () => { invalidate(); setEdit(null); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка обновления')),
  });
  const deleteMut = useMutation({
    mutationFn: deleteContract,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка удаления')),
  });

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div className="page-header">
        <h1>Договоры КРС</h1>
      </div>
      <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 12 }}>
        <button className="btn-primary" onClick={() => { setEdit({ contractorType: 'KRS' }); setShowForm(true); setFormError(null); }}>+ Добавить договор КРС</button>
      </div>
      {(showForm || edit) && (
        <ContractForm
          initial={edit}
          error={formError}
          services={services || []}
          onSave={(d) => {
            const payload = { ...d, contractorType: 'KRS' };
            edit?.id ? updateMut.mutate({ id: edit.id, data: payload }) : createMut.mutate(payload);
          }}
          onCancel={() => { setShowForm(false); setEdit(null); setFormError(null); }}
        />
      )}
      <table className="data-table">
        <thead>
          <tr><th>Номер</th><th>Служба КРС</th><th>Начало</th><th>Окончание</th><th>Статус</th><th>Комиссия</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((c) => (
            <tr key={c.id}>
              <td>{c.contractNumber}</td>
              <td>{services?.find(s => s.auditServiceId === c.auditServiceId)?.serviceName || c.auditServiceId?.slice(0, 8) || '—'}</td>
              <td>{c.startDate}</td>
              <td>{c.endDate || '—'}</td>
              <td>{c.status}</td>
              <td>{c.commissionPercent != null ? `${c.commissionPercent}%` : '—'}</td>
              <td style={{ display: 'flex', gap: 8 }}>
                <button className="btn-secondary btn-sm" onClick={() => { setEdit(c); setFormError(null); }}>✎</button>
                <button className="btn-danger btn-sm" onClick={() => { if (confirm('Удалить договор?')) deleteMut.mutate(c.id); }}>✕</button>
              </td>
            </tr>
          ))}
          {(!data || data.length === 0) && <tr><td colSpan={7} style={{ textAlign: 'center', color: '#9ca3af' }}>Нет записей</td></tr>}
        </tbody>
      </table>
    </div>
  );
}

function ContractForm({
  initial,
  onSave,
  onCancel,
  error,
  services
}: {
  initial?: Partial<Contract> | null;
  onSave: (d: Partial<Contract>) => void;
  onCancel: () => void;
  error?: string | null;
  services: AuditService[];
}) {
  const [form, setForm] = useState<Partial<Contract>>(initial || { contractorType: 'KRS', status: 'ACTIVE' });

  return (
    <div className="form-card" style={{ marginBottom: 20 }}>
      {error && <div className="form-error" style={{ marginBottom: 12 }}>{error}</div>}
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px' }}>
        <label>Номер договора <input value={form.contractNumber || ''} onChange={(e) => setForm({ ...form, contractNumber: e.target.value })} /></label>
        <label>Служба КРС
          <select value={form.auditServiceId || ''} onChange={(e) => setForm({ ...form, auditServiceId: e.target.value || undefined })}>
            <option value="">—</option>
            {services.map((s) => <option key={s.auditServiceId} value={s.auditServiceId}>{s.serviceName || s.serviceCode}</option>)}
          </select>
        </label>
        <label>Дата начала <input type="date" value={form.startDate || ''} onChange={(e) => setForm({ ...form, startDate: e.target.value })} /></label>
        <label>Дата окончания <input type="date" value={form.endDate || ''} onChange={(e) => setForm({ ...form, endDate: e.target.value || undefined })} /></label>
        <label>Статус
          <select value={form.status || 'ACTIVE'} onChange={(e) => setForm({ ...form, status: e.target.value })}>
            <option value="DRAFT">DRAFT</option>
            <option value="ACTIVE">ACTIVE</option>
            <option value="SUSPENDED">SUSPENDED</option>
            <option value="TERMINATED">TERMINATED</option>
          </select>
        </label>
        <label>Комиссия (%) <input type="number" value={form.commissionPercent ?? ''} onChange={(e) => setForm({ ...form, commissionPercent: e.target.value ? Number(e.target.value) : undefined })} /></label>
      </div>
      <label style={{ marginTop: 8, display: 'block' }}>Attributes (JSON)
        <textarea
          value={form.attributes || ''}
          onChange={(e) => setForm({ ...form, attributes: e.target.value || undefined })}
          rows={3}
          style={{ width: '100%', padding: '6px 10px', borderRadius: 6, border: '1px solid #d1d5db', fontFamily: 'monospace' }}
        />
      </label>
      <div style={{ display: 'flex', gap: 8, marginTop: 16 }}>
        <button className="btn-primary" onClick={() => onSave(form)}>Сохранить</button>
        <button className="btn-secondary" onClick={onCancel}>Отмена</button>
      </div>
    </div>
  );
}
