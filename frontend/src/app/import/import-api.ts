import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { APP_SETTINGS } from '../settings';
import { ImportAnswer, ImportResult } from './import-answers';
import { Layout } from './import-layout';
import { ImportPreview } from './import-preview';

/** Excel import of a MediFox plan. Only role PDL; the backend refuses everyone else. */
@Injectable({ providedIn: 'root' })
export class ImportApi {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(APP_SETTINGS).apiUrl}/imports`;

  /**
   * Reads the file and shows what would be imported, with the questions for the PDL. Saves nothing.
   * month ("2026-12") is sent only to answer the question "Monat fehlt", with the same file again.
   * The browser sets the multipart Content-Type itself (with the boundary), so we do not set it.
   */
  preview(file: File, month?: string, layout?: Layout, sheet?: string): Promise<ImportPreview> {
    const body = new FormData();
    body.append('file', file);
    if (month) body.append('month', month);
    if (layout) body.append('layout', json(layout));
    // only to look at another sheet before showing the layout; the reading stays the same
    else if (sheet) body.append('sheet', sheet);
    return firstValueFrom(this.http.post<ImportPreview>(`${this.url}/preview`, body));
  }

  /**
   * Imports the same file with the PDL's answers (one per preview question), then the backend runs the
   * rule check. All or nothing. 409 = file or data changed since the preview: load the preview again.
   * "answers" is a JSON part (Blob with its own Content-Type), read by the backend with @RequestPart.
   */
  importPlan(
    file: File,
    month: string | undefined,
    answers: ImportAnswer[],
    layout?: Layout,
  ): Promise<ImportResult> {
    const body = new FormData();
    body.append('file', file);
    if (month) body.append('month', month);
    body.append('answers', json({ answers }));
    if (layout) body.append('layout', json(layout));
    return firstValueFrom(this.http.post<ImportResult>(this.url, body));
  }
}

/** A JSON part of the multipart body (read by the backend with @RequestPart). */
function json(value: unknown): Blob {
  return new Blob([JSON.stringify(value)], { type: 'application/json' });
}
