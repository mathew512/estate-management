import { token, save, clear, siteApi, safeNext } from './siteauth.js';

const $ = id => document.getElementById(id);
const params = new URLSearchParams(location.search);
const next = safeNext(params.get('next'));

function say(el, message, isError) {
  el.textContent = message;
  el.className = 'notice' + (message ? (isError ? ' error' : ' ok') : '');
  el.hidden = !message;
}

const messageOf = result => (result.data && result.data.message) || 'Something went wrong. Please try again.';

function show(which) {
  $('create-form').hidden = which !== 'create';
  $('signin-form').hidden = which !== 'signin';
  $('reset-form').hidden = which !== 'reset';
  $('tab-create').classList.toggle('active', which === 'create');
  $('tab-signin').classList.toggle('active', which !== 'create');
}

function showSignedIn(account) {
  $('signed-out').hidden = true;
  $('signed-in').hidden = false;
  $('welcome').textContent = 'Welcome, ' + account.fullName;
  $('who').textContent = account.email + ' \u00B7 ' + account.phoneNumber;
}

$('tab-create').addEventListener('click', () => show('create'));
$('tab-signin').addEventListener('click', () => show('signin'));
$('forgot').addEventListener('click', () => {
  $('r-email').value = $('s-email').value;
  say($('reset-status'), '', false);
  show('reset');
});
$('back-to-signin').addEventListener('click', () => show('signin'));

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
  say(status, messageOf(result), true);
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
  say(status, messageOf(result), true);
});

// Forgotten password, step 1: ask for a code
$('reset-send').addEventListener('click', async event => {
  const status = $('reset-status');
  say(status, '', false);
  const email = $('r-email').value.trim();
  if (!email) {
    say(status, 'Type your email address first.', true);
    return;
  }
  const button = event.currentTarget;
  button.disabled = true;
  const result = await siteApi('POST', '/api/v1/site/password-reset/request', { email });
  button.disabled = false;

  if (result.status === 202) {
    say(status, messageOf(result), false);
    $('reset-step2').hidden = false;
    $('r-code').focus();
    return;
  }
  say(status, messageOf(result), true);
});

// Step 2: the code and the new password
$('reset-form').addEventListener('submit', async event => {
  event.preventDefault();
  const status = $('reset-status');
  say(status, '', false);

  if ($('r-password').value !== $('r-password2').value) {
    say(status, 'The two passwords are not the same.', true);
    return;
  }
  const button = event.currentTarget.querySelector('button[type="submit"]');
  button.disabled = true;
  const result = await siteApi('POST', '/api/v1/site/password-reset/confirm', {
    email: $('r-email').value.trim(),
    code: $('r-code').value.trim(),
    newPassword: $('r-password').value,
  });
  button.disabled = false;

  if (result.status === 200) {
    $('s-email').value = $('r-email').value.trim();
    ['r-code', 'r-password', 'r-password2'].forEach(id => { $(id).value = ''; });
    $('reset-step2').hidden = true;
    show('signin');
    say($('signin-status'), 'Your password has been changed. Sign in with the new one.', false);
    return;
  }
  say(status, messageOf(result), true);
});

$('signout').addEventListener('click', async () => {
  await siteApi('POST', '/api/v1/site/logout');
  clear();
  location.href = '/';
});

async function start() {
  if (params.get('tab') === 'signin') show('signin');

  if (token()) {
    const result = await siteApi('GET', '/api/v1/site/me');
    if (result.status === 200 && result.data) {
      showSignedIn(result.data);
      return;
    }
    if (result.status === 401) clear();
  }
}

start();
