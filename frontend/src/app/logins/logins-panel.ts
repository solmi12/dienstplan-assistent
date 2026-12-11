import { HttpClient, httpResource } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { errorMessage } from '../shiftcodes/shift-code-api';

/** One login of the home (backend GET /api/logins). */
export interface Login {
  id: string;
  /** Name from the last login; null = never logged in yet */
  displayName: string | null;
  role: 'PDL' | 'WBL' | 'MITARBEITER';
  canEditPlan: boolean;
  /** the PDL's own login */
  own: boolean;
}

const ROLE: Record<Login['role'], string> = {
  PDL: 'PDL',
  WBL: 'Wohnbereichsleitung',
  MITARBEITER: 'Mitarbeiter/in',
};

/**
 * PDL only: the home's logins and "Plan bearbeiten" for WBL logins
 * (PUT /api/logins/{id}/plan-permission). Logins themselves are added by the Administration.
 */
@Component({
  selector: 'app-logins-panel',
  templateUrl: './logins-panel.html',
  styleUrl: './logins-panel.scss',
})
export class LoginsPanel {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/logins`;

  protected readonly logins = httpResource<Login[]>(() => this.url);
  /** id of the login being saved */
  protected readonly saving = signal<string | null>(null);
  protected readonly error = signal('');
  protected readonly roleLabel = (l: Login) => ROLE[l.role];

  protected async toggle(login: Login, event: Event): Promise<void> {
    const box = event.target as HTMLInputElement;
    this.saving.set(login.id);
    this.error.set('');
    try {
      await firstValueFrom(
        this.http.put<Login>(`${this.url}/${login.id}/plan-permission`, {
          canEditPlan: box.checked,
        }),
      );
      this.logins.reload();
    } catch (e) {
      box.checked = login.canEditPlan;
      this.error.set(errorMessage(e));
    } finally {
      this.saving.set(null);
    }
  }
}
