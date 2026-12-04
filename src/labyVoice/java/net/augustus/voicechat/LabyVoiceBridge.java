package net.augustus.voicechat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.labymod.voice.client.VoiceClient;
import net.labymod.voice.client.auth.AuthenticationResponse;
import net.labymod.voice.client.listener.VoiceClientListenerAdapter;
import net.labymod.voice.protocol.type.AuthenticationMethod;
import net.labymod.voice.protocol.type.DisconnectType;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Runs the supplied LabyMod client library on its required Java runtime. */
public final class LabyVoiceBridge {
    private final DataOutputStream output;
    private final VoiceClient client = new VoiceClient();
    private final ArrayBlockingQueue<String> authResponses = new ArrayBlockingQueue<>(1);

    private LabyVoiceBridge(DataOutputStream output) {
        this.output = output;
    }

    public static void main(String[] args) throws IOException {
        DataOutputStream output = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(System.in))) {
            LabyVoiceBridge bridge = new LabyVoiceBridge(output);
            try {
                bridge.run(input);
            } catch (EOFException ignored) {
                // The Minecraft process closed its end of the pipe.
            } finally {
                bridge.client.shutdown = true;
                bridge.authResponses.offer("");
                bridge.client.stop("Minecraft disconnected");
            }
        }
    }

    private void run(DataInputStream input) throws IOException {
        if (input.readUnsignedByte() != LabyVoicePipe.CONNECT) {
            throw new IOException("Expected LabyMod connection parameters");
        }
        String host = input.readUTF();
        int port = input.readUnsignedShort();
        UUID selfUuid = LabyVoicePipe.readPlayer(input);
        client.setListener(new VoiceClientListenerAdapter() {
            @Override
            public void onAuthenticated(boolean staff) {
                client.sendSubscribeChannels();
                client.sendSwitchServer(host, port);
                if (selfUuid != null) {
                    client.requestMetaUpdate(selfUuid);
                }
                sendStatus(LabyVoicePipe.CONNECTED);
            }

            @Override
            public void onDisconnected(DisconnectType type, String reason) {
                String msg = (type != null ? type.name() : "DISCONNECTED")
                        + (reason != null && !reason.isEmpty() ? ": " + reason : "");
                sendServerMessage(msg);
                sendStatus(LabyVoicePipe.DISCONNECTED);
            }

            @Override
            public void onWarn(String reason) {
                if (reason != null && !reason.isEmpty()) {
                    sendServerMessage("Warning: " + reason);
                }
            }

            @Override
            public void onChannelAlert(String title, List<String> lines) {
                StringBuilder sb = new StringBuilder();
                if (title != null && !title.isEmpty()) {
                    sb.append(title);
                }
                if (lines != null) {
                    for (String line : lines) {
                        if (line != null && !line.isEmpty()) {
                            if (sb.length() > 0) sb.append(" - ");
                            sb.append(line);
                        }
                    }
                }
                if (sb.length() > 0) {
                    sendServerMessage(sb.toString());
                }
            }

            @Override
            public void onPlayerDiscovered(UUID player, JsonObject meta) {
                if (player != null) {
                    sendPlayerEvent(LabyVoicePipe.PLAYER_DISCOVERED, player);
                    checkMuteMeta(selfUuid, player, meta);
                }
            }

            @Override
            public void onUpdateMeta(UUID player, JsonObject meta) {
                if (player != null) {
                    checkMuteMeta(selfUuid, player, meta);
                }
            }

            @Override
            public void onPlayerDisappeared(UUID player) {
                if (player != null) {
                    sendPlayerEvent(LabyVoicePipe.PLAYER_DISAPPEARED, player);
                }
            }

            @Override
            public void onAudioReceived(UUID player, byte[] frame) {
                if (frame == null || frame.length < Long.BYTES || frame.length > LabyVoicePipe.MAX_FRAME_SIZE) {
                    return;
                }
                synchronized (output) {
                    try {
                        output.writeByte(LabyVoicePipe.RECEIVE_AUDIO);
                        LabyVoicePipe.writePlayer(output, player);
                        LabyVoicePipe.writeAudio(output, frame);
                        output.flush();
                    } catch (IOException ignored) {
                        // Closing the Minecraft process closes the pipe.
                    }
                }
            }
        });
        client.setAuthenticator(AuthenticationMethod.MOJANG, this::authenticate);
        client.connect(new InetSocketAddress("voice.labymod.net", 8066), AuthenticationMethod.MOJANG);

        for (int message = input.read(); message != -1; message = input.read()) {
            switch (message) {
                case LabyVoicePipe.AUTH_RESULT -> authResponses.offer(input.readUTF());
                case LabyVoicePipe.VISIBLE_PLAYERS -> {
                    int count = input.readUnsignedShort();
                    if (count > LabyVoicePipe.MAX_PLAYERS) {
                        throw new IOException("Invalid visible-player count");
                    }
                    UUID[] players = new UUID[count];
                    for (int i = 0; i < count; i++) {
                        players[i] = LabyVoicePipe.readPlayer(input);
                    }
                    if (client.isConnected() && client.isAuthenticated()) {
                        client.sendVisiblePlayers(players);
                    }
                }
                case LabyVoicePipe.SEND_AUDIO -> {
                    byte[] frame = LabyVoicePipe.readAudio(input);
                    if (client.isConnected() && client.isAuthenticated()) {
                        client.sendAudioChunk(frame);
                    }
                }
                case LabyVoicePipe.STOP -> {
                    return;
                }
                default -> throw new IOException("Unknown LabyMod bridge message");
            }
        }
    }

    private AuthenticationResponse authenticate(String challenge) {
        try {
            synchronized (output) {
                output.writeByte(LabyVoicePipe.AUTH_REQUEST);
                output.writeUTF(challenge);
                output.flush();
            }
            String username = authResponses.poll(20, TimeUnit.SECONDS);
            return username == null || username.isEmpty() ? null : AuthenticationResponse.createMojang(username);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException ex) {
            return null;
        }
    }

    private void sendStatus(int status) {
        synchronized (output) {
            try {
                output.writeByte(status);
                output.flush();
            } catch (IOException ignored) {
                // Closing the Minecraft process closes the pipe.
            }
        }
    }

    private void sendPlayerEvent(int event, UUID player) {
        synchronized (output) {
            try {
                output.writeByte(event);
                LabyVoicePipe.writePlayer(output, player);
                output.flush();
            } catch (IOException ignored) {
                // Closing the Minecraft process closes the pipe.
            }
        }
    }

    private void sendServerMessage(String message) {
        synchronized (output) {
            try {
                output.writeByte(LabyVoicePipe.SERVER_MESSAGE);
                output.writeUTF(message);
                output.flush();
            } catch (IOException ignored) {
                // Closing the Minecraft process closes the pipe.
            }
        }
    }

    private void checkMuteMeta(UUID selfUuid, UUID player, JsonObject meta) {
        if (selfUuid == null || !selfUuid.equals(player) || meta == null) {
            return;
        }
        if (!meta.has("mutes") || !meta.get("mutes").isJsonArray()) {
            sendStatus(LabyVoicePipe.SELF_UNMUTED);
            return;
        }
        long now = System.currentTimeMillis();
        JsonArray mutes = meta.getAsJsonArray("mutes");
        for (JsonElement element : mutes) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject mute = element.getAsJsonObject();
            if (!mute.has("time_end")) {
                continue;
            }
            long timeEnd = mute.get("time_end").getAsLong();
            if (timeEnd > now || timeEnd == Long.MAX_VALUE) {
                String reason = mute.has("reason") && !mute.get("reason").isJsonNull()
                        ? mute.get("reason").getAsString() : "Muted";
                String duration = formatRemaining(timeEnd, now);
                String text = "MUTED " + reason + (duration.isEmpty() ? "" : " (" + duration + ")");
                synchronized (output) {
                    try {
                        output.writeByte(LabyVoicePipe.SELF_MUTED);
                        output.writeUTF(text);
                        output.flush();
                    } catch (IOException ignored) {
                    }
                }
                return;
            }
        }
        sendStatus(LabyVoicePipe.SELF_UNMUTED);
    }

    private static String formatRemaining(long timeEnd, long now) {
        if (timeEnd == Long.MAX_VALUE) {
            return "permanent";
        }
        long totalSeconds = Math.max(0L, (timeEnd - now) / 1000L);
        long days = totalSeconds / 86400L;
        long hours = (totalSeconds % 86400L) / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        if (days > 0) {
            return days + "d" + hours + "h";
        }
        if (hours > 0) {
            return hours + "h" + minutes + "m";
        }
        return Math.max(1L, minutes) + "m";
    }
}
