import { api } from '../api.js';
import { h, card, badge, field, statusLine, date } from '../ui.js';

const MANAGERS = ['ADMIN', 'PROPERTY_MANAGER'];

// The moves the server allows. The server enforces them; this only decides what to offer.
const NEXT = {
  PENDING: ['IN_PROGRESS', 'CLOSED'],
  IN_PROGRESS: ['RESOLVED'],
  RESOLVED: ['CLOSED', 'IN_PROGRESS'],
  CLOSED: [],
};
const ACTION = {
  'PENDING>IN_PROGRESS': 'Start work',
  'PENDING>CLOSED': 'Close without doing work',
  'IN_PROGRESS>RESOLVED': 'Mark as resolved',
  'RESOLVED>CLOSED': 'Close',
  'RESOLVED>IN_PROGRESS': 'Reopen',
};

const nice = value => value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ');

function statBox(label, content) {
  return h('div', { class: 'stat' },
    h('div', { class: 'stat-label', text: label }),
    h('div', { class: 'stat-value' }, content));
}

function needsNotes(current, next) {
  return next === 'RESOLVED' || (current === 'PENDING' && next === 'CLOSED');
}

export async function renderComplaint(el, user, params) {
  const isManager = MANAGERS.includes(user.role);
  const actionStatus = statusLine();
  const body = h('div', {});

  function assignForm(complaint, staff) {
    const select = h('select', { required: true }, staff.map(s =>
      h('option', { value: s.id, text: s.fullName + ' (' + nice(s.role) + ')' })));
    if (complaint.assignedToId) select.value = complaint.assignedToId;
    const submit = h('button', {
      type: 'submit', class: 'btn btn-primary', text: complaint.assignedToId ? 'Reassign' : 'Assign',
    });

    return h('form', {
      class: 'form',
      onsubmit: async event => {
        event.preventDefault();
        actionStatus.clear();
        submit.disabled = true;
        try {
          await api('PATCH', '/api/v1/complaints/' + params.id + '/assign', { staffUserId: select.value });
          const chosen = staff.find(s => s.id === select.value);
          actionStatus.ok('Assigned to ' + (chosen ? chosen.fullName : 'the selected person') + '.');
          await load();
        } catch (err) {
          actionStatus.fail(err.message);
          submit.disabled = false;
        }
      },
    },
      field('Assign to', select),
      submit);
  }

  function statusForm(complaint, options) {
    const choice = h('select', {}, options.map(next =>
      h('option', { value: next, text: ACTION[complaint.status + '>' + next] || nice(next) })));
    const notes = h('textarea', { rows: 3, maxlength: 2000 });
    const notesLabel = h('span', {});
    const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Update' });

    function syncNotes() {
      const required = needsNotes(complaint.status, choice.value);
      notes.required = required;
      notesLabel.textContent = required ? 'Notes (required)' : 'Notes (optional)';
    }
    choice.addEventListener('change', syncNotes);
    syncNotes();

    return h('form', {
      class: 'form',
      onsubmit: async event => {
        event.preventDefault();
        actionStatus.clear();
        const next = choice.value;
        if (next === 'CLOSED' && !window.confirm('Close this complaint? A closed complaint cannot be reopened.')) return;

        submit.disabled = true;
        try {
          await api('PATCH', '/api/v1/complaints/' + params.id + '/status', {
            status: next,
            notes: notes.value.trim() || null,
          });
          actionStatus.ok('Status changed to ' + nice(next).toLowerCase() + '.');
          await load();
        } catch (err) {
          actionStatus.fail(err.message);
          submit.disabled = false;
        }
      },
    },
      field('Action', choice),
      h('label', { class: 'field' }, notesLabel, notes),
      h('p', { class: 'muted', text: 'The tenant is sent an SMS when work starts and when the complaint is resolved.' }),
      submit);
  }

  function build(complaint, staff) {
    const isAssignee = complaint.assignedToId === user.id;
    const mayAct = isManager || (user.role === 'CARETAKER' && isAssignee);

    const parts = [
      h('h1', { text: complaint.title }),
      h('p', { class: 'muted', text: complaint.propertyName + ' / ' + complaint.unitNumber + ' - ' + complaint.tenantName }),
      h('div', { class: 'stats' },
        statBox('Status', badge(complaint.status)),
        statBox('Priority', badge(complaint.priority)),
        statBox('Category', nice(complaint.category)),
        statBox('Assigned to', complaint.assignedToName || 'Nobody yet'),
        statBox('Logged', date(complaint.createdAt))),
      card('Details', h('p', { class: 'prewrap', text: complaint.description })),
    ];

    if (complaint.resolutionNotes) {
      parts.push(card('Notes', h('p', { class: 'prewrap', text: complaint.resolutionNotes })));
    }

    if (isManager && (complaint.status === 'PENDING' || complaint.status === 'IN_PROGRESS') && staff.length > 0) {
      parts.push(card('Assignment',
        h('p', { class: 'muted', text: 'Assigning a pending complaint starts the work and tells the tenant.' }),
        assignForm(complaint, staff)));
    }

    if (complaint.status === 'CLOSED') {
      parts.push(card(null, h('p', { class: 'muted', text: 'This complaint is closed.' })));
      return parts;
    }

    const options = NEXT[complaint.status].filter(next => {
      if (next === 'CLOSED' && !isManager) return false;
      if (complaint.status === 'PENDING' && next === 'IN_PROGRESS' && !complaint.assignedToId) return false;
      return true;
    });

    if (!mayAct) {
      parts.push(card(null, h('p', { class: 'muted', text: 'Only the assigned caretaker or a manager can update this complaint.' })));
    } else if (options.length === 0) {
      parts.push(card(null, h('p', { class: 'muted', text: 'Assign this complaint to someone to start work.' })));
    } else {
      parts.push(card('Update status', statusForm(complaint, options)));
    }
    return parts;
  }

  async function load() {
    const complaint = await api('GET', '/api/v1/complaints/' + params.id);
    const canAssign = isManager && (complaint.status === 'PENDING' || complaint.status === 'IN_PROGRESS');
    const staff = canAssign ? await api('GET', '/api/v1/staff/assignable') : [];
    body.replaceChildren(...build(complaint, staff));
  }
  await load();

  el.append(
    h('p', { class: 'back' }, isManager
      ? h('a', { href: '#/complaints', text: '\u2190 All complaints' })
      : h('a', { href: '#/my-work', text: '\u2190 My work' })),
    actionStatus.el,
    body);
}
