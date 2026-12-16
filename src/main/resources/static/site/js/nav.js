import './season.js';
import { token, clear, siteApi } from './siteauth.js';

// When a visitor is signed in, the menu says so instead of offering to create an account.
const link = document.getElementById('account-link');
if (link && token()) {
  siteApi('GET', '/api/v1/site/me').then(result => {
    if (result.status === 200 && result.data) {
      const first = String(result.data.fullName || '').split(' ')[0];
      link.textContent = first ? 'Hi, ' + first : 'My account';
      document.querySelectorAll('a[href="/account.html"]').forEach(a => {
        if (a !== link) a.textContent = 'My account';
      });
    } else if (result.status === 401) {
      clear();
    }
  });
}
