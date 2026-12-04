import { api } from '../api.js';
import { h, card, table, badge, field, statusLine, money } from '../ui.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];

export async function renderProperty(el, user, params) {
  const canManage = MANAGERS.includes(user.role);
  const property = await api('GET', '/api/v1/properties/' + params.id);

  const summary = h('p', { class: 'muted' });
  const unitsBox = h('div', {});
  const unitStatus = statusLine();
  const listingBox = h('div', {});
  const listingStatus = statusLine();

  // ---- the public website switch ----
  function renderListing(listed) {
    const parts = [
      h('p', {},
        h('span', { class: 'badge' + (listed ? ' badge-success' : ''), text: listed ? 'listed' : 'not listed' }),
        ' ',
        listed
          ? 'The vacant units of this property are shown on the public website.'
          : 'Nothing about this property is shown on the public website.'),
      h('p', { class: 'muted', text: 'When listed, a vacant unit appears with its unit number and monthly rent. Occupied units and units under maintenance never appear.' }),
    ];

    if (canManage) {
      parts.push(h('button', {
        class: listed ? 'btn' : 'btn btn-primary',
        text: listed ? 'Stop listing' : 'List vacant units on the website',
        onclick: async event => {
          if (!listed && !window.confirm('Show the vacant units of this property, with their rents, to anyone on the internet?')) return;

          const button = event.currentTarget;
          button.disabled = true;
          listingStatus.clear();
          try {
            const updated = await api('PATCH', '/api/v1/properties/' + params.id + '/listing', { publicListing: !listed });
            renderListing(updated.publicListing);
            listingStatus.ok(updated.publicListing ? 'Vacant units are now on the public website.' : 'No longer shown on the public website.');
          } catch (err) {
            listingStatus.fail(err.message);
            button.disabled = false;
          }
        },
      }));
    }
    listingBox.replaceChildren(...parts);
  }
  renderListing(property.publicListing);

  // The server decides whether a change is allowed; this only avoids offering buttons that cannot work.
  function statusControl(unit) {
    if (unit.status === 'OCCUPIED') {
      return h('span', { class: 'muted', text: 'Set by the lease' });
    }
    const target = unit.status === 'VACANT' ? 'MAINTENANCE' : 'VACANT';
    return h('button', {
      class: 'btn btn-small',
      text: target === 'MAINTENANCE' ? 'Mark under maintenance' : 'Mark vacant',
      onclick: async event => {
        const button = event.currentTarget;
        button.disabled = true;
        unitStatus.clear();
        try {
          await api('PATCH', '/api/v1/units/' + unit.id + '/status', { status: target });
          unitStatus.ok('Unit ' + unit.unitNumber + ' is now ' + target.toLowerCase() + '.');
          await loadUnits();
        } catch (err) {
          unitStatus.fail(err.message);
          button.disabled = false;
        }
      },
    });
  }

  async function loadUnits() {
    const units = await api('GET', '/api/v1/properties/' + params.id + '/units');
    const count = status => units.filter(u => u.status === status).length;
    summary.textContent = units.length + ' units: ' + count('OCCUPIED') + ' occupied, '
      + count('VACANT') + ' vacant, ' + count('MAINTENANCE') + ' in maintenance';

    const columns = [
      { label: 'Unit', render: u => u.unitNumber },
      { label: 'Base rent', align: 'right', render: u => money(u.baseRent) },
      { label: 'Water meter', render: u => u.waterMeterNumber || '-' },
      { label: 'Status', render: u => badge(u.status) },
    ];
    if (canManage) columns.push({ label: '', render: u => statusControl(u) });

    unitsBox.replaceChildren(table(columns, units, 'No units yet.'));
  }
  await loadUnits();

  const unitNumber = h('input', { type: 'text', required: true, maxlength: 20 });
  const rent = h('input', { type: 'number', required: true, min: '0.01', step: '0.01' });
  const meter = h('input', { type: 'text', maxlength: 50 });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Add unit' });

  const form = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      submit.disabled = true;
      try {
        await api('POST', '/api/v1/properties/' + params.id + '/units', {
          unitNumber: unitNumber.value.trim(),
          baseRent: Number(rent.value),
          waterMeterNumber: meter.value.trim() || null,
        });
        formStatus.ok('Unit ' + unitNumber.value.trim() + ' added.');
        unitNumber.value = '';
        rent.value = '';
        meter.value = '';
        await loadUnits();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' },
      field('Unit number', unitNumber),
      field('Base rent (KSh)', rent),
      field('Water meter (optional)', meter)),
    formStatus.el,
    submit);

  el.append(
    h('p', {}, h('a', { href: '#/properties', text: '\u2190 All properties' })),
    h('h1', { text: property.name }),
    h('p', { class: 'muted', text: property.location }),
    summary,
    card('Public website', listingStatus.el, listingBox),
    card('Units', unitStatus.el, unitsBox),
    canManage ? card('Add a unit', form) : null);
}
