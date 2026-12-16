import { isChristmasSeason, makeBadge } from '/site/js/season.js';

// The staff app draws its login page after it loads, so watch for it and add the greeting above the logo.
if (isChristmasSeason()) {
  const decorate = () => {
    const logo = document.querySelector('.login-card .login-logo');
    if (logo && !document.querySelector('.login-card .xmas-login')) {
      logo.before(makeBadge('Merry Christmas from Kasa Estate', 'xmas-login'));
    }
  };
  new MutationObserver(decorate).observe(document.getElementById('app') || document.body, { childList: true, subtree: true });
  decorate();
}
