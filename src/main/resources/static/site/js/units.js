import { h, money } from './dom.js';

const grid = document.getElementById('results');
const propertyFilter = document.getElementById('property');
const maxRent = document.getElementById('max-rent');
const bedFilter = document.getElementById('bedrooms');
const count = document.getElementById('count');
let units = [];
let closeCurrent = null;

const photoUrl = (id, thumb) => '/api/v1/public/photos/' + encodeURIComponent(id) + (thumb ? '?size=thumb' : '');
const bedText = n => (n === 0 ? 'Studio' : n + (n === 1 ? ' bedroom' : ' bedrooms'));
const bathText = n => n + (n === 1 ? ' bathroom' : ' bathrooms');
const photosOf = unit => unit.photoIds || [];

// ---------- the photo gallery ----------
function openGallery(unit, start, opener) {
  if (closeCurrent) closeCurrent();
  const ids = photosOf(unit);
  let index = start;

  const img = h('img', { class: 'gallery-img', alt: '' });
  const counter = h('span', { class: 'gallery-count' });
  const strip = h('div', { class: 'gallery-strip' });

  function show(i) {
    index = (i + ids.length) % ids.length;
    img.src = photoUrl(ids[index], false);
    img.alt = unit.propertyName + ', unit ' + unit.unitNumber + ', photo ' + (index + 1) + ' of ' + ids.length;
    counter.textContent = (index + 1) + ' / ' + ids.length;
    Array.from(strip.children).forEach((button, n) => button.classList.toggle('active', n === index));
  }

  ids.forEach((id, n) => strip.append(
    h('button', { class: 'gallery-thumb', type: 'button', 'aria-label': 'Show photo ' + (n + 1), onclick: () => show(n) },
      h('img', { src: photoUrl(id, true), alt: '', loading: 'lazy' }))));

  const close = h('button', { class: 'gallery-close', type: 'button', 'aria-label': 'Close the photos', text: '\u00D7', onclick: () => closeCurrent && closeCurrent() });
  const prev = h('button', { class: 'gallery-nav gallery-prev', type: 'button', 'aria-label': 'Previous photo', text: '\u2039', onclick: () => show(index - 1) });
  const next = h('button', { class: 'gallery-nav gallery-next', type: 'button', 'aria-label': 'Next photo', text: '\u203A', onclick: () => show(index + 1) });

  const overlay = h('div', { class: 'gallery', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Photos of unit ' + unit.unitNumber },
    h('div', { class: 'gallery-box' },
      close,
      h('div', { class: 'gallery-main' }, prev, img, next),
      h('div', { class: 'gallery-bar' },
        h('span', { class: 'gallery-title', text: unit.propertyName + ' \u00B7 Unit ' + unit.unitNumber + ' \u00B7 ' + money(unit.monthlyRent) }),
        counter,
        h('a', { class: 'btn btn-primary btn-small', href: '/contact.html?unit=' + encodeURIComponent(unit.id), text: 'Enquire about this home' })),
      strip));

  overlay.addEventListener('click', event => { if (event.target === overlay && closeCurrent) closeCurrent(); });

  function onKey(event) {
    if (event.key === 'Escape') closeCurrent();
    else if (event.key === 'ArrowLeft' && ids.length > 1) show(index - 1);
    else if (event.key === 'ArrowRight' && ids.length > 1) show(index + 1);
  }
  document.addEventListener('keydown', onKey);
  document.body.classList.add('no-scroll');
  document.body.append(overlay);

  closeCurrent = () => {
    document.removeEventListener('keydown', onKey);
    document.body.classList.remove('no-scroll');
    overlay.remove();
    closeCurrent = null;
    if (opener && document.contains(opener)) opener.focus();
  };

  if (ids.length < 2) {
    prev.hidden = true;
    next.hidden = true;
    strip.hidden = true;
  }
  show(start);
  close.focus();
}

// ---------- the list ----------
function tile(unit) {
  const photos = photosOf(unit);
  const label = unit.propertyName + ', unit ' + unit.unitNumber;

  const picture = photos.length > 0
    ? h('button', {
        class: 'unit-photo', type: 'button',
        'aria-label': 'View the ' + photos.length + (photos.length === 1 ? ' photo' : ' photos') + ' of ' + label,
        onclick: event => openGallery(unit, 0, event.currentTarget),
      },
      h('img', { src: photoUrl(photos[0], true), alt: label, loading: 'lazy', width: 480, height: 360 }),
      photos.length > 1 ? h('span', { class: 'photo-count', text: photos.length + ' photos' }) : null)
    : h('div', { class: 'unit-photo unit-photo-empty' },
      h('img', { src: '/site/img/mark.svg', alt: '' }),
      h('span', { text: 'Photos coming soon' }));

  const facts = [];
  if (unit.bedrooms != null) facts.push(bedText(unit.bedrooms));
  if (unit.bathrooms != null) facts.push(bathText(unit.bathrooms));

  return h('article', { class: 'tile unit-card' },
    picture,
    h('div', { class: 'unit-body' },
      h('h3', { text: unit.propertyName }),
      h('p', { text: unit.location + ' \u00B7 Unit ' + unit.unitNumber }),
      facts.length ? h('p', { class: 'facts', text: facts.join(' \u00B7 ') }) : null,
      unit.description ? h('p', { class: 'desc', text: unit.description }) : null,
      h('p', { class: 'rent', text: money(unit.monthlyRent) + ' a month' }),
      h('a', { class: 'btn btn-primary', href: '/contact.html?unit=' + encodeURIComponent(unit.id), text: 'Enquire about this home' })));
}

function render() {
  const wanted = propertyFilter.value;
  const limit = Number(maxRent.value);
  const beds = Number(bedFilter.value);

  const shown = units.filter(u =>
    (!wanted || u.propertyName === wanted)
    && (!limit || u.monthlyRent <= limit)
    && (!beds || (u.bedrooms != null && (beds >= 3 ? u.bedrooms >= 3 : u.bedrooms === beds))));

  count.textContent = shown.length + (shown.length === 1 ? ' home' : ' homes') + ' available';

  if (shown.length === 0) {
    grid.replaceChildren(h('div', { class: 'notice' },
      units.length === 0 ? 'There are no homes listed right now. ' : 'No homes match those filters. ',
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
bedFilter.addEventListener('change', render);
load();
