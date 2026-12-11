# Flyer-Server

Kleine Android-App, die eine Info-Seite (Flyer) ohne Internet
an Handys in der Nähe ausliefert. Teil von WiFiDating.

## So funktioniert es

1. App starten und "Server starten" tippen
2. "Wi-Fi Direct" tippen, das Handy öffnet ein eigenes WLAN
3. Anderes Handy verbindet sich mit diesem WLAN
4. Adresse oder QR-Code aus der App am anderen Handy öffnen

Die Seite liegt unter `app/src/main/assets/index.html`.
Platzhalter `{{SSID}}` und `{{PASSWORT}}` werden beim Ausliefern ersetzt.

## Bauen

GitHub, Reiter Actions, "Build APK" starten. Die Debug-APK
steht danach unter Artifacts. Installation aus unbekannter
Quelle muss erlaubt sein.

## Technik

- Kotlin, minSdk 26, targetSdk 35
- Webserver: NanoHTTPD, Port 8080
- QR-Code: ZXing
- Es werden keine Daten gespeichert, nur ein Aufrufzähler.

## Lizenz

MIT, siehe LICENSE.
