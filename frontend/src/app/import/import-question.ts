import { Component, computed, input, output } from '@angular/core';
import { ContractPeriod, GROUP_LABELS, StaffGroup } from '../employees/employee';
import { CATEGORIES, ShiftCategory, defaultBlocksDay } from '../shiftcodes/shift-code';
import { ShiftCodeFormValue } from '../shiftcodes/shift-code-form-model';
import {
  ACTIONS,
  Action,
  AnswerDraft,
  AnswerErrors,
  StationOption,
  key,
  marksHint,
  needsContractChoice,
} from './import-answers';
import { ImportQuestion, PersonPreview, contractLabel } from './import-preview';
import { formatDate } from '../employees/employee';

/** "aktiv ab 01.01.2024 bis 31.03.2027" / "aktiv ab 01.01.2024, unbefristet" */
function datesText(from: string, until: string | null): string {
  return `aktiv ab ${formatDate(from)}${until ? ` bis ${formatDate(until)}` : ', unbefristet'}`;
}

/** Fields that have their own input (and error) per action; MATCH fields are checked separately. */
const SHOWN_FIELDS: Record<string, string[]> = {
  CREATE: ['group', 'homeStationCode'],
  SET: ['hours'],
  DEFINE: ['label', 'end', 'start2', 'end2', 'breakMinutes', 'hours', 'blocksDay'],
  CREATE_STATION: ['name'],
  USE_CODE: ['code'],
};

/** A code the PDL can pick for USE_CODE: "UR – Urlaub". */
export interface CodeOption {
  code: string;
  label: string;
}

/**
 * One question of the import with its answer inputs. Holds no state: every change goes out as a new
 * draft (draftChange), the page keeps all drafts. The month question has its own input on the page.
 */
@Component({
  selector: 'app-import-question',
  templateUrl: './import-question.html',
  styleUrl: './import-question.scss',
})
export class ImportQuestionCard {
  readonly question = input.required<ImportQuestion>();
  readonly draft = input.required<AnswerDraft>();
  readonly errors = input<AnswerErrors>({});
  readonly stations = input<StationOption[]>([]);
  /** Codes usable in the month, for "Vorhandenen Code verwenden". */
  readonly codes = input<CodeOption[]>([]);
  /** The file's person this question is about (for the contract and station hints), if any. */
  readonly person = input<PersonPreview>();
  readonly draftChange = output<AnswerDraft>();

  protected readonly groups = Object.entries(GROUP_LABELS) as [StaffGroup, string][];
  protected readonly categories = CATEGORIES;
  protected readonly contractLabel = contractLabel;

  protected readonly options = computed(() => {
    const q = this.question();
    const dates = q.activeDates;
    if (q.type === 'OUTSIDE_DATES' && dates) {
      // the new dates as the backend proposes them, not worked out here
      return [
        {
          action: 'EXTEND_DATES' as const,
          label: `Erweitern auf: ${datesText(dates.proposedFrom, dates.proposedUntil)}`,
        },
        { action: 'SKIP_SHIFTS' as const, label: 'Diese Einträge auslassen' },
      ];
    }
    const c = q.conflict;
    if (q.type !== 'ENTRY_CONFLICT' || !c) return ACTIONS[q.type] ?? [];
    // name the codes: "UR (Urlaub) behalten" / "F6 aus der Datei übernehmen"
    return [
      { action: 'KEEP_APP' as const, label: `${c.appCode} (${c.appLabel}) behalten – empfohlen` },
      { action: 'TAKE_FILE' as const, label: `${c.fileCode} aus der Datei übernehmen` },
    ];
  });
  protected readonly marks = computed(() => marksHint(this.person()));
  /** OUTSIDE_DATES: "aktiv ab 01.01.2024 bis 31.03.2027" now. */
  protected readonly currentDates = computed(() => {
    const d = this.question().activeDates;
    return d ? datesText(d.activeFrom, d.activeUntil) : '';
  });
  protected readonly askContract = computed(() =>
    needsContractChoice(this.question(), this.draft()),
  );
  protected readonly candidate = computed(() =>
    this.question().candidates?.find((c) => c.employeeId === this.draft().employeeId),
  );
  /** The file's contract as text: understood hours, else as written. */
  protected readonly fileContract = computed(() => {
    const p = this.person();
    return p?.contract ? contractLabel(p.contract) : (p?.contractText ?? '');
  });

  /** Backend messages for a field that has no input here: shown under the answer. */
  protected readonly otherErrors = computed(() => {
    const q = this.question();
    const shown = SHOWN_FIELDS[this.draft().action ?? ''] ?? [];
    const multi = (q.candidates?.length ?? 0) > 1;
    return Object.entries(this.errors())
      .filter(([k]) => k.startsWith(q.id + '.'))
      .filter(([k]) => {
        const field = k.slice(q.id.length + 1);
        if (field === 'employeeId') return !multi;
        if (field === 'contract') return !this.askContract();
        return !shown.includes(field);
      })
      .map(([, message]) => message);
  });

  protected errorOf(field?: string): string {
    return this.errors()[key(this.question(), field)] ?? '';
  }

  /** Unique name for the radio groups of this question. */
  protected name(part: string): string {
    return `${this.question().id}-${part}`;
  }

  protected patch(change: Partial<AnswerDraft>): void {
    this.draftChange.emit({ ...this.draft(), ...change });
  }

  protected patchCode(change: Partial<ShiftCodeFormValue>): void {
    this.patch({ code: { ...this.draft().code!, ...change } });
  }

  protected choose(action: Action): void {
    this.patch({ action });
  }

  protected toggleReplace(event: Event): void {
    this.patch({ action: (event.target as HTMLInputElement).checked ? 'REPLACE' : null });
  }

  protected value(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected checked(event: Event): boolean {
    return (event.target as HTMLInputElement).checked;
  }

  protected setGroup(event: Event): void {
    this.patch({ group: (this.value(event) || null) as StaffGroup | null });
  }

  protected setStation(event: Event): void {
    this.patch({ homeStationCode: this.value(event) || null });
  }

  protected setUseCode(event: Event): void {
    this.patch({ useCode: this.value(event) });
  }

  /** UNKNOWN_COLOUR: the colour as CSS ("#FFC000"). */
  protected readonly swatch = computed(() => {
    const q = this.question();
    return q.type === 'UNKNOWN_COLOUR' && q.code ? `#${q.code}` : '';
  });

  protected setPeriod(event: Event): void {
    this.patch({ period: this.value(event) as ContractPeriod });
  }

  /** A new category suggests its "Ganzer Tag" default again, like the shift-code form. */
  protected setCategory(event: Event): void {
    const category = this.value(event) as ShiftCategory;
    this.patchCode({ category, blocksDay: defaultBlocksDay(category) });
  }
}
