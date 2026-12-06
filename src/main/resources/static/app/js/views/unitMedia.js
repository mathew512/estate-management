import { api, apiUpload, apiImageUrl } from '../api.js';
import { h, field, statusLine } from '../ui.js';

const MAX_PHOTOS = 8;
const MAX_BYTES = 5 * 1024 * 1024;
const OK_TYPES = ['image/jpeg', 'image/png'];

/**
 * Details and photos of one unit. media holds its current details, canManage decides whether the forms
 * and buttons appear, and onChange is called after anything is saved so the page can refresh its table.
 */
export function renderUnitMedia(box, unit, media, canManage, onChange) {
  const base = '/api/v1/units/' + unit.id + '/photos';
  let urls = [];
  let count = media ? media.photoCount : 0;
  let busy = false;

  const detailsStatus = statusLine();
  const photoStatus = statusLine();
  const grid = h('div', { class: 'photo-grid' });

  // ---------- details ----------
  const bedrooms = h('input', { type: 'number', min: '0', max: '20', step: '1', disabled: !canManage });
  const bathrooms = h('input', { type: 'number', min: '0', max: '20', step: '1', disabled: !canManage });
  const description = h('textarea', { rows: 3, maxlength: 1000, disabled: !canManage });
  bedrooms.value = media && media.bedrooms != null ? String(media.bedrooms) : '';
  bathrooms.value = media && media.bathrooms != null ? String(media.bathrooms) : '';
  description.value = media && media.description ? media.description : '';
  const save = h('button', { type: 'submit', class: 'btn btn-primary', text: 'Save details' });

  const detailsForm = h('form', {
    onsubmit: async event => {
      event.preventDefault();
      detailsStatus.clear();
      save.disabled = true;
      try {
        await api('PATCH', '/api/v1/units/' + unit.id + '/details', {
          bedrooms: bedrooms.value === '' ? null : Number(bedrooms.value),
          bathrooms: bathrooms.value === '' ? null : Number(bathrooms.value),
          description: description.value.trim() || null,
        });
        detailsStatus.ok('Details saved.');
        onChange();
      } catch (err) {
        detailsStatus.fail(err.message);
      } finally {
        save.disabled = false;
      }
    },
  },
    h('div', { class: 'form-row' }, field('Bedrooms (0 means studio)', bedrooms), field('Bathrooms', bathrooms)),
    field('Description (shown to visitors)', description),
    detailsStatus.el,
    canManage ? save : null);

  // ---------- photos ----------
  function tile(photo, url) {
    const actions = [];
    if (photo.cover) actions.push(h('span', { class: 'badge badge-success', text: 'cover' }));
    if (canManage && !photo.cover) {
      actions.push(h('button', { class: 'btn btn-small', type: 'button', text: 'Make cover', onclick: () => changePhoto('cover', photo) }));
    }
    if (canManage) {
      actions.push(h('button', { class: 'btn btn-small', type: 'button', text: 'Delete', onclick: () => changePhoto('delete', photo) }));
    }
    return h('div', { class: 'photo-tile' },
      url ? h('img', { src: url, alt: 'Photo of unit ' + unit.unitNumber }) : h('div', { class: 'photo-missing', text: 'Could not load' }),
      h('div', { class: 'photo-actions' }, actions));
  }

  async function loadPhotos() {
    const photos = await api('GET', base);
    count = photos.length;
    const loaded = await Promise.all(photos.map(p =>
      apiImageUrl(base + '/' + p.id + '/image?size=thumb').catch(() => null)));

    urls.forEach(u => URL.revokeObjectURL(u));
    urls = loaded.filter(Boolean);

    grid.replaceChildren(...(photos.length
      ? photos.map((p, i) => tile(p, loaded[i]))
      : [h('p', { class: 'muted', text: 'No photos yet.' })]));
  }

  async function changePhoto(action, photo) {
    if (busy) return;
    if (action === 'delete' && !window.confirm('Delete this photo?')) return;

    busy = true;
    photoStatus.clear();
    try {
      if (action === 'delete') await api('DELETE', base + '/' + photo.id);
      else await api('PATCH', base + '/' + photo.id + '/cover');
      photoStatus.ok(action === 'delete' ? 'Photo deleted.' : 'Cover photo changed.');
      await loadPhotos();
      onChange();
    } catch (err) {
      photoStatus.fail(err.message);
    } finally {
      busy = false;
    }
  }

  async function uploadFiles(fileList) {
    const files = Array.from(fileList || []);
    if (files.length === 0 || busy) return;

    const room = MAX_PHOTOS - count;
    if (room <= 0) {
      photoStatus.fail('This unit already has ' + MAX_PHOTOS + ' photos. Delete one first.');
      return;
    }

    busy = true;
    photoStatus.clear();
    const problems = [];
    let added = 0;
    const chosen = files.slice(0, room);
    if (files.length > room) {
      problems.push((files.length - room) + ' skipped (at most ' + MAX_PHOTOS + ' photos per unit)');
    }

    try {
      for (let i = 0; i < chosen.length; i++) {
        const file = chosen[i];
        if (!OK_TYPES.includes(file.type)) { problems.push(file.name + ': only JPEG or PNG'); continue; }
        if (file.size > MAX_BYTES) { problems.push(file.name + ': larger than 5 MB'); continue; }

        photoStatus.ok('Uploading ' + (i + 1) + ' of ' + chosen.length + ' ...');
        try {
          await apiUpload(base, file);
          added++;
        } catch (err) {
          problems.push(file.name + ': ' + err.message);
        }
      }
      await loadPhotos();
      onChange();
    } finally {
      busy = false;
    }

    if (problems.length > 0) photoStatus.fail(added + ' added. ' + problems.join(' | '));
    else photoStatus.ok(added + (added === 1 ? ' photo' : ' photos') + ' added.');
  }

  const fileInput = h('input', { type: 'file', accept: 'image/jpeg,image/png', multiple: true, class: 'visually-hidden' });
  const zone = h('label', { class: 'dropzone' },
    h('strong', { text: 'Choose photos' }),
    ' or drop them here',
    h('br'),
    h('span', { class: 'muted', text: 'JPEG or PNG, up to 5 MB each, at most ' + MAX_PHOTOS + ' per unit.' }),
    fileInput);

  fileInput.addEventListener('change', () => {
    uploadFiles(fileInput.files)
      .catch(err => photoStatus.fail(err.message))
      .finally(() => { fileInput.value = ''; });
  });
  zone.addEventListener('dragover', event => { event.preventDefault(); zone.classList.add('over'); });
  zone.addEventListener('dragleave', () => zone.classList.remove('over'));
  zone.addEventListener('drop', event => {
    event.preventDefault();
    zone.classList.remove('over');
    uploadFiles(event.dataTransfer.files).catch(err => photoStatus.fail(err.message));
  });

  box.replaceChildren(
    h('h3', { text: 'Unit ' + unit.unitNumber + ': details' }),
    detailsForm,
    h('h3', { text: 'Photos' }),
    h('p', { class: 'muted', text: canManage
      ? 'The cover photo is the first one visitors see on the website. Photos are shown publicly only while the unit is vacant and its property is listed.'
      : 'Photos of this unit.' }),
    photoStatus.el,
    grid,
    canManage ? zone : null);

  return loadPhotos();
}
