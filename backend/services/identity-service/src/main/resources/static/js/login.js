// Progressive enhancement for the sign-in page; it works without this script.
(function () {
  var button = document.querySelector('.reveal');
  var input = document.getElementById('password');
  if (button && input) {
    button.hidden = false;
    button.addEventListener('click', function () {
      var show = input.type === 'password';
      input.type = show ? 'text' : 'password';
      button.textContent = show ? 'Hide' : 'Show';
      button.setAttribute('aria-pressed', String(show));
      input.focus();
    });
  }
  // Stop double submits while the browser is leaving the page.
  var form = document.querySelector('form');
  var submit = document.querySelector('button[type="submit"]');
  if (form && submit) {
    form.addEventListener('submit', function () {
      submit.disabled = true;
      submit.textContent = 'Signing in…';
    });
  }
})();
