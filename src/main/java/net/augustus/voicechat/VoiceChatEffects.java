package net.augustus.voicechat;

final class VoiceChatEffects {
    private static final double BASS_ALPHA = 1 - Math.exp(-2 * Math.PI * 180 / VoiceChatDevices.RATE);
    private static final double LIMIT = 26500;

    private VoiceChatEffects() {
    }

    static final class Microphone {
        private double bass;
        private double automaticGain = 1;

        int process(byte[] pcm, VoiceChatSettings settings) {
            if (settings.automaticGain) {
                int inputPeak = 0;
                for (int i = 0; i + 1 < pcm.length; i += 2) {
                    inputPeak = Math.max(inputPeak, Math.abs(readSample(pcm, i)));
                }
                if (inputPeak > 400) {
                    double targetGain = Math.max(0.5, Math.min(2.5, 11000.0 / inputPeak));
                    automaticGain += (targetGain - automaticGain) * (targetGain < automaticGain ? 0.35 : 0.055);
                }
            } else {
                automaticGain = 1;
            }

            int peak = 0;
            double gain = settings.microphoneGain / 100.0 * automaticGain;
            double boost = settings.bassBoost * 0.25;
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                double sample = readSample(pcm, i) * gain;
                bass += BASS_ALPHA * (sample - bass);
                sample += boost * bass;
                if (settings.overdrive) {
                    sample = Math.max(-OVERDRIVE_CEILING, Math.min(OVERDRIVE_CEILING, sample * 3.0));
                }
                int clipped = clip(sample);
                peak = Math.max(peak, Math.abs(clipped));
                writeSample(pcm, i, clipped);
            }
            return peak * 100 / 32768;
        }
    }

    private static final int OVERDRIVE_CEILING = 28000;

    static final class Playback {
        private double limiterGain = 1;

        void process(int[] mixed, byte[] stereo, VoiceChatSettings settings) {
            double volume = settings.speakerVolume / 100.0;
            if (settings.outputLimiter) {
                int peak = 0;
                for (int sample : mixed) {
                    peak = Math.max(peak, Math.abs(sample));
                }
                double requiredGain = peak == 0 ? 1 : Math.min(1, LIMIT / (peak * volume));
                limiterGain = Math.min(requiredGain, limiterGain + 0.035);
            } else {
                limiterGain = 1;
            }
            for (int i = 0; i < mixed.length; i++) {
                writeSample(stereo, i * 2, clip(mixed[i] * volume * limiterGain));
            }
        }
    }

    private static int readSample(byte[] pcm, int offset) {
        return (short) ((pcm[offset] & 255) | (pcm[offset + 1] << 8));
    }

    private static void writeSample(byte[] pcm, int offset, int sample) {
        pcm[offset] = (byte) sample;
        pcm[offset + 1] = (byte) (sample >> 8);
    }

    private static int clip(double sample) {
        return (int) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sample));
    }
}
