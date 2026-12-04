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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class LabyVoiceSession implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");
    private static final String BRIDGE_RESOURCE = "/openaugi-laby-voice-bridge.jar";

    private final InetSocketAddress server;
    private final MinecraftSessionService sessionService;
    private final Session account;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ArrayBlockingQueue<byte[]> outgoingAudio = new ArrayBlockingQueue<>(8);
    final ConcurrentLinkedQueue<String> serverMessages = new ConcurrentLinkedQueue<>();
    volatile String lastServerMessage;
    volatile String serverMuteMessage;
    final VoiceChatAudio audio = new VoiceChatAudio(closed::get, this::sendMicrophone, LabyVoicePipe.MAX_OPUS_SIZE);
    private volatile Set<UUID> visible = Collections.emptySet();
    private volatile Process bridge;
    volatile boolean connected;
    volatile int voiceDistance = 48;

    LabyVoiceSession(InetSocketAddress server, MinecraftSessionService sessionService, Session account) {
        this.server = server;
        this.sessionService = sessionService;
        this.account = account;
    }

    void start() {
        VoiceChatSession.startWorker("LabyMod voice bridge", this::run);
    }

    boolean isClosed() {
        return closed.get();
    }

    void update(VoiceChatAudio.Scene scene, boolean talking) {
        audio.update(scene, talking);
        visible = scene.players.keySet();
    }

    private void run() {
        Path jar = null;
        Process process = null;
        try (InputStream resource = LabyVoiceSession.class.getResourceAsStream(BRIDGE_RESOURCE)) {
            if (resource == null) {
                throw new IOException("Missing " + BRIDGE_RESOURCE);
            }
            jar = Files.createTempFile("openaugi-laby-voice-", ".jar");
            Files.copy(resource, jar, StandardCopyOption.REPLACE_EXISTING);
            if (closed.get()) {
                return;
            }
            String java = System.getenv("OPENAUGI_JAVA25");
            process = new ProcessBuilder(java == null || java.isEmpty() ? "java" : java, "-jar", jar.toString())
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
                LabyVoicePipe.writePlayer(output, account.getProfile().getId());
                output.flush();
                VoiceChatSession.startWorker("LabyMod voice output", () -> writeAudioAndPlayers(output));
                readBridge(input, output);
            }
        } catch (IOException ex) {
            if (!closed.get()) {
                LOGGER.warn("LabyMod Voice Chat failed. Check that OPENAUGI_JAVA25 points to Java 25.", ex);
            }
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
                    audio.enqueue(new VoiceChatAudio.Sound(sender, sender, VoiceChatProtocol.ENTITY_SOUND,
                            null, opus, sequence, voiceDistance));
                    break;
                case LabyVoicePipe.PLAYER_DISCOVERED:
                    audio.markDiscovered(LabyVoicePipe.readPlayer(input));
                    break;
                case LabyVoicePipe.PLAYER_DISAPPEARED:
                    audio.markDisappeared(LabyVoicePipe.readPlayer(input));
                    break;
                case LabyVoicePipe.SERVER_MESSAGE:
                    String msg = input.readUTF();
                    lastServerMessage = msg;
                    serverMessages.offer(msg);
                    break;
                case LabyVoicePipe.SELF_MUTED:
                    String muteMsg = input.readUTF();
                    if (!muteMsg.equals(serverMuteMessage)) {
                        serverMuteMessage = muteMsg;
                        serverMessages.offer(muteMsg);
                    }
                    break;
                case LabyVoicePipe.SELF_UNMUTED:
                    serverMuteMessage = null;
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
        long nextVisibility = System.nanoTime();
        try {
            while (!closed.get()) {
                byte[] audioFrame = outgoingAudio.poll(100, TimeUnit.MILLISECONDS);
                if (closed.get()) {
                    break;
                }
                if (!connected) {
                    if (System.nanoTime() - deadline >= 0) {
                        throw new IOException("Timed out connecting to LabyMod Voice Chat");
                    }
                    continue;
                }

                synchronized (output) {
                    if (audioFrame != null) {
                        output.writeByte(LabyVoicePipe.SEND_AUDIO);
                        LabyVoicePipe.writeAudio(output, audioFrame);
                        output.flush();
                    }
                    long now = System.nanoTime();
                    Set<UUID> players = visible;
                    if (now - nextVisibility >= 0 && !sent.equals(players)) {
                        List<UUID> snapshot = new ArrayList<>(players);
                        if (snapshot.size() > LabyVoicePipe.MAX_PLAYERS) {
                            Collections.sort(snapshot);
                            snapshot = snapshot.subList(0, LabyVoicePipe.MAX_PLAYERS);
                        }
                        output.writeByte(LabyVoicePipe.VISIBLE_PLAYERS);
                        output.writeShort(snapshot.size());
                        for (UUID player : snapshot) {
                            LabyVoicePipe.writePlayer(output, player);
                        }
                        output.flush();
                        sent = new HashSet<>(players);
                        nextVisibility = now + TimeUnit.MILLISECONDS.toNanos(200);
                    }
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
        if (!closed.get() && connected) {
            ByteBuffer frame = ByteBuffer.allocate(Long.BYTES + length);
            frame.putLong(sequence);
            frame.put(opus, 0, length);
            outgoingAudio.offer(frame.array());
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
