# Datenschutzerklärung – Optibooth (Android-App)

Stand: 29. Dezember 2026

<!-- Keep privacy-policy.md and privacy-policy.de.md in sync. Hosted at the URL in the repository variable PRIVACY_POLICY_URL. -->

## 1. Anbieter der App

Optibooth
E-Mail: optibooth.app@gmail.com

Der Anbieter stellt die App bereit. Er betreibt keine Server für die App und erhält keine Fotos, Clips, Einstellungen oder sonstigen Daten aus der App, außer Sie schreiben ihm (Abschnitt 6).

## 2. Grundsatz: Verarbeitung nur auf dem Gerät

Optibooth ist eine Fotobox-App für Veranstaltungen. Sie arbeitet ohne Cloud, ohne Benutzerkonto, ohne Werbung und ohne Analyse- oder Tracking-Dienste. Alle Fotos, Clips und Einstellungen bleiben auf dem Tablet, auf dem die App läuft, solange niemand sie weitergibt (Abschnitte 4 und 6).

Wer die App auf einer Veranstaltung betreibt (der **Betreiber**, z. B. Gastgeber oder Veranstalter), entscheidet, welche Aufnahmen entstehen, wie lange sie gespeichert und an wen sie weitergegeben werden. Für die Fotos der Gäste ist daher der Betreiber Verantwortlicher im Sinne der DSGVO. Gäste wenden sich mit Fragen zu ihren Aufnahmen an den Betreiber.

## 3. Daten, die auf dem Gerät gespeichert werden

| Daten | Zweck | Speicherdauer |
| --- | --- | --- |
| Fotos, Collagen, Boomerang-Clips, die Einzelfotos, aus denen sie bestehen, und die Angaben dazu (Vorlage, Rahmen, Titel) | Kernfunktion der Fotobox; im öffentlichen Ordner auch Nutzung außerhalb der App, z. B. in der Galerie-App | ab Android 11: im öffentlichen Ordner `Documents/Optibooth` (standardmäßig an; per Einstellung nur in der App) bis zum Löschen in der App oder mit einer anderen App, **auch nach der Deinstallation**; Einzelfotos einer Collage bleiben dort erhalten, wenn nur die Collage gelöscht wird, und verschwinden, wenn sie selbst oder alle Fotos in der App gelöscht werden. Nur in der App: bis zum Löschen oder bis zur Deinstallation |
| Android 10 und Fotos älterer App-Versionen: Kopie der Fotos und Clips sowie der Einzelfotos jeder Collage in den öffentlichen Ordnern `Pictures/Optibooth` und `Movies/Optibooth` (standardmäßig an, in den Einstellungen abschaltbar) | Nutzung der Bilder außerhalb der App, z. B. in der Galerie-App | bis zum Löschen in der App oder in der Galerie; ab Android 11 entfernt die App ihre Kopien, sobald die Fotos in `Documents/Optibooth` liegen; Einzelfotos einer Collage bleiben erhalten, wenn in der App nur die Collage gelöscht wird, und verschwinden beim Löschen aller Fotos in der App oder in der Galerie; **bleibt nach der Deinstallation erhalten** |
| Einstellungen, Event-Profile, eigene Rahmen | Konfiguration der Fotobox | bis zur Änderung bzw. Deinstallation |
| Admin-PIN (nur als gesalzener Hash) | Schutz der Einstellungen | bis zur Änderung bzw. Deinstallation |
| Absturzprotokoll (Fehlermeldung, App- und Android-Version) | Fehlersuche durch den Betreiber | bis der Betreiber es verwirft; wird nur geteilt, wenn der Betreiber es aktiv über „Bericht teilen“ versendet |
| App-Protokoll (was App, Kamera und lokales Netz getan haben; Dateinamen von Fotos, keine Bilder, keine von Gästen eingegebenen Texte) | Fehlersuche durch den Betreiber | wird laufend überschrieben (höchstens etwa 2 MB) oder bis der Betreiber es löscht; wird nur geteilt, wenn der Betreiber es aktiv über „Protokoll teilen“ versendet |

Die App schließt alle Daten von Android-Cloud-Backups und Geräteübertragungen aus. Bei der Deinstallation werden alle Daten außer den Dateien in öffentlichen Ordnern gelöscht. Nach einer Neuinstallation kann die App nur darauf zugreifen, wenn der Betreiber den Ordner auswählt. Andere Apps mit Zugriff auf Fotos oder Dateien können sie lesen; je nach Einstellung des Geräts lädt eine Galerie- oder Backup-App sie in ihre eigene Cloud hoch.

## 4. Weitergabe im lokalen Netzwerk

Ist die Freigabe per QR-Code eingeschaltet, stellt die App Fotos über einen eingebauten Webserver im lokalen Netzwerk (WLAN) bereit:

- Gäste laden ihr Foto über einen QR-Code mit einem zufälligen, nicht erratbaren Link direkt vom Tablet. Der Betreiber kann jederzeit alle Links widerrufen.
- Der Betreiber kann diesen Zugriffsschutz für vertrauenswürdige Netze ausschalten; dann kann jedes Gerät im lokalen Netz die eingeschalteten Seiten öffnen.
- Optional (vom Betreiber eingeschaltet): Gäste-Galerie, Foto-Wand für einen Bildschirm, Fernauslöser per Smartphone, Upload eigener Rahmen.
- Der Server antwortet nur Geräten im selben lokalen Netz; es findet keine Übertragung über das Internet statt.
- Optional öffnet die App ein eigenes lokales WLAN (Hotspot ohne Internetzugang) für Gäste.

Der Abruf erfolgt durch die Gäste selbst; der Anbieter erhält davon nichts.

## 5. Gesichtserkennung für den Bildausschnitt (Google ML Kit)

Wenn der Betreiber es einschaltet (standardmäßig aus), erkennt die App, wo sich Gesichter im Bild befinden, um den Bildausschnitt in Collagen danach auszurichten. Dazu nutzt sie die Gesichtserkennung von Google ML Kit. Die Erkennung läuft vollständig auf dem Gerät. Gesichter werden **nicht** identifiziert oder wiedererkannt, und es werden keine Gesichtsmerkmale gespeichert oder übertragen.

ML Kit sendet, sofern das Gerät mit dem Internet verbunden ist, technische Diagnose- und Nutzungsdaten an Google: Geräteinformationen (Hersteller, Modell, Android-Version), App-Informationen (Paketname, Version), eine Installationskennung, die laut Google nicht zur Identifizierung von Personen oder Geräten bestimmt ist, Leistungswerte, Konfiguration und Fehlercodes. Bilder sind darin nicht enthalten. Die Übertragung ist verschlüsselt (HTTPS); Google gibt diese Daten laut eigener Angabe nicht an Dritte weiter. Rechtsgrundlage ist das berechtigte Interesse an einer stabilen Funktion (Art. 6 Abs. 1 lit. f DSGVO). Details: <https://developers.google.com/ml-kit/android-data-disclosure>

## 6. Teilen an andere Apps

Nur nach ausdrücklichem Tippen auf eine Teilen-Schaltfläche übergibt die App ein Foto über die Android-Teilen-Funktion an eine andere App. Ebenso kann der Betreiber das Absturzprotokoll, das App-Protokoll und die Kamera-Diagnose teilen (technische Daten der angeschlossenen Kamera wie Modell, Firmware und unterstützte Funktionen; keine Seriennummer, keine Bilder). Für die Verarbeitung in der Ziel-App gelten deren Datenschutzbestimmungen.

„Feedback senden“ öffnet Ihre Mail-App mit einer Nachricht an den Anbieter. App-Version, Gerätemodell, Android-Version und der Name der angeschlossenen Kamera sind eingetragen, nach einem Absturz über „Bericht senden“ auch das Absturzprotokoll. Alles lässt sich ändern oder löschen. Erst wenn Sie die Mail abschicken, erhält der Anbieter sie zusammen mit Ihrer Mail-Adresse. Er nutzt sie, um zu antworten und die App zu verbessern, und löscht sie, wenn das erledigt ist (Art. 6 Abs. 1 lit. f DSGVO).

## 7. Berechtigungen

| Berechtigung | Wofür |
| --- | --- |
| Kamera | Aufnahmen mit der Kamera des Tablets |
| USB | Steuerung einer angeschlossenen Systemkamera |
| Internet, lokales Netzwerk, Netzwerk-/WLAN-Status | eingebauter Webserver für den QR-Download im lokalen Netz |
| WLAN-Geräte in der Nähe (ab Android 13) | nur für das optionale Gäste-WLAN der App; Android verlangt diese Berechtigung dafür. Nach dem Standort fragt die App nicht. |
| Geräteadministrator (optional) | Kiosk-Modus, der die Fotobox an die App bindet; nur nach ausdrücklicher Einrichtung durch den Betreiber |

## 8. Kinder

Die App richtet sich an Betreiber von Veranstaltungen, nicht an Kinder. Werden auf einer Veranstaltung Kinder fotografiert, ist der Betreiber für die Einwilligung der Erziehungsberechtigten verantwortlich.

## 9. Ihre Rechte

Sie haben nach der DSGVO das Recht auf Auskunft, Berichtigung, Löschung, Einschränkung der Verarbeitung, Datenübertragbarkeit und Widerspruch sowie das Recht auf Beschwerde bei einer Datenschutz-Aufsichtsbehörde. Da der Anbieter keine Daten aus der App erhält, richten sich Anfragen zu Fotos an den jeweiligen Betreiber der Fotobox; Fragen zur App an die Kontaktadresse in Abschnitt 1.

## 10. Änderungen

Diese Erklärung wird angepasst, wenn sich die App ändert. Es gilt die jeweils unter der in Google Play verlinkten Adresse veröffentlichte Fassung.
