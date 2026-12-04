package net.augustus.voicechat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;

public final class VoiceChatHud {
    private static final int BACKGROUND = 0xD6121C2A;
    private static final int ACTIVE = 0xFF81E8A6;
    private static final int MUTED = 0xFFFF806E;
    private static final int READY = 0xFFE0EEFF;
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
        FontRenderer font = minecraft.fontRendererObj;
        int x = 7;
        int y = 7;
        if (settings.showStatusIcon) {
            if (settings.backend == VoiceChatSettings.Backend.OFF) {
                badge(font, x, y, "Voice chat off", DISCONNECTED, true, false);
            } else if (settings.muted) {
                badge(font, x, y, "Microphone muted", MUTED, true, false);
            } else if (voiceChat.isTransmitting()) {
                badge(font, x, y, "You are speaking", ACTIVE, false, false);
            } else if (voiceChat.isConnected()) {
                badge(font, x, y, "Microphone ready", READY, false, false);
            } else {
                badge(font, x, y, "Voice not connected", DISCONNECTED, false, false);
            }
            y += 20;
            if (settings.backend != VoiceChatSettings.Backend.OFF && settings.speakerVolume == 0) {
                badge(font, x, y, "Playback muted", MUTED, true, true);
                y += 20;
            }
        }

        if (settings.showTalkingPlayers && voiceChat.isConnected()) {
            int shown = 0;
            for (Object entry : minecraft.theWorld.playerEntities) {
                EntityPlayer player = (EntityPlayer) entry;
                if (voiceChat.isSpeaking(player.getUniqueID())) {
                    badge(font, x, y, player.getName(), ACTIVE, false, false);
                    y += 20;
                    if (++shown == 3) {
                        break;
                    }
                }
            }
        }
    }

    public static void drawNameTag(EntityPlayer player, RenderManager renderManager, double x, double y, double z) {
        Minecraft minecraft = Minecraft.getMinecraft();
        NetHandlerPlayClient connection = minecraft.getNetHandler();
        if (minecraft.gameSettings.hideGUI || connection == null || !minecraft.getVoiceChatSettings().showNameTagIcons
                || !connection.getVoiceChat().hasVoicePresence(player.getUniqueID())) {
            return;
        }

        int iconColor = connection.getVoiceChat().isSpeaking(player.getUniqueID()) ? ACTIVE : READY;

        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y + player.height + (player.isSneaking() ? 0.26 : 0.88), z);
        GlStateManager.rotate(-renderManager.playerViewY, 0, 1, 0);
        GlStateManager.rotate(renderManager.playerViewX, 1, 0, 0);
        GlStateManager.scale(-0.027F, -0.027F, 0.027F);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
        Gui.drawRect(-8, -8, 8, 8, BACKGROUND);
        microphone(-6, -6, iconColor, false);
        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.popMatrix();
    }

    private static void badge(FontRenderer font, int x, int y, String text, int color, boolean slashed, boolean playback) {
        Gui.drawRect(x, y, x + 23 + font.getStringWidth(text), y + 17, BACKGROUND);
        Gui.drawRect(x, y, x + 2, y + 17, color);
        if (playback) {
            speaker(x + 5, y + 2, color);
        } else {
            microphone(x + 5, y + 2, color, slashed);
        }
        font.drawStringWithShadow(text, x + 20, y + 5, color);
    }

    private static void microphone(int x, int y, int color, boolean slashed) {
        Gui.drawRect(x + 5, y + 1, x + 8, y + 2, color);
        Gui.drawRect(x + 4, y + 2, x + 9, y + 7, color);
        Gui.drawRect(x + 5, y + 7, x + 8, y + 8, color);
        Gui.drawRect(x + 2, y + 5, x + 3, y + 8, color);
        Gui.drawRect(x + 10, y + 5, x + 11, y + 8, color);
        Gui.drawRect(x + 3, y + 8, x + 10, y + 9, color);
        Gui.drawRect(x + 6, y + 9, x + 7, y + 12, color);
        Gui.drawRect(x + 4, y + 12, x + 9, y + 13, color);
        if (slashed) {
            slash(x, y, color);
        }
    }

    private static void speaker(int x, int y, int color) {
        Gui.drawRect(x + 1, y + 5, x + 4, y + 9, color);
        Gui.drawRect(x + 4, y + 4, x + 6, y + 10, color);
        Gui.drawRect(x + 6, y + 2, x + 8, y + 12, color);
        slash(x, y, color);
    }

    private static void slash(int x, int y, int color) {
        for (int i = 0; i < 10; i++) {
            Gui.drawRect(x + 1 + i, y + 11 - i, x + 4 + i, y + 14 - i, BACKGROUND);
        }
        for (int i = 0; i < 10; i++) {
            Gui.drawRect(x + 2 + i, y + 11 - i, x + 4 + i, y + 13 - i, color);
        }
    }
}
