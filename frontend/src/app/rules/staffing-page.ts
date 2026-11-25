import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { APP_SETTINGS } from '../settings';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { RulesTabs } from './rules-tabs';
import {
  CELL_FIELDS,
  CellField,
  GridErrors,
  STAFFING_SHIFTS,
  StaffingLine,
  cellsOf,
  rowKey,
  sameGrid,
  stationTables,
  toGrid,
  toLines,
  validateGrid,
} from './staffing';

/**
 * Staffing per station and shift, same every day (GET/PUT /api/staffing-requirements).
 * PDL and WBL see it; the PDL types the numbers into the tables and saves the whole list.
 */
@Component({
  selector: 'app-staffing-page',
  imports: [RulesTabs],
  templateUrl: './staffing-page.html',
  styleUrl: './staffing-page.scss',
})
export class StaffingPage {
  private readonly settings = inject(APP_SETTINGS);
  private readonly http = inject(HttpClient);
  private readonly url = `${this.settings.apiUrl}/staffing-requirements`;
  protected readonly user = inject(CurrentUser);
  protected readonly shifts = STAFFING_SHIFTS;
  protected readonly columns: { field: CellField; ideal: boolean; label: string }[] = [
    { field: 'minFachkraft', ideal: false, label: 'Minimum Fachkraft' },
    { field: 'minHelfer', ideal: false, label: 'Minimum Helfer' },
    { field: 'idealFachkraft', ideal: true, label: 'Besser Fachkraft' },
    { field: 'idealHelfer', ideal: true, label: 'Besser Helfer' },
  ];

  protected readonly lines = httpResource<StaffingLine[]>(() => this.url);
  protected readonly buildings = httpResource<Building[]>(() => ({
    url: `${this.settings.apiUrl}/buildings`,
    params: { includeInactive: 'true' },
  }));
  protected readonly forbidden = computed(() => (this.lines.error() as { status?: number })?.status === 403);

  protected readonly tables = computed(() => stationTables(this.buildings.value() ?? [], this.lines.value() ?? []));
  /** As saved on the server. */
  private readonly saved = computed(() => toGrid(this.lines.value() ?? []));
  /** What the PDL is typing; starts again from the server after every load. */
  protected readonly draft = linkedSignal(() => this.saved());
  protected readonly dirty = computed(() => !sameGrid(this.draft(), this.saved()));

  protected readonly errors = signal<GridErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  protected readonly notice = signal('');
  private noticeTimer?: ReturnType<typeof setTimeout>;

  protected key = rowKey;

  protected cell(key: string, field: CellField): string {
    return cellsOf(this.draft(), key)[field];
  }

  protected errorOf(key: string, field: CellField): string {
    return this.errors()[key]?.[field] ?? '';
  }

  protected setCell(key: string, field: CellField, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.draft.update((grid) => ({ ...grid, [key]: { ...cellsOf(grid, key), [field]: value } }));
  }

  protected discard(): void {
    this.draft.set(this.saved());
    this.errors.set({});
    this.serverError.set('');
  }

  protected async save(): Promise<void> {
    const errors = validateGrid(this.draft());
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0) {
      this.serverError.set('Bitte die markierten Felder prüfen.');
      return;
    }
    const requirements = toLines(this.draft(), this.tables());
    this.busy.set(true);
    try {
      await firstValueFrom(this.http.put<StaffingLine[]>(this.url, { requirements }));
      this.lines.reload();
      this.showNotice('Besetzung gespeichert');
    } catch (error) {
      this.errors.set(serverGridErrors(error, requirements));
      this.serverError.set(errorMessage(error));
    } finally {
      this.busy.set(false);
    }
  }

  private showNotice(message: string): void {
    this.notice.set(message);
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(''), 4000);
  }
}

/** Maps backend field errors like "requirements[2].minHelfer" back to the table cell that was sent. */
export function serverGridErrors(error: unknown, sent: StaffingLine[]): GridErrors {
  const out: GridErrors = {};
  for (const { field, message } of fieldErrors(error)) {
    const m = /^requirements\[(\d+)\]\.(\w+)$/.exec(field);
    const line = m ? sent[Number(m[1])] : undefined;
    if (!line || !(CELL_FIELDS as string[]).includes(m![2])) continue;
    const key = rowKey(line.buildingId, line.category);
    out[key] = { ...out[key], [m![2] as CellField]: message };
  }
  return out;
}

