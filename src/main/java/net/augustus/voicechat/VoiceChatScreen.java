package net.augustus.voicechat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;

public final class VoiceChatScreen extends GuiScreen {
    private static final int BACKEND = 0;
    private static final int MICROPHONE = 1;
    private static final int SPEAKER = 2;
    private static final int ACTIVATION = 3;
    private static final int MUTE = 4;
    private static final int INPUT_TEST = 5;
    private static final int OUTPUT_TEST = 6;
    private static final int SAVE = 7;
    private static final int CANCEL = 8;
    private static final int EFFECTS = 9;
    private static final int OVERDRIVE = 10;
    private static final int ENCODER = 11;
    private static final int AUTO_GAIN = 12;
    private static final int LIMITER = 13;
    private static final int HUD = 14;
    private static final int NAME_TAG_ICONS = 15;
    private static final int TALKING_PLAYERS = 16;
    private static final int SECONDARY_TEXT = 0xBDCADA;
    private static final int ACTIVE_TEXT = 0x9DE6B6;

    private VoiceChatSettings draft;
    private VoiceChatPreview preview;
    private VoiceChatDevices.Device chosenMicrophone;
    private List<VoiceChatDevices.Device> speakers;
    private GuiButton backend;
    private GuiButton microphone;
    private GuiButton speaker;
    private GuiButton activation;
    private GuiButton mute;
    private GuiButton microphoneTest;
    private GuiButton overdrive;
    private GuiButton encoder;
    private GuiButton automaticGain;
    private GuiButton limiter;
    private GuiButton hud;
    private GuiButton nametags;
    private GuiButton talkingPlayers;
    private boolean effectsPage;
    private boolean rebuild;
    private VoiceSlider threshold;
    private VoiceSlider range;
    private int top;
    private int panelWidth;
    private String saveError;

    public VoiceChatScreen(GuiScreen parent) {
        super(parent);
    }

    @Override
    public void initGui() {
        if (draft == null) {
            draft = mc.getVoiceChatSettings().copy();
        }
        speakers = VoiceChatDevices.list(false);
        panelWidth = Math.min(width - 16, 320);
        top = Math.max(6, height / 2 - 103);
        int left = width / 2 - panelWidth / 2;
        int half = (panelWidth - 8) / 2;
        int right = left + half + 8;

        buttonList.clear();
        if (effectsPage) {
            initEffects(left, right, half);
        } else {
            initAudio(left, right, half);
        }
        microphoneTest = add(INPUT_TEST, left, top + 142, half, "Test microphone");
        add(OUTPUT_TEST, right, top + 142, half, "Test speaker");
        int third = (panelWidth - 12) / 3;
        add(CANCEL, left, top + 185, third, "Cancel");
        add(EFFECTS, left + third + 6, top + 185, third, effectsPage ? "Devices" : "Audio effects");
        add(SAVE, left + 2 * (third + 6), top + 185, third, "Save");
        updateLabels();
    }

    private void initAudio(int left, int right, int half) {
        backend = add(BACKEND, left, top + 27, panelWidth, "");
        microphone = add(MICROPHONE, left, top + 50, half, "");
        speaker = add(SPEAKER, right, top + 50, half, "");
        buttonList.add(new VoiceSlider(left, top + 73, half, "Mic gain", "%", 0, 200,
                draft.microphoneGain, value -> {
                    draft.microphoneGain = value;
                    refreshMicrophonePreview();
                }));
        buttonList.add(new VoiceSlider(right, top + 73, half, "Voice volume", "%", 0, 200,
                draft.speakerVolume, value -> draft.speakerVolume = value));
        activation = add(ACTIVATION, left, top + 96, half, "");
        mute = add(MUTE, right, top + 96, half, "");
        threshold = new VoiceSlider(left, top + 119, half, "Voice threshold", "%", 1, 80,
                draft.threshold, value -> draft.threshold = value);
        range = new VoiceSlider(right, top + 119, half, "LabyMod range", " blocks", 8, 96,
                draft.labyRange, value -> draft.labyRange = value);
        buttonList.add(threshold);
        buttonList.add(range);
    }

    private void initEffects(int left, int right, int half) {
        buttonList.add(new VoiceSlider(left, top + 27, panelWidth, "Bass boost", "", 0, 5,
                draft.bassBoost, value -> {
                    draft.bassBoost = value;
                    refreshMicrophonePreview();
                }));
        overdrive = add(OVERDRIVE, left, top + 50, half, "");
        encoder = add(ENCODER, right, top + 50, half, "");
        automaticGain = add(AUTO_GAIN, left, top + 73, half, "");
        limiter = add(LIMITER, right, top + 73, half, "");
        hud = add(HUD, left, top + 96, half, "");
        nametags = add(NAME_TAG_ICONS, right, top + 96, half, "");
        talkingPlayers = add(TALKING_PLAYERS, left, top + 119, panelWidth, "");
    }

    private GuiButton add(int id, int x, int y, int width, String label) {
        GuiButton button = new GuiButton(id, x, y, width, 20, label);
        buttonList.add(button);
        return button;
    }

    private void updateLabels() {
        if (effectsPage) {
            overdrive.displayString = draft.overdrive ? "Overdrive on" : "Overdrive off";
            encoder.displayString = draft.musicEncoding ? "Opus (Music)" : "Opus (Speech)";
            automaticGain.displayString = draft.automaticGain ? "Auto gain on" : "Auto gain off";
            limiter.displayString = draft.outputLimiter ? "Output limiter on" : "Output limiter off";
            hud.displayString = draft.showStatusIcon ? "Mic status on" : "Mic status off";
            nametags.displayString = draft.showNameTagIcons ? "Nametag icons on" : "Nametag icons off";
            talkingPlayers.displayString = draft.showTalkingPlayers ? "Speaking players list on" : "Speaking players list off";
        } else {
            backend.displayString = "Voice service (" + draft.backend.label + ")";
            microphone.displayString = fit("Mic (" + microphoneLabel() + ")", microphone.width);
            speaker.displayString = fit("Speaker (" + deviceLabel(speakers, draft.speaker) + ")", speaker.width);
            activation.displayString = draft.voiceActivation ? "Voice activation" : "Push to talk";
            mute.displayString = draft.muted ? "Microphone muted" : "Microphone on";
            threshold.enabled = draft.voiceActivation;
            range.enabled = draft.backend == VoiceChatSettings.Backend.LABY;
        }
        microphoneTest.displayString = preview != null && preview.isTestingMicrophone() ? "Stop microphone test" : "Test microphone";
    }

    @Override
    public void actionPerformed(GuiButton button) {
        if (!button.enabled || button instanceof VoiceSlider) {
            return;
        }
        switch (button.id) {
            case BACKEND:
                VoiceChatSettings.Backend[] options = VoiceChatSettings.Backend.values();
                draft.backend = options[(draft.backend.ordinal() + 1) % options.length];
                break;
            case MICROPHONE:
                mc.displayGuiScreen(new VoiceChatMicrophoneScreen(this, draft.microphone, choice -> {
                    chosenMicrophone = choice;
                    draft.microphone = choice.id;
                }));
                return;
            case EFFECTS:
                stopPreview();
                effectsPage = !effectsPage;
                rebuild = true;
                return;
            case OVERDRIVE:
                draft.overdrive = !draft.overdrive;
                refreshMicrophonePreview();
                break;
            case ENCODER:
                draft.musicEncoding = !draft.musicEncoding;
                break;
            case AUTO_GAIN:
                draft.automaticGain = !draft.automaticGain;
                refreshMicrophonePreview();
                break;
            case LIMITER:
                draft.outputLimiter = !draft.outputLimiter;
                break;
            case HUD:
                draft.showStatusIcon = !draft.showStatusIcon;
                break;
            case NAME_TAG_ICONS:
                draft.showNameTagIcons = !draft.showNameTagIcons;
                break;
            case TALKING_PLAYERS:
                draft.showTalkingPlayers = !draft.showTalkingPlayers;
                break;
            case SPEAKER:
                stopPreview();
                speakers = VoiceChatDevices.list(false);
                draft.speaker = nextDevice(speakers, draft.speaker);
                break;
            case ACTIVATION:
                draft.voiceActivation = !draft.voiceActivation;
                break;
            case MUTE:
                draft.muted = !draft.muted;
                break;
            case INPUT_TEST:
                boolean alreadyTesting = preview != null && preview.isTestingMicrophone();
                stopPreview();
                if (!alreadyTesting) {
                    preview = new VoiceChatPreview(true, draft);
                }
                break;
            case OUTPUT_TEST:
                stopPreview();
                preview = new VoiceChatPreview(false, draft);
                break;
            case SAVE:
                try {
                    mc.saveVoiceChatSettings(draft.copy());
                    mc.displayGuiScreen(parentScreen);
                } catch (IOException ex) {
                    saveError = "Could not save voice chat settings.";
                }
                break;
            case CANCEL:
                mc.displayGuiScreen(parentScreen);
                break;
            default:
                break;
        }
        updateLabels();
    }

    @Override
    public void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parentScreen);
            return;
        }
        super.keyTyped(character, key);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (rebuild) {
            rebuild = false;
            initGui();
        }
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, effectsPage ? "Voice Chat Audio Effects" : "OpenAugi Voice Chat",
                width / 2, top + 1, 0xFFFFFF);

        NetHandlerPlayClient connection = mc.getNetHandler();
        String status;
        if (draft.backend != mc.getVoiceChatSettings().backend) {
            status = "Save to apply the selected voice service";
        } else {
            status = connection == null ? "Join a multiplayer server" : connection.getVoiceChat().status();
        }
        drawCenteredString(fontRendererObj, status, width / 2, top + 14,
                status.endsWith(" connected") ? ACTIVE_TEXT : SECONDARY_TEXT);

        if (saveError != null) {
            drawCenteredString(fontRendererObj, saveError, width / 2, top + 169, 0xFFAAAA);
        } else if (preview != null && preview.error() != null) {
            drawCenteredString(fontRendererObj, preview.error(), width / 2, top + 169, 0xFFAAAA);
        } else if (preview != null && preview.isTestingMicrophone()) {
            int left = (width - panelWidth) / 2;
            int y = top + 169;
            drawCenteredString(fontRendererObj, "Input level", width / 2, y - 3, 0xFFFFFF);
            int barWidth = panelWidth / 3;
            drawRect(left, y, left + barWidth, y + 4, 0xFF304158);
            drawRect(left, y, left + barWidth * preview.peak() / 100, y + 4, 0xFF70CDA7);
        } else if (!draft.voiceActivation) {
            String key = GameSettings.getKeyDisplayString(mc.gameSettings.keyBindVoiceChat.getKeyCode());
            drawCenteredString(fontRendererObj, "Hold " + key + " to speak", width / 2, top + 169, SECONDARY_TEXT);
        }

        updateLabels();
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (!effectsPage && microphone.isMouseOver()) {
            drawHoveringText(Collections.singletonList(microphoneLabel()), mouseX, mouseY);
        } else if (!effectsPage && speaker.isMouseOver()) {
            drawHoveringText(Collections.singletonList(deviceLabel(speakers, draft.speaker)), mouseX, mouseY);
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void onGuiClosed() {
        stopPreview();
    }

    private void refreshMicrophonePreview() {
        if (preview != null) {
            preview.updateMicrophoneSettings(draft);
        }
    }

    private void stopPreview() {
        if (preview != null) {
            preview.close();
            preview = null;
        }
    }

    private String fit(String label, int width) {
        return fontRendererObj.getStringWidth(label) <= width - 8 ? label
                : fontRendererObj.trimStringToWidth(label, width - 18) + "...";
    }

    private String microphoneLabel() {
        if (chosenMicrophone != null && chosenMicrophone.id.equals(draft.microphone)) {
            return chosenMicrophone.label;
        }
        if (draft.microphone.isEmpty()) {
            return "System default";
        }
        if (draft.microphone.startsWith(PulseMicrophones.PREFIX)) {
            return draft.microphone.substring(PulseMicrophones.PREFIX.length());
        }
        return draft.microphone.split("\\|", 2)[0];
    }

    private static String deviceLabel(List<VoiceChatDevices.Device> devices, String id) {
        for (VoiceChatDevices.Device device : devices) {
            if (device.id.equals(id)) {
                return device.label;
            }
        }
        return "Unavailable (using system default)";
    }

    private static String nextDevice(List<VoiceChatDevices.Device> devices, String id) {
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).id.equals(id)) {
                return devices.get((i + 1) % devices.size()).id;
            }
        }
        return devices.get(0).id;
    }

    private static final class VoiceSlider extends GuiButton {
        private final String label;
        private final String suffix;
        private final int min;
        private final int max;
        private final IntConsumer onChange;
        private int value;
        private boolean dragging;

        VoiceSlider(int x, int y, int width, String label, String suffix, int min, int max, int value, IntConsumer onChange) {
            super(-1, x, y, width, 20, "");
            this.label = label;
            this.suffix = suffix;
            this.min = min;
            this.max = max;
            this.value = value;
            this.onChange = onChange;
            updateLabel();
        }

        @Override
        public boolean mousePressed(Minecraft minecraft, int x, int y) {
            dragging = super.mousePressed(minecraft, x, y);
            if (dragging) {
                setFromMouse(x);
            }
            return dragging;
        }

        @Override
        public void mouseDragged(Minecraft minecraft, int x, int y) {
            if (dragging && enabled) {
                setFromMouse(x);
            }
            int left = xPosition + 5;
            int right = xPosition + width - 5;
            int trackY = yPosition + height - 4;
            int marker = left + (right - left) * (value - min) / (max - min);
            drawRect(left, trackY, right, trackY + 1, 0xFF394759);
            drawRect(marker - 2, trackY - 1, marker + 2, trackY + 2, enabled ? 0xFFE0EEFF : 0xFF718093);
        }

        @Override
        public void mouseReleased(int x, int y) {
            dragging = false;
        }

        private void setFromMouse(int x) {
            float ratio = (x - xPosition - 5) / (float) (width - 10);
            value = min + Math.round((max - min) * Math.max(0, Math.min(1, ratio)));
            onChange.accept(value);
            updateLabel();
        }

        private void updateLabel() {
            displayString = label + " " + value + suffix;
        }
    }
}
