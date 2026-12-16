import { token, save, clear, siteApi, safeNext } from './siteauth.js';

const $ = id => document.getElementById(id);
const next = safeNext(new URLSearchParams(location.search).get('next'));

function say(el, message, isError) {
  el.textContent = message;
  el.className = 'notice' + (message ? (isError ? ' error' : ' ok') : '');
  el.hidden = !message;
}

function showForm(which) {
  const create = which === 'create';
  $('create-form').hidden = !create;
  $('signin-form').hidden = create;
  $('tab-create').classList.toggle('active', create);
  $('tab-signin').classList.toggle('active', !create);
}

function showSignedIn(account) {
  $('signed-out').hidden = true;
  $('signed-in').hidden = false;
  $('welcome').textContent = 'Welcome, ' + account.fullName;
  $('who').textContent = account.email + ' \u00B7 ' + account.phoneNumber;
}

function showSignedOut() {
  $('signed-in').hidden = true;
  $('signed-out').hidden = false;
}

$('tab-create').addEventListener('click', () => showForm('create'));
$('tab-signin').addEventListener('click', () => showForm('signin'));

$('create-form').addEventListener('submit', async event => {
  event.preventDefault();
  const status = $('create-status');
  say(status, '', false);

  if ($('c-password').value !== $('c-password2').value) {
    say(status, 'The two passwords are not the same.', true);
    return;
  }
  const button = event.currentTarget.querySelector('button[type="submit"]');
  button.disabled = true;
  const result = await siteApi('POST', '/api/v1/site/register', {
    fullName: $('c-name').value.trim(),
    email: $('c-email').value.trim(),
    phoneNumber: $('c-phone').value.trim(),
    password: $('c-password').value,
    consent: $('c-consent').checked,
  });
  button.disabled = false;

  if (result.status === 201 && result.data) {
    save(result.data.token);
    location.href = next;
    return;
  }
  say(status, (result.data && result.data.message) || 'Something went wrong. Please try again.', true);
});

$('signin-form').addEventListener('submit', async event => {
  event.preventDefault();
  const status = $('signin-status');
  say(status, '', false);

  const button = event.currentTarget.querySelector('button[type="submit"]');
  button.disabled = true;
  const result = await siteApi('POST', '/api/v1/site/login', {
    email: $('s-email').value.trim(),
    password: $('s-password').value,
  });
  button.disabled = false;

  if (result.status === 200 && result.data) {
    save(result.data.token);
    location.href = next;
    return;
  }
  $('s-password').value = '';
  say(status, (result.data && result.data.message) || 'Something went wrong. Please try again.', true);
});

$('signout').addEventListener('click', async () => {
  await siteApi('POST', '/api/v1/site/logout');
  clear();
  location.href = '/';
});

$('delete-form').addEventListener('submit', async event => {
  event.preventDefault();
  const status = $('delete-status');
  say(status, '', false);
  if (!window.confirm('Delete your account for good? Enquiries you already sent are kept.')) return;

  const result = await siteApi('POST', '/api/v1/site/delete-account', { password: $('d-password').value });
  if (result.status === 204) {
    clear();
    location.href = '/';
    return;
  }
  say(status, (result.data && result.data.message) || 'Something went wrong. Please try again.', true);
});

async function start() {
  if (new URLSearchParams(location.search).get('tab') === 'signin') showForm('signin');

  if (token()) {
    const result = await siteApi('GET', '/api/v1/site/me');
    if (result.status === 200 && result.data) {
      showSignedIn(result.data);
      return;
    }
    if (result.status === 401) clear();
  }
  showSignedOut();
}

start();
