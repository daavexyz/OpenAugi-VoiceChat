package net.augustus.voicechat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import javax.sound.sampled.LineUnavailableException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

final class PulseMicrophones {
    static final String PREFIX = "pulse:";
    private static final File DEV_NULL = new File("/dev/null");
    private static final Path PACTL = Paths.get("/usr/bin/pactl");
    private static final Path PAREC = Paths.get("/usr/bin/parec");

    private PulseMicrophones() {
    }

    static List<VoiceChatDevices.Device> list() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")
                || !Files.isExecutable(PACTL) || !Files.isExecutable(PAREC)) {
            return Collections.emptyList();
        }
        Path response = null;
        Process process = null;
        try {
            response = Files.createTempFile("openaugi-audio-", ".json");
            process = new ProcessBuilder(PACTL.toString(), "--format=json", "list", "sources")
                    .redirectError(DEV_NULL).redirectOutput(response.toFile()).start();
            if (process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0 && Files.size(response) <= 512 * 1024) {
                try (Reader reader = Files.newBufferedReader(response, StandardCharsets.UTF_8)) {
                    return parseSources(reader);
                }
            }
        } catch (IOException | JsonParseException | IllegalStateException ignored) {
            // PulseAudio can be unavailable while a user session starts or an audio service restarts.
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            if (response != null) {
                try {
                    Files.deleteIfExists(response);
                } catch (IOException ex) {
                    response.toFile().deleteOnExit();
                }
            }
        }
        return Collections.emptyList();
    }

    static List<VoiceChatDevices.Device> parseSources(Reader reader) {
        JsonElement json = JsonParser.parseReader(reader);
        if (!json.isJsonArray()) {
            return Collections.emptyList();
        }
        List<VoiceChatDevices.Device> devices = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement entry : json.getAsJsonArray()) {
            if (entry.isJsonObject()) {
                JsonObject source = entry.getAsJsonObject();
                String name = string(source, "name");
                String description = string(source, "description");
                if (!name.isEmpty() && seen.add(name)) {
                    devices.add(new VoiceChatDevices.Device(PREFIX + name, description.isEmpty() ? name : description));
                }
            }
        }
        return devices;
    }

    private static String string(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    static VoiceChatDevices.MicrophoneInput open(String id) throws LineUnavailableException {
        String source = id.substring(PREFIX.length());
        if (source.isEmpty()) {
            throw new LineUnavailableException("PulseAudio source is missing");
        }
        try {
            Process process = new ProcessBuilder(PAREC.toString(), "--raw", "--format=s16le", "--rate=48000", "--channels=1",
                    "--latency-msec=20", "--client-name=OpenAugi Voice Chat", "--device=" + source)
                    .redirectError(DEV_NULL).start();
            return new VoiceChatDevices.MicrophoneInput() {
                private final InputStream stream = process.getInputStream();
                private volatile boolean closed;

                @Override
                public int read(byte[] frame) throws LineUnavailableException {
                    int offset = 0;
                    try {
                        while (!closed && offset < frame.length) {
                            int count = stream.read(frame, offset, frame.length - offset);
                            if (count < 0) {
                                if (closed) {
                                    return offset;
                                }
                                throw new IOException("The selected source stopped providing audio");
                            }
                            offset += count;
                        }
                    } catch (IOException ex) {
                        if (!closed) {
                            throw lineFailure(ex);
                        }
                    }
                    return offset;
                }

                @Override
                public void close() {
                    closed = true;
                    process.destroyForcibly();
                    try {
                        stream.close();
                    } catch (IOException ignored) {
                        // The process may already have closed the stream.
                    }
                }
            };
        } catch (IOException ex) {
            throw lineFailure(ex);
        }
    }

    private static LineUnavailableException lineFailure(IOException cause) {
        LineUnavailableException failure = new LineUnavailableException(cause.getMessage());
        failure.initCause(cause);
        return failure;
    }
}
