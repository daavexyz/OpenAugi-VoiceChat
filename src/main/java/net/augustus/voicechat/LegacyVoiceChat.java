package net.augustus.voicechat;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.Session;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.Display;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Owned by one Minecraft play connection and called only on the client thread. */
public final class LegacyVoiceChat {
    public static final String REQUEST_SECRET = "vc:request_secret";
    public static final String SECRET = "vc:secret";
    public static final String UPDATE_STATE = "vc:update_state";
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");

    private final NetworkManager connection;
    private VoiceChatSettings settings;
    private VoiceChatProtocol.Offer svcOffer;
    private VoiceChatSession session;
    private LabyVoiceSession labySession;
    private boolean announced;
    private boolean labyFailureReported;
    private LabyVoiceSession.Mute announcedMute;

    public LegacyVoiceChat(NetworkManager connection) {
        this.connection = connection;
    }

    public void onJoin(Minecraft minecraft) {
        settings = minecraft.getVoiceChatSettings();
        startBackend(minecraft);
    }

    public void settingsChanged(Minecraft minecraft) {
        VoiceChatSettings next = minecraft.getVoiceChatSettings();
        boolean switchBackend = settings == null || next.backend != settings.backend;
        settings = next;
        if (switchBackend) {
            if (session != null && session.connected && !session.closed && connection.isChannelOpen()) {
                send(UPDATE_STATE, new PacketBuffer(Unpooled.buffer(1).writeBoolean(true)));
            }
            closeSessions();
            startBackend(minecraft);
        }
        applyAudioSettings();
    }

    private void startBackend(Minecraft minecraft) {
        if (connection.isLocalChannel() || !connection.isChannelOpen()) {
            return;
        }
        if (settings.backend == VoiceChatSettings.Backend.LABY) {
            startLabyVoice(minecraft);
        } else if (settings.backend == VoiceChatSettings.Backend.SVC && session == null) {
            if (svcOffer != null) {
                startSvc(svcOffer);
            } else {
                byte[] channels = (SECRET + "\0voicechat:secret").getBytes(StandardCharsets.UTF_8);
                send("REGISTER", new PacketBuffer(Unpooled.wrappedBuffer(channels)));
                send(REQUEST_SECRET, new PacketBuffer(Unpooled.buffer(4).writeInt(VoiceChatProtocol.VERSION)));
            }
        }
    }

    private void startSvc(VoiceChatProtocol.Offer offer) {
        session = new VoiceChatSession(offer);
        applyAudioSettings();
        session.start();
    }

    private void applyAudioSettings() {
        if (session != null) {
            session.audio.configure(settings);
        }
        if (labySession != null) {
            labySession.voiceDistance = settings.labyRange;
            labySession.audio.configure(settings);
        }
    }

    private void startLabyVoice(Minecraft minecraft) {
        SocketAddress address = connection.getRemoteAddress();
        Session account = minecraft.getSession();
        if (account == null || account.getToken() == null || account.getToken().isEmpty() || "0".equals(account.getToken())) {
            minecraft.thePlayer.addChatMessage(new ChatComponentText("[LabyMod Voice] Sign in with your Minecraft account to use voice chat"));
            return;
        }
        if (address instanceof InetSocketAddress && labySession == null) {
            labySession = new LabyVoiceSession((InetSocketAddress) address, minecraft.getSessionService(),
                    account, minecraft.mcDataDir.toPath());
            applyAudioSettings();
            labySession.start();
        }
    }

    public boolean handlePayload(String channel, PacketBuffer payload) {
        if (!SECRET.equals(channel) && !"voicechat:secret".equals(channel)) {
            return false;
        }
        SocketAddress address = connection.getRemoteAddress();
        if (settings == null || settings.backend != VoiceChatSettings.Backend.SVC || session != null
                || !connection.isChannelOpen() || !(address instanceof InetSocketAddress)
                || payload.readableBytes() > 2048) {
            return true;
        }

        byte[] data = new byte[payload.readableBytes()];
        payload.getBytes(payload.readerIndex(), data);
        try {
            svcOffer = VoiceChatProtocol.readOffer(data, ((InetSocketAddress) address).getHostString());
            startSvc(svcOffer);
        } catch (IOException ex) {
            LOGGER.warn("Could not read the voice chat server configuration", ex);
        }
        return true;
    }

    public void tick(Minecraft minecraft) {
        if (minecraft.thePlayer == null || minecraft.theWorld == null) {
            if (labySession != null) {
                labySession.audio.pauseMicrophone();
            }
            if (session != null) {
                session.audio.pauseMicrophone();
            }
            return;
        }
        if (labySession != null) {
            String serverMsg;
            while ((serverMsg = labySession.serverMessages.poll()) != null) {
                minecraft.thePlayer.addChatMessage(new ChatComponentText("§d[LabyVC] §f" + serverMsg));
            }
            LabyVoiceSession.Mute mute = selfMute();
            if (mute != null && (announcedMute == null || mute.expiresAt != announcedMute.expiresAt || !mute.reason.equals(announcedMute.reason))) {
                minecraft.thePlayer.addChatMessage(new ChatComponentText("§d[LabyVC] §cYou are muted by LabyMod: "
                        + mute.detail(System.currentTimeMillis())));
            } else if (mute == null && announcedMute != null && !labySession.isClosed()) {
                minecraft.thePlayer.addChatMessage(new ChatComponentText("§d[LabyVC] §aYou can speak again"));
            }
            announcedMute = mute;
            if (labySession.isClosed()) {
                if (!labyFailureReported) {
                    String reason = labySession.lastServerMessage;
                    minecraft.thePlayer.addChatMessage(new ChatComponentText(reason != null && !reason.isEmpty()
                            ? "\u00a7c[LabyMod Voice] " + reason
                            : announced ? "[LabyMod Voice] Disconnected" : "[LabyMod Voice] Could not connect. See the game log"));
                    labyFailureReported = true;
                }
                return;
            }
            if (!labySession.connected) {
                return;
            }
            if (!announced) {
                minecraft.thePlayer.addChatMessage(new ChatComponentText("[LabyMod Voice] Connected"));
                announced = true;
            }
            labySession.update(scene(minecraft), captureMicrophone(minecraft));
            return;
        }
        if (session == null) {
            return;
        }
        if (session.closed) {
            if (announced) {
                minecraft.thePlayer.addChatMessage(new ChatComponentText("[Voice Chat] Disconnected"));
                announced = false;
            }
            return;
        }
        if (!session.connected) {
            return;
        }
        if (!announced) {
            send(UPDATE_STATE, new PacketBuffer(Unpooled.buffer(1).writeBoolean(false)));
            minecraft.thePlayer.addChatMessage(new ChatComponentText("[Voice Chat] Connected"));
            announced = true;
        }
        session.audio.update(scene(minecraft), captureMicrophone(minecraft));
    }

    private static VoiceChatAudio.Scene scene(Minecraft minecraft) {
        EntityPlayer player = minecraft.thePlayer;
        Map<UUID, VoiceChatAudio.Position> players = new HashMap<>();
        for (Object entry : minecraft.theWorld.playerEntities) {
            EntityPlayer other = (EntityPlayer) entry;
            if (other != player) {
                players.put(other.getUniqueID(), audioPosition(other));
            }
        }
        return new VoiceChatAudio.Scene(audioPosition(player), Math.toRadians(player.rotationYaw), players);
    }

    boolean isConnected() {
        return labySession != null && !labySession.isClosed() && labySession.connected
                || session != null && !session.closed && session.connected;
    }

    boolean isTransmitting() {
        return labySession != null && labySession.isSubmittingAudio()
                || session != null && !session.closed && session.audio.isTransmitting();
    }

    boolean isSpeaking(UUID player) {
        return (labySession != null && !labySession.isClosed() && labySession.audio.isSpeaking(player))
                || (session != null && !session.closed && session.audio.isSpeaking(player));
    }

    boolean hasVoicePresence(UUID player) {
        return (labySession != null && !labySession.isClosed() && labySession.audio.hasVoicePresence(player))
                || (session != null && !session.closed && session.audio.hasVoicePresence(player));
    }

    LabyVoiceSession.Mute selfMute() {
        return labySession != null && !labySession.isClosed() ? labySession.ownMute() : null;
    }

    boolean isLabyMuted(UUID player) {
        return labySession != null && !labySession.isClosed() && labySession.muteFor(player) != null;
    }

    String audioError() {
        VoiceChatAudio audio = labySession != null && !labySession.isClosed() ? labySession.audio
                : session != null && !session.closed ? session.audio : null;
        return audio == null ? null : audio.deviceError();
    }

    boolean canReconnect() {
        return labySession != null && labySession.isClosed() && connection.isChannelOpen();
    }

    void reconnect(Minecraft minecraft) {
        if (canReconnect()) {
            closeSessions();
            startBackend(minecraft);
        }
    }

    public String status() {
        if (settings == null || settings.backend == VoiceChatSettings.Backend.OFF) {
            return "Voice chat off";
        }
        if (connection.isLocalChannel()) {
            return "Join a multiplayer server";
        }
        if (labySession != null) {
            if (labySession.isClosed()) {
                return labySession.lastServerMessage != null && !labySession.lastServerMessage.isEmpty()
                        ? labySession.lastServerMessage : "LabyMod disconnected";
            }
            return labySession.connected ? "LabyMod connected" : "Connecting to LabyMod";
        }
        if (session != null) {
            return session.closed ? "Simple Voice Chat disconnected" : session.connected
                    ? "Simple Voice Chat connected" : "Connecting to Simple Voice Chat";
        }
        return settings.backend == VoiceChatSettings.Backend.SVC ? "Waiting for Simple Voice Chat on the server"
                : "Sign in with a Minecraft account for LabyMod";
    }

    private boolean captureMicrophone(Minecraft minecraft) {
        if (settings.muted) {
            return false;
        }
        if (settings.voiceActivation) {
            return true;
        }
        return Display.isActive() && minecraft.inGameHasFocus && minecraft.currentScreen == null
                && GameSettings.isKeyDown(minecraft.gameSettings.keyBindVoiceChat);
    }

    public void close() {
        closeSessions();
        svcOffer = null;
    }

    private void closeSessions() {
        if (labySession != null) {
            labySession.close();
            labySession = null;
        }
        if (session != null) {
            session.close();
            session = null;
        }
        announced = false;
        labyFailureReported = false;
        announcedMute = null;
    }

    private static VoiceChatAudio.Position audioPosition(EntityPlayer player) {
        return new VoiceChatAudio.Position(player.posX, player.posY + player.getEyeHeight(), player.posZ);
    }

    private void send(String channel, PacketBuffer payload) {
        connection.sendPacket(new C17PacketCustomPayload(channel, payload));
    }
}
