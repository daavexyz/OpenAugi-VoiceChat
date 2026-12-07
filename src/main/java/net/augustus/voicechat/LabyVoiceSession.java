package net.augustus.voicechat;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import net.minecraft.util.Session;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class LabyVoiceSession implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");
    private static final String BRIDGE_RESOURCE = "/openaugi-laby-voice-bridge.jar";

    private static final long SEND_ACTIVITY_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    static final class Mute {
        final long expiresAt;
        final String reason;

        Mute(long expiresAt, String reason) {
            this.expiresAt = expiresAt;
            this.reason = reason;
        }

        boolean isActive(long now) {
            return expiresAt > now;
        }

        String remaining(long now) {
            if (expiresAt == Long.MAX_VALUE) {
                return "Permanent";
            }
            long seconds = Math.max(0, expiresAt - now) / 1000;
            long minutes = seconds / 60;
            if (minutes >= 1440) {
                return minutes / 1440 + "d " + (minutes / 60) % 24 + "h";
            }
            if (minutes >= 60) {
                return minutes / 60 + "h " + minutes % 60 + "m";
            }
            return minutes > 0 ? minutes + "m" : seconds + "s";
        }

        String detail(long now) {
            String duration = remaining(now);
            return reason.isEmpty() ? duration : reason + " (" + duration + ")";
        }
    }

    private final InetSocketAddress server;
    private final MinecraftSessionService sessionService;
    private final Session account;
    private final UUID selfId;
    private final Path gameDirectory;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ArrayBlockingQueue<byte[]> outgoingAudio = new ArrayBlockingQueue<>(8);
    final ConcurrentLinkedQueue<String> serverMessages = new ConcurrentLinkedQueue<>();
    volatile String lastServerMessage;
    private final Map<UUID, Mute> mutes = new ConcurrentHashMap<>();
    private volatile long transmitAfter;
    private volatile long lastSubmitted = System.nanoTime() - SEND_ACTIVITY_NANOS;
    final VoiceChatAudio audio = new VoiceChatAudio(closed::get, this::sendMicrophone, LabyVoicePipe.MAX_OPUS_SIZE);
    private volatile Set<UUID> visible = Collections.emptySet();
    private volatile Process bridge;
    volatile boolean connected;
    volatile int voiceDistance = 48;

    LabyVoiceSession(InetSocketAddress server, MinecraftSessionService sessionService, Session account, Path gameDirectory) {
        this.server = server;
        this.sessionService = sessionService;
        this.account = account;
        this.selfId = account.getProfile().getId();
        this.gameDirectory = gameDirectory;
    }

    void start() {
        VoiceChatSession.startWorker("LabyMod voice bridge", this::run);
    }

    boolean isClosed() {
        return closed.get();
    }

    void update(VoiceChatAudio.Scene scene, boolean talking) {
        audio.update(scene, talking && canSendAudio());
        visible = scene.players.keySet();
    }

    Mute ownMute() {
        return muteFor(selfId);
    }

    Mute muteFor(UUID player) {
        Mute mute = mutes.get(player);
        if (mute != null && !mute.isActive(System.currentTimeMillis())) {
            mutes.remove(player, mute);
            return null;
        }
        return mute;
    }

    boolean isSubmittingAudio() {
        return canSendAudio() && audio.isTransmitting()
                && System.nanoTime() - lastSubmitted < SEND_ACTIVITY_NANOS;
    }

    private boolean canSendAudio() {
        return connected && !closed.get() && System.nanoTime() - transmitAfter >= 0 && ownMute() == null;
    }

    private void updateMute(UUID player, long expiresAt, String reason) {
        if (expiresAt <= System.currentTimeMillis()) {
            mutes.remove(player);
            return;
        }

        mutes.put(player, new Mute(expiresAt, reason));
        if (selfId.equals(player)) {
            outgoingAudio.clear();
            audio.pauseMicrophone();
        } else {
            audio.markSilent(player);
        }
    }

    private void run() {
        Path jar = null;
        Process process = null;
        try (InputStream resource = LabyVoiceSession.class.getResourceAsStream(BRIDGE_RESOURCE)) {
            if (resource == null) {
                throw new IOException("Missing " + BRIDGE_RESOURCE);
            }
            Path java = LabyVoiceJava.find(gameDirectory);
            if (closed.get()) {
                return;
            }
            if (java == null) {
                lastServerMessage = "Java 25+ required. Set OPENAUGI_JAVA25 to its java executable.";
                LOGGER.warn(lastServerMessage);
                return;
            }
            jar = Files.createTempFile("openaugi-laby-voice-", ".jar");
            Files.copy(resource, jar, StandardCopyOption.REPLACE_EXISTING);
            if (closed.get()) {
                return;
            }
            LOGGER.info("Starting LabyMod voice bridge with {}", java);
            process = new ProcessBuilder(java.toString(), "-jar", jar.toString())
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start();
            bridge = process;
            if (closed.get()) {
                return;
            }
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(process.getInputStream()));
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(process.getOutputStream()))) {
                output.writeByte(LabyVoicePipe.CONNECT);
                output.writeUTF(server.getHostString());
                output.writeShort(server.getPort());
                LabyVoicePipe.writePlayer(output, selfId);
                output.flush();
                VoiceChatSession.startWorker("LabyMod voice output", () -> writeAudioAndPlayers(output));
                readBridge(input, output);
            }
        } catch (IOException ex) {
            if (!closed.get()) {
                LOGGER.warn("LabyMod Voice Chat failed", ex);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            close();
            if (process != null) {
                try {
                    if (!process.waitFor(1, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        process.waitFor(1, TimeUnit.SECONDS);
                    }
                } catch (InterruptedException ex) {
                    process.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
            }
            if (jar != null) {
                try {
                    Files.deleteIfExists(jar);
                } catch (IOException ex) {
                    jar.toFile().deleteOnExit();
                }
            }
        }
    }

    private void readBridge(DataInputStream input, DataOutputStream output) throws IOException {
        while (!closed.get()) {
            switch (input.readUnsignedByte()) {
                case LabyVoicePipe.AUTH_REQUEST:
                    String username = authenticate(input.readUTF());
                    synchronized (output) {
                        output.writeByte(LabyVoicePipe.AUTH_RESULT);
                        output.writeUTF(username);
                        output.flush();
                    }
                    break;
                case LabyVoicePipe.CONNECTED:
                    if (!connected) {
                        transmitAfter = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(600);
                        connected = true;
                        audio.start();
                    }
                    break;
                case LabyVoicePipe.RECEIVE_AUDIO:
                    UUID sender = LabyVoicePipe.readPlayer(input);
                    ByteBuffer frame = ByteBuffer.wrap(LabyVoicePipe.readAudio(input));
                    long sequence = frame.getLong();
                    byte[] opus = new byte[frame.remaining()];
                    frame.get(opus);
                    if (muteFor(sender) == null) {
                        audio.enqueue(new VoiceChatAudio.Sound(sender, sender, VoiceChatProtocol.ENTITY_SOUND,
                                null, opus, sequence, voiceDistance));
                    }
                    break;
                case LabyVoicePipe.PLAYER_DISCOVERED:
                    audio.markDiscovered(LabyVoicePipe.readPlayer(input));
                    break;
                case LabyVoicePipe.PLAYER_DISAPPEARED:
                    UUID disappeared = LabyVoicePipe.readPlayer(input);
                    if (!selfId.equals(disappeared)) {
                        mutes.remove(disappeared);
                        audio.markDisappeared(disappeared);
                    }
                    break;
                case LabyVoicePipe.SERVER_MESSAGE:
                    String msg = input.readUTF();
                    lastServerMessage = msg;
                    serverMessages.offer(msg);
                    break;
                case LabyVoicePipe.MUTE_STATUS:
                    updateMute(LabyVoicePipe.readPlayer(input), input.readLong(), input.readUTF());
                    break;
                case LabyVoicePipe.AUDIO_SUBMITTED:
                    lastSubmitted = System.nanoTime();
                    break;
                case LabyVoicePipe.DISCONNECTED:
                    return;
                default:
                    throw new IOException("Unknown LabyMod voice message");
            }
        }
    }

    private String authenticate(String challenge) {
        if (closed.get() || !challenge.matches("-?[0-9a-f]{1,40}")) {
            return "";
        }
        try {
            sessionService.joinServer(account.getProfile(), account.getToken(), challenge);
            return account.getUsername();
        } catch (AuthenticationException ex) {
            LOGGER.warn("Minecraft account authentication for LabyMod Voice Chat failed");
            return "";
        }
    }

    private void writeAudioAndPlayers(DataOutputStream output) {
        Set<UUID> sent = Collections.emptySet();
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        long nextVisibility = 0;
        long nextFullVisibility = 0;
        long nextMuteRequest = 0;
        boolean initialSync = true;
        try {
            while (!closed.get()) {
                byte[] audioFrame = outgoingAudio.poll(100, TimeUnit.MILLISECONDS);
                if (closed.get()) {
                    break;
                }
                long now = System.nanoTime();
                if (!connected) {
                    if (now - deadline >= 0) {
                        throw new IOException("Timed out connecting to LabyMod Voice Chat");
                    }
                    continue;
                }
                if (initialSync) {
                    // Let the voice service process the Minecraft server switch before sending the first roster.
                    nextVisibility = transmitAfter;
                    nextFullVisibility = nextVisibility;
                    nextMuteRequest = nextVisibility;
                    initialSync = false;
                }

                synchronized (output) {
                    Set<UUID> players = visible;
                    boolean full = now - nextFullVisibility >= 0;
                    if (now - nextVisibility >= 0 && (full || !sent.equals(players))) {
                        List<UUID> snapshot = new ArrayList<>(players);
                        Collections.sort(snapshot);
                        if (snapshot.size() >= LabyVoicePipe.MAX_PLAYERS) {
                            snapshot = snapshot.subList(0, LabyVoicePipe.MAX_PLAYERS - 1);
                        }
                        output.writeByte(full ? LabyVoicePipe.FULL_VISIBILITY : LabyVoicePipe.VISIBLE_PLAYERS);
                        output.writeShort(snapshot.size() + 1);
                        LabyVoicePipe.writePlayer(output, selfId);
                        for (UUID player : snapshot) {
                            LabyVoicePipe.writePlayer(output, player);
                        }
                        sent = players;
                        nextVisibility = now + TimeUnit.MILLISECONDS.toNanos(200);
                        if (full) {
                            nextFullVisibility = now + TimeUnit.SECONDS.toNanos(30);
                        }
                    }
                    if (now - nextMuteRequest >= 0) {
                        output.writeByte(LabyVoicePipe.REQUEST_MUTE_STATUS);
                        nextMuteRequest = now + TimeUnit.SECONDS.toNanos(15);
                    }
                    if (audioFrame != null && canSendAudio()) {
                        output.writeByte(LabyVoicePipe.SEND_AUDIO);
                        LabyVoicePipe.writeAudio(output, audioFrame);
                    }
                    output.flush();
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            if (!closed.get()) {
                LOGGER.warn("LabyMod Voice Chat stopped", ex);
            }
        } finally {
            close();
            synchronized (output) {
                try {
                    output.writeByte(LabyVoicePipe.STOP);
                    output.flush();
                } catch (IOException ignored) {
                    // The voice process has already stopped.
                }
            }
        }
    }

    private void sendMicrophone(byte[] opus, int length, long sequence) {
        if (canSendAudio()) {
            ByteBuffer frame = ByteBuffer.allocate(Long.BYTES + length);
            frame.putLong(sequence);
            frame.put(opus, 0, length);
            byte[] data = frame.array();
            if (!outgoingAudio.offer(data)) {
                outgoingAudio.poll();
                outgoingAudio.offer(data);
            }
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            audio.close();
            Process process = bridge;
            if (process != null) {
                VoiceChatSession.startWorker("LabyMod voice shutdown", () -> {
                    try {
                        if (!process.waitFor(1, TimeUnit.SECONDS)) {
                            process.destroyForcibly();
                        }
                    } catch (InterruptedException ex) {
                        process.destroyForcibly();
                        Thread.currentThread().interrupt();
                    }
                });
            }
        }
    }
}
