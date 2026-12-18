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

Integrated voice chat for OpenAugi 1.8.9 with **LabyMod VoiceChat** (default) and **Simple Voice Chat** as a switchable backend.

OpenAugi runs on **Java 8**, while an integrated helper process launches the LabyMod voice chat library on **Java 25**. Authentication automatically uses your logged-in Minecraft account while keeping the session inside the game process.

---

## Quick Install (No Build Required)

Downloads the pre-built client from the latest [GitHub Release](https://github.com/daavexyz/OpenAugi-VoiceChat/releases/latest), sets up Temurin JDK 8 with SHA-256 verification if missing, and creates the **OpenAugi 1.8.9 VoiceChat** profile. The official Windows installer and both Prism installers also set up JDK 25 for LabyMod VoiceChat.

### Windows Setup and OpenAugi Launcher

Download `OpenAugi-Setup.exe` from the [latest release](https://github.com/daavexyz/OpenAugi-VoiceChat/releases/latest) and run it. It needs Windows 10 or 11 and installs without administrator rights. The file is not code-signed, so SmartScreen may ask for confirmation under **More info** → **Run anyway**. Choose where OpenAugi runs:

- **OpenAugi Launcher** installs to `%LOCALAPPDATA%\Programs\OpenAugi Launcher` with Desktop and Start menu shortcuts. Game data lives in `%APPDATA%\.openaugi`. On each start the launcher installs the latest release with SHA-256 checks, plus Temurin Java 8 and 25, libraries and assets, and updates itself. Remove it under **Settings** → **Apps**.
- **Prism Launcher** creates or updates the **OpenAugi 1.8.9 VoiceChat** instance, like `install-prism.ps1`. Close Prism Launcher first.
- **Minecraft Launcher** adds the **OpenAugi 1.8.9 VoiceChat** profile, like `install-minecraft.ps1`. Close the Minecraft Launcher first.

The setup can also import an ElectricLauncher Augustus install from `%APPDATA%\ElectricLauncher\data\data\augustus\augustus`, or a folder you choose. It copies the whole `augustus` folder, including configs, `settings\Accounts.json`, client and module settings. It also copies the Minecraft settings the client uses (`optionsEL.txt`, `optionsofEL.txt`, `optionsshaders.txt`), `servers.dat`, resource packs and shader packs. ElectricLauncher keeps these in `%APPDATA%\.minecraft`. Files that would be replaced are moved to `openaugi-import-backup` in the target folder first. The launcher offers the same import on its first start and under **Einstellungen**.

The OpenAugi Launcher uses the same account list as the in-game alt manager (`augustus\settings\Accounts.json`), so imported Microsoft accounts work right away. **Microsoft-Konto hinzufügen** signs in with a device code through the client's own Microsoft login. Cracked and TheAltening entries remain available only in the in-game alt manager. The launcher writes its log to `%APPDATA%\.openaugi\launcher\launcher.log` and the game output to `game-output.log` in the same folder. Build both executables with `launcher/build.sh`, which uses Mono's C# compiler and the .NET Framework 4.8 reference assemblies.

### Automatic updates

Install an updater-enabled release once. Each launch checks GitHub in the background. OpenAugi verifies the SHA-256 checksum and installs the new client JAR after Minecraft exits. Your worlds, settings, and launcher profile stay in place. To turn off downloads, add the Java argument `-Dopenaugi.autoUpdate=false`. Each step is logged to `update.log` in the hidden `.<client JAR name>.openaugi-update` folder next to the client JAR. On Windows, the updater waits up to two minutes for the client JAR to be released after Minecraft exits.

### Official Minecraft Launcher (`.minecraft`)

Installs the version into `versions/OpenAugi-1.8.9-VoiceChat/` and adds the **OpenAugi 1.8.9 VoiceChat** profile to the official launcher.

**Linux (`~/.minecraft`):**
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-minecraft.sh | bash
```
For LabyMod VoiceChat on Linux, put Java 25 in `PATH` or set `OPENAUGI_JAVA25` to its executable before starting the launcher.

**64-bit Windows (`%APPDATA%\.minecraft`, Windows PowerShell 5.1 or PowerShell 7):**

Open the Minecraft Launcher once to initialize its configuration, then close it completely before running the installer.

```powershell
& ([scriptblock]::Create((Invoke-RestMethod -Uri 'https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-minecraft.ps1' -UseBasicParsing -ErrorAction Stop)))
```

The installer updates the existing launcher profile file, including the Microsoft Store variant, and saves `OPENAUGI_JAVA25` for your Windows user. Reopen the launcher and choose **OpenAugi 1.8.9 VoiceChat** under **Installations**.

### Prism Launcher

Creates the **OpenAugi 1.8.9 VoiceChat** instance with `OPENAUGI_JAVA25` preconfigured:

**Linux (including Flatpak):**
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash
```
Update an existing instance (keeps worlds, configs & resource packs in `minecraft/`):
```bash
curl -fsSL https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.sh | bash -s -- --update
```
Optional flags for a local JAR or custom Prism path:
```bash
bash install-prism.sh --jar ./OpenAugustus.jar --prism-root ~/.local/share/PrismLauncher
```

**Windows (PowerShell):**
```powershell
irm https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.ps1 | iex
```
Close Prism Launcher, then paste the full command below into PowerShell to update an existing instance. Include `-Update` on the same line as the installer command.
```powershell
& ([scriptblock]::Create((irm 'https://raw.githubusercontent.com/daavexyz/OpenAugi-VoiceChat/main/install-prism.ps1' -UseBasicParsing))) -Update
```

---

## In-Game Usage

- **Interface design:** Select **Modern** in the main menu or use **Design** in the top-left of the ClickGUI (Right Shift by default). Modern opens a mod menu with categories on the left, search (type anywhere or press **Ctrl+F**; with GuiMove on, only **Ctrl+F** or a click starts a search, so movement keys keep working), and **All**, **Enabled** and **Disabled** filters. Switch between cards and a list next to the filters. Left-click a mod or its **Enabled**/**Disabled** button to toggle it. Right-click it or use the gear button to open its options. On the options page, set the keybind, reset all options, and change each option with switches, sliders, choices and colour pickers. Click a value next to a slider to type an exact number. With config editing enabled, **Ctrl+C** and **Ctrl+V** copy and paste the options of the open mod. **Configs**, **Voice Chat** and **Legacy design** are at the bottom of the sidebar. Select **Legacy** to switch back. The choice is saved locally and applies across configs.

- **Global IRC**. OpenAugi joins `#openaugi` when the client starts and reconnects after a connection loss. IRC uses your Minecraft name as a nickname and works across Minecraft servers. Type `.irc <message>` to chat. Use `.irc --disconnect` to pause automatic reconnects until you type `.irc`, send another IRC message, or restart the client.
- **IRC ranks:** Verified ranks appear in chat as dark red Owner and Admin, red Mod, or dark purple VIP. Owners can use `.irc --rank <player|device-code> <owner|admin|mod|vip|none>` and `.irc --ranks`. To use a player name, the player runs `.irc --device` once and reconnects so RankServ can find their device by their active IRC nickname. Check the nickname in IRC, including any suffix added after a name collision. A device code also works while the player is offline. The rank takes effect when the player next reconnects and stays linked to the device.
- **IRC online list and moderation.** Admins and Owners can use `.irc --online` to see connected OpenAugi sessions and `.irc --announce <message>` to send a highlighted message to the global IRC channel. Mods, Admins, and Owners can use `.irc --mute <nick>` and `.irc --unmute <nick>`. A mute blocks that IRC nickname from sending messages in the global channel. Use the exact nickname shown in IRC, including any collision suffix.
- **Open Voice Chat Menu:** Press **L**, go to **Options → Voice Chat**, or click **Voice Chat** in the top-right of the ClickGUI.
- **Players tab:** Search by Minecraft username and identify players by their skin portraits. Adjust individual voices from 0 to 200% or use **Mute** and **Unmute**. Both voice services use these local settings, which follow the player's UUID across sessions.
- **ClickGUI Integration:** All toggles and sliders (backend, volume, audio effects, HUD indicators) are also available under **MISC → Voice Chat**. The **Audio** tab has device selection, input and output tests, and push-to-talk settings.
- **Default Controls (rebindable under *Controls → Multiplayer*):**
  - **L** – Open Voice Chat menu
  - **V** – Hold for Push-to-Talk
  - **M** – Mute / unmute microphone
- **Effects:** Bass boost, overdrive, Opus mode (voice / music), automatic microphone gain control (AGC), and output limiter. The microphone picker on Linux also lists active PulseAudio and PipeWire sources, including virtual monitor sources.
- **Display:** Toggle the microphone status, speaker list, and nameplate icons. The microphone icon appears directly to the right of a voice chat participant’s name. It shows green meter bars while they speak and a slashed microphone when LabyMod reports a mute. The Display tab previews all three states.
- **LabyMod moderation:** An account mute appears in the HUD, chat, and Voice Chat menu. The menu shows any available reason and the remaining time. Receiving audio stays available during an account mute.
- **Simple Voice Chat:** Switch the backend to **Simple Voice Chat** in the menu or pass `-Dopenaugi.voiceBackend=SVC` as a JVM argument on first launch. The server must also run the matching plugin (for Spigot/Bukkit 1.8.8: [Simple Voice Chat Bukkit 2.6.18](https://modrinth.com/plugin/simple-voice-chat/version/bukkit-2.6.18)). **Off** disables voice chat completely.

## Spotify Music Player

Enable **Music Player** under **Render** in the ClickGUI, or use `.t MusicPlayer`. Start playback in the Spotify desktop app on the same computer. On Linux, install `playerctl` where the Minecraft process can run it. On Windows 10 version 1809 or later and Windows 11, the module reads the Windows media session through one background Windows PowerShell process, which stops with the game. If the HUD shows **Spotify media session unavailable**, check `logs/openaugi-music.log` in the game folder.

Toggle the title, artist, album, cover, pause status, time and progress independently. The HUD's position, width, scale and colors are adjustable. Enable **Lyrics Sync** to look up timestamped lyrics on [LRCLIB](https://lrclib.net/docs) using the current track's metadata. **Lyrics Offset (s)** shifts the display earlier with positive values or later with negative values. A `~` before the time means the desktop session hasn't supplied a usable position. Playback time and lyrics are estimated from when the module first sees that track in this case.

---

## Building from Source

### Prerequisites
- **JDK 8** (for the Minecraft 1.8.9 client)
- **JDK 17 or JDK 21** (Gradle 8.14.3 runtime)
- **JDK 25** (for the LabyMod voice bridge process)
- **`voicechat-fabric-2.6.18+26.1.2.jar`** (for the Opus codec and voice bridge)

### Build (Linux)
```bash
git clone https://github.com/daavexyz/OpenAugi-VoiceChat.git
cd OpenAugi-VoiceChat
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew build compatibilityJar \
  -PvoicechatJdk25=/usr/lib/jvm/java-25-openjdk \
  -PvoicechatJar="$HOME/Downloads/voicechat-fabric-2.6.18+26.1.2.jar"
```

### Build Artifacts & Running
- Standalone JAR: `build/libs/openaugustus-b4.23.3-all.jar`
- Launcher-compatible JAR & JSON: `build/compatibility/OpenAugustus/OpenAugustus.jar`
- For GitHub releases, pass `-PopenaugiReleaseTag=b4.23.3-voicechat.3` (using the exact tag for the intended release) to `compatibilityJar`. Publish the resulting JAR as `OpenAugustus.jar` under that tag so existing clients can verify and install it. Releases that require different launcher metadata need a manual installer update.
- The client runs on Java 8. The voice bridge checks `OPENAUGI_JAVA25`, installer-managed Java locations, `JAVA_HOME`, and `PATH` for Java 25 or newer. In Prism, you can set `OPENAUGI_JAVA25` in the instance's Environment Variables to the full path of the Java 25 executable (`bin/java.exe` on Windows).

### Hosting IRC on Coolify

Run `python3 deploy/irc/deploy.py --env-file /path/to/coolify.env` with `COOLIFY_URL`, `COOLIFY_API_KEY`, and `COOLIFY_SERVER_UUID` in the local file or environment. The Compose service runs Ergo behind Coolify's HTTPS proxy. Its hostname is `irc.davexoxo.icu` and the proxy forwards to container port `8067`. The hostname needs to resolve to the Coolify proxy. For a different IRC endpoint, set `-Dopenaugi.ircUrl=wss://your-host/webirc` in the launcher.

For an existing service, add `--update` to install the rank configuration. Set `OPENAUGI_IRC_RANKS` in Coolify to a JSON object mapping bootstrap owner device codes to `owner` (or `admin`, `mod`, `vip`), then redeploy. Additional ranks assigned in-game via `.irc --rank` are stored persistently in an embedded SQLite WAL database (`irc-ranks-db:/data/ranks.db`). These labels do not grant IRC operator permissions. Guests can keep chatting, and the rank service does not collect raw device IDs or Minecraft credentials.

IRC moderation and the online list require this Compose version. RankServ generates its operator credential in the existing private socket volume and registers `#openaugi` with ChanServ so Ergo can retain nickname mutes across restarts.

<details>
<summary>Original OpenAugustus Build &amp; Run Commands</summary>

```powershell
.\gradlew.bat clean build
.\gradlew.bat runClient
.\gradlew.bat runClientMinecraftDir
```

</details>
