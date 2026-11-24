import { Component, inject } from '@angular/core';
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
  protected readonly greeting = greetingFor(new Date());
  protected readonly today = new Intl.DateTimeFormat('de-DE', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(new Date());
}

export function greetingFor(date: Date): string {
  const hour = date.getHours();
  if (hour < 11) return 'Guten Morgen';
  if (hour < 18) return 'Guten Tag';
  return 'Guten Abend';
}
