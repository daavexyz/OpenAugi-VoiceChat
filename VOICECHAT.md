# LabyMod-Voicechat für OpenAugi 1.8.9

## Schnellinstallation für Prism Launcher (ohne Build)

Lädt die fertige `OpenAugustus.jar` vom neuesten GitHub Release, richtet bei Bedarf Java 8 und Java 25 automatisch ein und legt das Profil **OpenAugi 1.8.9 VoiceChat** in Prism Launcher an:

**Linux:**
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash
```
*(Zum Aktualisieren einer bestehenden Instanz: `curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash -s -- --update`)*

**Windows (PowerShell):**
```powershell
irm https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.ps1 | iex
```

---

Der kombinierte Patch `openaugi-1.8.9-labymod-voicechat.patch` basiert auf [OpenAugi 4e22dc2](https://github.com/pexoez/OpenAugi/commit/4e22dc2f725a588da8541549bdd25751ea10d3cf). Er aktiviert LabyMod-Voicechat standardmäßig und unterstützt weiterhin das Simple-Voice-Chat-Backend.

OpenAugi läuft auf Java 8. Ein integrierter Hilfsprozess startet die LabyMod-Voicechat-Bibliothek aus der bereitgestellten JAR mit Java 25. Die Anmeldung nutzt das bereits angemeldete Minecraft-Konto. Die Minecraft-Sitzung bleibt im Spielprozess.

## Prism-Profil bauen

Im normalen Linux-Terminal ausführen.

```bash
bash "$HOME/OpenAugi-VoiceChat/build-prism.sh"
```

Das Skript holt den Quellcode, baut die Client-JAR und legt **OpenAugi 1.8.9 VoiceChat** in Prism an. Ein fehlendes JDK 8 lädt es mit Prüfsummenprüfung in den Build-Ordner. Die Ausgabe steht in `build-work/build.log` neben diesem Dokument.

## Manueller Build

In einer Umgebung mit Netzwerkzugriff ausführen. Gradle läuft auf JDK 17 oder 21. Für den Build werden zusätzlich die JDKs 8 und 25 benötigt.

```bash
git clone https://github.com/pexoez/OpenAugi.git
cd OpenAugi
git switch -c labymod-voicechat 4e22dc2f725a588da8541549bdd25751ea10d3cf
git apply "$HOME/OpenAugi-VoiceChat/openaugi-1.8.9-labymod-voicechat.patch"
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew build compatibilityJar \
  -PvoicechatJdk25=/usr/lib/jvm/java-25-openjdk \
  -PvoicechatJar="$HOME/Downloads/voicechat-fabric-2.6.18+26.1.2.jar"
```

Der kombinierte Patch wird direkt auf den oben genannten OpenAugi-Commit angewendet. Der frühere Patch `openaugi-1.8.9-voicechat.patch` ist weiterhin für einen Build mit Simple Voice Chat verfügbar.

Der Standalone-Build liegt unter `build/libs/openaugustus-b4.23.3-all.jar`. Die Dateien für einen Launcher liegen unter `build/compatibility/OpenAugustus/`. Starte den Client mit Java 8 und einem angemeldeten Minecraft-Konto. Der Voicechat startet Java 25 über `java` im `PATH`. Wenn dort eine andere Java-Version liegt, setze die Umgebungsvariable `OPENAUGI_JAVA25` auf den Pfad zur Java-25-Datei `bin/java`.

## Im Spiel

Öffne das Voicechat-Menü mit **L**, über **Optionen → Voice Chat** oder über **Voice Chat** oben rechts im ClickGUI. Dort kannst du das Backend, Mikrofon und Lautsprecher wählen, beide Geräte testen sowie Mikrofonpegel und Lautstärke einstellen. Als Sprechmodus stehen Push-to-Talk und Sprachaktivierung zur Wahl. Die Einstellungen werden im Spielverzeichnis gespeichert.

Die Voicechat-Schalter und Regler findest du außerdem im Augustus-ClickGUI unter **MISC → Voice Chat**. Dort kannst du Backend, Lautstärke, Effekte und Anzeigen direkt im gewohnten Einstellungsfeld ändern. Mikrofon- und Lautsprecherauswahl sowie Gerätetests bleiben im **Voice Chat**-Fenster oben rechts.

Unter **Audio effects** findest du Bass-Boost, Overdrive, den Opus-Modus für Sprache oder Musik, automatische Mikrofonverstärkung und den Ausgangslimiter. Unter Linux listet die Mikrofonauswahl auch aktuell verfügbare PulseAudio- und PipeWire-Quellen auf. Das schließt virtuelle Monitorquellen ein.

Bei Push-to-Talk hältst du **V** zum Sprechen. **M** schaltet das Mikrofon stumm oder wieder an. Der Mikrofonstatus steht oben links im HUD. Dort erscheinen auch Namen von Spielern, die gerade sprechen. Spieler, von denen dein Client in den letzten fünf Minuten Voicechat-Pakete erhalten hat, bekommen ein Mikrofon am Namensschild: grün beim Sprechen, hell bei erkanntem Voicechat. Das kann stille Spieler ohne empfangene Pakete nicht als Voicechat-Nutzer erkennen. Unter **Audio effects** lassen sich Status, Sprecherliste und Namensschild-Symbole einzeln abschalten. Die drei Tasten sind unter **Steuerung → Mehrspieler** umbelegbar.

Wähle im Menü **Simple Voice Chat** oder gib für das erste Starten `-Dopenaugi.voiceBackend=SVC` als JVM-Argument an. Dafür braucht auch der Minecraft-Server das passende Plugin. Für Spigot/Bukkit 1.8.8 gibt es das [offizielle Plugin 2.6.18](https://modrinth.com/plugin/simple-voice-chat/version/bukkit-2.6.18). Das Backend **Off** schaltet Voicechat ab.

Die Java-8-Komponenten und der Java-25-Hilfsprozess wurden separat kompiliert. Anmeldung, Spieler-Sichtbarkeit, Audio und Beenden wurden mit simuliertem Gegenüber über beide Prozesse getestet. Opus lief unter Java 8. Der vollständige OpenAugi-Build und ein Spieltest gegen den echten LabyMod-Dienst stehen aus. Die Arbeitsumgebung sperrt den direkten GitHub-Clone und die für Gradle und den Dienst benötigten Sockets.
