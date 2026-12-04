package net.augustus.voicechat;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

final class VoiceChatDevices {
    static final int RATE = 48000;
    static final AudioFormat MONO = new AudioFormat(RATE, 16, 1, true, false);
    static final AudioFormat STEREO = new AudioFormat(RATE, 16, 2, true, false);
    private static final DataLine.Info INPUT = new DataLine.Info(TargetDataLine.class, MONO);
    private static final DataLine.Info OUTPUT = new DataLine.Info(SourceDataLine.class, STEREO);

    static final class Device {
        final String id;
        final String label;

        Device(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private VoiceChatDevices() {
    }

    static List<Device> list(boolean microphone) {
        List<Device> devices = javaSoundDevices(microphone);
        if (microphone) {
            devices.addAll(1, PulseMicrophones.list());
        }
        return devices;
    }

    static List<Device> javaSoundDevices(boolean microphone) {
        List<Device> devices = new ArrayList<>();
        devices.add(new Device("", "System default"));
        DataLine.Info format = microphone ? INPUT : OUTPUT;
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            try {
                if (AudioSystem.getMixer(info).isLineSupported(format)) {
                    devices.add(new Device(id(info), info.getName()));
                }
            } catch (IllegalArgumentException ignored) {
                // A device can disappear while Java Sound is enumerating it.
            }
        }
        return devices;
    }

    interface MicrophoneInput extends AutoCloseable {
        int read(byte[] frame) throws LineUnavailableException;

        @Override
        void close();
    }

    static MicrophoneInput microphone(String device, int bufferSize) throws LineUnavailableException {
        if (device.startsWith(PulseMicrophones.PREFIX)) {
            return PulseMicrophones.open(device);
        }
        Mixer mixer = find(device, INPUT);
        TargetDataLine line = mixer == null ? AudioSystem.getTargetDataLine(MONO) : (TargetDataLine) mixer.getLine(INPUT);
        try {
            line.open(MONO, bufferSize);
            line.start();
        } catch (LineUnavailableException | RuntimeException ex) {
            line.close();
            throw ex;
        }
        return new MicrophoneInput() {
            @Override
            public int read(byte[] frame) {
                return line.read(frame, 0, frame.length);
            }

            @Override
            public void close() {
                line.close();
            }
        };
    }

    static SourceDataLine speaker(String device) throws LineUnavailableException {
        Mixer mixer = find(device, OUTPUT);
        return mixer == null ? AudioSystem.getSourceDataLine(STEREO) : (SourceDataLine) mixer.getLine(OUTPUT);
    }

    private static Mixer find(String device, DataLine.Info line) {
        if (!device.isEmpty()) {
            for (Mixer.Info info : AudioSystem.getMixerInfo()) {
                if (id(info).equals(device)) {
                    Mixer mixer = AudioSystem.getMixer(info);
                    return mixer.isLineSupported(line) ? mixer : null;
                }
            }
        }
        return null;
    }

    private static String id(Mixer.Info info) {
        return info.getName() + "|" + info.getVendor() + "|" + info.getDescription();
    }

}
