package net.augustus.voicechat;

final class VoiceChatEffects {
    private static final double BASS_ALPHA = 1 - Math.exp(-2 * Math.PI * 180 / VoiceChatDevices.RATE);
    private static final double LIMIT = 26500;

    private VoiceChatEffects() {
    }

    static final class Microphone {
        private static final double RADIO_HP_ALPHA = 0.94;
        private static final double RADIO_LP_ALPHA = 0.28;
        private double bass;
        private double automaticGain = 1;
        private double radioHpPrevIn;
        private double radioHpPrevOut;
        private double radioLp;
        private double robotPhase;
        private double crushHold;
        private int crushCounter;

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
            VoiceChatSettings.FxMode fx = settings.fxMode != null ? settings.fxMode : VoiceChatSettings.FxMode.NORMAL;

            for (int i = 0; i + 1 < pcm.length; i += 2) {
                double raw = readSample(pcm, i) * gain;
                bass += BASS_ALPHA * (raw - bass);
                double sample = raw + boost * bass;

                switch (fx) {
                    case EARRAPE:
                        sample = (sample + bass * 2.2) * 6.5;
                        sample = Math.max(-32000.0, Math.min(32000.0, sample));
                        break;
                    case BASS_BOOST:
                        sample += bass * 2.5;
                        break;
                    case RADIO:
                        double hp = RADIO_HP_ALPHA * (radioHpPrevOut + sample - radioHpPrevIn);
                        radioHpPrevIn = sample;
                        radioHpPrevOut = hp;
                        radioLp += RADIO_LP_ALPHA * (hp - radioLp);
                        sample = Math.tanh(radioLp / 9000.0) * 16000.0;
                        break;
                    case ROBOT:
                        robotPhase += 2.0 * Math.PI * 45.0 / VoiceChatDevices.RATE;
                        if (robotPhase > 2.0 * Math.PI) {
                            robotPhase -= 2.0 * Math.PI;
                        }
                        sample *= Math.sin(robotPhase) * 1.35;
                        break;
                    case BITCRUSH:
                        if ((crushCounter++ & 3) == 0) {
                            crushHold = Math.round(sample / 1024.0) * 1024.0;
                        }
                        sample = crushHold;
                        break;
                    case NORMAL:
                    default:
                        break;
                }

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
