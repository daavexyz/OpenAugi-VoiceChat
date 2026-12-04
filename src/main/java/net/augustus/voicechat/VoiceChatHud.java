package net.augustus.voicechat;

import net.augustus.ClientManagers;
import net.augustus.font.CustomFontUtil;
import net.augustus.render.RenderUtil;
import net.augustus.settings.ColorSetting;
import net.augustus.ui.GuiIngameHook;
import net.augustus.utils.render.GlStateSaver;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class VoiceChatHud {
    private static final int DEFAULT_BACKGROUND = 0xC80E121A;
    private static final int DEFAULT_ACTIVE = 0xFF81E8A6;
    private static final int DEFAULT_MUTED = 0xFFFF6E64;
    private static final int DEFAULT_READY = 0xFFE0EEFF;
    private static final int DISCONNECTED = 0xFF9BAAC0;

    private static final int TEXT = 0xFFE9EFF7;
    private static final int ROW_HEIGHT = 16;
    private static final GlStateSaver ICON_STATE = GlStateSaver.create();

    private VoiceChatHud() {
    }

    public static void draw(Minecraft minecraft) {
        NetHandlerPlayClient connection = minecraft.getNetHandler();
        if (minecraft.gameSettings.hideGUI || connection == null || minecraft.theWorld == null) {
            return;
        }

        VoiceChatSettings settings = minecraft.getVoiceChatSettings();
        LegacyVoiceChat voiceChat = connection.getVoiceChat();
        VoiceChatModule mod = module();
        int background = color(mod != null ? mod.hudBackgroundColor : null, 0, DEFAULT_BACKGROUND);
        int ready = color(mod != null ? mod.readyColor : null, 0, DEFAULT_READY);
        int active = color(mod != null ? mod.activeColor : null, 0, DEFAULT_ACTIVE);
        int muted = color(mod != null ? mod.mutedColor : null, 0, DEFAULT_MUTED);
        List<Row> rows = new ArrayList<>(6);

        LabyVoiceSession.Mute labyMute = voiceChat.selfMute();
        String audioError = voiceChat.audioError();
        if (labyMute != null) {
            rows.add(new Row("LabyMod mute · " + labyMute.remaining(System.currentTimeMillis()), muted, true, false, false));
        } else if (settings.showStatusIcon) {
            if (settings.backend == VoiceChatSettings.Backend.OFF) {
                rows.add(new Row("Voice chat off", DISCONNECTED, true, false, false));
            } else if (settings.muted) {
                rows.add(new Row("Mic muted", muted, true, false, false));
            } else if (voiceChat.isTransmitting()) {
                rows.add(new Row("Sending voice", active, false, false, true));
            } else if (voiceChat.isConnected()) {
                String key = GameSettings.getKeyDisplayString(minecraft.gameSettings.keyBindVoiceChat.getKeyCode());
                String label = settings.voiceActivation || minecraft.gameSettings.keyBindVoiceChat.getKeyCode() == 0
                        ? "Mic ready" : "Hold " + key + " to talk";
                rows.add(new Row(label, ready, false, false, false));
            } else {
                String label = voiceChat.status().startsWith("Connecting") ? "Connecting voice…" : "Voice disconnected";
                rows.add(new Row(label, DISCONNECTED, false, false, false));
            }
        }
        if (settings.showStatusIcon && settings.backend != VoiceChatSettings.Backend.OFF) {
            if (audioError != null) {
                rows.add(new Row(audioError, muted, true, "Speaker unavailable".equals(audioError), false));
            } else if (settings.speakerVolume == 0) {
                rows.add(new Row("Output muted", muted, true, true, false));
            }
        }

        int statusRows = rows.size();
        if (settings.showTalkingPlayers && voiceChat.isConnected()) {
            for (Object entry : minecraft.theWorld.playerEntities) {
                EntityPlayer player = (EntityPlayer) entry;
                if (player != minecraft.thePlayer && !voiceChat.isLabyMuted(player.getUniqueID()) && voiceChat.isSpeaking(player.getUniqueID())) {
                    int speakerColor = color(mod != null ? mod.activeColor : null, rows.size() * 12, DEFAULT_ACTIVE);
                    rows.add(new Row(player.getName(), speakerColor, false, false, true));
                    if (rows.size() - statusRows == 4) {
                        break;
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            return;
        }

        String style = mod != null ? mod.hudStyle.getSelectedValue() : "Modern";
        float radius = mod != null ? (float) mod.hudRadius.getValue() : 5.0F;
        boolean wave = mod == null || mod.showSpeakingWave.getValue();
        CustomFontUtil hudFont = mod == null || mod.useCustomFont.getValue() ? GuiIngameHook.hudFont : null;
        FontRenderer mcFont = minecraft.fontRendererObj;
        boolean grouped = "Modern".equals(style);
        boolean pill = "Pill".equals(style);
        boolean classic = "Classic".equals(style);
        int gap = grouped ? 1 : 3;
        float panelWidth = 0.0F;
        for (Row row : rows) {
            row.width = 28.0F + (hudFont != null ? hudFont.getStringWidth(row.text) : mcFont.getStringWidth(row.text));
            panelWidth = Math.max(panelWidth, row.width);
        }

        float x = mod != null ? (float) mod.hudX.getValue() : 8.0F;
        float yOffset = mod != null ? (float) mod.hudY.getValue() : 8.0F;
        if (x == 8.0F && yOffset == 8.0F && ClientManagers.moduleManager != null
                && ClientManagers.moduleManager.debugInformation.isToggled()) {
            yOffset = 28.0F;
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, yOffset, 0.0F);
        float scale = mod != null ? (float) mod.hudScale.getValue() : 1.0F;
        GlStateManager.scale(scale, scale, 1.0F);
        if (grouped) {
            RenderUtil.drawRoundedRect(0, 0, panelWidth, rows.size() * (ROW_HEIGHT + gap) + 1, radius, 6, background);
        }

        int y = grouped ? 1 : 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (grouped && i == statusRows && statusRows > 0) {
                RenderUtil.drawRect(5.0F, y - 1.0F, panelWidth - 5.0F, y, 0x38A4B8D0);
            } else if (pill || classic) {
                RenderUtil.drawRoundedRect(0, y, row.width, y + ROW_HEIGHT, pill ? ROW_HEIGHT / 2.0F : 0.0F, 6, background);
            }
            if (classic) {
                Gui.drawRect(0, y, 2, y + ROW_HEIGHT, row.accent);
            }
            if (row.playback) {
                drawMutedSpeaker(5.0F, y + 2.0F, row.accent);
            } else {
                drawMicrophone(5.0F, y + 2.0F, row.accent, row.slashed, row.speaking && wave);
            }
            if (hudFont != null) {
                hudFont.drawStringWithShadow(row.text, 22.0F, y + 4.0F, TEXT);
            } else {
                mcFont.drawStringWithShadow(row.text, 22.0F, y + 4.0F, TEXT);
            }
            y += ROW_HEIGHT + gap;
        }
        GlStateManager.popMatrix();
    }

    /** Draw in the current label's coordinate system, where font height and width are in pixels. */
    public static void drawNameTag(Entity entity, float textRight, float centerY) {
        if (textRight <= 0.0F || !(entity instanceof EntityPlayer)) {
            return;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        NetHandlerPlayClient connection = minecraft.getNetHandler();
        if (minecraft.gameSettings.hideGUI || connection == null || !minecraft.getVoiceChatSettings().showNameTagIcons) {
            return;
        }
        LegacyVoiceChat voiceChat = connection.getVoiceChat();
        UUID playerId = entity.getUniqueID();
        boolean muted = voiceChat.isLabyMuted(playerId);
        boolean speaking = !muted && voiceChat.isSpeaking(playerId);
        if (muted || speaking || voiceChat.hasVoicePresence(playerId)) {
            drawNameTagBadge(textRight, centerY, speaking, muted);
        }
    }

    static void drawNameTagBadge(float textRight, float centerY, boolean speaking, boolean muted) {
        VoiceChatModule mod = module();
        int icon = muted ? color(mod != null ? mod.mutedColor : null, 0, DEFAULT_MUTED)
                : speaking ? color(mod != null ? mod.activeColor : null, 0, DEFAULT_ACTIVE)
                : color(mod != null ? mod.readyColor : null, 0, DEFAULT_READY);
        int background = color(mod != null ? mod.hudBackgroundColor : null, 0, DEFAULT_BACKGROUND);
        float scale = mod != null ? (float) mod.nameTagIconScale.getValue() : 1.0F;
        boolean wave = speaking && (mod == null || mod.showSpeakingWave.getValue());
        float badgeWidth = wave ? 17.0F : 12.0F;

        GlStateManager.pushMatrix();
        GlStateManager.translate(textRight + 3.0F, centerY, 0.0F);
        GlStateManager.scale(scale * 0.65F, scale * 0.65F, 1.0F);
        if (mod == null || mod.nameTagBackground.getValue()) {
            float radius = mod != null ? Math.min(4.0F, (float) mod.hudRadius.getValue()) : 4.0F;
            // Keep the world renderer's active shader while drawing in the label plane.
            RenderUtil.drawRoundedRectGl(0, -6.5F, badgeWidth, 6.5F, radius, 9, true, true, true, true, background);
        }
        drawMicrophone(1.0F, -5.75F, icon, muted, wave);
        GlStateManager.popMatrix();
    }

    static void drawMicrophone(float x, float y, int color, boolean slashed, boolean wave) {
        RenderUtil.drawRoundedRectGl(x + 3.5F, y + 0.5F, x + 7.5F, y + 7.0F, 2.0F, 9,
                true, true, true, true, color);
        beginIcon(color);
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= 12; i++) {
            double angle = Math.PI * i / 12;
            double cosine = Math.cos(angle);
            double sine = Math.sin(angle);
            GL11.glVertex2d(x + 5.5F - 4.0 * cosine, y + 5.5F + 3.6 * sine);
            GL11.glVertex2d(x + 5.5F - 2.8 * cosine, y + 5.5F + 2.4 * sine);
        }
        GL11.glEnd();
        GL11.glBegin(GL11.GL_QUADS);
        quad(x + 4.9F, y + 8.7F, x + 6.1F, y + 10.9F);
        quad(x + 3.1F, y + 10.3F, x + 7.9F, y + 11.5F);
        if (wave) {
            double phase = (System.currentTimeMillis() % 800L) * Math.PI / 400.0;
            float first = 1.4F + (float) Math.abs(Math.sin(phase));
            float second = 2.1F + (float) Math.abs(Math.sin(phase + 1.2));
            quad(x + 10.6F, y + 6.0F - first, x + 11.8F, y + 6.0F + first);
            quad(x + 13.2F, y + 6.0F - second, x + 14.4F, y + 6.0F + second);
        }
        GL11.glEnd();
        if (slashed) {
            drawSlash(x, y, color);
        }
        endIcon();
    }

    private static void drawMutedSpeaker(float x, float y, int color) {
        beginIcon(color);
        GL11.glBegin(GL11.GL_QUADS);
        quad(x + 1.2F, y + 4.1F, x + 4.0F, y + 8.0F);
        GL11.glVertex2f(x + 4.0F, y + 8.0F);
        GL11.glVertex2f(x + 7.8F, y + 10.5F);
        GL11.glVertex2f(x + 7.8F, y + 1.5F);
        GL11.glVertex2f(x + 4.0F, y + 4.1F);
        GL11.glEnd();
        drawSlash(x, y, color);
        endIcon();
    }

    private static void beginIcon(int color) {
        ICON_STATE.setCull(false);
        ICON_STATE.setTexture2D(false);
        ICON_STATE.setBlend(true);
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        setGlColor(color);
    }

    private static void endIcon() {
        ICON_STATE.restoreBlend();
        ICON_STATE.restoreTexture2D();
        ICON_STATE.restoreCull();
        GlStateManager.color(1, 1, 1, 1);
    }

    private static void quad(float left, float top, float right, float bottom) {
        GL11.glVertex2f(left, bottom);
        GL11.glVertex2f(right, bottom);
        GL11.glVertex2f(right, top);
        GL11.glVertex2f(left, top);
    }

    private static void drawSlash(float x, float y, int color) {
        drawSlashStroke(x, y, 1.45F, 0xFF0E121A);
        drawSlashStroke(x, y, 0.55F, color);
    }

    private static void drawSlashStroke(float x, float y, float inset, int color) {
        setGlColor(color);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x + 1.4F - inset, y + 10.6F - inset);
        GL11.glVertex2f(x + 1.4F + inset, y + 10.6F + inset);
        GL11.glVertex2f(x + 10.6F + inset, y + 1.4F + inset);
        GL11.glVertex2f(x + 10.6F - inset, y + 1.4F - inset);
        GL11.glEnd();
    }

    private static final class Row {
        final String text;
        final int accent;
        final boolean slashed;
        final boolean playback;
        final boolean speaking;
        float width;

        Row(String text, int accent, boolean slashed, boolean playback, boolean speaking) {
            this.text = text;
            this.accent = accent;
            this.slashed = slashed;
            this.playback = playback;
            this.speaking = speaking;
        }
    }

    private static void setGlColor(int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        GlStateManager.color(r, g, b, a);
    }

    private static int color(ColorSetting setting, int offset, int fallback) {
        if (setting == null) {
            return fallback;
        }
        Color c = setting.getColor(offset);
        return (setting.getAlpha() << 24) | (c.getRGB() & 0x00FFFFFF);
    }

    private static VoiceChatModule module() {
        return ClientManagers.moduleManager != null ? ClientManagers.moduleManager.voiceChat : null;
    }
}
