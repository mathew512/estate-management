import { api } from '../api.js';
import { h, card, table, field, statusLine, money, date, today } from '../ui.js';

export async function renderMeterReadings(el) {
  const properties = await api('GET', '/api/v1/properties');
  if (properties.length === 0) {
    el.append(h('h1', { text: 'Meter readings' }), card(null, h('p', { class: 'muted', text: 'There are no properties yet.' })));
    return;
  }

  const propertySelect = h('select', {}, properties.map(p => h('option', { value: p.id, text: p.name })));
  const unitSelect = h('select', {});
  const info = h('p', { class: 'muted' });
  const historyBox = h('div', {});
  const current = h('input', { type: 'number', required: true, min: '0', step: '0.01' });
  const rate = h('input', { type: 'number', required: true, min: '0.01', step: '0.01' });
  const readingDate = h('input', { type: 'date', required: true, value: today() });
  const preview = h('p', { class: 'muted' });
  const formStatus = statusLine();
  const submit = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Record reading' });
  let previous = 0;
  let seq = 0;

  function updatePreview() {
    const c = Number(current.value);
    const r = Number(rate.value);
    if (current.value === '' || rate.value === '' || Number.isNaN(c) || Number.isNaN(r)) {
      preview.textContent = '';
      return;
    }
    if (c < previous) {
      preview.textContent = 'This is lower than the previous reading (' + previous + ').';
      return;
    }
    const used = Math.round((c - previous) * 100) / 100;
    preview.textContent = used + ' units used - charge ' + money(Math.round(used * r * 100) / 100);
  }

  async function loadHistory() {
    const run = ++seq;
    if (!unitSelect.value) {
      historyBox.replaceChildren();
      info.textContent = '';
      previous = 0;
      return;
    }

    const readings = await api('GET', '/api/v1/meter-readings?unitId=' + unitSelect.value);
    if (run !== seq) return;

    if (readings.length > 0) {
      previous = readings[0].currentReading;
      info.textContent = 'Previous reading: ' + previous + ' on ' + date(readings[0].readingDate) + '.';
      rate.value = readings[0].ratePerUnit;
      current.min = String(previous);
    } else {
      previous = 0;
      info.textContent = 'No earlier reading for this unit. The first reading is counted from 0.';
      current.min = '0';
    }

    historyBox.replaceChildren(table([
      { label: 'Date', render: r => date(r.readingDate) },
      { label: 'Previous', align: 'right', render: r => String(r.previousReading) },
      { label: 'Current', align: 'right', render: r => String(r.currentReading) },
      { label: 'Used', align: 'right', render: r => String(Math.round((r.currentReading - r.previousReading) * 100) / 100) },
      { label: 'Rate', align: 'right', render: r => money(r.ratePerUnit) },
      { label: 'Charge', align: 'right', render: r => money(r.totalCharge) },
    ], readings, 'No readings recorded for this unit yet.'));
    updatePreview();
  }

  async function loadUnits() {
    const units = await api('GET', '/api/v1/properties/' + propertySelect.value + '/units');
    unitSelect.replaceChildren(...(units.length > 0
      ? units.map(u => h('option', { value: u.id, text: u.unitNumber + ' (' + u.status.toLowerCase() + ')' }))
      : [h('option', { value: '', text: 'No units' })]));
    await loadHistory();
  }

  propertySelect.addEventListener('change', () => loadUnits().catch(err => formStatus.fail(err.message)));
  unitSelect.addEventListener('change', () => loadHistory().catch(err => formStatus.fail(err.message)));
  current.addEventListener('input', updatePreview);
  rate.addEventListener('input', updatePreview);
  await loadUnits();

  const form = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      formStatus.clear();
      if (!unitSelect.value) {
        formStatus.fail('Choose a unit first.');
        return;
      }
      submit.disabled = true;
      try {
        const result = await api('POST', '/api/v1/meter-readings', {
          unitId: unitSelect.value,
          currentReading: Number(current.value),
          ratePerUnit: Number(rate.value),
          readingDate: readingDate.value,
        });
        formStatus.ok('Reading recorded. Charge: ' + money(result.totalCharge) + '.');
        current.value = '';
        await loadHistory();
      } catch (err) {
        formStatus.fail(err.message);
      } finally {
        submit.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' }, field('Property', propertySelect), field('Unit', unitSelect)),
    info,
    h('div', { class: 'form-row' },
      field('Current reading', current),
      field('Rate per unit (KSh)', rate),
      field('Reading date', readingDate)),
    preview,
    formStatus.el,
    submit);

  el.append(
    h('h1', { text: 'Meter readings' }),
    card('Record a reading', form),
    card('History for this unit', historyBox));
}
