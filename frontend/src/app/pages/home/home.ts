import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FEATURES } from '../../features';
import { Icon } from '../../shared/icon';
import { CurrentUser } from '../../auth/current-user';

@Component({
  selector: 'app-home',
  imports: [RouterLink, Icon],
  templateUrl: './home.html',
  styleUrl: './home.scss',
})
export class Home {
  protected readonly user = inject(CurrentUser);
  protected readonly features = FEATURES;
  protected readonly copied = signal(false);
  protected readonly greeting = greetingFor(new Date());
  protected readonly today = new Intl.DateTimeFormat('de-DE', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(new Date());

  /** Copies the Benutzer-ID for the e-mail to the Admin (the text stays selectable if this is not allowed). */
  protected async copyId(id: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(id);
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      // no clipboard access (e.g. http): the ID can still be selected by hand
    }
  }
}

export function greetingFor(date: Date): string {
  const hour = date.getHours();
  if (hour < 11) return 'Guten Morgen';
  if (hour < 18) return 'Guten Tag';
  return 'Guten Abend';
}
