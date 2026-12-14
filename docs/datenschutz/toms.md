# Technische und organisatorische Maßnahmen (TOMs) – Dienstplan-Assistent

Art. 32 DSGVO. Stand: 14.12.2026. Diese Liste beschreibt, was die Software selbst mitbringt. Was der Betreiber
(das Haus oder sein Dienstleister) selbst regeln muss, ist mit **[Betreiber]** markiert und vor dem Einsatz
auszufüllen. Sie ist Anlage zum Vertrag über die Auftragsverarbeitung (AVV).

## Welche Daten

Nur Personaldaten für die Dienstplanung: Name, Berufsbezeichnung, Gruppe (Fachkraft/Helfer/…), Station,
Vertragsstunden, „Aktiv ab/bis“, Dienste laut Legende, Stundensaldo, Wünsche („kann nur“/„lieber“). **Keine
Gesundheitsdaten** und keine Bewohnerdaten: Abwesenheiten stehen nur als Code der Legende im Plan, nie mit Grund.
Keine Gehälter, keine Bankdaten.

## 1. Zutrittskontrolle (Server)

- **[Betreiber]** Standort des Servers, Zutritt nur für Berechtigte (abgeschlossener Raum / Rechenzentrum in
  Deutschland mit Nachweis).

## 2. Zugangskontrolle (Anmeldung)

- Persönlicher Login für jede Person, keine Sammelkonten (Keycloak).
- Passwörter mindestens 12 Zeichen, nicht gleich dem Benutzernamen; Schutz gegen Passwort-Raten
  (Sperre nach Fehlversuchen).
- Zwei-Faktor-Anmeldung (Einmal-Code aus einer Authenticator-App) Pflicht für PDL und Administration.
- Anmelde-Token sind 5 Minuten gültig und werden laufend erneuert.
- Die Verwaltungskonsole von Keycloak ist nur aus dem Netz des Hauses erreichbar (oder aus fest eingetragenen
  Adressen).
- **[Betreiber]** Zugang zum Server (SSH) nur mit Schlüssel, nur für benannte Personen.

## 3. Zugriffskontrolle (Rechte)

- Rollen: PDL (alles), WBL (lesen), Mitarbeiter, Administration (nur Häuser anlegen, keine Plandaten).
- Jedes Haus sieht nur seine eigenen Daten: Kennung des Hauses in jeder Tabelle und zusätzlich Zeilensicherheit
  der Datenbank (Row-Level Security) als zweites Schloss. Die App arbeitet mit einem eigenen Datenbank-Benutzer
  ohne Rechte zum Ändern der Tabellenstruktur.
- Die Datenbank ist von außen nicht erreichbar; nur der Webserver (HTTPS) hat offene Ports.
- Die Programme laufen in Containern ohne Administratorrechte.

## 4. Weitergabekontrolle

- HTTPS für alle Verbindungen (HSTS), auch im Hausnetz.
- Exporte (Excel, PDF, Datenauskunft) werden nur beim Herunterladen erzeugt und nicht auf dem Server gespeichert;
  jeder Export steht im Änderungsprotokoll.
- Die hochgeladene Excel-Datei wird nur gelesen und nicht gespeichert.
- **Ausnahme Foto-/PDF-Import:** Fotos oder PDF eines Plans werden zum Lesen an eine KI geschickt: Gemini von
  Google (Standard) oder, wenn so eingestellt, Claude von Anthropic (beide mit Sitz in den USA), zusammen mit den Dienstcodes des Hauses als Lesehilfe. Darauf stehen Namen und Dienste, keine
  Gesundheitsdaten. Das Ergebnis bleibt nur im Arbeitsspeicher, höchstens 2 Stunden, nur für dieses Haus; die
  Bilder selbst werden auf dem Server nicht gespeichert. Die Funktion ist nur aktiv, wenn der Betreiber einen
  Schlüssel (`GEMINI_API_KEY` bzw. `ANTHROPIC_API_KEY`) einträgt; ohne Schlüssel geht nichts hinaus. Bei Gemini
  wird die Anfrage ohne Speicherung gestellt (`store: false`). Die KI schlägt nur vor, die PDL prüft und bestätigt
  jeden Import.
- **Kostenloser Gemini-Tarif:** Google darf die Daten zur Verbesserung seiner Dienste nutzen, auch Menschen können
  sie lesen – nur mit Testdaten, nie mit echten Plänen.
- **[Betreiber]** Vor dem Einsatz mit echten Daten: bezahlter Tarif, AVV mit Google bzw. Anthropic und Grundlage für
  die Übermittlung in die USA
  prüfen (Datenschutzbeauftragte); sonst keinen Schlüssel eintragen und nur Excel verwenden.
- Sonst keine Weitergabe an Dritte, keine Analyse- oder Werbedienste.
- Unterauftragnehmer: siehe `unterauftragsverarbeiter.md`; **[Betreiber]** Hosting dort eintragen.

## 5. Eingabekontrolle

- Änderungsprotokoll: jede Änderung an Plänen, Regeln, Mitarbeitenden, Stationen und Codes mit Benutzer, Zeit und
  Zustand vorher/nachher. Die App kann Einträge nur anlegen, nicht ändern oder löschen (einzige Ausnahme: beim
  Anonymisieren wird der Name der Person im Protokoll ersetzt).

## 6. Verfügbarkeitskontrolle

- Sicherung des ganzen Datenbestands mit `deploy/backup.sh`, verschlüsselt (AES-256) mit eigenem Passwort, nach dem
  Schreiben geprüft; Wiederherstellung mit `deploy/restore.sh`.
- **[Betreiber]** tägliche Sicherung per Zeitplan, Kopie an einem zweiten Ort in Deutschland, Wiederherstellung
  regelmäßig testen (Vorschlag: monatlich), Festplattenverschlüsselung des Servers.

## 7. Trennungskontrolle

- Mehrere Häuser auf einem Server sind durch die Zeilensicherheit der Datenbank getrennt (siehe 3).
- Entwicklung und Tests nur mit erfundenen Daten.

## 8. Datenschutz durch Technik und Voreinstellungen (Art. 25)

- Nur Daten, die die Planung braucht (siehe oben); die App rät nichts selbst: was fehlt, fragt sie bei der PDL nach.
- Vorschläge der App (Ersatz, Planvorschläge, „kann nur“) werden immer erklärt; die PDL entscheidet.
- Rechte der Betroffenen: **Datenauskunft** (Art. 15) und **Anonymisieren** (Art. 17) direkt in der App, siehe
  Löschkonzept.

## 9. Pflege der Software

- Automatische Hinweise auf veraltete oder unsichere Bibliotheken (Dependabot), Tests bei jeder Änderung.
- **[Betreiber]** Updates einspielen (`git pull`, Neustart, siehe Installationsanleitung), Ansprechpartner für
  Sicherheitsmeldungen benennen.
