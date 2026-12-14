# Unterauftragsverarbeiter – Dienstplan-Assistent

Stand: 14.12.2026. Anlage zum Vertrag über die Auftragsverarbeitung (AVV). Vor dem Einsatz vom Betreiber zu
ergänzen (**[Betreiber]**) und von der Datenschutzbeauftragten zu prüfen.

| Wer | Wofür | Welche Daten | Ort | Vertrag |
|---|---|---|---|---|
| **[Betreiber]** Hosting (falls nicht im Haus) | Server, Datenbank, Sicherungen | alle Daten der App (siehe TOMs) | **[Betreiber]** | **[Betreiber]** |
| Google (KI Gemini) – Standard, nur wenn `GEMINI_API_KEY` eingetragen ist | Lesen von Fotos/PDF eines Dienstplans beim Import | Bilder des Plans (Namen, Dienste), Dienstcodes des Hauses | USA | **[Betreiber]** bezahlter Tarif und AVV mit Google eintragen; kostenloser Tarif nur mit Testdaten (Google darf die Daten nutzen) |
| Anthropic (KI Claude) – nur mit `AI_PROVIDER=claude` und `ANTHROPIC_API_KEY` | Lesen von Fotos/PDF eines Dienstplans beim Import | Bilder des Plans (Namen, Dienste), Dienstcodes des Hauses | USA | **[Betreiber]** AVV mit Anthropic und Übermittlungsgrundlage eintragen; ohne Vertrag keinen Schlüssel eintragen |

Ohne Schlüssel und bei Betrieb auf einem Server im Haus gibt es keinen Unterauftragsverarbeiter: die App ruft dann
keine fremden Dienste auf.
