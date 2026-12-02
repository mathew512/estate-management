import { renderDashboard } from './views/dashboard.js';
import { renderCaretaker } from './views/caretaker.js';
import { renderTenantHome } from './views/tenant.js';
import { renderProperties } from './views/properties.js';
import { renderProperty } from './views/property.js';
import { renderTenants } from './views/tenants.js';
import { renderLeases } from './views/leases.js';
import { renderInvoices } from './views/invoices.js';
import { renderInvoice } from './views/invoice.js';

export const STAFF = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT'];
const PROPERTY_VIEWERS = [...STAFF, 'CARETAKER'];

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
].map(r => ({ ...r, regex: new RegExp('^' + r.path.replace(':id', ID_PATTERN) + '$') }));

export function homeFor(role) {
  if (STAFF.includes(role)) return '/dashboard';
  return role === 'CARETAKER' ? '/my-work' : '/my-home';
}
