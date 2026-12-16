# Dienstplan-Assistent – Kurzanleitung für die PDL

Diese Anleitung erklärt die wichtigsten Schritte. Die App speichert keine Gesundheitsdaten: Abwesenheiten heißen
nur „abwesend“, ein Grund wird nie gespeichert.

## 1. Der Start: einmal die bisherigen Pläne importieren

Die App lernt Ihr Haus aus den Dienstplänen, die Sie schon haben (z. B. aus Ihrem bisherigen Dienstplanprogramm). Laden Sie dafür **einmal einige
vergangene Monate** hoch, am besten drei oder mehr. Danach plant die App die nächsten Monate selbst; neue Excel-Dateien
sind nicht mehr nötig.

1. Seite **Plan importieren**: Excel-Dateien (.xlsx oder .xls, je Datei ein Monat, höchstens 10 MB) hineinziehen oder
   auswählen. Mehrere Dateien gehen nacheinander.
   **Fotos oder PDF** eines Plans gehen auch: Bilder hineinziehen, auswählen oder mit **Foto aufnehmen** (Handy) machen.
   Mehrere Fotos oder Seiten gehören zu einem Plan; mit **Entfernen** ein Bild wieder herausnehmen, dann **Plan lesen**.
   Die KI liest den Plan (bis zu einer Minute) und schreibt nur ab, was dort steht. Unsicher gelesene Felder stehen
   unter den Hinweisen („unsicher gelesen – bitte prüfen“). Bitte alles prüfen, bevor Sie importieren.
2. Die App zeigt **Plan aus der Datei** und unter **Zu entscheiden** alle Fragen. Nichts wird gespeichert, bevor Sie
   alle Fragen beantwortet haben. Typische Fragen:
   - **Neue oder ähnliche Person:** vorhandene Person wählen, neu anlegen oder überspringen. Ähnliche Namen
     (Umlaute, Tippfehler, vertauschte Vor- und Nachnamen) werden nie stillschweigend zusammengelegt.
   - **Unbekannter Code:** den Code mit Zeiten und bezahlten Stunden anlegen, einen vorhandenen Code verwenden oder die
     Zellen frei lassen.
   - **Neue Dienstcodes aus der Legende** (nur Fotos/PDF): steht ein unbekannter Code in der Legende des Dokuments,
     zeigt die App ihn mit der Legendenzeile, Zeit, Art und bezahlten Stunden. Mit der Legende vergleichen, Art oder
     Stunden bei Bedarf ändern, dann **Übernehmen** (wird als neuer Code des Hauses gespeichert, ab dem 1. des Monats)
     oder **Ablehnen** (dann bleibt die Frage „Unbekannter Code“). Vorhandene Codes werden nie überschrieben. Ohne
     Legende stellt die App nur die Frage „Unbekannter Code“.
   - **Zelle nur mit Farbe:** „Frei lassen“ (vorausgewählt) oder „Als Code eintragen“.
   - **Vertrag fehlt oder weicht ab:** Stunden eintragen oder später, bzw. „Aus der Datei übernehmen“ oder
     „Bisherigen behalten“.
   - **Dienste außerhalb von „Aktiv ab / bis“:** die Daten der Person erweitern oder diese Einträge auslassen.
3. Erkennt die App den **Aufbau der Datei** nicht (andere Programme, selbst gebaute Pläne), zeigt sie das Blatt an. Sie
   klicken nacheinander auf: die Zelle mit Tag 1, den Namen der ersten Person, den Namen der zweiten Person (daraus
   ergeben sich die Zeilen pro Person) und – wenn vorhanden – Wochentag, Vertrag, Soll, Saldo. Stehen Vor- und
   Nachname in zwei Spalten, die Spalte mit den Vornamen zusätzlich angeben. Danach „Mit diesem Aufbau lesen“. Die App
   merkt sich den Aufbau für die nächste Datei dieser Art („Gespeicherte Aufbauten“).
4. Nach dem Import prüft die App den Monat und lernt aus allen importierten Monaten Vorschläge für „kann nur“ und
   „lieber“ (siehe Abschnitt 3).

## 2. Was die App wissen muss (Seite **Regeln**)

Die App erfindet keine Zahlen. Was fehlt, zeigt sie als „fehlt“ oder „nicht festgelegt“ an.

- **Regeln:** Ruhezeit (Gesetz 11 Std.) und Höchststunden pro Tag (Gesetz 10 Std.) sind an und hart. Sie können
  Zahlen ändern, Regeln aus- oder auf „weich“ stellen; der gesetzliche Wert steht daneben. Jede Änderung gilt ab einem
  Datum („Gültig ab“); alte Pläne werden mit den damals gültigen Werten geprüft. Weiche Regeln brauchen ein Gewicht
  (1 = wenig wichtig, 5 = sehr wichtig). Eigene Regeln (z. B. höchstens 6 Tage am Stück) fügen Sie aus Vorlagen hinzu.
- **Besetzung:** je Station und Dienst (Früh, Spät, Nacht, Geteilt) die Mindestzahl und die „bessere“ Zahl an
  Fachkräften und Helfern. „Vorschlag aus Import“ zählt, wie viele in den importierten Monaten gearbeitet haben;
  „In die Tabelle übernehmen“, prüfen, „Besetzung speichern“.
- **Stationen:** Name und Kürzel wie in den Plan-Zellen (z. B. AB). Stationen werden nur deaktiviert, nie gelöscht.
- **Soll-Stunden:** wie die App das Soll neuer Monate berechnet. Die App vergleicht jede Formel mit dem Soll aus Ihren
  Dateien („passt bei 18 von 20“) und empfiehlt die beste. Sie wählen die Formel und „Gültig ab“ und bestätigen.
  Ohne bestätigte Formel bleiben Soll und Saldo neuer Monate leer. Passt keine Formel, klären Sie die Regel mit der
  Lohnabrechnung.
- **Schichtcodes:** die Legende (Zeiten, bezahlte Stunden). Je Code legen Sie fest, wer ihn arbeiten darf und auf
  welcher Station, und ob er den ganzen Tag belegt („Ganzer Tag – kein Dienst daneben“, z. B. Urlaub, Wunschfrei).

## 3. Mitarbeitende

- **Gruppe** (Fachkraft, Helfer, Azubi, Verwaltung, Sonstige) wählen Sie für jede Person. Die Regeln lesen nur die
  Gruppe, nie den Titel. Fehlt sie, zeigt die App „Gruppe fehlt“: die Person zählt dann bei der Besetzung nicht.
- **Vertrag** (z. B. „27,00 Std./Woche“), **Stammstation** und „Arbeitet auch auf“ (weitere Stationen).
- **Aktiv ab / bis:** wer neu kommt oder geht. Tage außerhalb sind im Plan grau und nicht belegbar.
- **Kann nur / Lieber:** Vorschläge aus dem Import („Vorschlag aus dem Import“) bestätigen oder ändern. Bestätigtes
  „kann nur“ ist eine harte Regel; „lieber“ ist nur ein Wunsch für den Planvorschlag.

- **Datenauskunft:** Fragt jemand nach seinen gespeicherten Daten (Art. 15 DSGVO), im Bearbeiten-Fenster der Person
  auf **Datenauskunft** klicken. Die Datei enthält alles, was die App zu dieser Person speichert.
- **Anonymisieren:** Verlangt jemand nach dem Ausscheiden die Löschung (Art. 17 DSGVO), im Bearbeiten-Fenster
  **Anonymisieren** klicken (nur wenn „Aktiv bis“ vorbei ist; es wird noch einmal gefragt). Name und Wünsche werden
  gelöscht, die Person heißt dann „Anonym 1“, „Anonym 2“ … Dienste und Stunden bleiben in den alten Plänen
  (Arbeitszeitnachweise). Das lässt sich nicht rückgängig machen.

## 4. Einen Monat planen (Seite **Dienstplan**)

1. Monat wählen. Ein Monat ohne Plan zeigt alle Mitarbeitenden, die in diesem Monat aktiv sind.
2. **Feste Einträge zuerst:** Tage einer Person anklicken (mit Umschalt mehrere), Code wählen (z. B. UR, WF),
   „Eintragen“. „Leeren“ entfernt Einträge. Der Plan des Monats wird mit dem ersten Eintrag angelegt.
3. **Plan vorschlagen:** die App füllt die Mindest- und „besser“-Plätze um Ihre Einträge herum (bis zu 30 Sekunden). Die App zeigt dabei an, welcher Vorschlag (1 bis 3) gerade berechnet wird und wie weit sie ist. Sie können die Seite verlassen: ein erneuter Klick auf „Plan vorschlagen“ zeigt die laufende Berechnung wieder an.
   Sie bekommt bis zu drei Vorschläge (Vorschlag 1 = der beste). Farbig = vom Vorschlag; rot = harter Verstoß,
   gelb = weicher Verstoß, türkis gestrichelt = zu bestätigen. „Offen“ listet Plätze, die niemand ohne harten Verstoß
   übernehmen konnte. Beim Darüberfahren zeigt eine Zelle z. B. „nicht bei „lieber“ der Person“.
4. **Übernehmen** trägt den gezeigten Vorschlag in den Plan ein; Ihre Einträge bleiben unverändert. **Verwerfen** lässt
   den Plan wie er war. Hat sich der Plan inzwischen geändert, bitte neu vorschlagen.
5. **Regeln prüfen** zeigt alle Verstöße des Plans mit Erklärung. Solange die Prüfung angezeigt wird, läuft sie nach jeder Änderung (Code eintragen, Tag leeren, Stammstation) sofort neu.
6. **Excel** / **PDF** lädt den Plan (oder einen Vorschlag) herunter, zum Aushängen oder Weitergeben. Die Datei wird
   nicht in der App gespeichert. Ist oben eine Station gewählt (z. B. **AB**), enthält die Datei nur die Personen dieser
   Station (Stammstation oder mindestens ein Dienst dort), wie auf dem Bildschirm; die Knöpfe heißen dann **Excel AB** /
   **PDF AB**.

**Zählzeilen** unter den Personen: je Schicht und Station (wie unter **Besetzung** festgelegt) und Tag
„Fachkräfte + Helfer“, z. B. „1+2“. Rot = unter dem Minimum, gelb = Minimum erreicht, „besser“ nicht. Beim
Darüberfahren stehen die festgelegten Zahlen. Gezählt wird wie bei der Regelprüfung; ein angezeigter Vorschlag
zählt mit. Ohne festgelegte Besetzung gibt es keine Zählzeilen.

Soll / Saldo VM / Ist / Saldo stehen rechts. Kursive Werte hat die App berechnet (Soll-Formel, Saldo des Vormonats);
importierte Monate zeigen die Werte aus der Datei.

## 5. Jemand fällt aus (Seite **Ersatz finden**)

1. Person und Tage wählen.
2. Die App zeigt je Tag die passenden Vertretungen, sortiert: zuerst wer die Lücke bei Fachkräften bzw. der Besetzung
   schließt, dann wer am wenigsten weiche Regeln verletzt, dann wessen Saldo am nächsten bei 0 liegt. Jede Person hat
   Gründe (✓ passt, – Nachteil, ? bitte prüfen). Wer nicht geht, steht mit Grund darunter.
3. Bestätigtes „kann nur“ wird nur im Notfall gebrochen: solche Personen stehen ganz unten mit deutlichem Hinweis.
   Die Entscheidung trifft immer die PDL.

## 6. Rollen und Anmeldung

- **PDL:** alles. **WBL:** sieht Pläne, Regeln und Mitarbeitende, ändert nichts.
- **Anmelden als PDL:** Passwort und danach ein Einmal-Code aus einer Authenticator-App auf dem Handy. Beim ersten
  Anmelden den QR-Code mit der App scannen und den angezeigten Code eingeben. Handy verloren: die Administration
  setzt den Code zurück.
- **Plan bearbeiten für die WBL:** Seite **Mitarbeitende**, unten „Logins und Rechte“: bei einer Wohnbereichsleitung
  „Plan bearbeiten“ anhaken. Sie kann dann Monate anlegen und Einträge setzen (z. B. Urlaub); Planvorschläge bleiben
  bei der PDL. Namen erscheinen dort, sobald sich jemand einmal angemeldet hat.
- Neue Kolleginnen und Kollegen legt die Administration an (Seite **Häuser**). Wer sich anmeldet und noch keinem Haus
  zugeordnet ist, sieht auf der Startseite seine Benutzer-ID und schickt sie der Administration.
