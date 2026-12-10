import { Component, ElementRef, OnInit, afterNextRender, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { fieldErrors } from '../employees/employee-api';
import { RuleSetting, hasWeekends, hoursText, takesHours } from './rule-setting';
import { RuleSettingsApi } from './rule-settings-api';
import { FormErrors, RuleSettingFormValue, formValueFrom, toRequest, validateForm, versionHint } from './rule-setting-form-model';

/**
 * Side panel to change one rule from a date on (PDL only).
 * Emits `saved` with a short message after saving, `closed` when the panel closes.
 */
@Component({
  selector: 'app-rule-setting-form',
  imports: [ReactiveFormsModule, Icon],
  templateUrl: './rule-setting-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class RuleSettingForm implements OnInit {
  readonly setting = input.required<RuleSetting>();
  /** First day the change applies, suggested in the form (the day the page shows). */
  readonly from = input.required<string>();
  readonly saved = output<string>();
  readonly closed = output<void>();

  private readonly api = inject(RuleSettingsApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly weights = [1, 2, 3, 4, 5];
  protected readonly form = inject(FormBuilder).nonNullable.group<RuleSettingFormValue>({
    active: true,
    strength: 'HARD',
    weight: '',
    hours: '',
    onlyPercent: '',
    likesPercent: '',
    minShifts: '',
    minFreeWeekends: '',
    minWorkedWeekends: '',
    validFrom: '',
  });
  protected readonly errors = signal<FormErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.form.getRawValue())), {
    initialValue: this.form.getRawValue(),
  });
  protected readonly isRule = computed(() => this.setting().kind === 'RULE');
  protected readonly isLearning = computed(() => this.setting().kind === 'LEARNING');
  protected readonly isWeight = computed(() => this.setting().kind === 'WEIGHT');
  protected readonly hasWeekends = computed(() => hasWeekends(this.setting()));
  protected readonly hasHours = computed(() => this.isRule() && takesHours(this.setting()));
  protected readonly softOnly = computed(() => !!this.setting().softOnly);
  protected readonly soft = computed(() => this.value().strength === 'SOFT');
  protected readonly lawText = computed(() => hoursText(this.setting().lawHours));
  /** Neutral note when the typed number is not the law's (no judgement which way). */
  protected readonly differs = computed(() => {
    const law = this.setting().lawHours;
    const typed = Number(this.value().hours.trim().replace(',', '.'));
    return law != null && this.value().hours.trim() !== '' && !Number.isNaN(typed) && typed !== Number(law);
  });
  protected readonly hint = computed(() => versionHint(this.value(), this.setting()));
  /** "Mindestens … Dienste" suggested from the imports, only while nothing is saved; null = none */
  protected readonly minShiftsSuggestion = signal<number | null>(null);
  protected readonly suggestionTaken = computed(
    () => this.value().minShifts.trim() === String(this.minShiftsSuggestion()),
  );

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnInit(): void {
    this.form.setValue(formValueFrom(this.setting(), this.from()));
    if (this.setting().type === 'PREFERENCE_LEARNING' && this.setting().minShifts == null) {
      this.loadSuggestion();
    }
  }

  private async loadSuggestion(): Promise<void> {
    try {
      this.minShiftsSuggestion.set((await this.api.learningSuggestion()).minShifts);
    } catch {
      this.minShiftsSuggestion.set(null); // only a help: without it the PDL types the number herself
    }
  }

  /** Puts the suggestion into the field; saved only with "Speichern". */
  protected takeSuggestion(): void {
    const n = this.minShiftsSuggestion();
    if (n != null) this.form.controls.minShifts.setValue(String(n));
  }

  protected async save(): Promise<void> {
    const value = this.form.getRawValue();
    const errors = validateForm(value, this.setting());
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0) return;
    this.busy.set(true);
    try {
      await this.api.change(this.setting().type, toRequest(value, this.setting()));
      this.saved.emit(`„${this.setting().label}“ gespeichert`);
      this.close();
    } catch (error) {
      // 400 with a field (e.g. likesPercent): show it next to the input
      const fields: FormErrors = {};
      for (const { field, message } of fieldErrors(error)) {
        if (field in value) fields[field as keyof RuleSettingFormValue] ??= message;
      }
      this.errors.set(fields);
      this.serverError.set(Object.keys(fields).length > 0 ? 'Bitte die markierten Felder prüfen.' : errorMessage(error));
    } finally {
      this.busy.set(false);
    }
  }

  protected close(): void {
    this.dialog().nativeElement.close(); // fires (close) -> closed.emit()
  }

  protected errorOf(field: keyof RuleSettingFormValue): string {
    return this.errors()[field] ?? '';
  }
}
