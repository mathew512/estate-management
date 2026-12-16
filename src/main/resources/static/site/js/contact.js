import { h, money } from './dom.js';
import { token, clear, siteApi } from './siteauth.js';

const UUID = /^[0-9a-fA-F-]{36}$/;
const KINDS = ['RENT', 'MANAGEMENT', 'OTHER'];

const form = document.getElementById('enquiry-form');
const submit = form.querySelector('button[type="submit"]');
const status = document.getElementById('form-status');
const thanks = document.getElementById('thanks');
const unitNote = document.getElementById('unit-note');
const signinNote = document.getElementById('signin-note');
const params = new URLSearchParams(location.search);
let unitId = null;

const selectedKind = () => form.querySelector('input[name="kind"]:checked').value;

function showStatus(message, isError) {
  status.textContent = message;
  status.className = 'notice' + (isError ? ' error' : '');
  status.hidden = !message;
}

/** Looking for a home needs an account. Other messages do not. */
function updateGate() {
  const needsAccount = selectedKind() === 'RENT' && !token();
  submit.disabled = needsAccount;
  if (needsAccount) {
    const back = location.pathname + location.search;
    signinNote.replaceChildren(
      'To enquire about renting a home you need an account. ',
      h('a', { href: '/account.html?next=' + encodeURIComponent(back), text: 'Create an account or sign in' }),
      ' and you will come straight back to this page.');
    signinNote.hidden = false;
  } else {
    signinNote.hidden = true;
  }
}

function chooseKind(kind) {
  const radio = form.querySelector('input[name="kind"][value="' + kind + '"]');
  if (radio) radio.checked = true;
  updateGate();
}

form.querySelectorAll('input[name="kind"]').forEach(radio => radio.addEventListener('change', updateGate));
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

// A signed-in visitor does not have to type their details again.
if (token()) {
  siteApi('GET', '/api/v1/site/me').then(result => {
    if (result.status === 401) {
      clear();
      updateGate();
      return;
    }
    if (result.status !== 200 || !result.data) return;
    const fill = (id, value) => {
      const el = document.getElementById(id);
      if (el && !el.value && value) el.value = value;
    };
    fill('full-name', result.data.fullName);
    fill('phone', result.data.phoneNumber);
    fill('email', result.data.email);
  });
}

form.addEventListener('submit', async event => {
  event.preventDefault();
  showStatus('', false);

  const kind = selectedKind();
  const viaAccount = kind === 'RENT';
  if (viaAccount && !token()) {
    updateGate();
    return;
  }
  submit.disabled = true;

  const email = document.getElementById('email').value.trim();
  const body = {
    kind,
    fullName: document.getElementById('full-name').value.trim(),
    phoneNumber: document.getElementById('phone').value.trim(),
    email: email || null,
    message: document.getElementById('message').value.trim(),
    unitId,
    consent: document.getElementById('consent').checked,
    website: document.getElementById('website').value,
  };

  const headers = { 'Content-Type': 'application/json', Accept: 'application/json' };
  if (viaAccount) headers['X-Site-Token'] = token();

  try {
    const response = await fetch(viaAccount ? '/api/v1/site/enquiries' : '/api/v1/public/enquiries', {
      method: 'POST',
      headers,
      body: JSON.stringify(body),
    });
    let data = null;
    try { data = await response.json(); } catch (e) { data = null; }

    if (response.status === 401 && viaAccount) {
      clear();
      updateGate();
      showStatus('Your sign-in has ended. Please sign in again.', true);
      return;
    }
    if (!response.ok) {
      showStatus((data && data.message) || 'Something went wrong. Please try again.', true);
      return;
    }
    form.hidden = true;
    unitNote.hidden = true;
    signinNote.hidden = true;
    thanks.textContent = data.message;
    thanks.hidden = false;
  } catch (e) {
    showStatus('We could not send your message. Check your connection and try again.', true);
  } finally {
    if (!form.hidden) updateGate();
  }
});

updateGate();
