import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, createPager, money, date, today } from '../ui.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];
const PAGE = 50;

export async function renderLeases(el, user) {
  const canManage = MANAGERS.includes(user.role);

  const filter = h('select', {}, [['ACTIVE', 'Active'], ['ENDED', 'Ended'], ['ALL', 'All']]
    .map(([value, label]) => h('option', { value, text: label })));
  const listStatus = statusLine();
  const listBox = h('div', {});
  let seq = 0;
  let refreshUnits = async () => {};
  const pager = createPager(PAGE, () => refresh());

  function endButton(lease) {
    return h('button', {
      class: 'btn btn-small',
      text: 'End lease',
      onclick: async event => {
        const question = 'End the lease for ' + lease.tenantName + ' in ' + lease.propertyName + ' / '
          + lease.unitNumber + '? The unit becomes vacant.';
        if (!window.confirm(question)) return;

        const button = event.currentTarget;
        button.disabled = true;
        listStatus.clear();
        try {
          await api('PATCH', '/api/v1/leases/' + lease.id + '/end');
          listStatus.ok('Lease ended.');
          await Promise.all([load(), refreshUnits()]);
        } catch (err) {
          listStatus.fail(err.message);
          button.disabled = false;
        }
      },
    });
  }

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (filter.value !== 'ALL') params.set('status', filter.value);
    params.set('limit', String(pager.size));
    params.set('offset', String(pager.offset));

    const leases = await api('GET', '/api/v1/leases?' + params.toString());
    if (run !== seq) return;

    pager.update(leases.total === undefined ? leases.length : leases.total, leases.length);

    const columns = [
      { label: 'Unit', render: l => h('a', { href: '#/properties/' + l.propertyId, text: l.propertyName + ' / ' + l.unitNumber }) },
      { label: 'Tenant', render: l => l.tenantName },
      { label: 'Payment code', render: l => l.paymentCode || '-' },
      { label: 'Rent', align: 'right', render: l => money(l.monthlyRent) },
      { label: 'Deposit', align: 'right', render: l => money(l.depositAmount) },
      { label: 'Started', render: l => date(l.startDate) },
      { label: 'Ended', render: l => date(l.endDate) },
      { label: 'Status', render: l => badge(l.status) },
    ];
    if (canManage) columns.push({ label: '', render: l => (l.status === 'ACTIVE' ? endButton(l) : null) });

    listBox.replaceChildren(table(columns, leases, 'No leases to show.'));
  }

  const refresh = () => load().catch(err => listStatus.fail(err.message));
  filter.addEventListener('change', () => { pager.reset(); refresh(); });
  await load();

  let formCard = null;
  if (canManage) {
    const [properties, tenants] = await Promise.all([
      api('GET', '/api/v1/properties'),
      api('GET', '/api/v1/tenants?limit=200'),
    ]);

    if (properties.length === 0) {
      formCard = card('New lease', h('p', { class: 'muted', text: 'Add a property and a unit first.' }));
    } else if (tenants.length === 0) {
      formCard = card('New lease', h('p', { class: 'muted', text: 'Add a tenant first.' }));
    } else {
      const propertySelect = h('select', { required: true }, properties.map(p => h('option', { value: p.id, text: p.name })));
      const unitSelect = h('select', { required: true });
      const tenantSelect = h('select', { required: true }, tenants.map(t =>
        h('option', { value: t.id, text: t.fullName + ' (' + t.phoneNumber + ')' })));
      const startDate = h('input', { type: 'date', required: true, value: today() });
      const rent = h('input', { type: 'number', required: true, min: '0.01', step: '0.01' });
      const deposit = h('input', { type: 'number', required: true, min: '0', step: '0.01' });
      const formStatus = statusLine();
      const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Create lease' });
      let vacantUnits = [];

      function applyUnitRent() {
        const unit = vacantUnits.find(u => u.id === unitSelect.value);
        if (unit) {
          rent.value = unit.baseRent;
          deposit.value = unit.baseRent;
        }
      }

      refreshUnits = async () => {
        const units = await api('GET', '/api/v1/properties/' + propertySelect.value + '/units');
        vacantUnits = units.filter(u => u.status === 'VACANT');
        unitSelect.replaceChildren(...(vacantUnits.length
          ? vacantUnits.map(u => h('option', { value: u.id, text: u.unitNumber + ' (' + money(u.baseRent) + ')' }))
          : [h('option', { value: '', text: 'No vacant units' })]));
        applyUnitRent();
      };
      await refreshUnits();

      propertySelect.addEventListener('change', () => refreshUnits().catch(err => formStatus.fail(err.message)));
      unitSelect.addEventListener('change', applyUnitRent);

      const form = h('form', {
        onsubmit: async event => {
          event.preventDefault();
          formStatus.clear();
          submit.disabled = true;
          try {
            await api('POST', '/api/v1/leases', {
              unitId: unitSelect.value,
              tenantId: tenantSelect.value,
              startDate: startDate.value,
              monthlyRent: Number(rent.value),
              depositAmount: Number(deposit.value),
            });
            formStatus.ok('Lease created. The unit is now occupied.');
            await Promise.all([load(), refreshUnits()]);
          } catch (err) {
            formStatus.fail(err.message);
          } finally {
            submit.disabled = false;
          }
        },
      },
        h('div', { class: 'form-row' },
          field('Property', propertySelect),
          field('Vacant unit', unitSelect),
          field('Tenant', tenantSelect)),
        h('div', { class: 'form-row' },
          field('Start date', startDate),
          field('Monthly rent (KSh)', rent),
          field('Deposit (KSh)', deposit)),
        formStatus.el,
        submit);

      formCard = card('New lease', form);
    }
  }

  el.append(
    h('h1', { text: 'Leases' }),
    card(null, h('div', { class: 'toolbar' }, field('Show', filter)), listStatus.el, listBox, pager.el),
    formCard);
}
