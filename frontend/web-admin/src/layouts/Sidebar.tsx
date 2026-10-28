import { useState } from 'react';
import { NavLink } from 'react-router-dom';
import { cn } from '../lib/utils';
import { useAuth } from '../auth/useAuth';

const navItems = [
  { to: '/', label: 'Панель управления', icon: '📊' },
  { to: '/terminals', label: 'Терминалы', icon: '💳' },
  { to: '/cards', label: 'Карты', icon: '🪪' },
  { to: '/blacklists', label: 'Чёрный список', icon: '🔒' },
  { to: '/payments', label: 'Платежи', icon: '💳' },
  { to: '/sessions', label: 'Смены', icon: '🔐' },
];

const monitoringItems = [
  { to: '/live-map', label: 'Карта ТС', icon: '🗺️' },
];

const reportItems = [
  { to: '/reports/trip-registrations', label: 'Реестр поездок', icon: '📄' },
  { to: '/reports/shifts', label: 'Отчёт по сменам', icon: '📄' },
  { to: '/reports/shift-list', label: 'Список смен', icon: '📄' },
  { to: '/reports/z-report', label: 'Z отчёт', icon: '🧾' },
  { to: '/reports/distributor-z-report', label: 'Z отчёт (дистрибьюторы)', icon: '🧾' },
  { to: '/reports/benefit-trips', label: 'Сводный, льготники', icon: '📄' },
];

const contractorItems = [
  { to: '/carriers', label: 'Перевозчики', icon: '🚌' },
  { to: '/tids', label: 'TID (пулы)', icon: '🔑' },
  { to: '/cards-distributors', label: 'Дистрибьюторы карт', icon: '📦' },
  { to: '/contracts', label: 'Договоры', icon: '📄' },
  { to: '/fiscalization', label: 'Фискализация', icon: '🧾' },
  { to: '/contract-routes', label: 'Связи договор-маршрут', icon: '🔗' },
];

const krsItems = [
  { to: '/krs/services', label: 'Службы КРС', icon: '🔍' },
  { to: '/krs/contracts', label: 'Договоры КРС', icon: '📄' },
  { to: '/krs/users', label: 'Пользователи КРС', icon: '👤' },
  { to: '/krs/tasks', label: 'Задания КРС', icon: '📋' },
  { to: '/krs/brigades', label: 'Бригады КРС', icon: '🛡️' },
  { to: '/krs/inspections', label: 'Акты проверок', icon: '📑' },
];

const securityItems = [
  { to: '/admin-users', label: 'Пользователи', icon: '👤' },
  { to: '/user-roles', label: 'Роли пользователей', icon: '🔑' },
  { to: '/user-carriers', label: 'Перевозчики пользователей', icon: '🚌' },
  { to: '/user-distributors', label: 'Дистрибьюторы пользователей', icon: '📦' },
  { to: '/user-regions', label: 'Регионы пользователей', icon: '🗺️' },
  { to: '/user-benefits', label: 'Льготы пользователей', icon: '🎫' },
];

const regionItems = [
  { to: '/regions', label: 'Регионы', icon: '🗺️' },
  { to: '/territories', label: 'Территории', icon: '📍' },
  { to: '/organizers', label: 'Организаторы', icon: '🏢' },
];

const refItems = [
  { to: '/roles', label: 'Роли', icon: '👤' },
  { to: '/card-types', label: 'Типы карт', icon: '💳' },
  { to: '/tariff-types', label: 'Типы тарифов', icon: '💰' },
  { to: '/session-types', label: 'Типы смен', icon: '🔐' },
  { to: '/event-types', label: 'Типы событий', icon: '📋' },
  { to: '/transaction-types', label: 'Типы транзакций', icon: '🔄' },
  { to: '/transaction-results', label: 'Результаты транзакций', icon: '✅' },
  { to: '/services', label: 'Услуги', icon: '⚙️' },
  { to: '/benefits', label: 'Льготы', icon: '🎫' },
  { to: '/benefit-steps', label: 'Шаги льгот', icon: '📐' }
];

const keyItems = [
  { to: '/asop-keys', label: 'Ключи АСОП', icon: '🔐' },
  { to: '/config-params', label: 'Параметры АСОП', icon: '⚙️' },
];

const transportItems = [
  { to: '/vehicle-types', label: 'Типы ТС', icon: '🚗' },
  { to: '/vehicle-models', label: 'Модели ТС', icon: '🚙' },
  { to: '/vehicles', label: 'ТС', icon: '🚐' },
];

const routeItems = [
  { to: '/fare-zones', label: 'Тарифные зоны', icon: '🗺️' },
  { to: '/transport-stops', label: 'Остановки', icon: '🚏' },
  { to: '/routes', label: 'Маршруты', icon: '🚌' },
  { to: '/paths', label: 'Пути', icon: '➡️' },
  { to: '/route-editor', label: 'Редактор маршрута', icon: '📐' },
  { to: '/path-transport-stops', label: 'Остановки на пути', icon: '📍' },
  { to: '/schedule', label: 'Расписание', icon: '🕐' },
  { to: '/path-services', label: 'Услуги на пути', icon: '⚙️' },
  { to: '/path-discounts', label: 'Скидки на пути', icon: '💸' },
  { to: '/path-benefits', label: 'Льготы на пути', icon: '🎫' },
];

const bottomItems = [
  { to: '/password', label: 'Сменить пароль', icon: '🔑' },
];

function CollapsibleSection({ label, defaultOpen = false, children }: { label: string; defaultOpen?: boolean; children: React.ReactNode }) {
  const [open, setOpen] = useState(defaultOpen);
  return (
    <>
      <div className="section-toggle" onClick={() => setOpen(!open)}>
        <span className="section-toggle-label">{label}</span>
        <span className={cn('chevron', open && 'chevron-open')}>▶</span>
      </div>
      {open && children}
    </>
  );
}

export function Sidebar() {
  const { logout } = useAuth();

  return (
    <aside className="sidebar">
      <div className="sidebar-header">
        <h2>ASOP Admin</h2>
      </div>
      <div className="sidebar-scroll">
        <nav className="sidebar-nav sidebar-nav-main">
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.to === '/'}
              className={({ isActive }) =>
                cn('nav-link', isActive && 'active')
              }
            >
              <span className="nav-icon">{item.icon}</span>
              <span className="nav-label">{item.label}</span>
            </NavLink>
          ))}
        </nav>
        <CollapsibleSection label="Мониторинг" defaultOpen={true}>
          <nav className="sidebar-nav">
            {monitoringItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Отчёты" defaultOpen={true}>
          <nav className="sidebar-nav">
            {reportItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Пользователи и Безопасность">
          <nav className="sidebar-nav">
            {securityItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="КРС" defaultOpen={true}>
          <nav className="sidebar-nav">
            {krsItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Контрагенты" defaultOpen={true}>
          <nav className="sidebar-nav">
            {contractorItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Регионы и территории">
          <nav className="sidebar-nav">
            {regionItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Справочники">
          <nav className="sidebar-nav">
            {refItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Транспорт">
          <nav className="sidebar-nav">
            {transportItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Маршруты и Пути">
          <nav className="sidebar-nav">
            {routeItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
        <CollapsibleSection label="Ключи и параметры">
          <nav className="sidebar-nav">
            {keyItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn('nav-link', isActive && 'active')
                }
              >
                <span className="nav-icon">{item.icon}</span>
                <span className="nav-label">{item.label}</span>
              </NavLink>
            ))}
          </nav>
        </CollapsibleSection>
      </div>
      <div className="sidebar-footer">
        {bottomItems.map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            className={({ isActive }) =>
              cn('nav-link', isActive && 'active')
            }
          >
            <span className="nav-icon">{item.icon}</span>
            <span className="nav-label">{item.label}</span>
          </NavLink>
        ))}
        <button className="nav-link logout-btn" onClick={() => logout()}>
          <span className="nav-icon">🚪</span>
          <span className="nav-label">Выйти</span>
        </button>
      </div>
    </aside>
  );
}
