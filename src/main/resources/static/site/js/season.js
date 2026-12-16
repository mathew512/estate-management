// A Christmas touch that switches itself off: it shows from 1 December to 6 January and never after.
export function isChristmasSeason(now = new Date()) {
  const month = now.getMonth(); // 0 is January, 11 is December
  return month === 11 || (month === 0 && now.getDate() <= 6);
}

export function makeBadge(text, className = 'xmas-badge') {
  const badge = document.createElement('span');
  badge.className = className;
  const tree = new Image();
  tree.src = '/site/img/xmas-tree.svg';
  tree.alt = '';
  tree.width = 22;
  tree.height = 26;
  const words = document.createElement('span');
  words.className = 'xmas-text';
  words.textContent = text;
  badge.append(tree, words);
  return badge;
}

function decorateHeader() {
  const logo = document.querySelector('.site-header .logo');
  if (!logo || logo.querySelector('.xmas-badge')) return;
  logo.classList.add('xmas');
  logo.append(makeBadge('Merry Christmas'));
}

if (isChristmasSeason()) decorateHeader();
