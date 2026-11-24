import { Component, booleanAttribute, inject, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Icon } from '../shared/icon';
import { Auth } from './auth';
import { CurrentUser } from './current-user';

/** Shows the logged-in user (from GET /api/me) with a logout button. `compact` = avatar + logout only. */
@Component({
  selector: 'app-user-card',
  imports: [NgTemplateOutlet, Icon],
  templateUrl: './user-card.html',
  styleUrl: './user-card.scss',
})
export class UserCard {
  private readonly auth = inject(Auth);
  protected readonly user = inject(CurrentUser);
  readonly compact = input(false, { transform: booleanAttribute });

  protected logout(): void {
    void this.auth.logout();
  }
}
