# Unterauftragsverarbeiter – Dienstplan-Assistent

Stand: 14.12.2026. Anlage zum Vertrag über die Auftragsverarbeitung (AVV). Vor dem Einsatz vom Betreiber zu
ergänzen (**[Betreiber]**) und von der Datenschutzbeauftragten zu prüfen.

| Wer | Wofür | Welche Daten | Ort | Vertrag |
|---|---|---|---|---|
| **[Betreiber]** Hosting (falls nicht im Haus) | Server, Datenbank, Sicherungen | alle Daten der App (siehe TOMs) | **[Betreiber]** | **[Betreiber]** |
| Anthropic (KI Claude) – nur wenn `ANTHROPIC_API_KEY` eingetragen ist | Lesen von Fotos/PDF eines Dienstplans beim Import | Bilder des Plans (Namen, Dienste), Dienstcodes des Hauses | USA | **[Betreiber]** AVV mit Anthropic und Übermittlungsgrundlage eintragen; ohne Vertrag keinen Schlüssel eintragen |

Ohne Schlüssel und bei Betrieb auf einem Server im Haus gibt es keinen Unterauftragsverarbeiter: die App ruft dann
keine fremden Dienste auf.
