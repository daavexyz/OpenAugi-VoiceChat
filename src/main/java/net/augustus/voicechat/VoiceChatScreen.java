package net.augustus.voicechat;

import com.mojang.authlib.GameProfile;
import net.augustus.render.RenderUtil;
import net.augustus.ui.theme.LiquidGlass;
import net.augustus.ui.theme.UiTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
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
    private static final int AUDIO_TAB = 9;
    private static final int OVERDRIVE = 10;
    private static final int ENCODER = 11;
    private static final int AUTO_GAIN = 12;
    private static final int LIMITER = 13;
    private static final int HUD = 14;
    private static final int NAME_TAG_ICONS = 15;
    private static final int TALKING_PLAYERS = 16;
    private static final int EFFECTS_TAB = 17;
    private static final int DISPLAY_TAB = 18;
    private static final int FX_MODE = 19;
    private static final int RECONNECT = 20;
    private static final int PLAYERS_TAB = 21;
    private static final int PREVIOUS_PLAYERS = 22;
    private static final int NEXT_PLAYERS = 23;
    private static final int PLAYER_MUTE_BASE = 24;
    private static final int PLAYERS_PER_PAGE = 4;
    private static final int PLAYER_SEARCH_TOP = 62;
    private static final int PLAYER_ROWS_TOP = 84;
    private static final int PLAYER_ROW_STEP = 22;
    private static final int PLAYER_HEAD_SIZE = 16;
    private static final int PLAYER_HEAD_COLUMN = 22;
    private static final int PLAYER_ACTION_WIDTH = 72;
    private static final int PLAYER_SEARCH_PADDING = 6;
    private static final int PANEL_HEIGHT = 218;
    static final int TEXT = 0xFFE9EFF7;
    static final int SECONDARY_TEXT = 0xFFADBCCE;
    private static final int ACTIVE_TEXT = 0xFF9DE6B6;
    private static final int ALERT_TEXT = 0xFFFFAAAA;
    private static final int PANEL = 0xF5121B27;
    private static final int CONTROL = 0xFF202C3A;
    private static final int HOVER = 0xFF2C3D4E;
    private static final int BORDER = 0xFF3B4D61;
    private static final int SELECTED = 0xFF263F3B;

    private VoiceChatSettings draft;
    private VoiceChatPreview preview;
    private VoiceChatDevices.Device chosenMicrophone;
    private List<VoiceChatDevices.Device> speakers;
    private GuiButton backend;
    private GuiButton reconnect;
    private GuiButton microphone;
    private GuiButton speaker;
    private GuiButton activation;
    private Control mute;
    private Control microphoneTest;
    private Control overdrive;
    private GuiButton fxMode;
    private GuiButton encoder;
    private Control automaticGain;
    private Control limiter;
    private Control hud;
    private Control nametags;
    private Control talkingPlayers;
    private GuiTextField playerSearch;
    private List<Map.Entry<UUID, String>> players = Collections.emptyList();
    private int playerPage;
    private int playerRefreshTicks;
    private int tab = AUDIO_TAB;
    private boolean rebuild;
    private boolean cancelled;
    private VoiceChatSettings initialSettings;
    private VoiceSlider threshold;
    private VoiceSlider range;
    private int panelX;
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
        panelWidth = Math.min(width - 16, 352);
        panelX = (width - panelWidth) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int left = panelX + 10;
        int innerWidth = panelWidth - 20;
        int half = (innerWidth - 6) / 2;
        int right = left + half + 6;

        buttonList.clear();
        backend = add(BACKEND, left + innerWidth - 118, top + 10, 118, "");
        int tabWidth = (innerWidth - 18) / 4;
        add(AUDIO_TAB, left, top + 34, tabWidth, "Audio").selected = tab == AUDIO_TAB;
        add(EFFECTS_TAB, left + tabWidth + 6, top + 34, tabWidth, "Effects").selected = tab == EFFECTS_TAB;
        add(DISPLAY_TAB, left + 2 * (tabWidth + 6), top + 34, tabWidth, "Display").selected = tab == DISPLAY_TAB;
        add(PLAYERS_TAB, left + 3 * (tabWidth + 6), top + 34, innerWidth - 3 * (tabWidth + 6), "Players").selected = tab == PLAYERS_TAB;
        if (tab == AUDIO_TAB) {
            initAudio(left, right, half);
        } else if (tab == EFFECTS_TAB) {
            initEffects(left, right, half, innerWidth);
        } else if (tab == DISPLAY_TAB) {
            initDisplay(left, right, half, innerWidth);
        } else {
            initPlayers(left, innerWidth);
        }
        int rightEdge = left + innerWidth;
        reconnect = add(RECONNECT, left, top + 190, 86, "Reconnect");
        reconnect.visible = false;
        add(CANCEL, rightEdge - 144, top + 190, 68, "Cancel");
        add(SAVE, rightEdge - 70, top + 190, 70, "Save").primary = true;
        updateLabels();
    }

    private void initAudio(int left, int right, int half) {
        speakers = VoiceChatDevices.list(false);
        microphone = add(MICROPHONE, left, top + 62, half, "");
        speaker = add(SPEAKER, right, top + 62, half, "");
        buttonList.add(new VoiceSlider(left, top + 84, half, "Mic gain", "%", 0, 400,
                draft.microphoneGain, value -> {
                    draft.microphoneGain = value;
                    refreshMicrophonePreview();
                    autosave();
                }));
        buttonList.add(new VoiceSlider(right, top + 84, half, "Voice volume", "%", 0, 200,
                draft.speakerVolume, value -> {
                    draft.speakerVolume = value;
                    autosave();
                }));
        microphoneTest = add(INPUT_TEST, left, top + 106, half, "Test microphone");
        add(OUTPUT_TEST, right, top + 106, half, "Test speaker");
        activation = add(ACTIVATION, left, top + 128, half, "");
        mute = add(MUTE, right, top + 128, half, "");
        threshold = new VoiceSlider(left, top + 150, half, "Threshold", "%", 1, 80,
                draft.threshold, value -> {
                    draft.threshold = value;
                    autosave();
                });
        range = new VoiceSlider(right, top + 150, half, "LabyMod range", " blocks", 8, 96,
                draft.labyRange, value -> {
                    draft.labyRange = value;
                    autosave();
                });
        buttonList.add(threshold);
        buttonList.add(range);
    }

    private void initEffects(int left, int right, int half, int innerWidth) {
        buttonList.add(new VoiceSlider(left, top + 62, innerWidth, "Bass boost", "", 0, 10,
                draft.bassBoost, value -> {
                    draft.bassBoost = value;
                    refreshMicrophonePreview();
                    autosave();
                }));
        overdrive = add(OVERDRIVE, left, top + 84, half, "");
        encoder = add(ENCODER, right, top + 84, half, "");
        automaticGain = add(AUTO_GAIN, left, top + 106, half, "");
        limiter = add(LIMITER, right, top + 106, half, "");
        fxMode = add(FX_MODE, left, top + 128, innerWidth, "");
    }

    private void initDisplay(int left, int right, int half, int innerWidth) {
        hud = add(HUD, left, top + 62, half, "");
        nametags = add(NAME_TAG_ICONS, right, top + 62, half, "");
        talkingPlayers = add(TALKING_PLAYERS, left, top + 84, innerWidth, "");
    }

    private void initPlayers(int left, int innerWidth) {
        NO_TOGGLE_SCREENS.add(this);
        int searchWidth = innerWidth - PLAYER_ACTION_WIDTH - 6 - 2 * PLAYER_SEARCH_PADDING;
        if (playerSearch == null || playerSearch.getWidth() != searchWidth) {
            GuiTextField previous = playerSearch;
            playerSearch = new GuiTextField(0, fontRendererObj, 0, 0, searchWidth, 9);
            playerSearch.setEnableBackgroundDrawing(false);
            playerSearch.setTextColor(TEXT);
            if (previous != null) {
                playerSearch.setText(previous.getText());
                playerSearch.setCursorPosition(previous.getCursorPosition());
                playerSearch.setSelectionPos(previous.getSelectionEnd());
                playerSearch.setFocused(previous.isFocused());
            }
        }
        playerSearch.xPosition = left + PLAYER_SEARCH_PADDING;
        playerSearch.yPosition = top + PLAYER_SEARCH_TOP + 5;
        players = collectPlayers();
        playerPage = Math.min(playerPage, playerPageCount() - 1);
        int first = playerPage * PLAYERS_PER_PAGE;
        int sliderX = left + PLAYER_HEAD_COLUMN;
        int muteX = left + innerWidth - PLAYER_ACTION_WIDTH;
        int sliderWidth = muteX - sliderX - 6;
        for (int i = first; i < Math.min(first + PLAYERS_PER_PAGE, players.size()); i++) {
            Map.Entry<UUID, String> player = players.get(i);
            UUID id = player.getKey();
            VoiceChatSettings.PlayerAudio audio = draft.playerAudio(id);
            int y = top + PLAYER_ROWS_TOP + (i - first) * PLAYER_ROW_STEP;
            buttonList.add(new VoiceSlider(sliderX, y, sliderWidth, player.getValue(), "%", 0,
                    VoiceChatSettings.MAX_PLAYER_VOLUME, audio.volume, value -> {
                        draft.setPlayerAudio(id, value, draft.playerAudio(id).muted);
                        autosave();
                    }));
            Control muteButton = add(PLAYER_MUTE_BASE + i - first, muteX, y, PLAYER_ACTION_WIDTH, "");
            setPlayerMuteLabel(muteButton, audio.muted);
        }
        if (playerPageCount() > 1) {
            add(PREVIOUS_PLAYERS, muteX, top + PLAYER_SEARCH_TOP, 18, "<").enabled = playerPage > 0;
            add(NEXT_PLAYERS, left + innerWidth - 18, top + PLAYER_SEARCH_TOP, 18, ">").enabled = playerPage + 1 < playerPageCount();
        }
    }

    private List<Map.Entry<UUID, String>> collectPlayers() {
        NetHandlerPlayClient connection = mc.getNetHandler();
        if (connection == null || mc.thePlayer == null || mc.theWorld == null) {
            return Collections.emptyList();
        }
        Map<UUID, String> names = new HashMap<>();
        for (Object entry : connection.getPlayerInfoMap()) {
            GameProfile profile = ((NetworkPlayerInfo) entry).getGameProfile();
            if (profile.getId() != null && profile.getName() != null && !profile.getName().isEmpty()) {
                names.put(profile.getId(), profile.getName());
            }
        }
        for (Object entry : mc.theWorld.playerEntities) {
            EntityPlayer player = (EntityPlayer) entry;
            names.putIfAbsent(player.getUniqueID(), player.getName());
        }
        names.remove(mc.thePlayer.getUniqueID());
        return matchingPlayers(names, playerSearch.getText());
    }

    private static List<Map.Entry<UUID, String>> matchingPlayers(Map<UUID, String> names, String search) {
        String query = search.trim().toLowerCase(Locale.ROOT);
        List<Map.Entry<UUID, String>> roster = new ArrayList<>();
        for (Map.Entry<UUID, String> player : names.entrySet()) {
            if (player.getValue().toLowerCase(Locale.ROOT).contains(query)) {
                roster.add(player);
            }
        }
        roster.sort(Comparator.comparing((Map.Entry<UUID, String> player) -> player.getValue(),
                String.CASE_INSENSITIVE_ORDER).thenComparing(Map.Entry::getKey));
        return roster;
    }

    private int playerPageCount() {
        return Math.max(1, (players.size() + PLAYERS_PER_PAGE - 1) / PLAYERS_PER_PAGE);
    }

    private void changePlayerPage(int direction) {
        int next = Math.max(0, Math.min(playerPageCount() - 1, playerPage + direction));
        if (next != playerPage) {
            playerPage = next;
            rebuild = true;
        }
    }

    private boolean isDraggingSlider() {
        for (Object button : buttonList) {
            if (button instanceof VoiceSlider && ((VoiceSlider) button).dragging) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (tab == PLAYERS_TAB && playerSearch != null) {
            playerSearch.updateCursorCounter();
            if (++playerRefreshTicks >= 20 && !isDraggingSlider()) {
                playerRefreshTicks = 0;
                rebuild |= !players.equals(collectPlayers());
            }
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (tab == PLAYERS_TAB && wheel != 0 && !isDraggingSlider()) {
            changePlayerPage(wheel > 0 ? -1 : 1);
        }
    }

    private Control add(int id, int x, int y, int width, String label) {
        Control button = new Control(id, x, y, width, label);
        buttonList.add(button);
        return button;
    }

    private void updateLabels() {
        backend.displayString = draft.backend.label + " >";
        if (tab == EFFECTS_TAB) {
            setToggle(overdrive, "Overdrive", draft.overdrive);
            encoder.displayString = draft.musicEncoding ? "Opus: Music" : "Opus: Speech";
            setToggle(automaticGain, "Auto gain", draft.automaticGain);
            setToggle(limiter, "Output limiter", draft.outputLimiter);
            fxMode.displayString = "FX mode: " + draft.fxMode.label + " >";
        } else if (tab == DISPLAY_TAB) {
            setToggle(hud, "Mic status HUD", draft.showStatusIcon);
            setToggle(nametags, "Nametag icons", draft.showNameTagIcons);
            setToggle(talkingPlayers, "Speaking players list", draft.showTalkingPlayers);
        } else if (tab == AUDIO_TAB) {
            microphone.displayString = "Mic: " + microphoneLabel() + " >";
            speaker.displayString = "Output: " + deviceLabel(speakers, draft.speaker) + " >";
            activation.displayString = draft.voiceActivation ? "Voice activation" : "Push to talk";
            setToggle(mute, "Mute mic", draft.muted);
            threshold.enabled = draft.voiceActivation;
            range.enabled = draft.backend == VoiceChatSettings.Backend.LABY;
            boolean testingMic = preview != null && preview.isTestingMicrophone();
            microphoneTest.selected = testingMic;
            microphoneTest.displayString = testingMic ? "Stop microphone test" : "Test microphone";
        }
    }

    private static void setToggle(Control button, String label, boolean on) {
        button.selected = on;
        button.displayString = label + (on ? ": On" : ": Off");
    }

    private static void setPlayerMuteLabel(Control button, boolean muted) {
        button.selected = muted;
        button.displayString = muted ? "Unmute" : "Mute";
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
                    autosave();
                }));
                return;
            case AUDIO_TAB:
            case EFFECTS_TAB:
            case DISPLAY_TAB:
            case PLAYERS_TAB:
                if (tab != button.id) {
                    stopPreview();
                    if (tab == PLAYERS_TAB && playerSearch != null) {
                        playerSearch.setFocused(false);
                        NO_TOGGLE_SCREENS.remove(this);
                    }
                    if (tab == PLAYERS_TAB || button.id == PLAYERS_TAB) {
                        Keyboard.enableRepeatEvents(button.id == PLAYERS_TAB);
                    }
                    tab = button.id;
                    rebuild = true;
                }
                return;
            case PREVIOUS_PLAYERS:
            case NEXT_PLAYERS:
                changePlayerPage(button.id == PREVIOUS_PLAYERS ? -1 : 1);
                return;
            case OVERDRIVE:
                draft.overdrive = !draft.overdrive;
                refreshMicrophonePreview();
                break;
            case FX_MODE:
                VoiceChatSettings.FxMode[] modes = VoiceChatSettings.FxMode.values();
                draft.fxMode = modes[(draft.fxMode.ordinal() + 1) % modes.length];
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
            case RECONNECT:
                NetHandlerPlayClient connection = mc.getNetHandler();
                if (connection != null && draft.backend == mc.getVoiceChatSettings().backend) {
                    connection.getVoiceChat().reconnect(mc);
                }
                break;
            case SAVE:
                autosave();
                if (saveError == null) {
                    mc.displayGuiScreen(parentScreen);
                }
                break;
            case CANCEL:
                cancelled = true;
                if (initialSettings != null) {
                    try {
                        mc.saveVoiceChatSettings(initialSettings.copy());
                    } catch (IOException ignored) {
                    }
                }
                mc.displayGuiScreen(parentScreen);
                break;
            default:
                if (button.id >= PLAYER_MUTE_BASE && button.id < PLAYER_MUTE_BASE + PLAYERS_PER_PAGE && !rebuild) {
                    UUID player = players.get(playerPage * PLAYERS_PER_PAGE + button.id - PLAYER_MUTE_BASE).getKey();
                    VoiceChatSettings.PlayerAudio audio = draft.playerAudio(player);
                    draft.setPlayerAudio(player, audio.volume, !audio.muted);
                    setPlayerMuteLabel((Control) button, !audio.muted);
                }
                break;
        }
        if (button.id != CANCEL && button.id != SAVE && button.id != INPUT_TEST && button.id != OUTPUT_TEST) {
            autosave();
        }
        updateLabels();
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (rebuild) {
            return;
        }
        if (tab == PLAYERS_TAB && playerSearch != null && mouseButton == 0) {
            int searchLeft = playerSearch.xPosition - PLAYER_SEARCH_PADDING;
            int searchRight = playerSearch.xPosition + playerSearch.getWidth() + PLAYER_SEARCH_PADDING;
            int searchTop = top + PLAYER_SEARCH_TOP;
            if (mouseX >= searchLeft && mouseX < searchRight && mouseY >= searchTop && mouseY < searchTop + 18) {
                int textX = Math.max(playerSearch.xPosition,
                        Math.min(mouseX, playerSearch.xPosition + playerSearch.getWidth() - 1));
                playerSearch.mouseClicked(textX, playerSearch.yPosition, mouseButton);
                return;
            }
            playerSearch.setFocused(false);
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parentScreen);
            return;
        }
        if (tab == PLAYERS_TAB && playerSearch != null) {
            String previous = playerSearch.getText();
            if (playerSearch.textboxKeyTyped(character, key)) {
                if (!previous.equals(playerSearch.getText())) {
                    playerPage = 0;
                    rebuild = true;
                }
                return;
            }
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
        drawPanel(mc, panelX, top, panelWidth, PANEL_HEIGHT);
        int left = panelX + 10;
        int right = panelX + panelWidth - 10;
        drawString(fontRendererObj, "Voice Chat", left + 16, top + 10, TEXT);

        NetHandlerPlayClient connection = mc.getNetHandler();
        LegacyVoiceChat voiceChat = connection == null ? null : connection.getVoiceChat();
        boolean pendingBackend = draft.backend != mc.getVoiceChatSettings().backend;
        LabyVoiceSession.Mute labyMute = voiceChat == null || pendingBackend ? null : voiceChat.selfMute();
        String audioError = voiceChat == null || pendingBackend ? null : voiceChat.audioError();
        boolean connected = !pendingBackend && voiceChat != null && voiceChat.isConnected();
        reconnect.visible = !pendingBackend && voiceChat != null && voiceChat.canReconnect();
        String status = pendingBackend ? "Could not apply voice service"
                : labyMute != null ? "Muted by LabyMod"
                : draft.backend == VoiceChatSettings.Backend.OFF ? "Voice chat off"
                : audioError != null ? audioError
                : voiceChat == null ? "Join a multiplayer server" : voiceChat.status();
        int statusColor = labyMute != null || audioError != null || reconnect.visible ? ALERT_TEXT
                : connected ? ACTIVE_TEXT : SECONDARY_TEXT;
        VoiceChatHud.drawMicrophone(left, top + 10, statusColor,
                labyMute != null || draft.backend == VoiceChatSettings.Backend.OFF, false);
        int statusWidth = panelWidth - 166;
        drawString(fontRendererObj, fit(fontRendererObj, status, statusWidth), left + 16, top + 21, statusColor);
        int divider = UiTheme.isModern() ? LiquidGlass.DIVIDER : BORDER;
        drawRect(left, top + 56, right, top + 57, divider);
        drawRect(left, top + 184, right, top + 185, divider);

        if (tab == DISPLAY_TAB) {
            drawNametagPreview(left, right);
        } else if (tab == PLAYERS_TAB) {
            drawPlayers(left, right, connection);
        }
        if (saveError != null) {
            drawMessage(saveError, 0xFFFFAAAA);
        } else if (preview != null && preview.error() != null) {
            drawMessage(preview.error(), 0xFFFFAAAA);
        } else if (preview != null && preview.isTestingMicrophone()) {
            int y = top + 175;
            drawString(fontRendererObj, "Input level", left, y - 2, SECONDARY_TEXT);
            int meterX = left + fontRendererObj.getStringWidth("Input level") + 8;
            drawRect(meterX, y, right, y + 4, BORDER);
            drawRect(meterX, y, meterX + (right - meterX) * preview.peak() / 100, y + 4, ACTIVE_TEXT);
        } else if (labyMute != null) {
            drawMessage(labyMute.detail(System.currentTimeMillis()), ALERT_TEXT);
        } else if (tab == AUDIO_TAB && !draft.voiceActivation) {
            int keyCode = mc.gameSettings.keyBindVoiceChat.getKeyCode();
            String hint = keyCode == 0 ? "Set a push-to-talk key in Controls" : "Hold " + GameSettings.getKeyDisplayString(keyCode) + " to speak";
            drawMessage(hint, SECONDARY_TEXT);
        }

        updateLabels();
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (labyMute != null && mouseX >= left && mouseX < left + 16 + statusWidth && mouseY >= top + 9 && mouseY < top + 31) {
            String detail = labyMute.detail(System.currentTimeMillis());
            drawHoveringText(fontRendererObj.listFormattedStringToWidth(detail, Math.max(120, panelWidth - 40)), mouseX, mouseY);
        } else if (tab == AUDIO_TAB && microphone.isMouseOver()) {
            drawHoveringText(Collections.singletonList(microphoneLabel()), mouseX, mouseY);
        } else if (tab == AUDIO_TAB && speaker.isMouseOver()) {
            drawHoveringText(Collections.singletonList(deviceLabel(speakers, draft.speaker)), mouseX, mouseY);
        } else if (fontRendererObj.getStringWidth(status) > statusWidth && mouseX >= left + 16
                && mouseX < left + 16 + statusWidth && mouseY >= top + 20 && mouseY < top + 30) {
            drawHoveringText(Collections.singletonList(status), mouseX, mouseY);
        }
    }

    private void drawPlayers(int left, int right, NetHandlerPlayClient connection) {
        int searchTop = top + PLAYER_SEARCH_TOP;
        int searchRight = playerSearch.xPosition + playerSearch.getWidth() + PLAYER_SEARCH_PADDING;
        int outline = playerSearch.isFocused() ? ACTIVE_TEXT : BORDER;
        if (UiTheme.isModern()) {
            LiquidGlass.control(left, searchTop, searchRight, searchTop + 18, 7,
                    playerSearch.isFocused() ? LiquidGlass.SELECTED : LiquidGlass.CONTROL);
        } else {
            RenderUtil.drawRoundedRect(left, searchTop, searchRight, searchTop + 18, 3, 9, outline);
            RenderUtil.drawRoundedRect(left + 1, searchTop + 1, searchRight - 1, searchTop + 17, 2, 9, CONTROL);
        }
        if (playerSearch.getText().isEmpty() && !playerSearch.isFocused()) {
            drawString(fontRendererObj, "Search players", playerSearch.xPosition, playerSearch.yPosition, SECONDARY_TEXT);
        }
        playerSearch.drawTextBoxWithShadowOption(false);
        if (players.isEmpty()) {
            String message = playerSearch.getText().trim().isEmpty() ? "No other players available" : "No matching players";
            drawCenteredString(fontRendererObj, message, width / 2, top + 105, SECONDARY_TEXT);
            return;
        }
        if (playerPageCount() > 1) {
            String page = (playerPage + 1) + "/" + playerPageCount();
            drawCenteredString(fontRendererObj, fit(fontRendererObj, page, PLAYER_ACTION_WIDTH - 40),
                    right - PLAYER_ACTION_WIDTH / 2, searchTop + 5, SECONDARY_TEXT);
        }
        int first = playerPage * PLAYERS_PER_PAGE;
        for (int i = first; i < Math.min(first + PLAYERS_PER_PAGE, players.size()); i++) {
            drawPlayerHead(connection, players.get(i).getKey(),
                    left + 1, top + PLAYER_ROWS_TOP + (i - first) * PLAYER_ROW_STEP + 1);
        }
    }

    private void drawPlayerHead(NetHandlerPlayClient connection, UUID id, int x, int y) {
        NetworkPlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
        EntityPlayer player = mc.theWorld == null ? null : mc.theWorld.getPlayerEntityByUUID(id);
        ResourceLocation skin = info != null ? info.getLocationSkin()
                : player instanceof AbstractClientPlayer ? ((AbstractClientPlayer) player).getLocationSkin()
                : DefaultPlayerSkin.getDefaultSkin(id);
        mc.getTextureManager().bindTexture(skin);
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableAlpha();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        drawScaledCustomSizeModalRect(x, y, 8, 8, 8, 8, PLAYER_HEAD_SIZE, PLAYER_HEAD_SIZE, 64, 64);
        if (player == null || player.isWearing(EnumPlayerModelParts.HAT)) {
            drawScaledCustomSizeModalRect(x, y, 40, 8, 8, 8, PLAYER_HEAD_SIZE, PLAYER_HEAD_SIZE, 64, 64);
        }
        GlStateManager.disableBlend();
    }

    private void drawMessage(String text, int color) {
        drawString(fontRendererObj, fit(fontRendererObj, text, panelWidth - 20), panelX + 10, top + 173, color);
    }

    private void drawNametagPreview(int left, int right) {
        drawString(fontRendererObj, "Nametag preview", left, top + 115, SECONDARY_TEXT);
        int column = (right - left) / 3;
        String name = mc.thePlayer != null ? mc.thePlayer.getName() : "Player";
        String text = fit(fontRendererObj, name, column - 26);
        int labelWidth = fontRendererObj.getStringWidth(text);
        drawPreviewName(text, left + column / 2, labelWidth, "Ready", false, false);
        drawPreviewName(text, left + column + column / 2, labelWidth, "Speaking", true, false);
        drawPreviewName(text, left + 2 * column + column / 2, labelWidth, "LabyMod mute", false, true);
    }

    private void drawPreviewName(String name, int center, int labelWidth, String label, boolean speaking, boolean muted) {
        int x = center - labelWidth / 2;
        int y = top + 133;
        drawRect(x - 1, y - 1, x + labelWidth + 1, y + 8, 0x40000000);
        drawString(fontRendererObj, name, x, y, TEXT);
        if (draft.showNameTagIcons) {
            VoiceChatHud.drawNameTagBadge(x + labelWidth, y + 4, speaking, muted);
        }
        drawCenteredString(fontRendererObj, label, center, y + 17, muted ? ALERT_TEXT : SECONDARY_TEXT);
    }

    static void drawPanel(Minecraft minecraft, int x, int y, int width, int height) {
        if (UiTheme.isModern()) {
            LiquidGlass.panel(x, y, x + width, y + height, 12, LiquidGlass.captureBackdrop(minecraft));
            return;
        }
        RenderUtil.drawRoundedRect(x, y, x + width, y + height, 6, 9, BORDER);
        RenderUtil.drawRoundedRect(x + 1, y + 1, x + width - 1, y + height - 1, 5, 9, PANEL);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void onGuiClosed() {
        if (tab == PLAYERS_TAB) {
            Keyboard.enableRepeatEvents(false);
            NO_TOGGLE_SCREENS.remove(this);
        }
        stopPreview();
        if (!cancelled) {
            autosave();
        }
    }

    private void autosave() {
        if (draft == null) {
            return;
        }
        if (initialSettings == null) {
            initialSettings = mc.getVoiceChatSettings().copy();
        }
        try {
            mc.saveVoiceChatSettings(draft.copy());
            saveError = null;
        } catch (IOException ex) {
            saveError = "Could not save voice chat settings.";
        }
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

    private static String fit(FontRenderer font, String label, int width) {
        if (font.getStringWidth(label) <= width) {
            return label;
        }
        return font.trimStringToWidth(label, Math.max(0, width - font.getStringWidth("..."))) + "...";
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

    static class Control extends GuiButton {
        boolean selected;
        boolean primary;

        Control(int id, int x, int y, int width, String label) {
            super(id, x, y, width, 18, label);
        }

        @Override
        public void drawButton(Minecraft minecraft, int mouseX, int mouseY) {
            if (!visible) {
                return;
            }
            hovered = mouseX >= xPosition && mouseX < xPosition + width
                    && mouseY >= yPosition && mouseY < yPosition + height;
            mouseDragged(minecraft, mouseX, mouseY);
            if (UiTheme.isModern()) {
                int fill = enabled && hovered ? LiquidGlass.HOVER
                        : enabled && (selected || primary) ? LiquidGlass.SELECTED : LiquidGlass.CONTROL;
                LiquidGlass.control(xPosition, yPosition, xPosition + width, yPosition + height, 6, fill);
            } else {
                int fill = enabled && primary ? (hovered ? 0xFFB7F1C9 : ACTIVE_TEXT)
                        : enabled && hovered ? HOVER : selected ? SELECTED : CONTROL;
                RenderUtil.drawRoundedRect(xPosition, yPosition, xPosition + width, yPosition + height, 3, 9, fill);
            }
            drawLabel(minecraft);
        }

        void drawLabel(Minecraft minecraft) {
            FontRenderer font = minecraft.fontRendererObj;
            String label = fit(font, displayString, width - 10);
            int color = UiTheme.isModern()
                    ? !enabled ? LiquidGlass.MUTED : primary || selected ? LiquidGlass.ACCENT : LiquidGlass.TEXT
                    : primary ? PANEL : selected && enabled ? ACTIVE_TEXT : enabled ? TEXT : SECONDARY_TEXT;
            font.drawString(label, xPosition + (width - font.getStringWidth(label)) / 2,
                    yPosition + (height - 8) / 2, color);
        }
    }

    private static final class VoiceSlider extends Control {
        private final String label;
        private final String suffix;
        private final int min;
        private final int max;
        private final IntConsumer onChange;
        private int value;
        private boolean dragging;

        VoiceSlider(int x, int y, int width, String label, String suffix, int min, int max, int value, IntConsumer onChange) {
            super(-1, x, y, width, "");
            this.label = label;
            this.suffix = suffix;
            this.min = min;
            this.max = max;
            this.value = value;
            this.onChange = onChange;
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
        }

        @Override
        void drawLabel(Minecraft minecraft) {
            FontRenderer font = minecraft.fontRendererObj;
            int left = xPosition + 6;
            int right = xPosition + width - 6;
            String amount = value + suffix;
            int amountX = right - font.getStringWidth(amount);
            font.drawString(fit(font, label, amountX - left - 4), left, yPosition + 3, enabled ? TEXT : SECONDARY_TEXT);
            font.drawString(amount, amountX, yPosition + 3, enabled ? ACTIVE_TEXT : SECONDARY_TEXT);
            int marker = left + (right - left) * (value - min) / (max - min);
            int trackY = yPosition + height - 4;
            drawRect(left, trackY, right, trackY + 1, BORDER);
            if (enabled) {
                drawRect(left, trackY, marker, trackY + 1, ACTIVE_TEXT);
                drawRect(marker - 1, trackY - 1, marker + 1, trackY + 2, ACTIVE_TEXT);
            }
        }

        @Override
        public void mouseReleased(int x, int y) {
            dragging = false;
        }

        private void setFromMouse(int x) {
            float ratio = (x - xPosition - 6) / (float) (width - 12);
            int next = min + Math.round((max - min) * Math.max(0, Math.min(1, ratio)));
            if (next != value) {
                value = next;
                onChange.accept(value);
            }
        }
    }
}
