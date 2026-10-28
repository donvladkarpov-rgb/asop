import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as api from '../api/auditTasks';
import * as inspectionApi from '../api/auditInspections';
import { getCarriers } from '../api/carriers';
import { getRoutes, getPaths, getAdminUsers, getUserRoles } from '../api/routes';
import { getServices, getRoles, getOrganizers } from '../api/reference';
import type { Path } from '../api/routes';
import type { AuditBrigade, AuditBrigadeMember, AuditInspection, AuditTask, Service } from '../types/reference';

function errMsg(e: any, fallback: string): string {
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || fallback;
}

function fmtDate(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : d.toLocaleString('ru-RU');
}

type Tab = 'tasks' | 'brigades' | 'inspections';

const TABS: { key: Tab; label: string }[] = [
  { key: 'tasks', label: 'Задания' },
  { key: 'brigades', label: 'Бригады' },
  { key: 'inspections', label: 'Акты проверок' },
];

export function AuditTasksPage() {
  const [tab, setTab] = useState<Tab>('tasks');
  return (
    <div>
      <div className="page-header">
        <h1>Контрольно-ревизионная служба</h1>
      </div>
      <div style={{ display: 'flex', gap: 8, marginBottom: 16 }}>
        {TABS.map((t) => (
          <button
            key={t.key}
            className={tab === t.key ? 'btn-primary btn-sm' : 'btn-secondary btn-sm'}
            onClick={() => setTab(t.key)}
          >
            {t.label}
          </button>
        ))}
      </div>
      {tab === 'tasks' && <TasksTab />}
      {tab === 'brigades' && <BrigadesTab />}
      {tab === 'inspections' && <InspectionsTab />}
    </div>
  );
}

function TasksTab() {
  const qc = useQueryClient();
  const { data, isLoading, error } = useQuery({ queryKey: ['audit-tasks'], queryFn: () => api.getAuditTasks() });
  const { data: carriers } = useQuery({ queryKey: ['carriers'], queryFn: () => getCarriers() });
  const { data: services } = useQuery({ queryKey: ['services'], queryFn: () => getServices() });
  const { data: routes } = useQuery({ queryKey: ['routes'], queryFn: () => getRoutes() });
  const { data: paths } = useQuery({ queryKey: ['paths'], queryFn: () => getPaths() });
  const { data: organizers } = useQuery({ queryKey: ['organizers'], queryFn: () => getOrganizers() });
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
              <td>{services?.find(s => s.id === t.assignedAuditServiceId)?.serviceName || t.assignedAuditServiceId?.slice(0, 8) || '—'}</td>
              <td>{t.description || '—'}</td>
              <td>{fmtDate(t.updatedAt)}</td>
              <td style={{ display: 'flex', gap: 8 }}>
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
  services: Service[];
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
            {services.map((s) => <option key={s.id} value={s.id}>{s.serviceName || s.id}</option>)}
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

function BrigadesTab() {
  const qc = useQueryClient();
  const { data, isLoading, error } = useQuery({ queryKey: ['audit-brigades'], queryFn: () => api.getAuditBrigades() });
  const { data: tasks } = useQuery({ queryKey: ['audit-tasks'], queryFn: () => api.getAuditTasks() });
  const { data: users } = useQuery({ queryKey: ['admin-users'], queryFn: () => getAdminUsers() });
  const { data: roles } = useQuery({ queryKey: ['roles'], queryFn: () => getRoles() });
  const { data: userRoles } = useQuery({ queryKey: ['user-roles'], queryFn: () => getUserRoles() });
  const [edit, setEdit] = useState<Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] } | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const invalidate = () => {
    qc.invalidateQueries({ queryKey: ['audit-brigades'] });
    qc.invalidateQueries({ queryKey: ['audit-tasks'] });
  };
  const createMut = useMutation({
    mutationFn: api.createAuditBrigade,
    onSuccess: () => { invalidate(); setShowForm(false); setFormError(null); },
    onError: (e: any) => setFormError(errMsg(e, 'Ошибка создания')),
  });
  const activateMut = useMutation({
    mutationFn: api.activateAuditBrigade,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка')),
  });
  const closeMut = useMutation({
    mutationFn: api.closeAuditBrigade,
    onSuccess: invalidate,
    onError: (e: any) => alert(errMsg(e, 'Ошибка')),
  });

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 12 }}>
        <button className="btn-primary" onClick={() => { setEdit({ members: [] }); setShowForm(true); setFormError(null); }}>+ Добавить бригаду</button>
      </div>
      {(showForm || edit) && (
        <BrigadeForm
          initial={edit}
          error={formError}
          users={users || []}
          tasks={tasks || []}
          roles={roles || []}
          userRoles={userRoles || []}
          onSave={(d) => createMut.mutate(d)}
          onCancel={() => { setShowForm(false); setEdit(null); setFormError(null); }}
        />
      )}
      <table className="data-table">
        <thead>
          <tr><th>№ задания</th><th>Статус</th><th>Начало</th><th>Завершение</th><th>Контролёров</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((b) => (
            <tr key={b.id}>
              <td>{tasks?.find(t => t.id === b.taskId)?.taskNumber || b.taskId.slice(0, 8)}</td>
              <td>{b.brigadeStatus}</td>
              <td>{fmtDate(b.startedAt)}</td>
              <td>{fmtDate(b.closedAt)}</td>
              <td>{b.members?.length || 0}</td>
              <td style={{ display: 'flex', gap: 8 }}>
                {b.brigadeStatus === 'FORMING' && <button className="btn-primary btn-sm" onClick={() => activateMut.mutate(b.id)}>Активировать</button>}
                {b.brigadeStatus === 'ACTIVE' && <button className="btn-secondary btn-sm" onClick={() => closeMut.mutate(b.id)}>Завершить</button>}
              </td>
            </tr>
          ))}
          {(!data || data.length === 0) && <tr><td colSpan={6} style={{ textAlign: 'center', color: '#9ca3af' }}>Нет записей</td></tr>}
        </tbody>
      </table>
    </div>
  );
}

type BrigadeFormData = {
  id?: string;
  taskId?: string;
  foremanUserId?: string | null;
  brigadeStatus?: AuditBrigade['brigadeStatus'];
  members: Partial<AuditBrigadeMember>[];
};

function BrigadeForm({
  initial,
  onSave,
  onCancel,
  error,
  users,
  tasks,
  roles,
  userRoles
}: {
  initial?: Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] } | null;
  onSave: (d: Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] }) => void;
  onCancel: () => void;
  error?: string | null;
  users: { id: string; fullName?: string; initials?: string }[];
  tasks: AuditTask[];
  roles: { id: string; roleName: string }[];
  userRoles: { userId: string; roleId?: string | null }[];
}) {
  const [form, setForm] = useState<BrigadeFormData>({ members: [], ...(initial || {}) });
  const [userId, setUserId] = useState('');
  const [deviceSerial, setDeviceSerial] = useState('');

  const hasRole = (userId: string, roleName: string) => {
    const roleId = roles.find(r => r.roleName === roleName)?.id;
    if (!roleId) return false;
    return userRoles.some(ur => ur.userId === userId && ur.roleId === roleId);
  };

  const foremanUsers = users.filter(u => hasRole(u.id, 'KRS_FOREMAN'));
  const controllerUsers = users.filter(u => hasRole(u.id, 'KRS_CONTROLLER'));

  return (
    <div className="form-card" style={{ marginBottom: 20 }}>
      {error && <div className="form-error" style={{ marginBottom: 12 }}>{error}</div>}
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px' }}>
        <label>Задание
          <select value={form.taskId || ''} onChange={(e) => setForm({ ...form, taskId: e.target.value })}>
            <option value="">—</option>
            {tasks.map((t) => <option key={t.id} value={t.id}>{t.taskNumber} ({t.status})</option>)}
          </select>
        </label>
        <label>Бригадир
          <select value={form.foremanUserId || ''} onChange={(e) => setForm({ ...form, foremanUserId: e.target.value || undefined })}>
            <option value="">—</option>
            {foremanUsers.map((u) => <option key={u.id} value={u.id}>{u.fullName || u.initials || u.id}</option>)}
          </select>
        </label>
      </div>
      <div style={{ marginTop: 12 }}>
        <label>Контролёры</label>
        <div style={{ display: 'flex', gap: 8, marginTop: 4, alignItems: 'center' }}>
          <select value={userId} onChange={(e) => setUserId(e.target.value)}>
            <option value="">—</option>
            {controllerUsers.map((u) => <option key={u.id} value={u.id}>{u.fullName || u.initials || u.id}</option>)}
          </select>
          <input
            placeholder="ANDROID_ID (опц.)"
            value={deviceSerial}
            onChange={(e) => setDeviceSerial(e.target.value)}
            style={{ minWidth: 180 }}
          />
          <button className="btn-secondary btn-sm" onClick={() => {
            if (!userId) return;
            setForm({ ...form, members: [...form.members, { userId, role: 'CONTROLLER', deviceSerial: deviceSerial || undefined } as Partial<AuditBrigadeMember>] });
            setUserId('');
            setDeviceSerial('');
          }}>Добавить</button>
        </div>
        <ul>
          {form.members?.map((m, i) => (
            <li key={i}>
              {users.find(u => u.id === m.userId)?.fullName || m.userId}
              {' '}({m.role})
              {m.deviceSerial ? <span style={{ color: '#6b7280', marginLeft: 8 }}>SN: {m.deviceSerial}</span> : null}
              <button className="btn-danger btn-sm" style={{ marginLeft: 8 }} onClick={() => setForm({ ...form, members: form.members?.filter((_, idx) => idx !== i) })}>✕</button>
            </li>
          ))}
        </ul>
      </div>
      <div style={{ display: 'flex', gap: 8, marginTop: 16 }}>
        <button className="btn-primary" onClick={() => onSave(form as Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] })}>Сохранить</button>
        <button className="btn-secondary" onClick={onCancel}>Отмена</button>
      </div>
    </div>
  );
}

function InspectionsTab() {
  const { data, isLoading, error } = useQuery({ queryKey: ['audit-inspections'], queryFn: () => inspectionApi.getAuditInspections() });
  const { data: tasks } = useQuery({ queryKey: ['audit-tasks'], queryFn: () => api.getAuditTasks() });
  const [expanded, setExpanded] = useState<string | null>(null);

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <table className="data-table">
        <thead>
          <tr><th>Задание</th><th>Контролёр</th><th>Проверено</th><th>Оплачено</th><th>Без оплаты</th><th>Сумма</th><th>Начало</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((ins) => (
            <>
              <tr key={ins.id}>
                <td>{tasks?.find(t => t.id === ins.taskId)?.taskNumber || ins.taskId.slice(0, 8)}</td>
                <td>{ins.controllerUserId.slice(0, 8)}</td>
                <td>{ins.passengersChecked}</td>
                <td>{ins.passengersPaid}</td>
                <td>{ins.passengersUnpaid}</td>
                <td>{ins.totalAmount ?? '—'}</td>
                <td>{fmtDate(ins.inspectionStart)}</td>
                <td>
                  <button className="btn-secondary btn-sm" onClick={() => setExpanded(expanded === ins.id ? null : ins.id)}>
                    {expanded === ins.id ? 'Скрыть' : 'Детали'}
                  </button>
                </td>
              </tr>
              {expanded === ins.id && (
                <tr>
                  <td colSpan={8}>
                    <InspectionDetails inspection={ins} />
                  </td>
                </tr>
              )}
            </>
          ))}
          {(!data || data.length === 0) && <tr><td colSpan={8} style={{ textAlign: 'center', color: '#9ca3af' }}>Нет записей</td></tr>}
        </tbody>
      </table>
    </div>
  );
}

function InspectionDetails({ inspection }: { inspection: AuditInspection }) {
  return (
    <div style={{ padding: 12 }}>
      <h4>Детали ({inspection.details.length})</h4>
      <table className="data-table" style={{ marginTop: 8 }}>
        <thead>
          <tr><th>Карта</th><th>UID</th><th>Тип</th><th>Результат</th><th>Сумма</th><th>Время</th></tr>
        </thead>
        <tbody>
          {inspection.details.map((d) => (
            <tr key={d.id}>
              <td>{d.maskedPan || d.cardId?.slice(0, 8) || '—'}</td>
              <td>{d.uid || '—'}</td>
              <td>{d.paymentType}</td>
              <td>{d.result}</td>
              <td>{d.amount ?? '—'}</td>
              <td>{fmtDate(d.checkedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
