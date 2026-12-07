package net.augustus.voicechat;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public final class VoiceChatSettings {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");
    private static final String PLAYER_PREFIX = "player.";
    static final int MAX_PLAYER_VOLUME = 200;
    private static final PlayerAudio DEFAULT_PLAYER_AUDIO = new PlayerAudio(100, false);

    static final class PlayerAudio {
        final int volume;
        final boolean muted;

        PlayerAudio(int volume, boolean muted) {
            this.volume = Math.max(0, Math.min(MAX_PLAYER_VOLUME, volume));
            this.muted = muted;
        }

        double gain() {
            return muted ? 0 : volume / 100.0;
        }
    }

    enum Backend {
        LABY("LabyMod"), SVC("Simple Voice Chat"), OFF("Off");

        final String label;

        Backend(String label) {
            this.label = label;
        }
    }

    enum FxMode {
        NORMAL("Normal"),
        EARRAPE("Earrape"),
        BASS_BOOST("Bass Boost"),
        RADIO("Radio"),
        ROBOT("Robot"),
        BITCRUSH("Bitcrush");

        final String label;

        FxMode(String label) {
            this.label = label;
        }
    }

    Backend backend = Backend.LABY;
    FxMode fxMode = FxMode.NORMAL;
    String microphone = "";
    String speaker = "";
    int microphoneGain = 100;
    int speakerVolume = 100;
    int threshold = 12;
    int labyRange = 48;
    boolean voiceActivation;
    boolean muted;
    int bassBoost;
    boolean overdrive;
    boolean musicEncoding;
    boolean automaticGain;
    boolean outputLimiter;
    boolean showStatusIcon = true;
    boolean showNameTagIcons = true;
    boolean showTalkingPlayers = true;
    private final Map<UUID, PlayerAudio> playerAudio = new HashMap<>();

    PlayerAudio playerAudio(UUID player) {
        return playerAudio.getOrDefault(player, DEFAULT_PLAYER_AUDIO);
    }

    void setPlayerAudio(UUID player, int volume, boolean muted) {
        PlayerAudio audio = new PlayerAudio(volume, muted);
        if (audio.volume == DEFAULT_PLAYER_AUDIO.volume && !audio.muted) {
            playerAudio.remove(player);
        } else {
            playerAudio.put(player, audio);
        }
    }

    VoiceChatSettings copy() {
        VoiceChatSettings settings = new VoiceChatSettings();
        settings.backend = backend;
        settings.fxMode = fxMode;
        settings.microphone = microphone;
        settings.speaker = speaker;
        settings.microphoneGain = microphoneGain;
        settings.speakerVolume = speakerVolume;
        settings.threshold = threshold;
        settings.labyRange = labyRange;
        settings.voiceActivation = voiceActivation;
        settings.muted = muted;
        settings.bassBoost = bassBoost;
        settings.overdrive = overdrive;
        settings.musicEncoding = musicEncoding;
        settings.automaticGain = automaticGain;
        settings.outputLimiter = outputLimiter;
        settings.showStatusIcon = showStatusIcon;
        settings.showNameTagIcons = showNameTagIcons;
        settings.showTalkingPlayers = showTalkingPlayers;
        settings.playerAudio.putAll(playerAudio);
        return settings;
    }

    public VoiceChatSettings toggleMute() {
        VoiceChatSettings changed = copy();
        changed.muted = !muted;
        return changed;
    }

    public static VoiceChatSettings load(File gameDir) {
        VoiceChatSettings settings = new VoiceChatSettings();
        Properties properties = new Properties();
        Path file = path(gameDir);
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                properties.load(input);
            } catch (IOException | IllegalArgumentException ex) {
                LOGGER.warn("Could not read voice chat settings", ex);
                properties.clear();
            }
        }
        try {
            String defaultBackend = System.getProperty("openaugi.voiceBackend", "LABY");
            settings.backend = Backend.valueOf(properties.getProperty("backend", defaultBackend).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Unknown voice chat backend. Using LabyMod.");
        }
        try {
            settings.fxMode = FxMode.valueOf(properties.getProperty("fxMode", "NORMAL").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            settings.fxMode = FxMode.NORMAL;
        }
        settings.microphone = properties.getProperty("microphone", "");
        settings.speaker = properties.getProperty("speaker", "");
        settings.microphoneGain = number(properties, "microphoneGain", settings.microphoneGain, 0, 400);
        settings.speakerVolume = number(properties, "speakerVolume", settings.speakerVolume, 0, 200);
        settings.threshold = number(properties, "threshold", settings.threshold, 1, 80);
        settings.labyRange = number(properties, "labyRange", settings.labyRange, 8, 96);
        settings.voiceActivation = Boolean.parseBoolean(properties.getProperty("voiceActivation"));
        settings.muted = Boolean.parseBoolean(properties.getProperty("muted"));
        settings.bassBoost = number(properties, "bassBoost", settings.bassBoost, 0, 10);
        settings.overdrive = Boolean.parseBoolean(properties.getProperty("overdrive"));
        settings.musicEncoding = Boolean.parseBoolean(properties.getProperty("musicEncoding"));
        settings.automaticGain = Boolean.parseBoolean(properties.getProperty("automaticGain"));
        settings.outputLimiter = Boolean.parseBoolean(properties.getProperty("outputLimiter"));
        settings.showStatusIcon = Boolean.parseBoolean(properties.getProperty("showStatusIcon", "true"));
        settings.showNameTagIcons = Boolean.parseBoolean(properties.getProperty("showNameTagIcons", "true"));
        settings.showTalkingPlayers = Boolean.parseBoolean(properties.getProperty("showTalkingPlayers", "true"));
        for (String key : properties.stringPropertyNames()) {
            if (!key.startsWith(PLAYER_PREFIX)) {
                continue;
            }
            String[] values = properties.getProperty(key).split(",", 2);
            if (values.length == 2) {
                try {
                    UUID player = UUID.fromString(key.substring(PLAYER_PREFIX.length()));
                    settings.setPlayerAudio(player, Integer.parseInt(values[0]), Boolean.parseBoolean(values[1]));
                } catch (IllegalArgumentException ignored) {
                    // A malformed player entry does not invalidate the other settings.
                }
            }
        }
        return settings;
    }

    public void save(File gameDir) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("backend", backend.name());
        properties.setProperty("fxMode", fxMode.name());
        properties.setProperty("microphone", microphone);
        properties.setProperty("speaker", speaker);
        properties.setProperty("microphoneGain", Integer.toString(microphoneGain));
        properties.setProperty("speakerVolume", Integer.toString(speakerVolume));
        properties.setProperty("threshold", Integer.toString(threshold));
        properties.setProperty("labyRange", Integer.toString(labyRange));
        properties.setProperty("voiceActivation", Boolean.toString(voiceActivation));
        properties.setProperty("muted", Boolean.toString(muted));
        properties.setProperty("bassBoost", Integer.toString(bassBoost));
        properties.setProperty("overdrive", Boolean.toString(overdrive));
        properties.setProperty("musicEncoding", Boolean.toString(musicEncoding));
        properties.setProperty("automaticGain", Boolean.toString(automaticGain));
        properties.setProperty("outputLimiter", Boolean.toString(outputLimiter));
        properties.setProperty("showStatusIcon", Boolean.toString(showStatusIcon));
        properties.setProperty("showNameTagIcons", Boolean.toString(showNameTagIcons));
        properties.setProperty("showTalkingPlayers", Boolean.toString(showTalkingPlayers));
        playerAudio.forEach((player, audio) ->
                properties.setProperty(PLAYER_PREFIX + player, audio.volume + "," + audio.muted));
        Path file = path(gameDir);
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "openaugi-voicechat", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temp)) {
                properties.store(output, "OpenAugi Voice Chat");
            }
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Path path(File gameDir) {
        return gameDir.toPath().resolve("config").resolve("openaugi-voicechat.properties");
    }

    private static int number(Properties properties, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(properties.getProperty(key, Integer.toString(fallback)))));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
