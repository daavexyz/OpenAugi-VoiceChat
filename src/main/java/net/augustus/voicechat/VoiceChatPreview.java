package net.augustus.voicechat;

import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

final class VoiceChatPreview implements AutoCloseable {
    private final boolean microphone;
    private volatile VoiceChatSettings settings;
    private volatile boolean closed;
    private volatile DataLine line;
    private volatile VoiceChatDevices.MicrophoneInput inputLine;
    private volatile int peak;
    private volatile String error;

    VoiceChatPreview(boolean microphone, VoiceChatSettings settings) {
        this.microphone = microphone;
        this.settings = settings.copy();
        VoiceChatSession.startWorker("Voice chat audio test", this::run);
    }

    boolean isTestingMicrophone() {
        return microphone && !closed;
    }

    void updateMicrophoneSettings(VoiceChatSettings settings) {
        if (microphone) {
            this.settings = settings.copy();
        }
    }

    int peak() {
        return peak;
    }

    String error() {
        return error;
    }

    private void run() {
        try {
            if (microphone) {
                testMicrophone();
            } else {
                testSpeaker();
            }
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException ex) {
            if (!closed) {
                error = microphone ? "Microphone unavailable. Choose another device." : "Speaker unavailable. Choose another device.";
            }
        } finally {
            closed = true;
        }
    }

    private void testMicrophone() throws LineUnavailableException {
        byte[] frame = new byte[1920];
        VoiceChatEffects.Microphone effects = new VoiceChatEffects.Microphone();
        try (VoiceChatDevices.MicrophoneInput input = VoiceChatDevices.microphone(settings.microphone, frame.length * 3)) {
            inputLine = input;
            if (closed) {
                return;
            }
            while (!closed && input.read(frame) == frame.length) {
                peak = effects.process(frame, settings);
            }
        }
    }

    private void testSpeaker() throws LineUnavailableException {
        int samples = VoiceChatDevices.RATE / 3;
        byte[] tone = new byte[samples * 4];
        for (int i = 0; i < samples; i++) {
            double envelope = Math.min(1, Math.min(i, samples - i) / 500.0);
            int sample = (int) (4000 * envelope * Math.sin(i * 2 * Math.PI * 440 / VoiceChatDevices.RATE)
                    * settings.speakerVolume / 100);
            int index = i * 4;
            tone[index] = tone[index + 2] = (byte) sample;
            tone[index + 1] = tone[index + 3] = (byte) (sample >> 8);
        }

        try (SourceDataLine output = VoiceChatDevices.speaker(settings.speaker)) {
            line = output;
            if (closed) {
                return;
            }
            output.open(VoiceChatDevices.STEREO);
            output.start();
            output.write(tone, 0, tone.length);
            if (!closed) {
                output.drain();
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        VoiceChatDevices.MicrophoneInput input = inputLine;
        if (input != null) {
            input.close();
        }
        DataLine current = line;
        if (current != null) {
            current.close();
        }
    }
}
