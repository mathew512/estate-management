import { api } from '../api.js';
import { h, card, table, field, statusLine, percent, date } from '../ui.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];
// Caretakers may not read reports, so only these roles get unit counts.
const REPORT_VIEWERS = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT'];

export async function renderProperties(el, user) {
  const canManage = MANAGERS.includes(user.role);
  const listBox = h('div', {});

  async function load() {
    const [properties, occupancy] = await Promise.all([
      api('GET', '/api/v1/properties'),
      REPORT_VIEWERS.includes(user.role) ? api('GET', '/api/v1/reports/occupancy') : Promise.resolve(null),
    ]);
    const counts = new Map(occupancy ? occupancy.properties.map(p => [p.propertyId, p]) : []);
    const num = (p, key) => String(counts.has(p.id) ? counts.get(p.id)[key] : 0);

    const columns = [
      { label: 'Property', render: p => h('a', { href: '#/properties/' + p.id, text: p.name }) },
      { label: 'Location', render: p => p.location },
    ];
    if (occupancy) {
      columns.push(
        { label: 'Units', align: 'right', render: p => num(p, 'totalUnits') },
        { label: 'Occupied', align: 'right', render: p => num(p, 'occupied') },
        { label: 'Vacant', align: 'right', render: p => num(p, 'vacant') },
        { label: 'Occupancy', align: 'right', render: p => percent(counts.has(p.id) ? counts.get(p.id).occupancyRate : null) });
    }
    columns.push(
      {
        label: 'Website',
        render: p => h('span', { class: 'badge' + (p.publicListing ? ' badge-success' : ''), text: p.publicListing ? 'listed' : 'not listed' }),
      },
      { label: 'Added', render: p => date(p.createdAt) });

    listBox.replaceChildren(table(columns, properties, 'No properties yet.'));
  }
  await load();

  const name = h('input', { type: 'text', required: true, maxlength: 100 });
  const location = h('input', { type: 'text', required: true, maxlength: 150 });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Add property' });

  const form = h('form', {
    class: 'form',
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      submit.disabled = true;
      try {
        await api('POST', '/api/v1/properties', { name: name.value.trim(), location: location.value.trim() });
        formStatus.ok('Property "' + name.value.trim() + '" added.');
        name.value = '';
        location.value = '';
        await load();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    field('Name', name),
    field('Location', location),
    formStatus.el,
    submit);

  el.append(
    h('h1', { text: 'Properties' }),
    card(null, listBox),
    canManage ? card('Add a property', form) : null);
}
