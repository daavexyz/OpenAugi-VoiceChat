package net.augustus.voicechat;

import net.augustus.ClientManagers;
import net.augustus.font.CustomFontUtil;
import net.augustus.render.RenderUtil;
import net.augustus.settings.ColorSetting;
import net.augustus.ui.GuiIngameHook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

public final class VoiceChatHud {
    private static final int DEFAULT_BACKGROUND = 0xC80E121A;
    private static final int DEFAULT_ACTIVE = 0xFF81E8A6;
    private static final int DEFAULT_MUTED = 0xFFFF6E64;
    private static final int DEFAULT_READY = 0xFFE0EEFF;
    private static final int DISCONNECTED = 0xFF9BAAC0;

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

        String style = mod != null ? mod.hudStyle.getSelectedValue() : "Modern";
        float baseX = mod != null ? (float) mod.hudX.getValue() : 8.0F;
        float baseY = mod != null ? (float) mod.hudY.getValue() : 8.0F;
        float scale = mod != null ? (float) mod.hudScale.getValue() : 1.0F;
        float radius = mod != null ? (float) mod.hudRadius.getValue() : 5.0F;
        boolean customFont = mod == null || mod.useCustomFont.getValue();
        boolean wave = mod == null || mod.showSpeakingWave.getValue();

        int bg = color(mod != null ? mod.hudBackgroundColor : null, 0, DEFAULT_BACKGROUND);
        int active = color(mod != null ? mod.activeColor : null, 0, DEFAULT_ACTIVE);
        int ready = color(mod != null ? mod.readyColor : null, 0, DEFAULT_READY);
        int muted = color(mod != null ? mod.mutedColor : null, 0, DEFAULT_MUTED);

        GlStateManager.pushMatrix();
        GlStateManager.translate(baseX, baseY, 0.0F);
        GlStateManager.scale(scale, scale, 1.0F);

        float y = 0.0F;
        int index = 0;

        if (settings.showStatusIcon) {
            if (settings.backend == VoiceChatSettings.Backend.OFF) {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "Voice chat off", bg, DISCONNECTED, true, false, false);
            } else if (settings.muted) {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "Microphone muted", bg, muted, true, false, false);
            } else if (voiceChat.isTransmitting()) {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "You are speaking", bg, active, false, false, true);
            } else if (voiceChat.isConnected()) {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "Microphone ready", bg, ready, false, false, false);
            } else {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "Connecting voice...", bg, DISCONNECTED, false, false, false);
            }
            y += 22.0F;
            index++;

            if (settings.backend != VoiceChatSettings.Backend.OFF && settings.speakerVolume == 0) {
                drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, "Playback muted", bg, muted, true, true, false);
                y += 22.0F;
                index++;
            }
        }

        if (settings.showTalkingPlayers && voiceChat.isConnected()) {
            int shown = 0;
            for (Object entry : minecraft.theWorld.playerEntities) {
                EntityPlayer player = (EntityPlayer) entry;
                if (voiceChat.isSpeaking(player.getUniqueID())) {
                    int speakerColor = color(mod != null ? mod.activeColor : null, index * 12, DEFAULT_ACTIVE);
                    drawBadge(minecraft, style, radius, customFont, wave, 0.0F, y, player.getName(), bg, speakerColor, false, false, true);
                    y += 22.0F;
                    index++;
                    if (++shown == 4) {
                        break;
                    }
                }
            }
        }

        GlStateManager.popMatrix();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void drawNameTag(EntityPlayer player, RenderManager renderManager, double x, double y, double z) {
        Minecraft minecraft = Minecraft.getMinecraft();
        NetHandlerPlayClient connection = minecraft.getNetHandler();
        if (minecraft.gameSettings.hideGUI || connection == null || !minecraft.getVoiceChatSettings().showNameTagIcons
                || !connection.getVoiceChat().hasVoicePresence(player.getUniqueID())) {
            return;
        }

        VoiceChatModule mod = module();
        boolean speaking = connection.getVoiceChat().isSpeaking(player.getUniqueID());
        int bg = color(mod != null ? mod.hudBackgroundColor : null, 0, DEFAULT_BACKGROUND);
        int iconColor = speaking
                ? color(mod != null ? mod.activeColor : null, 0, DEFAULT_ACTIVE)
                : color(mod != null ? mod.readyColor : null, 0, DEFAULT_READY);
        float iconScale = mod != null ? (float) mod.nameTagIconScale.getValue() : 1.0F;
        boolean drawBg = mod == null || mod.nameTagBackground.getValue();
        float radius = mod != null ? Math.min(6.0F, (float) mod.hudRadius.getValue()) : 4.0F;
        boolean wave = mod == null || mod.showSpeakingWave.getValue();

        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y + player.height + (player.isSneaking() ? 0.26 : 0.88), z);
        GlStateManager.rotate(-renderManager.playerViewY, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(renderManager.playerViewX, 1.0F, 0.0F, 0.0F);
        float s = -0.027F * iconScale;
        GlStateManager.scale(s, s, -s);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);

        if (drawBg) {
            float boxW = speaking && wave ? 22.0F : 17.0F;
            float left = -boxW / 2.0F;
            RenderUtil.drawRoundedRect(left, -8.5F, boxW, 17.0F, radius, 8, bg);
            drawMicrophoneIcon(left + 2.5F, -6.5F, iconColor, false, speaking && wave);
        } else {
            drawMicrophoneIcon(-6.0F, -6.5F, iconColor, false, speaking && wave);
        }

        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.popMatrix();
    }

    private static void drawBadge(Minecraft minecraft, String style, float radius, boolean customFont, boolean wave,
                                  float x, float y, String text, int bg, int accent,
                                  boolean slashed, boolean playback, boolean speaking) {
        CustomFontUtil hudFont = customFont ? GuiIngameHook.hudFont : null;
        FontRenderer mcFont = minecraft.fontRendererObj;
        float textWidth = hudFont != null ? hudFont.getStringWidth(text) : mcFont.getStringWidth(text);

        if ("Classic".equals(style)) {
            int ix = Math.round(x);
            int iy = Math.round(y);
            int w = Math.round(24 + textWidth);
            Gui.drawRect(ix, iy, ix + w, iy + 18, bg);
            Gui.drawRect(ix, iy, ix + 2, iy + 18, accent);
            if (playback) {
                drawSpeakerIcon(ix + 5, iy + 2.5F, accent, true);
            } else {
                drawMicrophoneIcon(ix + 5, iy + 2.5F, accent, slashed, speaking && wave);
            }
            drawText(hudFont, mcFont, text, ix + 21, iy + 5, accent);
            return;
        }

        if ("Minimal".equals(style)) {
            if (playback) {
                drawSpeakerIcon(x, y + 2.0F, accent, true);
            } else {
                drawMicrophoneIcon(x, y + 2.0F, accent, slashed, speaking && wave);
            }
            drawText(hudFont, mcFont, text, x + 17.0F, y + 4.5F, accent);
            return;
        }

        boolean pill = "Pill".equals(style);
        float height = 18.0F;
        float r = pill ? height / 2.0F : radius;
        float iconPad = pill ? 7.0F : 6.0F;
        float extraWave = (speaking && wave) ? 4.0F : 0.0F;
        float totalWidth = iconPad + 16.0F + extraWave + textWidth + (pill ? 9.0F : 7.0F);

        RenderUtil.drawRoundedRect(x, y, totalWidth, height, r, 8, bg);
        if (!pill) {
            RenderUtil.drawRoundedRect(x + 2.0F, y + 3.5F, 2.0F, height - 7.0F, 1.0F, 4, accent);
        }

        float iconX = x + iconPad + (pill ? 0.0F : 1.5F);
        float iconY = y + 2.5F;
        if (playback) {
            drawSpeakerIcon(iconX, iconY, accent, true);
        } else {
            drawMicrophoneIcon(iconX, iconY, accent, slashed, speaking && wave);
        }

        float textX = iconX + 15.0F + extraWave;
        float textY = hudFont != null ? y + 4.5F : y + 5.0F;
        drawText(hudFont, mcFont, text, textX, textY, accent);
    }

    private static void drawText(CustomFontUtil hudFont, FontRenderer mcFont, String text, float x, float y, int color) {
        if (hudFont != null) {
            hudFont.drawStringWithShadow(text, x, y, color);
        } else {
            mcFont.drawStringWithShadow(text, x, y, color);
        }
    }

    private static void drawMicrophoneIcon(float x, float y, int color, boolean slashed, boolean wave) {
        // Capsule head
        RenderUtil.drawRoundedRect(x + 4.2F, y + 0.8F, 4.6F, 7.2F, 2.3F, 6, color);

        // U-shaped cradle + stand + base using smooth GL lines
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        setGlColor(color);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(1.6F);

        // Cradle arc
        GL11.glBegin(GL11.GL_LINE_STRIP);
        float cx = x + 6.5F;
        float cy = y + 5.2F;
        float rx = 4.0F;
        float ry = 4.1F;
        for (int i = 0; i <= 14; i++) {
            double angle = Math.PI * i / 14.0;
            GL11.glVertex2d(cx - Math.cos(angle) * rx, cy + Math.sin(angle) * ry);
        }
        GL11.glEnd();

        // Stem + Base
        GL11.glBegin(GL11.GL_LINES);
        GL11.glVertex2f(cx, cy + ry);
        GL11.glVertex2f(cx, y + 11.8F);
        GL11.glVertex2f(x + 3.8F, y + 11.8F);
        GL11.glVertex2f(x + 9.2F, y + 11.8F);
        GL11.glEnd();

        if (wave && !slashed) {
            double t = (System.currentTimeMillis() % 900L) / 900.0 * Math.PI * 2.0;
            float b1 = 2.0F + 2.2F * (float) Math.abs(Math.sin(t));
            float b2 = 2.0F + 2.8F * (float) Math.abs(Math.sin(t + 1.2));
            GL11.glLineWidth(1.5F);
            GL11.glBegin(GL11.GL_LINES);
            GL11.glVertex2f(x + 12.4F, y + 6.5F - b1 * 0.5F);
            GL11.glVertex2f(x + 12.4F, y + 6.5F + b1 * 0.5F);
            GL11.glVertex2f(x + 14.6F, y + 6.5F - b2 * 0.5F);
            GL11.glVertex2f(x + 14.6F, y + 6.5F + b2 * 0.5F);
            GL11.glEnd();
        }

        if (slashed) {
            drawSlash(x, y, color);
        }

        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GlStateManager.enableTexture2D();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawSpeakerIcon(float x, float y, int color, boolean slashed) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        setGlColor(color);

        // Speaker body
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x + 1.2F, y + 4.4F);
        GL11.glVertex2f(x + 4.0F, y + 4.4F);
        GL11.glVertex2f(x + 4.0F, y + 8.6F);
        GL11.glVertex2f(x + 1.2F, y + 8.6F);

        GL11.glVertex2f(x + 4.0F, y + 4.4F);
        GL11.glVertex2f(x + 7.8F, y + 1.8F);
        GL11.glVertex2f(x + 7.8F, y + 11.2F);
        GL11.glVertex2f(x + 4.0F, y + 8.6F);
        GL11.glEnd();

        if (slashed) {
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            drawSlash(x, y, color);
            GL11.glDisable(GL11.GL_LINE_SMOOTH);
        }

        GlStateManager.enableTexture2D();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawSlash(float x, float y, int color) {
        GL11.glLineWidth(3.2F);
        setGlColor(0xD00B0E14);
        GL11.glBegin(GL11.GL_LINES);
        GL11.glVertex2f(x + 1.5F, y + 11.5F);
        GL11.glVertex2f(x + 11.5F, y + 1.5F);
        GL11.glEnd();

        GL11.glLineWidth(1.8F);
        setGlColor(color);
        GL11.glBegin(GL11.GL_LINES);
        GL11.glVertex2f(x + 1.5F, y + 11.5F);
        GL11.glVertex2f(x + 11.5F, y + 1.5F);
        GL11.glEnd();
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
