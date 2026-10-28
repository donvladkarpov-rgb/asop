import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import * as inspectionApi from '../../api/auditInspections';
import * as taskApi from '../../api/auditTasks';
import type { AuditInspection } from '../../types/reference';

function fmtDate(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : d.toLocaleString('ru-RU');
}

export function KrsInspectionsPage() {
  const { data, isLoading, error } = useQuery({ queryKey: ['audit-inspections'], queryFn: () => inspectionApi.getAuditInspections() });
  const { data: tasks } = useQuery({ queryKey: ['audit-tasks'], queryFn: () => taskApi.getAuditTasks() });
  const [expanded, setExpanded] = useState<string | null>(null);

  if (isLoading) return <div>Загрузка...</div>;
  if (error) return <div>Ошибка: {(error as Error).message}</div>;

  return (
    <div>
      <div className="page-header">
        <h1>Акты проверок КРС</h1>
      </div>
      <table className="data-table">
        <thead>
          <tr><th>Задания</th><th>Контролёр</th><th>Проверено</th><th>Оплачено</th><th>Без оплаты</th><th>Сумма</th><th>Начало</th><th /></tr>
        </thead>
        <tbody>
          {data?.map((ins) => (
            <>
              <tr key={ins.id}>
                <td>{ins.taskIds.map(id => tasks?.find(t => t.id === id)?.taskNumber || id.slice(0, 8)).join(', ')}</td>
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
