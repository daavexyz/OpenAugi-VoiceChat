package net.augustus.voicechat;

import java.awt.Color;
import java.io.IOException;
import net.augustus.modules.Categorys;
import net.augustus.modules.Module;
import net.augustus.settings.BooleanValue;
import net.augustus.settings.DoubleValue;
import net.augustus.settings.StringValue;
import net.minecraft.client.Minecraft;

/** Voice-chat controls rendered in Augustus' normal ClickGUI settings panel. */
public final class VoiceChatModule extends Module {
    public final StringValue backend;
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

    public VoiceChatModule() {
        super("VoiceChat", "Voice Chat", new Color(129, 232, 166), Categorys.MISC);
        // Settings are available regardless of toggle state; bypass Module.toggle's
        // startup sort because ModuleManager is still being constructed here.
        this.alwaysEnabled = true;
        setShowInArrayList(false);
        setDescription("Voice Chat controls. Use the Voice Chat button in this ClickGUI for microphone and speaker selection.");
        backend = (StringValue) new StringValue(this, "Voice service", backendName(Minecraft.getMinecraft().getVoiceChatSettings().backend), new String[]{"LabyMod", "Simple Voice Chat", "Off"})
                .withChangeListener(() -> change(s -> s.backend = backendValue()));
        microphoneGain = decimal("Mic gain", 0, 200, s -> s.microphoneGain, (s, v) -> s.microphoneGain = v);
        speakerVolume = decimal("Voice volume", 0, 200, s -> s.speakerVolume, (s, v) -> s.speakerVolume = v);
        threshold = decimal("Voice threshold", 1, 80, s -> s.threshold, (s, v) -> s.threshold = v);
        range = decimal("LabyMod range", 8, 96, s -> s.labyRange, (s, v) -> s.labyRange = v);
        bassBoost = decimal("Bass boost", 0, 5, s -> s.bassBoost, (s, v) -> s.bassBoost = v);
        voiceActivation = bool("Voice activation", s -> s.voiceActivation, (s, v) -> s.voiceActivation = v);
        muted = bool("Microphone muted", s -> s.muted, (s, v) -> s.muted = v);
        overdrive = bool("Overdrive", s -> s.overdrive, (s, v) -> s.overdrive = v);
        musicEncoding = bool("Opus music encoding", s -> s.musicEncoding, (s, v) -> s.musicEncoding = v);
        automaticGain = bool("Automatic gain", s -> s.automaticGain, (s, v) -> s.automaticGain = v);
        outputLimiter = bool("Output limiter", s -> s.outputLimiter, (s, v) -> s.outputLimiter = v);
        statusIcon = bool("Mic status HUD", s -> s.showStatusIcon, (s, v) -> s.showStatusIcon = v);
        nameTagIcons = bool("Player voice icons", s -> s.showNameTagIcons, (s, v) -> s.showNameTagIcons = v);
        talkingPlayers = bool("Speaking player list", s -> s.showTalkingPlayers, (s, v) -> s.showTalkingPlayers = v);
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

    private void change(java.util.function.Consumer<VoiceChatSettings> edit) {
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
