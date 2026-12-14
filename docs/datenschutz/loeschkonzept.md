# Löschkonzept – Dienstplan-Assistent

Stand: 14.12.2026. Welche Daten wie lange bleiben und wie sie gelöscht werden. Fristen, die das Haus selbst
festlegt, sind mit **[Haus]** markiert und vor dem Einsatz mit der Datenschutzbeauftragten abzustimmen.

## Grundsätze

- Die App speichert nur Daten für die Dienstplanung (siehe TOMs), keine Gesundheitsdaten.
- Dienste und Stunden sind Arbeitszeitnachweise: nach § 16 Abs. 2 ArbZG mindestens 2 Jahre aufzubewahren. Deshalb
  werden sie nicht einzeln gelöscht, sondern die Person wird anonymisiert.
- Hochgeladene Excel-Dateien und Exporte werden nie auf dem Server gespeichert: nichts zu löschen.
- Fotos/PDF eines Plans werden ebenfalls nicht gespeichert; was die KI daraus gelesen hat, bleibt nur im
  Arbeitsspeicher bis zum Import, höchstens 2 Stunden, und ist nach einem Neustart weg.

## Datenarten

| Daten | Wann löschen | Wie |
|---|---|---|
| Name, Berufsbezeichnung einer Person | auf Antrag nach dem Ausscheiden; sonst **[Haus]** Frist nach dem Ausscheiden | **Anonymisieren** in der App (PDL): Name wird „Anonym N“, Bezeichnung gelöscht, auch im Änderungsprotokoll |
| „Kann nur“ / „lieber“, persönliche Regeln | mit dem Anonymisieren | werden dabei gelöscht |
| Verknüpfung Login ↔ Person | mit dem Anonymisieren | wird dabei gelöst |
| Login (Benutzerkonto in Keycloak) | beim Ausscheiden | **[Betreiber]** Konto in der Keycloak-Konsole löschen |
| Dienste, Vertragsstunden, Salden | mindestens 2 Jahre (ArbZG); danach **[Haus]** | bleiben nach dem Anonymisieren ohne Namen; automatische Löschung nach Fristende ist noch nicht eingebaut |
| Änderungsprotokoll | **[Haus]** Frist | Namen werden beim Anonymisieren ersetzt; Löschen nach Frist noch nicht eingebaut |
| Planvorschläge der App | beim nächsten Vorschlag oder Übernehmen | werden ersetzt bzw. gelöscht |
| Sicherungen | nach 14 Tagen (einstellbar mit `KEEP_DAYS`) | `deploy/backup.sh` löscht ältere Dateien; **[Betreiber]** Kopien am zweiten Ort genauso |
| Von der KI gelesener Plan (Foto-/PDF-Import) | nach dem Import, spätestens nach 2 Stunden | automatisch (nur im Arbeitsspeicher) |
| Bei Google (Gemini) bzw. Anthropic übermittelte Bilder | laut Vertrag mit dem Anbieter | **[Betreiber]** Frist aus dem AVV eintragen; kostenloser Gemini-Tarif: nur Testdaten |
| Gespeicherte Datei-Aufbauten (Import) | wenn nicht mehr gebraucht | PDL löscht sie auf der Import-Seite; sie enthalten keine Personendaten |

## Ablauf bei einem Antrag

1. **Auskunft (Art. 15):** PDL öffnet die Person, „Datenauskunft“ – die Datei enthält alles, was die App zu ihr
   speichert. Der Export steht im Änderungsprotokoll.
2. **Löschung (Art. 17):** „Aktiv bis“ muss vorbei sein. PDL öffnet die Person, „Anonymisieren“, bestätigt. Nicht
   umkehrbar. Danach das Keycloak-Konto löschen (Administration).
3. Sicherungen enthalten die alten Daten noch, bis sie nach der Aufbewahrungszeit gelöscht werden. Eine
   Wiederherstellung aus einer älteren Sicherung macht die Anonymisierung rückgängig: danach erneut anonymisieren.

## Noch offen

- Automatisches Löschen bzw. Anonymisieren nach Ablauf der Aufbewahrungsfristen (Fristen legt das Haus fest).
- Löschen alter Einträge des Änderungsprotokolls nach Frist.
