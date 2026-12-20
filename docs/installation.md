# Dienstplan-Assistent – Installation auf einem Server

Für die IT eines Hauses oder einen Dienstleister. Ein Server mit Linux und Docker reicht; alle Häuser nutzen dieselben
Dateien, nur die Einstellungen in `.env` sind je Installation verschieden.

## Was läuft

| Teil       | Aufgabe                                                             | Von außen erreichbar |
|------------|---------------------------------------------------------------------|----------------------|
| caddy      | HTTPS, leitet weiter: `/` App, `/api` Backend, `/auth` Anmeldung    | ja (Port 80 und 443) |
| frontend   | die App im Browser (Angular)                                        | nur über caddy       |
| backend    | Schnittstelle und Regeln (Java)                                     | nur über caddy       |
| keycloak   | Anmeldung und Benutzer                                              | nur über caddy       |
| postgres   | Datenbank (App und Keycloak, je eigene Datenbank)                   | nein                 |

## 1. Voraussetzungen

- Linux-Server mit Docker und Docker Compose (`docker compose version`), mind. 4 GB RAM.
- Ein Name für den Server, z. B. `dienstplan.haus-am-park.de` (im Internet) oder `dienstplan.heim.local` (nur im
  Hausnetz), der auf den Server zeigt.
- Ports 80 und 443 frei.

## 2. Einstellungen

```sh
git clone <repository> dienstplan && cd dienstplan
cp .env.example .env
```

In `.env` eintragen:

- `PUBLIC_URL` und `DOMAIN`: die Adresse, z. B. `https://dienstplan.haus-am-park.de` und `dienstplan.haus-am-park.de`.
- Alle Passwörter: lang und zufällig, z. B. mit `openssl rand -base64 24`. Die Datei `.env` nie weitergeben.
- `CADDY_TLS`: wie HTTPS funktioniert, siehe 3.
- Optional `GEMINI_API_KEY`: Schlüssel für den Import von Fotos und PDF-Plänen mit der KI Gemini (Google), zu holen
  unter aistudio.google.com („Get API key“). Ohne Schlüssel funktioniert der Excel-Import wie bisher, Fotos und PDF
  werden abgelehnt. Achtung: dabei gehen die Bilder (Namen, Dienste) an Google. Im kostenlosen Tarif darf Google die
  Daten auswerten – nur mit Testdaten verwenden. Vor dem Einsatz mit echten Daten: bezahlter Tarif und
  Auftragsverarbeitungsvertrag (AVV) nötig.
- Optional `AI_READER`: wie die KI Fotos und PDF liest. `agents` (Standard): in Schritten – Legende, Personen,
  Dienste, danach prüft die App die Stunden und lässt auffällige Zeilen einmal neu lesen (3–4 KI-Aufrufe pro Plan).
  `plan`: ein einziger KI-Aufruf für den ganzen Plan (weniger Aufrufe, wenn der kostenlose Tarif oft überlastet ist).

## 3. HTTPS – eine von drei Möglichkeiten

**A. Erreichbar aus dem Internet** – `CADDY_TLS=it@haus-am-park.de` (eine E-Mail-Adresse).
Caddy holt das Zertifikat selbst bei Let's Encrypt und erneuert es. Der Name muss im Internet auf den Server zeigen
und die Ports 80 und 443 müssen von außen erreichbar sein.

**B. Nur im Hausnetz** – `CADDY_TLS=internal`.
Caddy stellt ein eigenes Zertifikat aus. Jeder PC muss Caddys Stammzertifikat einmal als vertrauenswürdig
hinterlegen, sonst warnt der Browser. Das Stammzertifikat holen (nach dem ersten Start):

```sh
docker compose -f docker-compose.prod.yml cp caddy:/data/caddy/pki/authorities/local/root.crt ./dienstplan-root.crt
```

Unter Windows: Doppelklick → „Zertifikat installieren“ → „Vertrauenswürdige Stammzertifizierungsstellen“
(oder per Gruppenrichtlinie für alle PCs).

**C. Eigenes Zertifikat des Hauses** – `CADDY_TLS=/certs/cert.pem /certs/key.pem`.
Zertifikat (mit Zwischenzertifikaten) als `deploy/certs/cert.pem`, Schlüssel als `deploy/certs/key.pem` ablegen.

## 4. Starten

```sh
docker compose -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.prod.yml ps      # alle "running"; der erste Start dauert 1–2 Minuten
```

Beim ersten Start legt die Datenbank die Keycloak-Datenbank an, Keycloak übernimmt die Anmelde-Einstellungen
(`deploy/keycloak/realm-dienstplan.json`) und das Backend richtet die Tabellen ein. Bei jedem weiteren Start bleibt
alles, wie es ist (Benutzer und Daten liegen in Docker-Volumes).

## 5. Erstes Haus einrichten

1. Keycloak-Konsole öffnen: `PUBLIC_URL/auth/admin`, anmelden mit `KEYCLOAK_ADMIN_USER` / `KEYCLOAK_ADMIN_PASSWORD`.
   Die Konsole ist nur aus dem Netz des Hauses erreichbar (private Adressen); von außen antwortet sie mit
   „nur aus dem Netz des Hauses erreichbar“. Für einen Dienstleister mit fester Adresse in `.env` z. B.
   `ADMIN_ALLOWED_IPS=private_ranges 203.0.113.7/32` setzen und `docker compose -f docker-compose.prod.yml up -d caddy`.
2. Realm **dienstplan** wählen → Users → *Add user*:
   - ein Benutzer für den Anbieter-Admin, Rolle (Role mapping) **ADMIN**,
   - ein Benutzer für die PDL, Rolle **PDL**. Unter *Credentials* ein vorläufiges Passwort setzen
     (mind. 12 Zeichen, „Temporary“ an: die PDL wählt beim ersten Anmelden ein eigenes).
3. Die ID der PDL steht in Keycloak beim Benutzer (*ID*). Alternativ meldet sich die PDL einmal in der App an;
   solange sie keinem Haus zugeordnet ist, zeigt die App ihre Benutzer-ID.
4. Als Admin unter `PUBLIC_URL` anmelden, Seite **Häuser**: „Haus anlegen“ mit Name und Benutzer-ID der PDL.
   Weitere Personen dort mit „Login hinzufügen“ (Benutzer-ID und Rolle). Die Rolle in Keycloak muss dieselbe sein.

**Zwei-Faktor-Anmeldung:** PDL und ADMIN brauchen nach dem Passwort einen Einmal-Code aus einer
Authenticator-App (z. B. FreeOTP, Google Authenticator, Microsoft Authenticator). Beim ersten Anmelden zeigt
Keycloak einen QR-Code zum Einrichten. Alle anderen Rollen melden sich nur mit Passwort an (sie können einen Code
freiwillig einrichten, dann wird er abgefragt). Handy verloren: in der Keycloak-Konsole beim Benutzer unter
*Credentials* den Eintrag „otp“ löschen; beim nächsten Anmelden wird neu eingerichtet.

Danach meldet sich die PDL unter `PUBLIC_URL` an und lädt die Plandatei hoch. Für die PDL gibt es eine
Kurzanleitung: `docs/anleitung-pdl.md`.

## Datenschutz

Vor dem Einsatz: `docs/datenschutz/toms.md` (technische und organisatorische Maßnahmen, Anlage zum AVV) und
`docs/datenschutz/loeschkonzept.md`, dazu `docs/datenschutz/unterauftragsverarbeiter.md`. Die mit **[Betreiber]** / **[Haus]** markierten Stellen sind auszufüllen.

## Betrieb

- **Update:** `git pull` und `docker compose -f docker-compose.prod.yml up -d --build`. Neue Datenbank-Schritte
  laufen beim Start des Backends von selbst.
- **Sicherung:** siehe unten.
- **Protokolle:** `docker compose -f docker-compose.prod.yml logs -f backend` (oder keycloak, caddy).
- **Volumes nie löschen** (`down -v` löscht alle Daten).
- **Anmelde-Einstellungen nach einem Update:** Keycloak übernimmt `realm-dienstplan.json` nur beim allerersten
  Start. Für Installationen von vor dem 11.12.2026 die Zwei-Faktor-Anmeldung einmal in der Keycloak-Konsole
  einschalten: Realm **dienstplan** → *Authentication* → Flow *browser* duplizieren und wie in
  `deploy/keycloak/realm-dienstplan.json` (Flow „browser-2fa“) aufbauen, dann *Bind flow* → *Browser flow*.

## Sicherung und Wiederherstellung

Die Sicherung enthält alles: Pläne, Mitarbeitende, Einstellungen und die Logins aus Keycloak.

- **Verschlüsselung:** In `.env` `BACKUP_PASSWORD` setzen (lang und zufällig, z. B. `openssl rand -base64 24`).
  Dann ist jede Sicherung verschlüsselt (`.sql.gz.enc`, AES-256). Das Passwort zusätzlich **außerhalb des Servers**
  aufbewahren (Passwort-Safe des Hauses): ohne es lässt sich keine Sicherung zurückspielen. Ohne `BACKUP_PASSWORD`
  wird unverschlüsselt gesichert (`.sql.gz`) und das Skript weist darauf hin.
- **Sichern:** `deploy/backup.sh` (im Ordner der Installation). Die Datei landet in `backups/`
  (`dienstplan-JJJJ-MM-TT_HHMM.sql.gz.enc`, nur für den Besitzer lesbar). Jede Sicherung wird gleich nach dem
  Schreiben einmal entschlüsselt und geprüft. Sicherungen älter als 14 Tage werden dabei
  gelöscht (`KEEP_DAYS=30 deploy/backup.sh` für 30 Tage).
- **Täglich automatisch**, z. B. um 2 Uhr (mit `crontab -e` eintragen, Pfad anpassen):
  `0 2 * * * /opt/dienstplan-assistent/deploy/backup.sh >> /opt/dienstplan-assistent/backups/backup.log 2>&1`
- **Außer Haus aufbewahren:** den Ordner `backups/` regelmäßig auf ein anderes Gerät kopieren (NAS, externe
  Festplatte). Die Dateien enthalten Personaldaten: nur verschlüsselte Sicherungen und nur an Orten des Hauses ablegen.
  Ebenso `.env` (Passwörter) sicher aufbewahren: ohne sie lässt sich die Installation nicht wieder aufbauen.
- **Wiederherstellen:** `deploy/restore.sh backups/<Datei>` und `JA` eingeben. Bei einer verschlüsselten Datei wird
  `BACKUP_PASSWORD` aus `.env` genommen, sonst danach gefragt; ein falsches Passwort ändert nichts. Alle jetzigen Daten werden
  durch die Sicherung ersetzt; Backend und Keycloak sind etwa eine Minute nicht erreichbar.
- **Neuer Server:** Installation wie oben mit derselben `.env` aufsetzen, einmal starten, dann
  `deploy/restore.sh` mit der letzten Sicherung.
- Eine Sicherung ist nur gut, wenn sie sich zurückspielen lässt: ab und zu auf einem Testrechner ausprobieren.

