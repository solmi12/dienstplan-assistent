import { HttpErrorResponse } from '@angular/common/http';
import { downloadErrorMessage, exportFileName } from './download';

describe('download', () => {
  it('names the file like the backend', () => {
    expect(exportFileName('2027-03', 'xlsx')).toBe('Dienstplan-2027-03.xlsx');
    expect(exportFileName('2027-03', 'pdf', 2)).toBe('Dienstplan-2027-03-Vorschlag-2.pdf');
    expect(exportFileName('2027-03', 'pdf', 2, 'AB')).toBe('Dienstplan-2027-03-AB-Vorschlag-2.pdf');
    expect(exportFileName('2027-03', 'xlsx', undefined, 'W 1')).toBe('Dienstplan-2027-03-W_1.xlsx');
  });

  it('reads the German detail from a failed file answer', async () => {
    const error = new HttpErrorResponse({
      status: 404,
      error: new Blob([JSON.stringify({ detail: 'Für März 2027 gibt es keinen Vorschlag 2' })]),
    });
    expect(await downloadErrorMessage(error)).toBe('Für März 2027 gibt es keinen Vorschlag 2');
  });

  it('falls back to a general text', async () => {
    const error = new HttpErrorResponse({ status: 500, error: new Blob(['<html>']) });
    expect(await downloadErrorMessage(error)).toBe(
      'Herunterladen hat nicht geklappt. Bitte erneut versuchen.',
    );
    expect(await downloadErrorMessage(new HttpErrorResponse({ status: 0 }))).toBe(
      'Keine Verbindung zum Server.',
    );
  });
});
