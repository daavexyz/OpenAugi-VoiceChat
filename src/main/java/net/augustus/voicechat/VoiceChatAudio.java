package net.augustus.voicechat;

import de.maxhenkel.voicechat.concentus.OpusApplication;
import de.maxhenkel.voicechat.concentus.OpusDecoder;
import de.maxhenkel.voicechat.concentus.OpusEncoder;
import de.maxhenkel.voicechat.concentus.OpusException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static net.augustus.voicechat.VoiceChatDevices.MONO;
import static net.augustus.voicechat.VoiceChatDevices.RATE;
import static net.augustus.voicechat.VoiceChatDevices.STEREO;

final class VoiceChatAudio {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");
    private static final int FRAME_SAMPLES = 960;
    private static final long SPEAKING_HOLD_NANOS = TimeUnit.MILLISECONDS.toNanos(550);
    private static final long VOICE_PRESENCE_HOLD_NANOS = TimeUnit.MINUTES.toNanos(5);

    static final class Position {
        final double x;
        final double y;
        final double z;

        Position(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        boolean isFinite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    static final class Scene {
        final Position listener;
        final double yaw;
        final Map<UUID, Position> players;

        Scene(Position listener, double yaw, Map<UUID, Position> players) {
            this.listener = listener;
            this.yaw = yaw;
            this.players = players;
        }
    }

    static final class Sound {
        final UUID channel;
        final UUID sender;
        final int type;
        final Position position;
        final byte[] opus;
        final long sequence;
        final float distance;

        Sound(UUID channel, UUID sender, int type, Position position, byte[] opus, long sequence, float distance) {
            this.channel = channel;
            this.sender = sender;
            this.type = type;
            this.position = position;
            this.opus = opus;
            this.sequence = sequence;
            this.distance = distance;
        }
    }

    private static final class Stream {
        final OpusDecoder decoder = new OpusDecoder(RATE, 1);
        final TreeMap<Long, Sound> pending = new TreeMap<>();
        long lastReceived;
        long lastPlayed = Long.MIN_VALUE;

        Stream() throws OpusException {
        }

        void enqueue(Sound sound) {
            lastReceived = System.nanoTime();
            if (sound.sequence > lastPlayed) {
                pending.put(sound.sequence, sound);
                if (pending.size() > 5) {
                    pending.pollFirstEntry();
                }
            }
        }

        Sound next() {
            Map.Entry<Long, Sound> entry = pending.pollFirstEntry();
            if (entry == null) {
                return null;
            }
            lastPlayed = entry.getKey();
            return entry.getValue();
        }
    }

    @FunctionalInterface
    interface MicrophoneSender {
        void send(byte[] opus, int size, long sequence) throws IOException, GeneralSecurityException;
    }

    private final BooleanSupplier closed;
    private final MicrophoneSender microphoneSender;
    private final int opusLimit;
    private final ArrayBlockingQueue<Sound> incoming = new ArrayBlockingQueue<>(256);
    private final Object microphoneSignal = new Object();
    private final Map<UUID, Long> lastSpoken = new ConcurrentHashMap<>();
    private final Map<UUID, Long> voicePresence = new ConcurrentHashMap<>();
    private final Set<UUID> discoveredPlayers = ConcurrentHashMap.newKeySet();
    private volatile VoiceChatDevices.MicrophoneInput microphone;
    private volatile SourceDataLine speakers;
    private volatile boolean talking;
    private volatile boolean transmitting;
    private volatile boolean inputUnavailable;
    private volatile boolean outputUnavailable;
    private volatile VoiceChatSettings settings = new VoiceChatSettings();
    private volatile Scene scene = new Scene(null, 0, Collections.emptyMap());

    VoiceChatAudio(BooleanSupplier closed, MicrophoneSender microphoneSender, int opusLimit) {
        this.closed = closed;
        this.microphoneSender = microphoneSender;
        this.opusLimit = opusLimit;
    }

    void start() {
        VoiceChatSession.startWorker("Voice chat microphone", this::capture);
        VoiceChatSession.startWorker("Voice chat playback", this::play);
    }

    void update(Scene scene, boolean talking) {
        this.scene = scene;
        if (!talking) {
            transmitting = false;
        }
        if (this.talking != talking) {
            synchronized (microphoneSignal) {
                this.talking = talking;
                microphoneSignal.notifyAll();
            }
        }
    }

    void configure(VoiceChatSettings settings) {
        synchronized (microphoneSignal) {
            if (!settings.microphone.equals(this.settings.microphone)) {
                inputUnavailable = false;
            }
            if (!settings.speaker.equals(this.settings.speaker)) {
                outputUnavailable = false;
            }
            this.settings = settings;
            microphoneSignal.notifyAll();
        }
    }

    void pauseMicrophone() {
        update(scene, false);
    }

    boolean isTransmitting() {
        return transmitting;
    }

    String deviceError() {
        if (inputUnavailable && !settings.muted) {
            return "Microphone unavailable";
        }
        return outputUnavailable && settings.speakerVolume > 0 ? "Speaker unavailable" : null;
    }

    void markSilent(UUID player) {
        lastSpoken.remove(player);
        incoming.removeIf(sound -> player.equals(sound.sender));
    }

    boolean isSpeaking(UUID player) {
        Long time = lastSpoken.get(player);
        return time != null && settings.playerAudio(player).gain() > 0
                && System.nanoTime() - time < SPEAKING_HOLD_NANOS;
    }

    void markDiscovered(UUID player) {
        if (player != null) {
            discoveredPlayers.add(player);
        }
    }

    void markDisappeared(UUID player) {
        if (player != null) {
            discoveredPlayers.remove(player);
        }
    }

    boolean hasVoicePresence(UUID player) {
        if (discoveredPlayers.contains(player)) {
            return true;
        }
        Long time = voicePresence.get(player);
        return time != null && System.nanoTime() - time < VOICE_PRESENCE_HOLD_NANOS;
    }

    void enqueue(Sound sound) {
        // A decoded frame can have a very low PCM peak after Opus decoding,
        // especially with quiet microphones. Track activity when a real voice
        // packet arrives so the speaking icon does not depend on audibility.
        if (sound.opus.length > 0) {
            long now = System.nanoTime();
            lastSpoken.put(sound.sender, now);
            voicePresence.put(sound.sender, now);
        }
        incoming.offer(sound);
    }

    private void capture() {
        long sequence = 0;
        byte[] pcm = new byte[FRAME_SAMPLES * MONO.getFrameSize()];
        byte[] compressed = new byte[opusLimit];
        try {
            while (!closed.getAsBoolean()) {
                synchronized (microphoneSignal) {
                    while (!talking && !closed.getAsBoolean()) {
                        microphoneSignal.wait();
                    }
                }
                if (closed.getAsBoolean()) {
                    return;
                }
                String inputDevice = settings.microphone;
                boolean musicEncoding = settings.musicEncoding;
                try (VoiceChatDevices.MicrophoneInput input = VoiceChatDevices.microphone(inputDevice, pcm.length * 3)) {
                    VoiceChatEffects.Microphone effects = new VoiceChatEffects.Microphone();
                    OpusEncoder encoder = new OpusEncoder(RATE, 1, musicEncoding
                            ? OpusApplication.OPUS_APPLICATION_AUDIO : OpusApplication.OPUS_APPLICATION_VOIP);
                    microphone = input;
                    if (closed.getAsBoolean() || !talking) {
                        continue;
                    }
                    boolean sentAudio = false;
                    int hangover = 0;
                    while (talking && !closed.getAsBoolean() && settings.microphone.equals(inputDevice)
                            && settings.musicEncoding == musicEncoding && input.read(pcm) == pcm.length) {
                        inputUnavailable = false;
                        VoiceChatSettings current = settings;
                        if (!talking || closed.getAsBoolean() || current.muted) {
                            break;
                        }
                        int peak = effects.process(pcm, current);
                        if (peak >= current.threshold) {
                            hangover = 9;
                        }
                        if (current.voiceActivation && hangover-- <= 0) {
                            transmitting = false;
                            hangover = 0;
                            if (sentAudio) {
                                microphoneSender.send(compressed, 0, sequence++);
                                encoder.resetState();
                                sentAudio = false;
                            }
                            continue;
                        }
                        int length = encoder.encode(pcm, 0, FRAME_SAMPLES, compressed, 0, compressed.length);
                        if (talking && !closed.getAsBoolean() && length > 0) {
                            microphoneSender.send(compressed, length, sequence++);
                            sentAudio = true;
                            transmitting = true;
                        }
                    }
                    if (sentAudio && !closed.getAsBoolean()) {
                        microphoneSender.send(compressed, 0, sequence++);
                    }
                } catch (LineUnavailableException | IllegalArgumentException | SecurityException ex) {
                    if (!closed.getAsBoolean() && talking && settings.microphone.equals(inputDevice)) {
                        if (!inputUnavailable) {
                            LOGGER.warn("Could not read the selected microphone", ex);
                        }
                        inputUnavailable = true;
                        synchronized (microphoneSignal) {
                            if (talking && !closed.getAsBoolean() && settings.microphone.equals(inputDevice)) {
                                microphoneSignal.wait(2000);
                            }
                        }
                    }
                } finally {
                    microphone = null;
                    transmitting = false;
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | GeneralSecurityException | OpusException ex) {
            if (!closed.getAsBoolean()) {
                LOGGER.warn("Voice chat microphone stopped", ex);
            }
        }
    }

    private void play() {
        Map<UUID, Stream> streams = new HashMap<>();
        short[] mono = new short[FRAME_SAMPLES];
        int[] mixed = new int[FRAME_SAMPLES * 2];
        byte[] stereo = new byte[mixed.length * 2];
        VoiceChatEffects.Playback effects = new VoiceChatEffects.Playback();
        String outputDevice = "";
        long nextOutputAttempt = System.nanoTime();
        long lastIndicatorCleanup = System.nanoTime();
        try {
            while (!closed.getAsBoolean()) {
                Sound first = incoming.poll(20, TimeUnit.MILLISECONDS);
                if (first != null) {
                    queue(streams, first);
                    for (int count = 0; count < 255; count++) {
                        Sound sound = incoming.poll();
                        if (sound == null) {
                            break;
                        }
                        queue(streams, sound);
                    }
                }

                Arrays.fill(mixed, 0);
                boolean playing = false;
                Iterator<Stream> iterator = streams.values().iterator();
                long now = System.nanoTime();
                if (now - lastIndicatorCleanup > TimeUnit.SECONDS.toNanos(1)) {
                    lastSpoken.values().removeIf(time -> now - time >= SPEAKING_HOLD_NANOS);
                    voicePresence.values().removeIf(time -> now - time >= VOICE_PRESENCE_HOLD_NANOS);
                    lastIndicatorCleanup = now;
                }
                while (iterator.hasNext()) {
                    Stream stream = iterator.next();
                    Sound sound = stream.next();
                    if (sound != null) {
                        playing |= mix(stream, sound, mono, mixed);
                    } else if (now - stream.lastReceived > TimeUnit.SECONDS.toNanos(1)) {
                        iterator.remove();
                    }
                }
                VoiceChatSettings current = settings;
                if (!outputDevice.equals(current.speaker)) {
                    if (speakers != null) {
                        speakers.close();
                        speakers = null;
                    }
                    outputDevice = current.speaker;
                    nextOutputAttempt = now;
                }
                if (playing && current.speakerVolume > 0 && !closed.getAsBoolean()
                        && (speakers != null || now - nextOutputAttempt >= 0)) {
                    if (speakers == null) {
                        outputDevice = current.speaker;
                        try {
                            SourceDataLine output = VoiceChatDevices.speaker(outputDevice);
                            speakers = output;
                            if (closed.getAsBoolean()) {
                                return;
                            }
                            output.open(STEREO, stereo.length * 3);
                            output.start();
                            outputUnavailable = false;
                        } catch (LineUnavailableException | IllegalArgumentException | SecurityException ex) {
                            if (speakers != null) {
                                speakers.close();
                                speakers = null;
                            }
                            nextOutputAttempt = now + TimeUnit.SECONDS.toNanos(2);
                            if (!closed.getAsBoolean() && settings.speaker.equals(outputDevice)) {
                                if (!outputUnavailable) {
                                    LOGGER.warn("Could not open the selected speaker", ex);
                                }
                                outputUnavailable = true;
                            }
                            continue;
                        }
                    }
                    effects.process(mixed, stereo, current);
                    speakers.write(stereo, 0, stereo.length);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IllegalArgumentException | SecurityException | OpusException ex) {
            if (!closed.getAsBoolean()) {
                LOGGER.warn("Voice chat playback stopped", ex);
            }
        } finally {
            SourceDataLine output = speakers;
            if (output != null) {
                output.close();
            }
        }
    }

    private static void queue(Map<UUID, Stream> streams, Sound sound) throws OpusException {
        Stream stream = streams.get(sound.channel);
        if (stream == null) {
            if (streams.size() >= 64) {
                return;
            }
            stream = new Stream();
            streams.put(sound.channel, stream);
        }
        stream.enqueue(sound);
    }

    private boolean mix(Stream stream, Sound sound, short[] samples, int[] mixed) {
        if (sound.opus.length == 0) {
            stream.decoder.resetState();
            return false;
        }
        int count;
        try {
            count = stream.decoder.decode(sound.opus, 0, sound.opus.length, samples, 0, FRAME_SAMPLES, false);
        } catch (OpusException ex) {
            stream.decoder.resetState();
            return false;
        }
        double volume = settings.playerAudio(sound.sender).gain();
        if (volume == 0) {
            return false;
        }
        double pan = 0;
        if (sound.type != VoiceChatProtocol.STATIC_SOUND) {
            Scene current = scene;
            Position position = sound.type == VoiceChatProtocol.ENTITY_SOUND ? current.players.get(sound.sender) : sound.position;
            if (position == null || current.listener == null) {
                return false;
            }
            double dx = position.x - current.listener.x;
            double dy = position.y - current.listener.y;
            double dz = position.z - current.listener.z;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            volume *= Math.max(0, 1 - distance / sound.distance);
            double horizontalDistance = Math.hypot(dx, dz);
            if (horizontalDistance > 0) {
                pan = (-Math.cos(current.yaw) * dx - Math.sin(current.yaw) * dz) / horizontalDistance;
                pan = Math.max(-1, Math.min(1, pan));
            }
        }
        if (volume == 0) {
            return false;
        }
        double left = volume * Math.sqrt((1 - pan) / 2);
        double right = volume * Math.sqrt((1 + pan) / 2);
        for (int i = 0; i < count; i++) {
            mixed[2 * i] += (int) (samples[i] * left);
            mixed[2 * i + 1] += (int) (samples[i] * right);
        }
        return true;
    }

    void close() {
        synchronized (microphoneSignal) {
            talking = false;
            microphoneSignal.notifyAll();
        }
        transmitting = false;
        VoiceChatDevices.MicrophoneInput input = microphone;
        if (input != null) {
            input.close();
        }
        SourceDataLine output = speakers;
        if (output != null) {
            output.close();
        }
    }
}
