import { h, money } from './dom.js';

const UUID = /^[0-9a-fA-F-]{36}$/;
const KINDS = ['RENT', 'MANAGEMENT', 'OTHER'];

const form = document.getElementById('enquiry-form');
const submit = form.querySelector('button[type="submit"]');
const status = document.getElementById('form-status');
const thanks = document.getElementById('thanks');
const unitNote = document.getElementById('unit-note');
const params = new URLSearchParams(location.search);
let unitId = null;

function chooseKind(kind) {
  const radio = form.querySelector('input[name="kind"][value="' + kind + '"]');
  if (radio) radio.checked = true;
}

function showStatus(message, isError) {
  status.textContent = message;
  status.className = 'notice' + (isError ? ' error' : '');
  status.hidden = !message;
}

if (KINDS.includes(params.get('kind'))) chooseKind(params.get('kind'));

// A link from the homes page names a unit. It is looked up again, so only a real public unit is used.
const unitParam = params.get('unit');
if (unitParam && UUID.test(unitParam)) {
  fetch('/api/v1/public/vacant-units', { headers: { Accept: 'application/json' } })
    .then(response => (response.ok ? response.json() : []))
    .then(list => {
      const unit = list.find(u => u.id === unitParam);
      if (!unit) return;
      unitId = unit.id;

      const parts = [];
      const photos = unit.photoIds || [];
      if (photos.length > 0) {
        parts.push(h('img', {
          class: 'unit-note-img',
          src: '/api/v1/public/photos/' + encodeURIComponent(photos[0]) + '?size=thumb',
          alt: '',
        }));
      }
      parts.push(h('span', {
        text: 'You are asking about ' + unit.propertyName + ', unit ' + unit.unitNumber
          + ' (' + money(unit.monthlyRent) + ' a month).',
      }));
      unitNote.replaceChildren(...parts);
      unitNote.hidden = false;
      chooseKind('RENT');
    })
    .catch(() => {});
}

form.addEventListener('submit', async event => {
  event.preventDefault();
  showStatus('', false);
  submit.disabled = true;

  const email = document.getElementById('email').value.trim();
  const body = {
    kind: form.querySelector('input[name="kind"]:checked').value,
    fullName: document.getElementById('full-name').value.trim(),
    phoneNumber: document.getElementById('phone').value.trim(),
    email: email || null,
    message: document.getElementById('message').value.trim(),
    unitId,
    consent: document.getElementById('consent').checked,
    website: document.getElementById('website').value,
  };

  try {
    const response = await fetch('/api/v1/public/enquiries', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify(body),
    });
    let data = null;
    try { data = await response.json(); } catch (e) { data = null; }

    if (!response.ok) {
      showStatus((data && data.message) || 'Something went wrong. Please try again.', true);
      return;
    }
    form.hidden = true;
    unitNote.hidden = true;
    thanks.textContent = data.message;
    thanks.hidden = false;
  } catch (e) {
    showStatus('We could not send your message. Check your connection and try again.', true);
  } finally {
    submit.disabled = false;
  }
});
