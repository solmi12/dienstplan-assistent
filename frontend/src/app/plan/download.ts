import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage } from '../shiftcodes/shift-code-api';

export type ExportFormat = 'xlsx' | 'pdf';

/**
 * Same name the backend sends (GET /api/schedules/{month}/export): "Dienstplan-2027-03.xlsx",
 * "Dienstplan-2027-03-AB-Vorschlag-2.pdf". Built here because the header is not readable from another origin.
 */
export function exportFileName(
  month: string,
  format: ExportFormat,
  variant?: number,
  stationCode?: string | null,
): string {
  const station = stationCode ? `-${stationCode.replace(/[^A-Za-z0-9ÄÖÜäöüß]/g, '_')}` : '';
  return `Dienstplan-${month}${station}${variant ? `-Vorschlag-${variant}` : ''}.${format}`;
}

/** Hands a downloaded file to the browser ("Speichern unter" / Downloads folder). */
export function saveFile(blob: Blob, name: string, doc: Document = document): void {
  const url = URL.createObjectURL(blob);
  const link = doc.createElement('a');
  link.href = url;
  link.download = name;
  doc.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url));
}

/** A failed download carries its German "detail" inside a Blob: read it, then the usual message. */
export async function downloadErrorMessage(error: unknown): Promise<string> {
  if (error instanceof HttpErrorResponse && error.error instanceof Blob) {
    let body: unknown = null;
    try {
      body = JSON.parse(await error.error.text());
    } catch {
      // not JSON: the general message below
    }
    error = new HttpErrorResponse({
      error: body,
      status: error.status,
      statusText: error.statusText,
    });
  }
  const text = errorMessage(error);
  return text.startsWith('Speichern')
    ? 'Herunterladen hat nicht geklappt. Bitte erneut versuchen.'
    : text;
}
