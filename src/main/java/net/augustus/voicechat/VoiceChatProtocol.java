package net.augustus.voicechat;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;

/** Wire format used by Simple Voice Chat 2.6.18 (compatibility version 20). */
final class VoiceChatProtocol {
    static final int VERSION = 20;
    static final int MAGIC = 0xff;
    static final int MICROPHONE = 1;
    static final int ENTITY_SOUND = 2;
    static final int STATIC_SOUND = 3;
    static final int LOCATION_SOUND = 4;
    static final int AUTHENTICATE = 5;
    static final int AUTHENTICATE_ACK = 6;
    static final int KEEP_ALIVE = 8;
    static final int CHECK_CONNECTION = 9;
    static final int CHECK_CONNECTION_ACK = 10;
    static final int MAX_DATAGRAM = 8192;
    private static final int NONCE_SIZE = 12;
    private static final int TAG_SIZE = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    static final class Offer {
        final UUID playerId;
        final byte[] secret;
        final String host;
        final int port;
        final int mtu;
        final int keepAliveMillis;

        Offer(UUID playerId, byte[] secret, String host, int port, int mtu, int keepAliveMillis) {
            this.playerId = playerId;
            this.secret = secret;
            this.host = host;
            this.port = port;
            this.mtu = mtu;
            this.keepAliveMillis = keepAliveMillis;
        }
    }

    static Offer readOffer(byte[] payload, String minecraftHost) throws IOException {
        DataInputStream input = input(payload);
        byte[] secret = new byte[16];
        input.readFully(secret);
        int port = input.readInt();
        UUID playerId = readUuid(input);
        input.readUnsignedByte(); // Server's preferred Opus application
        int mtu = input.readInt();
        input.readDouble(); // Default distance, overridden on individual sound packets
        int keepAlive = input.readInt();
        input.readBoolean(); // Groups enabled
        String override = new String(readBytes(input, 1024), StandardCharsets.UTF_8);
        input.readBoolean(); // Server-side recording permission

        String host = minecraftHost;
        if (!override.isEmpty()) {
            if (override.matches("[0-9]{1,5}")) {
                port = Integer.parseInt(override);
            } else {
                URI address;
                try {
                    address = URI.create("voicechat://" + override);
                } catch (IllegalArgumentException ex) {
                    throw new IOException("Invalid voice host", ex);
                }
                if (address.getHost() == null || address.getUserInfo() != null
                        || !address.getRawPath().isEmpty() || address.getRawQuery() != null
                        || address.getRawFragment() != null) {
                    throw new IOException("Invalid voice host");
                }
                host = address.getHost();
                if (address.getPort() != -1) {
                    port = address.getPort();
                }
            }
        }
        if (port < 1 || port > 65535 || mtu < 128 || mtu > MAX_DATAGRAM || keepAlive < 1) {
            throw new IOException("Invalid voice connection parameters");
        }
        return new Offer(playerId, secret, host, port, mtu, keepAlive);
    }

    static byte[] writeAuthentication(Offer offer) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        writeUuid(output, offer.playerId);
        output.write(offer.secret);
        return bytes.toByteArray();
    }

    static byte[] writeMicrophone(byte[] opus, int length, long sequence) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        writeVarInt(output, length);
        output.write(opus, 0, length);
        output.writeLong(sequence);
        output.writeBoolean(false);
        return bytes.toByteArray();
    }

    static byte[] writeClientDatagram(Offer offer, int type, byte[] body)
            throws IOException, GeneralSecurityException {
        byte[] plain = new byte[body.length + 1];
        plain[0] = (byte) type;
        System.arraycopy(body, 0, plain, 1, body.length);
        byte[] nonce = new byte[NONCE_SIZE];
        RANDOM.nextBytes(nonce);
        byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, offer.secret, nonce).doFinal(plain);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeByte(MAGIC);
        writeUuid(output, offer.playerId);
        writeVarInt(output, nonce.length + encrypted.length);
        output.write(nonce);
        output.write(encrypted);
        return bytes.toByteArray();
    }

    static DataInputStream readServerDatagram(Offer offer, byte[] bytes, int length)
            throws IOException, GeneralSecurityException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes, 0, length));
        if (input.readUnsignedByte() != MAGIC) {
            throw new IOException("Invalid voice datagram");
        }
        byte[] payload = readBytes(input, offer.mtu);
        if (payload.length < NONCE_SIZE + TAG_SIZE + 1 || input.available() != 0) {
            throw new IOException("Invalid encrypted voice payload length");
        }
        byte[] nonce = new byte[NONCE_SIZE];
        System.arraycopy(payload, 0, nonce, 0, nonce.length);
        Cipher cipher = cipher(Cipher.DECRYPT_MODE, offer.secret, nonce);
        return input(cipher.doFinal(payload, nonce.length, payload.length - nonce.length));
    }

    private static Cipher cipher(int mode, byte[] secret, byte[] nonce) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(8 * TAG_SIZE, nonce));
        return cipher;
    }

    static byte[] readBytes(DataInputStream input, int maxLength) throws IOException {
        int length = 0;
        for (int shift = 0; shift < 28; shift += 7) {
            int value = input.readUnsignedByte();
            length |= (value & 0x7f) << shift;
            if ((value & 0x80) == 0) {
                if (length > maxLength || length > input.available()) {
                    throw new IOException("Invalid voice payload length");
                }
                byte[] result = new byte[length];
                input.readFully(result);
                return result;
            }
        }
        throw new IOException("Voice payload length is too large");
    }

    private static void writeVarInt(DataOutputStream output, int value) throws IOException {
        while ((value & ~0x7f) != 0) {
            output.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        output.writeByte(value);
    }

    static UUID readUuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static void writeUuid(DataOutputStream output, UUID value) throws IOException {
        output.writeLong(value.getMostSignificantBits());
        output.writeLong(value.getLeastSignificantBits());
    }

    private static DataInputStream input(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private VoiceChatProtocol() {
    }
}
