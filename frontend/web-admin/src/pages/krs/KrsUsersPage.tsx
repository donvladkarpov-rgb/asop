import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getUserKrs, createUserKrs, deleteUserKrs, getAdminUsers, getAuditServices, getUserRoles, createUserRole } from '../../api/routes';
import { getRoles } from '../../api/reference';
import { useGlobalFilter } from '../../contexts/GlobalFilterContext';

const KRS_FOREMAN = 'KRS_FOREMAN';
const KRS_CONTROLLER = 'KRS_CONTROLLER';

export function KrsUsersPage() {
  const qc = useQueryClient();
  const { regionId: globalRegionId, carrierId: globalCarrierId } = useGlobalFilter();
  const { data, isLoading, error } = useQuery({
    queryKey: ['user-krs', globalRegionId, globalCarrierId],
    queryFn: () => getUserKrs({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: users } = useQuery({
    queryKey: ['admin-users', globalRegionId, globalCarrierId],
    queryFn: () => getAdminUsers({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: auditServices } = useQuery({
    queryKey: ['audit-services', globalRegionId, globalCarrierId],
    queryFn: () => getAuditServices({ regionId: globalRegionId || undefined, carrierId: globalCarrierId || undefined })
  });
  const { data: roles } = useQuery({ queryKey: ['roles'], queryFn: () => getRoles() });
  const { data: userRoles } = useQuery({ queryKey: ['user-roles'], queryFn: () => getUserRoles() });
  const [formError, setFormError] = useState<string | null>(null);
  const [userId, setUserId] = useState('');
  const [krsId, setKrsId] = useState('');
  const [isForeman, setIsForeman] = useState(false);
  const [isController, setIsController] = useState(false);

  const roleId = (name: string) => roles?.find((r) => r.roleName === name)?.id;
  const hasRole = (uId: string, name: string) => {
    const rid = roleId(name);
    return rid ? userRoles?.some((ur) => ur.userId === uId && ur.roleId === rid) : false;
  };

  const createMut = useMutation({
    mutationFn: async (d: { userId: string; auditServiceId: string }) => {
      await createUserKrs(d);
      const foremanRoleId = roleId(KRS_FOREMAN);
      const controllerRoleId = roleId(KRS_CONTROLLER);
      if (isForeman && foremanRoleId) {
        try { await createUserRole({ userId: d.userId, roleId: foremanRoleId }); } catch (e) { /* ignore conflict */ }
      }
      if (isController && controllerRoleId) {
        try { await createUserRole({ userId: d.userId, roleId: controllerRoleId }); } catch (e) { /* ignore conflict */ }
      }
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['user-krs'] });
      qc.invalidateQueries({ queryKey: ['user-roles'] });
      setUserId('');
      setKrsId('');
      setIsForeman(false);
      setIsController(false);
      setFormError(null);
    },
    onError: (e) => setFormError(JSON.stringify((e as { response?: { data?: unknown } })?.response?.data ?? (e as Error).message)),
  });
  const deleteMut = useMutation({
    mutationFn: ({ userId, auditServiceId }: { userId: string; auditServiceId: string }) => deleteUserKrs(userId, auditServiceId),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['user-krs'] }),
  });

  const userName = (id: string) => {
    const u = users?.find((x) => x.id === id);
    return u ? `${u.lastNameInitial}. ${u.firstName}` : id;
  };
  const krsName = (id: string) => auditServices?.find((s) => s.auditServiceId === id)?.serviceName || id;

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div className="page-header">
        <h1>Пользователи КРС</h1>
      </div>

      <div className="form-card" style={{ marginBottom: 20 }}>
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0 16px' }}>
          <label>Пользователь
            <select value={userId} onChange={(e) => setUserId(e.target.value)}>
              <option value="">— выберите —</option>
              {users?.map((u) => (
                <option key={u.id} value={u.id}>{u.lastNameInitial}. {u.firstName}</option>
              ))}
            </select>
          </label>
          <label>КРС
            <select value={krsId} onChange={(e) => setKrsId(e.target.value)}>
              <option value="">— выберите —</option>
              {(auditServices || []).filter((s) => s.isActive !== false).map((s) => (
                <option key={s.auditServiceId} value={s.auditServiceId}>{s.serviceName}</option>
              ))}
            </select>
          </label>
        </div>
        <div style={{ display: 'flex', gap: 16, marginTop: 12, alignItems: 'center' }}>
          <label style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
            <input type="checkbox" checked={isForeman} onChange={(e) => setIsForeman(e.target.checked)} />
            КРС-бригадир
          </label>
          <label style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
            <input type="checkbox" checked={isController} onChange={(e) => setIsController(e.target.checked)} />
            КРС-контролёр
          </label>
        </div>
        <div style={{ display: 'flex', gap: 8, marginTop: 16 }}>
          <button className="btn-primary" onClick={() => createMut.mutate({ userId, auditServiceId: krsId })} disabled={!userId || !krsId}>Назначить</button>
        </div>
        {formError && <div style={{ color: 'red', marginTop: 8 }}>{formError}</div>}
      </div>

      <table className="data-table">
        <thead>
          <tr>
            <th>Пользователь</th>
            <th>КРС</th>
            <th>Роли</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {data?.map((r) => (
            <tr key={`${r.userId}-${r.auditServiceId}`}>
              <td>{userName(r.userId)}</td>
              <td>{r.serviceName || krsName(r.auditServiceId)}</td>
              <td>
                {[
                  hasRole(r.userId, KRS_FOREMAN) ? 'Бригадир' : null,
                  hasRole(r.userId, KRS_CONTROLLER) ? 'Контролёр' : null
                ].filter(Boolean).join(', ') || '—'}
              </td>
              <td>
                <button className="btn-danger btn-sm" onClick={() => { if (confirm('Удалить?')) deleteMut.mutate({ userId: r.userId, auditServiceId: r.auditServiceId }); }}>✕</button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
