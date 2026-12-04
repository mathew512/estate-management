import { renderDashboard } from './views/dashboard.js';
import { renderCaretaker } from './views/caretaker.js';
import { renderTenantHome } from './views/tenant.js';
import { renderProperties } from './views/properties.js';
import { renderProperty } from './views/property.js';
import { renderTenants } from './views/tenants.js';
import { renderLeases } from './views/leases.js';
import { renderInvoices } from './views/invoices.js';
import { renderInvoice } from './views/invoice.js';
import { renderComplaints } from './views/complaints.js';
import { renderComplaint } from './views/complaint.js';
import { renderMeterReadings } from './views/meterReadings.js';
import { renderReports } from './views/reports.js';
import { renderAudit } from './views/audit.js';
import { renderNotifications } from './views/notifications.js';
import { renderUsers } from './views/users.js';
import { renderAccount } from './views/account.js';

export const STAFF = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT'];
const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];
const PROPERTY_VIEWERS = [...STAFF, 'CARETAKER'];
const FIELD_STAFF = [...MANAGERS, 'CARETAKER'];
const ADMIN_ONLY = ['ADMIN'];
const EVERYONE = [...PROPERTY_VIEWERS, 'TENANT'];

// ':id' matches a record id (a UUID) and is passed to the screen as params.id.
const ID_PATTERN = '([0-9a-fA-F-]{36})';

// Add a screen here and it appears in the menu of every role listed for it.
// A screen marked hidden is reached by a link, not from the menu.
export const routes = [
  { path: '/dashboard', title: 'Dashboard', roles: STAFF, render: renderDashboard },
  { path: '/my-work', title: 'My work', roles: ['CARETAKER'], render: renderCaretaker },
  { path: '/my-home', title: 'My home', roles: ['TENANT'], render: renderTenantHome },
  { path: '/properties', title: 'Properties', roles: PROPERTY_VIEWERS, render: renderProperties },
  { path: '/properties/:id', title: 'Property', roles: PROPERTY_VIEWERS, hidden: true, render: renderProperty },
  { path: '/tenants', title: 'Tenants', roles: STAFF, render: renderTenants },
  { path: '/leases', title: 'Leases', roles: STAFF, render: renderLeases },
  { path: '/invoices', title: 'Invoices', roles: STAFF, render: renderInvoices },
  { path: '/invoices/:id', title: 'Invoice', roles: STAFF, hidden: true, render: renderInvoice },
  { path: '/complaints', title: 'Complaints', roles: MANAGERS, render: renderComplaints },
  { path: '/complaints/:id', title: 'Complaint', roles: FIELD_STAFF, hidden: true, render: renderComplaint },
  { path: '/meter-readings', title: 'Meter readings', roles: FIELD_STAFF, render: renderMeterReadings },
  { path: '/reports', title: 'Reports', roles: STAFF, render: renderReports },
  { path: '/audit', title: 'Audit log', roles: ADMIN_ONLY, render: renderAudit },
  { path: '/notifications', title: 'Notifications', roles: ADMIN_ONLY, render: renderNotifications },
  { path: '/users', title: 'Users', roles: ADMIN_ONLY, render: renderUsers },
  { path: '/account', title: 'Account', roles: EVERYONE, render: renderAccount },
].map(r => ({ ...r, regex: new RegExp('^' + r.path.replace(':id', ID_PATTERN) + '$') }));

export function homeFor(role) {
  if (STAFF.includes(role)) return '/dashboard';
  return role === 'CARETAKER' ? '/my-work' : '/my-home';
}
