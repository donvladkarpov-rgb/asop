import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as api from '../../api/auditTasks';
import { getAdminUsers, getUserRoles, getUserKrs } from '../../api/routes';
import { getRoles } from '../../api/reference';
import { useGlobalFilter } from '../../contexts/GlobalFilterContext';
import type { AuditBrigade, AuditBrigadeMember, AuditTask } from '../../types/reference';

function errMsg(e: any, fallback: string): string {
  return e?.response?.data?.error || e?.response?.data?.message || e?.message || fallback;
}

function fmtDate(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : d.toLocaleString('ru-RU');
}

export function KrsBrigadesPage() {
  const qc = useQueryClient();
  const { regionId: globalRegionId, carrierId: globalCarrierId } = useGlobalFilter();
  const { data, isLoading, error } = useQuery({ queryKey: ['audit-brigades'], queryFn: () => api.getAuditBrigades() });
  const { data: tasks } = useQuery({
    queryKey: ['audit-tasks', globalRegionId, globalCarrierId],
    queryFn: () => api.getAuditTasks({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: users } = useQuery({
    queryKey: ['admin-users', globalRegionId, globalCarrierId],
    queryFn: () => getAdminUsers({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: roles } = useQuery({ queryKey: ['roles'], queryFn: () => getRoles() });
  const { data: userRoles } = useQuery({ queryKey: ['user-roles'], queryFn: () => getUserRoles() });
  const { data: userKrs } = useQuery({ queryKey: ['user-krs'], queryFn: () => getUserKrs() });
  const [edit, setEdit] = useState<Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] } | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const invalidate = () => {
    qc.invalidateQueries({ queryKey: ['audit-brigades'] });
    qc.invalidateQueries({ queryKey: ['audit-tasks'] });
    qc.invalidateQueries({ queryKey: ['user-krs'] });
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
      <div className="page-header">
        <h1>Бригады КРС</h1>
      </div>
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
          userKrs={userKrs || []}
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
  userRoles,
  userKrs
}: {
  initial?: Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] } | null;
  onSave: (d: Partial<AuditBrigade> & { members?: Partial<AuditBrigadeMember>[] }) => void;
  onCancel: () => void;
  error?: string | null;
  users: { id: string; firstName?: string; lastNameInitial?: string }[];
  tasks: AuditTask[];
  roles: { id: string; roleName: string }[];
  userRoles: { userId: string; roleId?: string | null }[];
  userKrs: { userId: string; auditServiceId: string }[];
}) {
  const [form, setForm] = useState<BrigadeFormData>({ members: [], ...(initial || {}) });
  const [userId, setUserId] = useState('');
  const [deviceSerial, setDeviceSerial] = useState('');

  const hasRole = (uId: string, roleName: string) => {
    const rid = roles.find(r => r.roleName === roleName)?.id;
    if (!rid) return false;
    return userRoles.some(ur => ur.userId === uId && ur.roleId === rid);
  };

  const selectedTask = tasks.find(t => t.id === form.taskId);
  const taskKrsId = selectedTask?.assignedAuditServiceId;
  const krsUserIds = taskKrsId ? new Set(userKrs.filter(uk => uk.auditServiceId === taskKrsId).map(uk => uk.userId)) : null;

  const userName = (u: { id: string; firstName?: string; lastNameInitial?: string }) =>
    u.firstName || u.lastNameInitial ? `${u.lastNameInitial || ''} ${u.firstName || ''}`.trim() || u.id : u.id;

  const foremanUsers = users.filter(u =>
    hasRole(u.id, 'KRS_FOREMAN') &&
    (krsUserIds == null || krsUserIds.has(u.id))
  );
  const controllerUsers = users.filter(u =>
    hasRole(u.id, 'KRS_CONTROLLER') &&
    (krsUserIds == null || krsUserIds.has(u.id))
  );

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
            {foremanUsers.map((u) => <option key={u.id} value={u.id}>{userName(u)}</option>)}
          </select>
        </label>
      </div>
      <div style={{ marginTop: 12 }}>
        <label>Контролёры</label>
        <div style={{ display: 'flex', gap: 8, marginTop: 4, alignItems: 'center' }}>
          <select value={userId} onChange={(e) => setUserId(e.target.value)}>
            <option value="">—</option>
            {controllerUsers.map((u) => <option key={u.id} value={u.id}>{userName(u)}</option>)}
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
              {userName(users.find(u => u.id === m.userId) || { id: m.userId || '' })}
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
