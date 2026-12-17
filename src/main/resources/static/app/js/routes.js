import { renderDashboard } from './views/dashboard.js';
import { renderCaretaker } from './views/caretaker.js';
import { renderTenantHome } from './views/tenant.js';
import { renderProperties } from './views/properties.js';
import { renderProperty } from './views/property.js';
import { renderTenants } from './views/tenants.js';
import { renderLeases } from './views/leases.js';
import { renderInvoices } from './views/invoices.js';
import { renderInvoice } from './views/invoice.js';
import { renderPayments } from './views/payments.js';
import { renderReceipt } from './views/receipt.js';
import { renderPaybill } from './views/paybill.js';
import { renderCredit } from './views/credit.js';
import { renderDeposits } from './views/deposits.js';
import { renderDeposit } from './views/deposit.js';
import { renderMyDeposit } from './views/myDeposit.js';
import { renderStatement } from './views/statement.js';
import { renderComplaints } from './views/complaints.js';
import { renderComplaint } from './views/complaint.js';
import { renderMeterReadings } from './views/meterReadings.js';
import { renderEnquiries } from './views/enquiries.js';
import { renderReports } from './views/reports.js';
import { renderAudit } from './views/audit.js';
import { renderSecurity } from './views/security.js';
import { renderSiteAccounts } from './views/siteAccounts.js';
import { renderNotifications } from './views/notifications.js';
import { renderUsers } from './views/users.js';
import { renderAccount } from './views/account.js';

export const STAFF = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT'];
const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];
const FINANCE = ['ADMIN', 'ACCOUNTANT'];
const PROPERTY_VIEWERS = [...STAFF, 'CARETAKER'];
const FIELD_STAFF = [...MANAGERS, 'CARETAKER'];
const ADMIN_ONLY = ['ADMIN'];
const EVERYONE = [...PROPERTY_VIEWERS, 'TENANT'];

// The order of the headings in the side menu.
export const GROUPS = ['Overview', 'Property', 'Money', 'Operations', 'Administration'];

// ':id' matches a record id (a UUID) and is passed to the screen as params.id.
const ID_PATTERN = '([0-9a-fA-F-]{36})';

// Add a screen here and it appears in the menu, under its group, for every role listed.
// A screen marked hidden is reached by a link, not from the menu.
export const routes = [
  { path: '/dashboard', title: 'Dashboard', group: 'Overview', roles: STAFF, render: renderDashboard },
  { path: '/my-work', title: 'My work', group: 'Overview', roles: ['CARETAKER'], render: renderCaretaker },
  { path: '/my-home', title: 'My home', group: 'Overview', roles: ['TENANT'], render: renderTenantHome },
  { path: '/my-statement', title: 'My statement', group: 'Overview', roles: ['TENANT'], render: renderStatement },
  { path: '/my-deposit', title: 'My deposit', group: 'Overview', roles: ['TENANT'], render: renderMyDeposit },
  { path: '/properties', title: 'Properties', group: 'Property', roles: PROPERTY_VIEWERS, render: renderProperties },
  { path: '/properties/:id', title: 'Property', roles: PROPERTY_VIEWERS, hidden: true, render: renderProperty },
  { path: '/tenants', title: 'Tenants', group: 'Property', roles: STAFF, render: renderTenants },
  { path: '/statements/:id', title: 'Statement', roles: STAFF, hidden: true, render: renderStatement },
  { path: '/leases', title: 'Leases', group: 'Property', roles: STAFF, render: renderLeases },
  { path: '/invoices', title: 'Invoices', group: 'Money', roles: STAFF, render: renderInvoices },
  { path: '/invoices/:id', title: 'Invoice', roles: STAFF, hidden: true, render: renderInvoice },
  { path: '/payments', title: 'Payments', group: 'Money', roles: FINANCE, render: renderPayments },
  { path: '/paybill', title: 'Paybill and Till', group: 'Money', roles: FINANCE, render: renderPaybill },
  { path: '/credit', title: 'Tenant credit', group: 'Money', roles: FINANCE, render: renderCredit },
  { path: '/deposits', title: 'Deposits', group: 'Money', roles: FINANCE, render: renderDeposits },
  { path: '/deposits/:id', title: 'Deposit', roles: [...FINANCE, 'TENANT'], hidden: true, render: renderDeposit },
  { path: '/receipts/:id', title: 'Receipt', roles: [...FINANCE, 'TENANT'], hidden: true, render: renderReceipt },
  { path: '/reports', title: 'Reports', group: 'Money', roles: STAFF, render: renderReports },
  { path: '/complaints', title: 'Complaints', group: 'Operations', roles: MANAGERS, render: renderComplaints },
  { path: '/complaints/:id', title: 'Complaint', roles: FIELD_STAFF, hidden: true, render: renderComplaint },
  { path: '/enquiries', title: 'Enquiries', group: 'Operations', roles: MANAGERS, render: renderEnquiries },
  { path: '/meter-readings', title: 'Meter readings', group: 'Operations', roles: FIELD_STAFF, render: renderMeterReadings },
  { path: '/users', title: 'Users', group: 'Administration', roles: ADMIN_ONLY, render: renderUsers },
  { path: '/audit', title: 'Audit log', group: 'Administration', roles: ADMIN_ONLY, render: renderAudit },
  { path: '/security', title: 'Security log', group: 'Administration', roles: ADMIN_ONLY, render: renderSecurity },
  { path: '/site-accounts', title: 'Website accounts', group: 'Administration', roles: ADMIN_ONLY, render: renderSiteAccounts },
  { path: '/notifications', title: 'Notifications', group: 'Administration', roles: ADMIN_ONLY, render: renderNotifications },
  { path: '/account', title: 'Account', roles: EVERYONE, hidden: true, render: renderAccount },
].map(r => ({ ...r, regex: new RegExp('^' + r.path.replace(':id', ID_PATTERN) + '$') }));

export function homeFor(role) {
  if (STAFF.includes(role)) return '/dashboard';
  return role === 'CARETAKER' ? '/my-work' : '/my-home';
}
