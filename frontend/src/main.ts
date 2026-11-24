import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';
import { loadSettings, provideSettings } from './app/settings';

// 1. Load config.json, 2. start Angular with those settings (the login happens during start, see app.config.ts).
loadSettings()
  .then((settings) =>
    bootstrapApplication(App, {
      ...appConfig,
      providers: [provideSettings(settings), ...appConfig.providers],
    }),
  )
  .catch(showStartupError);

/** Replaces the loading screen with an error message, so the user does not stare at an endless spinner. */
function showStartupError(error: unknown): void {
  console.error(error);
  const detail =
    error instanceof Error && error.message.includes('config.json')
      ? error.message
      : 'Der Anmeldedienst oder der Server ist nicht erreichbar.';

  const splash = document.querySelector('.splash');
  if (!splash) return;
  splash.classList.add('splash-error');
  splash.setAttribute('role', 'alert');
  splash.removeAttribute('aria-label');

  const title = document.createElement('p');
  title.className = 'splash-title';
  title.textContent = 'Die Anwendung konnte nicht gestartet werden.';
  const message = document.createElement('p');
  message.textContent = detail; // textContent, never innerHTML: the message may contain text from outside
  const retry = document.createElement('button');
  retry.type = 'button';
  retry.textContent = 'Erneut versuchen';
  retry.addEventListener('click', () => location.reload());

  splash.replaceChildren(title, message, retry);
}
