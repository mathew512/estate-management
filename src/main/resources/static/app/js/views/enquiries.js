import { api } from '../api.js';
import { h, card, badge, field, statusLine, dateTime } from '../ui.js';

const FILTERS = [['NEW', 'New'], ['ALL', 'All'], ['CONTACTED', 'Contacted'], ['CLOSED', 'Closed']];
const STATUSES = [['NEW', 'New'], ['CONTACTED', 'Contacted'], ['CLOSED', 'Closed']];
const KINDS = { RENT: 'Looking for a home', MANAGEMENT: 'Landlord: property management', OTHER: 'Other' };
const LIMIT = 200;

/** A Kenyan number such as 0712345678 or +254712345678 as a WhatsApp link, or null if it does not fit. */
function whatsappLink(phone) {
  let digits = String(phone).replace(/[^0-9+]/g, '');
  if (digits.startsWith('+')) digits = digits.slice(1);
  else if (digits.startsWith('0')) digits = '254' + digits.slice(1);
  return /^254[0-9]{9}$/.test(digits) ? 'https://wa.me/' + digits : null;
}

export async function renderEnquiries(el, user) {
  const isAdmin = user.role === 'ADMIN';

  const filter = h('select', {}, FILTERS.map(([value, label]) => h('option', { value, text: label })));
  const search = h('input', { type: 'search', placeholder: 'Name, phone, email or message', maxlength: 60 });
  const listStatus = statusLine();
  const count = h('p', { class: 'totals' });
  const listBox = h('div', {});
  let seq = 0;
  let timer = null;

  function enquiryCard(e) {
    const statusSelect = h('select', {}, STATUSES.map(([value, label]) => h('option', { value, text: label })));
    statusSelect.value = e.status;
    const note = h('textarea', { rows: 2, maxlength: 1000, placeholder: 'Note, for example: called, viewing booked for Friday' });
    note.value = e.note || '';
    const cardStatus = statusLine();
    const save = h('button', { class: 'btn btn-primary btn-small', type: 'button', text: 'Save' });

    save.addEventListener('click', async () => {
      cardStatus.clear();
      save.disabled = true;
      try {
        await api('PATCH', '/api/v1/enquiries/' + e.id, { status: statusSelect.value, note: note.value.trim() || null });
        window.dispatchEvent(new Event('kasa:badges'));
        await load();
        listStatus.ok('Enquiry from ' + e.fullName + ' updated.');
      } catch (err) {
        cardStatus.fail(err.message);
        save.disabled = false;
      }
    });

    let remove = null;
    if (isAdmin) {
      remove = h('button', { class: 'btn btn-small', type: 'button', text: 'Delete' });
      remove.addEventListener('click', async () => {
        if (!window.confirm('Delete this enquiry permanently? Use this when the person asks us to erase their details.')) return;
        remove.disabled = true;
        try {
          await api('DELETE', '/api/v1/enquiries/' + e.id);
          window.dispatchEvent(new Event('kasa:badges'));
          await load();
          listStatus.ok('Enquiry deleted.');
        } catch (err) {
          cardStatus.fail(err.message);
          remove.disabled = false;
        }
      });
    }

    const contacts = [h('a', { href: 'tel:' + e.phoneNumber.replace(/[^0-9+]/g, ''), text: e.phoneNumber })];
    const wa = whatsappLink(e.phoneNumber);
    if (wa) contacts.push(h('a', { href: wa, target: '_blank', rel: 'noopener noreferrer', text: 'WhatsApp' }));
    if (e.email && /^[^\s@<>"']+@[^\s@<>"']+$/.test(e.email)) {
      contacts.push(h('a', { href: 'mailto:' + e.email, text: e.email }));
    }
    const contactLine = contacts.flatMap((c, i) => (i === 0 ? [c] : [' \u00B7 ', c]));

    return h('section', { class: 'card enquiry' },
      h('div', { class: 'enquiry-head' },
        h('div', {},
          h('strong', { text: e.fullName }), ' ', badge(e.status), ' ',
          h('span', { class: 'muted', text: KINDS[e.kind] || e.kind })),
        h('span', { class: 'muted', text: dateTime(e.createdAt) })),
      h('p', { class: 'enquiry-contact' }, contactLine),
      e.unitLabel ? h('p', {}, 'About: ', h('strong', { text: e.unitLabel })) : null,
      h('p', { class: 'prewrap', text: e.message }),
      h('div', { class: 'enquiry-actions' }, field('Status', statusSelect), field('Note', note)),
      e.handledBy ? h('p', { class: 'muted', text: 'Last updated by ' + e.handledBy + ', ' + dateTime(e.updatedAt) }) : null,
      cardStatus.el,
      h('div', { class: 'actions' }, save, remove));
  }

  async function load() {
    const run = ++seq;
    const params = new URLSearchParams();
    if (filter.value !== 'ALL') params.set('status', filter.value);
    if (search.value.trim()) params.set('q', search.value.trim());
    const query = params.toString();

    const list = await api('GET', '/api/v1/enquiries' + (query ? '?' + query : ''));
    if (run !== seq) return;

    count.textContent = list.length + (list.length === 1 ? ' enquiry' : ' enquiries')
      + (list.length >= LIMIT ? ' (showing the first ' + LIMIT + '; narrow the search to see others)' : '');
    listBox.replaceChildren(...(list.length
      ? list.map(enquiryCard)
      : [h('p', { class: 'muted', text: 'No enquiries here.' })]));
  }

  const refresh = () => { listStatus.clear(); load().catch(err => listStatus.fail(err.message)); };
  filter.addEventListener('change', refresh);
  search.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(refresh, 300);
  });
  await load();

  el.append(
    h('h1', { text: 'Enquiries' }),
    h('p', { class: 'muted', text: 'Messages from the website contact form. Closed enquiries are deleted automatically twelve months after they were closed.' }),
    card(null, h('div', { class: 'toolbar' }, field('Show', filter), field('Search', search)), listStatus.el, count),
    listBox);
}
