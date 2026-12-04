package net.augustus.voicechat;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/** Binary messages over the private stdin/stdout pipes of the Java 25 voice process. */
final class LabyVoicePipe {
    static final int CONNECT = 1;
    static final int AUTH_RESULT = 2;
    static final int VISIBLE_PLAYERS = 3;
    static final int SEND_AUDIO = 4;
    static final int STOP = 5;
    static final int AUTH_REQUEST = 6;
    static final int CONNECTED = 7;
    static final int RECEIVE_AUDIO = 8;
    static final int DISCONNECTED = 9;
    static final int PLAYER_DISCOVERED = 10;
    static final int PLAYER_DISAPPEARED = 11;
    static final int SERVER_MESSAGE = 12;
    static final int MUTE_STATUS = 13;
    static final int FULL_VISIBILITY = 14;
    static final int REQUEST_MUTE_STATUS = 15;
    static final int AUDIO_SUBMITTED = 16;
    static final int MAX_OPUS_SIZE = 1275;
    static final int MAX_FRAME_SIZE = Long.BYTES + MAX_OPUS_SIZE;
    static final int MAX_PLAYERS = 1024;

    private LabyVoicePipe() {
    }

    static UUID readPlayer(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    static void writePlayer(DataOutputStream output, UUID player) throws IOException {
        output.writeLong(player.getMostSignificantBits());
        output.writeLong(player.getLeastSignificantBits());
    }

    static byte[] readAudio(DataInputStream input) throws IOException {
        int length = input.readUnsignedShort();
        if (length < Long.BYTES || length > MAX_FRAME_SIZE) {
            throw new IOException("Invalid LabyMod audio frame length");
        }
        byte[] frame = new byte[length];
        input.readFully(frame);
        return frame;
    }

    static void writeAudio(DataOutputStream output, byte[] frame) throws IOException {
        output.writeShort(frame.length);
        output.write(frame);
    }
}
