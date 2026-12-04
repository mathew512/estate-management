import { h, money } from './dom.js';

const grid = document.getElementById('results');
const propertyFilter = document.getElementById('property');
const maxRent = document.getElementById('max-rent');
const count = document.getElementById('count');
let units = [];

function tile(unit) {
  return h('article', { class: 'tile' },
    h('h3', { text: unit.propertyName }),
    h('p', { text: unit.location }),
    h('p', { text: 'Unit ' + unit.unitNumber }),
    h('p', { class: 'rent', text: money(unit.monthlyRent) + ' a month' }),
    h('a', { class: 'btn btn-primary', href: '/contact.html?unit=' + encodeURIComponent(unit.id), text: 'Enquire about this home' }));
}

function render() {
  const wanted = propertyFilter.value;
  const limit = Number(maxRent.value);
  const shown = units.filter(u => (!wanted || u.propertyName === wanted) && (!limit || u.monthlyRent <= limit));

  count.textContent = shown.length + (shown.length === 1 ? ' home' : ' homes') + ' available';

  if (shown.length === 0) {
    grid.replaceChildren(h('div', { class: 'notice' },
      units.length === 0
        ? 'There are no homes listed right now. '
        : 'No homes match those filters. ',
      h('a', { href: '/contact.html', text: 'Leave your details' }),
      ' and we will tell you when one becomes available.'));
    return;
  }
  grid.replaceChildren(...shown.map(tile));
}

async function load() {
  try {
    const response = await fetch('/api/v1/public/vacant-units', { headers: { Accept: 'application/json' } });
    if (!response.ok) throw new Error('Request failed');
    units = await response.json();
  } catch (e) {
    grid.replaceChildren(h('div', { class: 'notice error', text: 'We could not load the available homes right now. Please try again, or contact us.' }));
    count.textContent = '';
    return;
  }

  const names = [...new Set(units.map(u => u.propertyName))];
  propertyFilter.replaceChildren(
    h('option', { value: '', text: 'All properties' }),
    ...names.map(name => h('option', { value: name, text: name })));
  render();
}

propertyFilter.addEventListener('change', render);
maxRent.addEventListener('change', render);
load();
