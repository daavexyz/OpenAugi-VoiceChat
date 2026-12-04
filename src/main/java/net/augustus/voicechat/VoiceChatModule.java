package net.augustus.voicechat;

import java.awt.Color;
import java.io.IOException;
import net.augustus.modules.Categorys;
import net.augustus.modules.Module;
import net.augustus.settings.BooleanValue;
import net.augustus.settings.ColorSetting;
import net.augustus.settings.DoubleValue;
import net.augustus.settings.SettingGroup;
import net.augustus.settings.StringValue;
import net.minecraft.client.Minecraft;

/** Voice-chat controls rendered in Augustus' normal ClickGUI settings panel. */
public final class VoiceChatModule extends Module {
    public final StringValue backend;
    public final StringValue fxMode;
    public final DoubleValue microphoneGain;
    public final DoubleValue speakerVolume;
    public final DoubleValue threshold;
    public final DoubleValue range;
    public final DoubleValue bassBoost;
    public final BooleanValue voiceActivation;
    public final BooleanValue muted;
    public final BooleanValue overdrive;
    public final BooleanValue musicEncoding;
    public final BooleanValue automaticGain;
    public final BooleanValue outputLimiter;
    public final BooleanValue statusIcon;
    public final BooleanValue nameTagIcons;
    public final BooleanValue talkingPlayers;
    public final SettingGroup hudGroup;
    public final StringValue hudStyle;
    public final DoubleValue hudX;
    public final DoubleValue hudY;
    public final DoubleValue hudScale;
    public final DoubleValue hudRadius;
    public final BooleanValue useCustomFont;
    public final BooleanValue showSpeakingWave;
    public final DoubleValue nameTagIconScale;
    public final BooleanValue nameTagBackground;
    public final ColorSetting hudBackgroundColor;
    public final ColorSetting activeColor;
    public final ColorSetting readyColor;
    public final ColorSetting mutedColor;
    private boolean syncing;
    private boolean configLoaded;

    public VoiceChatModule() {
        super("VoiceChat", "Voice Chat", new Color(129, 232, 166), Categorys.MISC);
        // Settings are available regardless of toggle state; bypass Module.toggle's
        // startup sort because ModuleManager is still being constructed here.
        this.alwaysEnabled = true;
        setShowInArrayList(false);
        setDescription("Voice Chat controls. Use the Voice Chat button in this ClickGUI for microphone and speaker selection.");
        backend = (StringValue) new StringValue(this, "Voice service", backendName(Minecraft.getMinecraft().getVoiceChatSettings().backend), new String[]{"LabyMod", "Simple Voice Chat", "Off"})
                .withChangeListener(() -> change(s -> s.backend = backendValue()));
        fxMode = (StringValue) new StringValue(this, "FX mode", fxModeName(Minecraft.getMinecraft().getVoiceChatSettings().fxMode),
                new String[]{"Normal", "Earrape", "Bass Boost", "Radio", "Robot", "Bitcrush"})
                .withChangeListener(() -> change(s -> s.fxMode = fxModeValue()));
        microphoneGain = decimal("Mic gain", 0, 400, s -> s.microphoneGain, (s, v) -> s.microphoneGain = v);
        speakerVolume = decimal("Voice volume", 0, 200, s -> s.speakerVolume, (s, v) -> s.speakerVolume = v);
        threshold = decimal("Voice threshold", 1, 80, s -> s.threshold, (s, v) -> s.threshold = v);
        range = decimal("LabyMod range", 8, 96, s -> s.labyRange, (s, v) -> s.labyRange = v);
        bassBoost = decimal("Bass boost", 0, 10, s -> s.bassBoost, (s, v) -> s.bassBoost = v);
        voiceActivation = bool("Voice activation", s -> s.voiceActivation, (s, v) -> s.voiceActivation = v);
        muted = bool("Microphone muted", s -> s.muted, (s, v) -> s.muted = v);
        overdrive = bool("Overdrive", s -> s.overdrive, (s, v) -> s.overdrive = v);
        musicEncoding = bool("Opus music encoding", s -> s.musicEncoding, (s, v) -> s.musicEncoding = v);
        automaticGain = bool("Automatic gain", s -> s.automaticGain, (s, v) -> s.automaticGain = v);
        outputLimiter = bool("Output limiter", s -> s.outputLimiter, (s, v) -> s.outputLimiter = v);
        statusIcon = bool("Mic status HUD", s -> s.showStatusIcon, (s, v) -> s.showStatusIcon = v);
        nameTagIcons = bool("Player voice icons", s -> s.showNameTagIcons, (s, v) -> s.showNameTagIcons = v);
        talkingPlayers = bool("Speaking player list", s -> s.showTalkingPlayers, (s, v) -> s.showTalkingPlayers = v);

        hudGroup = new SettingGroup(this, "HUD & Icons");
        hudStyle = new StringValue(this, "HUD style", "Modern", new String[]{"Modern", "Pill", "Minimal", "Classic"}, hudGroup);
        hudX = new DoubleValue(this, "HUD X", 8, 0, 1000, 0, hudGroup);
        hudY = new DoubleValue(this, "HUD Y", 8, 0, 600, 0, hudGroup);
        hudScale = new DoubleValue(this, "HUD scale", 1.0, 0.5, 2.0, 2, hudGroup);
        hudRadius = new DoubleValue(this, "Corner radius", 5.0, 0.0, 10.0, 1, hudGroup);
        useCustomFont = new BooleanValue(this, "Custom font", true, hudGroup);
        showSpeakingWave = new BooleanValue(this, "Speaking wave", true, hudGroup);
        nameTagIconScale = new DoubleValue(this, "Nametag icon scale", 1.0, 0.5, 2.0, 2, hudGroup);
        nameTagBackground = new BooleanValue(this, "Nametag background", true, hudGroup);
        hudBackgroundColor = new ColorSetting(this, "Background color", new Color(14, 18, 26, 200), hudGroup);
        activeColor = new ColorSetting(this, "Speaking color", new Color(129, 232, 166, 255), hudGroup);
        readyColor = new ColorSetting(this, "Ready color", new Color(224, 238, 255, 255), hudGroup);
        mutedColor = new ColorSetting(this, "Muted color", new Color(255, 110, 100, 255), hudGroup);
        setToggled(true);
    }

    private interface ReadInt { int get(VoiceChatSettings s); }
    private interface WriteInt { void set(VoiceChatSettings s, int value); }
    private interface ReadBoolean { boolean get(VoiceChatSettings s); }
    private interface WriteBoolean { void set(VoiceChatSettings s, boolean value); }

    private DoubleValue decimal(String name, int min, int max, ReadInt read, WriteInt write) {
        return (DoubleValue) new DoubleValue(this, name, read.get(Minecraft.getMinecraft().getVoiceChatSettings()), min, max, 0)
                .withChangeListener(() -> change(s -> write.set(s, (int) Math.round(valueFor(name)))));
    }

    private double valueFor(String name) {
        for (Object setting : getSettings()) {
            if (setting instanceof DoubleValue && ((DoubleValue) setting).getName().equals(name)) {
                return ((DoubleValue) setting).getValue();
            }
        }
        return 0;
    }

    private BooleanValue bool(String name, ReadBoolean read, WriteBoolean write) {
        return (BooleanValue) new BooleanValue(this, name, read.get(Minecraft.getMinecraft().getVoiceChatSettings()))
                .withChangeListener(() -> change(s -> write.set(s, booleanFor(name))));
    }

    private boolean booleanFor(String name) {
        for (Object setting : getSettings()) {
            if (setting instanceof BooleanValue && ((BooleanValue) setting).getName().equals(name)) {
                return ((BooleanValue) setting).getValue();
            }
        }
        return false;
    }

    private VoiceChatSettings.Backend backendValue() {
        String value = backend.getSelectedValue();
        return "Simple Voice Chat".equals(value) ? VoiceChatSettings.Backend.SVC
                : "Off".equals(value) ? VoiceChatSettings.Backend.OFF : VoiceChatSettings.Backend.LABY;
    }

    private static String backendName(VoiceChatSettings.Backend value) {
        return value == VoiceChatSettings.Backend.SVC ? "Simple Voice Chat"
                : value == VoiceChatSettings.Backend.OFF ? "Off" : "LabyMod";
    }

    private VoiceChatSettings.FxMode fxModeValue() {
        String value = fxMode.getSelectedValue();
        for (VoiceChatSettings.FxMode mode : VoiceChatSettings.FxMode.values()) {
            if (mode.label.equals(value)) {
                return mode;
            }
        }
        return VoiceChatSettings.FxMode.NORMAL;
    }

    private static String fxModeName(VoiceChatSettings.FxMode value) {
        return value != null ? value.label : VoiceChatSettings.FxMode.NORMAL.label;
    }

    public void finishConfigLoad(VoiceChatSettings settings) {
        syncFrom(settings);
        configLoaded = true;
    }

    public void syncFrom(VoiceChatSettings s) {
        if (s == null || syncing) {
            return;
        }
        syncing = true;
        try {
            backend.setSelectedValue(backendName(s.backend));
            fxMode.setSelectedValue(fxModeName(s.fxMode));
            microphoneGain.setValue(s.microphoneGain);
            speakerVolume.setValue(s.speakerVolume);
            threshold.setValue(s.threshold);
            range.setValue(s.labyRange);
            bassBoost.setValue(s.bassBoost);
            voiceActivation.setValue(s.voiceActivation);
            muted.setValue(s.muted);
            overdrive.setValue(s.overdrive);
            musicEncoding.setValue(s.musicEncoding);
            automaticGain.setValue(s.automaticGain);
            outputLimiter.setValue(s.outputLimiter);
            statusIcon.setValue(s.showStatusIcon);
            nameTagIcons.setValue(s.showNameTagIcons);
            talkingPlayers.setValue(s.showTalkingPlayers);
        } finally {
            syncing = false;
        }
    }

    private void change(java.util.function.Consumer<VoiceChatSettings> edit) {
        if (!configLoaded || syncing) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        VoiceChatSettings changed = minecraft.getVoiceChatSettings().copy();
        edit.accept(changed);
        try {
            minecraft.saveVoiceChatSettings(changed);
        } catch (IOException ex) {
            System.err.println("Could not save OpenAugi voice-chat settings: " + ex.getMessage());
        }
    }

    @Override public void onEnable() { }
    @Override public void onDisable() { }
    @Override public void updateEventSubscriptions() { }
}
