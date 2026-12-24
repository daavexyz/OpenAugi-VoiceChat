package net.augustus.voicechat;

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
import java.util.concurrent.atomic.AtomicLong;

/** Runs the supplied LabyMod client library on its required Java runtime. */
public final class LabyVoiceBridge {
    private static final long SEND_STATUS_INTERVAL = TimeUnit.MILLISECONDS.toNanos(200);
    private static final int AUDIO_QUEUE_CAPACITY = 512;
    private final DataOutputStream output;
    private final VoiceClient client = new VoiceClient();
    private final ArrayBlockingQueue<String> authResponses = new ArrayBlockingQueue<>(1);
    private final ArrayBlockingQueue<AudioMessage> audioQueue = new ArrayBlockingQueue<>(AUDIO_QUEUE_CAPACITY);
    private final AtomicLong muteUntil = new AtomicLong();
    private final AtomicLong visibleAfter = new AtomicLong();
    private volatile boolean audioWriterRunning;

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
        Thread audioWriter = startAudioWriter();
        try {
            client.setListener(new VoiceClientListenerAdapter() {
                @Override
                public void onAuthenticated(boolean staff) {
                    client.sendSubscribeChannels();
                    client.sendSwitchServer(host, port);
                    visibleAfter.set(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500));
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
                        checkMuteMeta(selfUuid, player, meta, false);
                    }
                }

                @Override
                public void onUpdateMeta(UUID player, JsonObject meta) {
                    if (player != null) {
                        checkMuteMeta(selfUuid, player, meta, true);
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
                    if (player == null || frame == null || frame.length < Long.BYTES || frame.length > LabyVoicePipe.MAX_FRAME_SIZE) {
                        return;
                    }
                    if (!audioWriterRunning) {
                        return;
                    }
                    AudioMessage audio = new AudioMessage(player, frame.clone());
                    if (!audioQueue.offer(audio)) {
                        audioQueue.poll();
                        audioQueue.offer(audio);
                    }
                }
            });
            client.setAuthenticator(AuthenticationMethod.MOJANG, this::authenticate);
            client.connect(new InetSocketAddress("voice.labymod.net", 8066), AuthenticationMethod.MOJANG);

            long lastSentStatus = System.nanoTime() - SEND_STATUS_INTERVAL;
            for (int message = input.read(); message != -1; message = input.read()) {
                switch (message) {
                    case LabyVoicePipe.AUTH_RESULT -> authResponses.offer(input.readUTF());
                    case LabyVoicePipe.VISIBLE_PLAYERS, LabyVoicePipe.FULL_VISIBILITY -> {
                        int count = input.readUnsignedShort();
                        if (count > LabyVoicePipe.MAX_PLAYERS) {
                            throw new IOException("Invalid visible-player count");
                        }
                        UUID[] players = new UUID[count];
                        for (int i = 0; i < count; i++) {
                            players[i] = LabyVoicePipe.readPlayer(input);
                        }
                        if (client.isConnected() && client.isAuthenticated() && System.nanoTime() - visibleAfter.get() >= 0) {
                            if (message == LabyVoicePipe.FULL_VISIBILITY) {
                                client.forceFullVisibleUpdate(players);
                            } else {
                                client.sendVisiblePlayers(players);
                            }
                        }
                    }
                    case LabyVoicePipe.REQUEST_MUTE_STATUS -> {
                        if (client.isConnected() && client.isAuthenticated()) {
                            client.requestMetaUpdate(selfUuid);
                        }
                    }
                    case LabyVoicePipe.SEND_AUDIO -> {
                        byte[] frame = LabyVoicePipe.readAudio(input);
                        if (client.isConnected() && client.isAuthenticated() && System.currentTimeMillis() >= muteUntil.get()) {
                            client.sendAudioChunk(frame);
                            long now = System.nanoTime();
                            if (frame.length > Long.BYTES && now - lastSentStatus >= SEND_STATUS_INTERVAL) {
                                sendStatus(LabyVoicePipe.AUDIO_SUBMITTED);
                                lastSentStatus = now;
                            }
                        }
                    }
                    case LabyVoicePipe.STOP -> {
                        return;
                    }
                    default -> throw new IOException("Unknown LabyMod bridge message");
                }
            }
        } finally {
            stopAudioWriter(audioWriter);
        }
    }

    private Thread startAudioWriter() {
        audioWriterRunning = true;
        Thread writer = new Thread(this::writeAudioLoop, "LabyMod voice audio writer");
        writer.setDaemon(true);
        writer.start();
        return writer;
    }

    private void writeAudioLoop() {
        try {
            while (audioWriterRunning) {
                AudioMessage audio = audioQueue.poll(100, TimeUnit.MILLISECONDS);
                if (audio == null || !audioWriterRunning) {
                    continue;
                }
                synchronized (output) {
                    try {
                        output.writeByte(LabyVoicePipe.RECEIVE_AUDIO);
                        LabyVoicePipe.writePlayer(output, audio.player());
                        LabyVoicePipe.writeAudio(output, audio.frame());
                        output.flush();
                    } catch (IOException ignored) {
                        // Closing the Minecraft process closes the pipe.
                    }
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void stopAudioWriter(Thread writer) {
        audioWriterRunning = false;
        audioQueue.clear();
        writer.interrupt();
        try {
            writer.join(TimeUnit.SECONDS.toMillis(1));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private record AudioMessage(UUID player, byte[] frame) {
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

    private void checkMuteMeta(UUID selfUuid, UUID player, JsonObject meta, boolean update) {
        if (meta == null) {
            return;
        }

        long now = System.currentTimeMillis();
        long expiresAt = 0;
        String reason = "";
        JsonElement list = meta.get("mutes");
        if (list != null && list.isJsonArray()) {
            for (JsonElement element : list.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject mute = element.getAsJsonObject();
                long end = timestamp(mute.get("time_end"));
                if (end > now && end > expiresAt && string(mute.get("unmuted_by_name")).isBlank()) {
                    expiresAt = end;
                    reason = string(mute.get("reason"));
                }
            }
        } else if (list == null && meta.has("mute_time_end")) {
            long end = timestamp(meta.get("mute_time_end"));
            if (end > now) {
                expiresAt = end;
                reason = string(meta.get("mute_reason"));
            }
        }
        // Discovery can omit private moderation data. Only an explicit meta update can clear it.
        if (expiresAt == 0 && !update) {
            return;
        }
        if (expiresAt == 0 && (list != null && !list.isJsonArray()
                || list == null && meta.has("mute_time_end") && timestamp(meta.get("mute_time_end")) < 0)) {
            return;
        }

        if (selfUuid.equals(player)) {
            muteUntil.set(expiresAt);
        }
        synchronized (output) {
            try {
                output.writeByte(LabyVoicePipe.MUTE_STATUS);
                LabyVoicePipe.writePlayer(output, player);
                output.writeLong(expiresAt);
                output.writeUTF(reason.replaceAll("[\\p{Cntrl}§]", " ").strip());
                output.flush();
            } catch (IOException ignored) {
                // Closing the Minecraft process closes the pipe.
            }
        }
    }

    private static long timestamp(JsonElement value) {
        try {
            return value == null || !value.isJsonPrimitive() ? -1 : Long.parseLong(value.getAsString());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return "";
        }
        String text = value.getAsString();
        return text.length() <= 240 ? text : text.substring(0, 240);
    }
}
