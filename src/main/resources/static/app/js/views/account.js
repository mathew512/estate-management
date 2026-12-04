import { api, session } from '../api.js';
import { h, card, badge, field, statusLine } from '../ui.js';

export async function renderAccount(el, user) {
  const minimum = user.role === 'TENANT' ? 8 : 12;
  const current = h('input', { type: 'password', required: true, autocomplete: 'current-password' });
  const next = h('input', { type: 'password', required: true, minlength: minimum, autocomplete: 'new-password' });
  const again = h('input', { type: 'password', required: true, autocomplete: 'new-password' });
  const status = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Change password' });

  const form = h('form', {
    class: 'form',
    onsubmit: async event => {
      event.preventDefault();
      status.clear();
      if (next.value !== again.value) {
        status.fail('The two new passwords do not match.');
        return;
      }

      submit.disabled = true;
      try {
        const result = await api('POST', '/api/v1/account/password', {
          currentPassword: current.value,
          newPassword: next.value,
        });
        // The old token no longer works; keep this device logged in with the fresh one.
        session.save(result.token, session.user);
        current.value = '';
        next.value = '';
        again.value = '';
        status.ok('Password changed. Every other device you were logged in on has been logged out.');
      } catch (err) {
        status.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    field('Current password', current),
    field('New password (at least ' + minimum + ' characters)', next),
    field('New password again', again),
    status.el,
    submit);

  el.append(
    h('h1', { text: 'Account' }),
    card('You', h('p', {}, user.fullName + ' - ' + user.email + ' ', badge(user.role))),
    card('Change your password', form));
}
