# Fotobox einrichten

Von der Installation bis zum ersten Gast · [English version](guide.md)

Alle Einstellungen stecken hinter dem Zahnrad oben rechts. Die App läuft auf Tablets und Handys; für Gäste ist der größere Bildschirm schöner.

## 1. Installieren

Aus Google Play installiert und aktualisiert sich die App von selbst. Mit der APK für private Nutzung:

1. Öffne die [neueste Version](https://github.com/optibooth/optibooth/releases/latest) auf dem Tablet und lade die `.apk`.
2. Öffne die Datei. Android fragt einmal, ob dein Browser Apps installieren darf.

Diese Version aktualisiert sich nicht selbst. Eine neuere APK lässt sich darüber installieren, Fotos und Einstellungen bleiben erhalten.

Beim Deinstallieren bleiben die Fotos in *Documents/Optibooth* erhalten (ab Android 11). Nach einer Neuinstallation holt *Einstellungen → System → Fotos wiederherstellen* sie zurück: Wähle dort diesen Ordner. Unter Android 10 bleiben Kopien in *Pictures/Optibooth*, unter Android 8 und 9 gehen die Fotos verloren.

## 2. Erster Start

Vier kurze Schritte auf dem Live-Bild: Kamera starten, Anlass wählen, das erste Foto machen und es aufs Handy laden. So siehst du, was deine Gäste sehen werden. Du kannst sie überspringen und alles später ändern; *Einstellungen → System → Hilfe & Feedback → Erste Schritte* öffnet sie wieder.

Ab Android 17 fragt das System auch nach Geräten in der Nähe. So erreichen die Handys das Tablet beim Herunterladen: bitte erlauben. Wenn du die Schritte überspringst, kommt die Frage mit dem ersten QR-Code.

## 3. Kamera wählen

Für die eingebaute Kamera ist nichts zu tun. Für eine Sony Alpha hilft [Set up a Sony Alpha](cameras.md#set-up-a-sony-alpha) (englisch). Bei mehreren Kameras: oben links auf den Kameranamen tippen.

## 4. Anlass wählen

Unter *Einstellungen → Event* gibt es fertige Profile: **Feier**, **Weihnachten**, **Silvester**, **Hochzeit** und **Geburtstag**. Trag deinen Titel ein („Unser Sommerfest“), wähle die Vorlage, mit der Gäste beginnen, und speichere alles auf Wunsch als eigenes Profil. Profile lassen sich samt Rahmen exportieren und importieren.

*Einstellungen → Rahmen* zeigt die Rahmen, die zum Anlass passen; sie drucken deinen Titel und das Datum.

Eigene Rahmen (PNG oder SVG mit Transparenz) kommen dort dazu. Lass den Platz für das Foto durchsichtig. Umschließt der Rahmen ihn ganz, wird das Foto in diese Öffnung eingepasst; das Livebild zeigt denselben Ausschnitt. Bei Fotos in einem ganz anderen Format bleiben die Ecken, wie sie sind, und die Seiten werden kürzer oder länger. Alles andere, etwa Motive in den Ecken, liegt auf dem Foto und wird an jedes Format angepasst; *An Formate anpassen* korrigiert, was die App falsch erkannt hat.

*Einstellungen → Event → Attract-Modus* legt fest, was die Fotobox im Leerlauf zeigt: **Schwebende Fotos**, den **Magischen Spiegel** (das Livebild in wechselnden Looks und Rahmen) und den **Print-Regen**. Sind mehrere markiert, wechseln sie sich ab; die Stimmung ist *Ruhig* oder *Party*. Solange es noch kein Foto gibt, läuft nur der Spiegel, wenn er markiert ist; er braucht eine Kamera mit Livebild.

## 5. Gäste laden ihre Fotos

Handys laden die Fotos direkt vom Tablet, beide müssen also im selben WLAN sein. *Einstellungen → Teilen → Gäste-WLAN*:

| Auswahl | Gut für |
| --- | --- |
| **App-Hotspot** (ab Android 13) | kein WLAN vor Ort. Das Tablet öffnet ein eigenes Netz, ohne Internet; Name und Passwort wechseln bei jedem Start |
| **Eigenes WLAN** | Router vor Ort, Reiserouter oder Hotspot des Tablets. Name und Passwort einmal eintragen |
| **Aus** | alle sind ohnehin im selben WLAN |

Bei den ersten beiden sehen Gäste zwei QR-Codes nacheinander: ① WLAN beitreten, ② Foto laden.

> [!TIP]
> Viele Gästenetze in Hotels und Restaurants trennen die Geräte voneinander („Client-Isolation“), dann klappt das Herunterladen nicht. Nimm den App-Hotspot oder einen eigenen Router.

In ihrem WLAN ist die Fotobox auch unter `http://optibooth.local:8080` erreichbar.

Ebenfalls unter *Teilen*, alles ab Werk aus:

- **Gäste dürfen alle Fotos ansehen:** eine Galerie auf ihren Handys.
- **Fotowand:** eine Live-Diashow für Fernseher oder Laptop im selben WLAN.
- **Fernauslöser:** Handys lösen aus und wählen, wenn du es erlaubst, Vorlage, Rahmen und Look.

## 6. Gästesicher machen

*Einstellungen → System*:

- **Admin-PIN** schützt Einstellungen, Löschen, Teilen, Importieren und die Wahl der Kamera.
- **Kiosk-Modus** hält die App im Vordergrund. Auf einem Tablet nur für die Fotobox braucht die volle Sperre einmalig einen Befehl vom Computer:

  ```bash
  adb shell dpm set-device-owner de.optibooth/.kiosk.KioskAdminReceiver
  ```

  Android nimmt ihn nur auf einem Gerät ohne Konten an, am besten direkt nach dem Zurücksetzen. **In der App lässt sich das nicht rückgängig machen:** Soll das Tablet später wieder für etwas anderes da sein, musst du es auf Werkseinstellungen zurücksetzen. Zum Ausprobieren reicht der Schalter *Kiosk-Modus*.
- **Automatischer Blackout** spart in ruhigen Stunden Strom und schont das Display.

## 7. Vor der Feier testen

- [ ] Ein Einzelfoto und eine Collage aufnehmen.
- [ ] Den QR-Code mit einem Handy scannen, das noch nie in diesem WLAN war.
- [ ] Die Fotobox eine Minute stehen lassen: Die Show startet, ein Tipp auf den Auslöser macht ein Foto, einer daneben führt zurück.
- [ ] Das Kamerakabel ziehen und wieder einstecken: Das Live-Bild kommt zurück.
- [ ] Freien Speicher unter *Einstellungen → System* prüfen.
- [ ] Tablet und Kamera hängen am Strom.

## Wenn etwas klemmt

| Was du siehst | Was hilft |
| --- | --- |
| Kamera wird nicht gefunden | USB-Modus *PC-Fernbedienung*, ein Datenkabel, Kamera an; dann *Einstellungen → Kamera → Kamera neu verbinden* |
| Kein JPEG kommt an | Kamera auf JPEG oder RAW+JPEG stellen |
| Kamera speichert nur auf ihre Karte | Speicherziel *PC + Kamera* |
| Die Kamera findet keinen Fokus | mehr Licht oder mehr Abstand; oder den Autofokus vor dem Auslösen abschalten |
| „Eine andere App nutzt gerade die Kamera“ | Videoanrufe und andere Kamera-Apps schließen |
| Das Handy öffnet die Download-Seite nicht | Selbes WLAN? Mobile Daten und VPN aus? Client-Isolation, siehe oben |
| Speicher voll | Fotos woanders sichern, dann in der App löschen |

Es klemmt immer noch? *Einstellungen → System → Hilfe & Feedback* schreibt uns eine Mail, App-Version, Gerät und Kamera sind schon eingetragen. App-Protokoll und Absturzbericht liegen im selben Reiter und lassen sich teilen. Oder eröffne ein [Issue](https://github.com/optibooth/optibooth/issues/new/choose), aber **häng niemals Fotos von Gästen an**.

## Nach der Feier

Fotos und Clips liegen in *Documents/Optibooth*, die unbearbeiteten Einzelfotos darin unter *Singles*. Android 10: *Pictures/Optibooth* und *Movies/Optibooth*. Unter Android 8 und 9 bleiben sie nur in der App: Teile sie von dort. Kopiere sie per USB auf einen Computer, bevor du *Alle löschen* benutzt: Das entfernt sie auch dort.

Löschst du ein Foto mit einem Dateimanager oder der Galerie-App, ist es auch in der Fotobox weg. Löschst du in der App nur eine Collage, bleiben ihre Einzelfotos in *Singles* und unter *Galerie → Originale*.

Zum Aufräumen halte in der Galerie ein Foto gedrückt oder tippe auf *Auswählen*: Markiere einzelne Fotos, einen ganzen Tag oder alle, dann kannst du sie löschen, teilen oder aus bis zu vier eine Collage machen. *QR-Code* gibt einem Gast alle markierten Fotos mit einem Scan. Beim Löschen von Collagen können ihre Einzelfotos auf Wunsch mit weg.
