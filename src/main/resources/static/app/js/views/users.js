import { api, session } from '../api.js';
import { h, card, table, badge, field, statusLine, date } from '../ui.js';

const STAFF_ROLES = ['ADMIN', 'PROPERTY_MANAGER', 'ACCOUNTANT', 'CARETAKER'];
const nice = value => value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ');

export async function renderUsers(el) {
  const myId = session.user.id;
  const listStatus = statusLine();
  const listBox = h('div', {});
  const resetSelect = h('select', { required: true });

  function toggleButton(user) {
    const deactivating = user.active;
    return h('button', {
      class: 'btn btn-small',
      text: deactivating ? 'Deactivate' : 'Reactivate',
      onclick: async event => {
        const question = deactivating
          ? 'Deactivate ' + user.fullName + '? They are logged out at once and cannot log in.'
          : 'Reactivate ' + user.fullName + '? They will need to log in again.';
        if (!window.confirm(question)) return;

        const button = event.currentTarget;
        button.disabled = true;
        listStatus.clear();
        try {
          await api('PATCH', '/api/v1/users/' + user.id + '/active', { active: !deactivating });
          listStatus.ok(user.fullName + (deactivating ? ' deactivated.' : ' reactivated.'));
          await load();
        } catch (err) {
          listStatus.fail(err.message);
          button.disabled = false;
        }
      },
    });
  }

  async function load() {
    const users = await api('GET', '/api/v1/users');

    listBox.replaceChildren(table([
      { label: 'Name', render: u => u.fullName },
      { label: 'Email', render: u => u.email },
      { label: 'Phone', render: u => u.phoneNumber || '-' },
      { label: 'Role', render: u => badge(u.role) },
      {
        label: 'Status',
        render: u => h('span', {
          class: 'badge ' + (u.active ? 'badge-success' : 'badge-failed'),
          text: u.active ? 'active' : 'deactivated',
        }),
      },
      { label: 'Added', render: u => date(u.createdAt) },
      { label: '', render: u => (u.id === myId ? h('span', { class: 'muted', text: 'You' }) : toggleButton(u)) },
    ], users, 'No staff accounts.'));

    const others = users.filter(u => u.id !== myId);
    resetSelect.replaceChildren(...(others.length
      ? others.map(u => h('option', { value: u.id, text: u.fullName + ' (' + u.email + ')' }))
      : [h('option', { value: '', text: 'No other accounts' })]));
  }
  await load();

  // ---- add a staff account ----
  const fullName = h('input', { type: 'text', required: true, maxlength: 100 });
  const email = h('input', { type: 'email', required: true, maxlength: 150, autocomplete: 'off' });
  const phone = h('input', { type: 'tel', maxlength: 20 });
  const role = h('select', {}, STAFF_ROLES.map(r => h('option', { value: r, text: nice(r) })));
  role.value = 'CARETAKER';
  const password = h('input', { type: 'password', required: true, minlength: 12, autocomplete: 'new-password' });
  const createStatus = statusLine();
  const createButton = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Create account' });

  const createForm = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      createStatus.clear();
      createButton.disabled = true;
      try {
        await api('POST', '/api/v1/users', {
          fullName: fullName.value.trim(),
          email: email.value.trim(),
          phoneNumber: phone.value.trim() || null,
          password: password.value,
          role: role.value,
        });
        createStatus.ok('Account created for ' + fullName.value.trim() + '. Give them the password in person; they can change it under Account.');
        fullName.value = '';
        email.value = '';
        phone.value = '';
        password.value = '';
        await load();
      } catch (err) {
        createStatus.fail(err.message);
      } finally {
        createButton.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' },
      field('Full name', fullName),
      field('Email (their login)', email),
      field('Phone (optional)', phone),
      field('Role', role)),
    field('Password (at least 12 characters)', password),
    createStatus.el,
    createButton);

  // ---- reset someone's password ----
  const newPassword = h('input', { type: 'password', required: true, minlength: 12, autocomplete: 'new-password' });
  const resetStatus = statusLine();
  const resetButton = h('button', { type: 'submit', class: 'btn', text: 'Reset password' });

  const resetForm = h('form', {
    class: 'form',
    onsubmit: async event => {
      event.preventDefault();
      resetStatus.clear();
      if (!resetSelect.value) return;
      const label = resetSelect.options[resetSelect.selectedIndex].text;
      if (!window.confirm('Reset the password for ' + label + '? Their current logins end at once.')) return;

      resetButton.disabled = true;
      try {
        const result = await api('POST', '/api/v1/users/' + resetSelect.value + '/password', { newPassword: newPassword.value });
        resetStatus.ok(result.message);
        newPassword.value = '';
      } catch (err) {
        resetStatus.fail(err.message);
      } finally {
        resetButton.disabled = false;
      }
    },
  },
    field('Account', resetSelect),
    field('New password (at least 12 characters)', newPassword),
    resetStatus.el,
    resetButton);

  el.append(
    h('h1', { text: 'Users' }),
    h('p', { class: 'muted', text: 'Staff accounts. Tenant logins are managed from the Tenants screen.' }),
    card(null, listStatus.el, listBox),
    h('div', { class: 'two-col' },
      card('Add a staff account', createForm),
      card('Reset a password', resetForm)));
}
