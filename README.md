<p align="center">
  <sub>Credits to <a href="https://github.com/yxzeroo/openaugustus">https://github.com/yxzeroo/openaugustus</a> &amp; <a href="https://github.com/pexoez/OpenAugi">OpenAugi</a>, extended with integrated LabyMod &amp; Simple Voice Chat support.</sub>
</p>

<p align="center">
  <img src="assets/ss.png" alt="Skid Solutions Banner" width="350" />
  <br><br>
  <a href="https://discord.gg/skidsolutions">
    <img src="https://img.shields.io/badge/Discord-Skid%20Solutions-18181b?style=for-the-badge&logo=discord&logoColor=ffffff&labelColor=09090b" alt="Discord" />
  </a>
  <img src="https://img.shields.io/badge/Version-b4.23.3--voicechat-27272a?style=for-the-badge&labelColor=09090b" alt="Version b4.23.3-voicechat" />
  <img src="https://img.shields.io/badge/Java-8%20%2B%2025-3f3f46?style=for-the-badge&logo=openjdk&logoColor=ffffff&labelColor=09090b" alt="Java 8 + 25" />
  <img src="https://img.shields.io/badge/Gradle-8.14.3-52525b?style=for-the-badge&logo=gradle&logoColor=ffffff&labelColor=09090b" alt="Gradle 8.14.3" />
</p>

<p align="center">
  <img src="assets/divider.svg" alt="" width="720" />
</p>

# OpenAugi 1.8.9 – LabyMod & Simple Voice Chat

Integrierter Voicechat für OpenAugi 1.8.9 mit **LabyMod VoiceChat** (Standard) und **Simple Voice Chat** als umschaltbarem Backend.

OpenAugi läuft auf **Java 8**, während ein integrierter Hilfsprozess die LabyMod-Voicechat-Bibliothek mit **Java 25** startet. Die Anmeldung nutzt automatisch dein bereits angemeldetes Minecraft-Konto.

---

## Schnellinstallation (ohne Build)

Lädt die fertigen Dateien vom neuesten [GitHub Release](https://github.com/daavexyz/OpenAugi-VoiceChat/releases/latest) und richtet bei Bedarf Temurin JDK 8 (und für Prism auch JDK 25) mit SHA-256-Prüfung automatisch ein.

### Offizieller Minecraft Launcher (`.minecraft`)

Installiert die Version unter `versions/OpenAugi-1.8.9-VoiceChat/` und legt das Profil **OpenAugi 1.8.9 VoiceChat** in `launcher_profiles.json` an:

**Linux (`~/.minecraft`):**
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-minecraft.sh | bash
```

**Windows (`%APPDATA%\.minecraft`, PowerShell):**
```powershell
irm https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-minecraft.ps1 | iex
```
*(Für LabyMod VoiceChat im offiziellen Launcher muss Java 25 im `PATH` oder über `OPENAUGI_JAVA25` verfügbar sein.)*

### Prism Launcher

Legt die Instanz **OpenAugi 1.8.9 VoiceChat** inkl. `OPENAUGI_JAVA25`-Konfiguration an:

**Linux (inkl. Flatpak):**
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash
```
Bestehende Instanz aktualisieren (behält Welten, Configs & Resourcepacks in `minecraft/`):
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash -s -- --update
```
Optional mit lokaler JAR oder eigenem Prism-Pfad:
```bash
bash install-prism.sh --jar ./OpenAugustus.jar --prism-root ~/.local/share/PrismLauncher
```

**Windows (PowerShell):**
```powershell
irm https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.ps1 | iex
```
Zum Aktualisieren einer bestehenden Instanz:
```powershell
& ([scriptblock]::Create((irm https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.ps1))) -Update
```

---

## Im Spiel

- **Menü öffnen:** Taste **L**, über **Optionen → Voice Chat** oder über **Voice Chat** oben rechts im ClickGUI.
- **ClickGUI-Integration:** Alle Schalter und Regler (Backend, Lautstärke, Effekte, HUD-Anzeigen) findest du auch unter **MISC → Voice Chat**. Mikrofon-/Lautsprecherauswahl und Gerätetests sind im **Voice Chat**-Fenster.
- **Steuerung (umbelegbar unter *Steuerung → Mehrspieler*):**
  - **L** – Voicechat-Menü öffnen
  - **V** – Push-to-Talk halten
  - **M** – Mikrofon stumm / aktiv schalten
- **Audio Effects:** Bass-Boost, Overdrive, Opus-Modus (Sprache / Musik), automatische Mikrofonverstärkung (AGC) und Ausgangslimiter. Unter Linux listet die Mikrofonauswahl auch PulseAudio- und PipeWire-Quellen (inkl. virtueller Monitorquellen).
- **HUD & Namensschilder:** Oben links werden Mikrofonstatus und aktive Sprecher angezeigt. Spieler, von denen dein Client in den letzten 5 Minuten Voicechat-Pakete empfangen hat, erhalten ein Mikrofon-Symbol am Namensschild (grün beim Sprechen, hell bei erkanntem Voicechat). Status, Sprecherliste und Namensschild-Symbole sind einzeln abschaltbar.
- **Simple Voice Chat:** Im Menü auf **Simple Voice Chat** stellen oder beim ersten Start `-Dopenaugi.voiceBackend=SVC` als JVM-Argument übergeben. Server-seitig wird dafür das passende Plugin benötigt (für Spigot/Bukkit 1.8.8: [Simple Voice Chat Bukkit 2.6.18](https://modrinth.com/plugin/simple-voice-chat/version/bukkit-2.6.18)). **Off** deaktiviert den Voicechat.

---

## Selbst bauen

### Voraussetzungen
- **JDK 8** (für den Minecraft-1.8.9-Client)
- **JDK 17 oder JDK 21** (Gradle 8.14.3 Runtime)
- **JDK 25** (für den LabyMod-Voice-Bridge-Prozess)
- **`voicechat-fabric-2.6.18+26.1.2.jar`** (für den Opus-Codec und die Voice-Bridge)

### Build ausführen (Linux)
```bash
git clone https://github.com/daavexyz/OpenAugi-VoiceChat.git
cd OpenAugi-VoiceChat
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew build compatibilityJar \
  -PvoicechatJdk25=/usr/lib/jvm/java-25-openjdk \
  -PvoicechatJar="$HOME/Downloads/voicechat-fabric-2.6.18+26.1.2.jar"
```

### Build-Artefakte & Start
- Standalone-JAR: `build/libs/openaugustus-b4.23.3-all.jar`
- Launcher-Dateien (z. B. für Prism): `build/compatibility/OpenAugustus/OpenAugustus.jar`
- Der Client startet auf Java 8; der Voicechat nutzt `java` aus dem `PATH` oder die Umgebungsvariable `OPENAUGI_JAVA25` (Pfad zur Java-25-`bin/java`).

<details>
<summary>Original OpenAugustus Build & Run Hinweise</summary>

```powershell
.\gradlew.bat clean build
.\gradlew.bat runClient
.\gradlew.bat runClientMinecraftDir
```

</details>
