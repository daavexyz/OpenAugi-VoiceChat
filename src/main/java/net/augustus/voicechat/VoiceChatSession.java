package net.augustus.voicechat;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class VoiceChatSession implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi Voice Chat");
    private static final byte[] EMPTY = new byte[0];

    private final VoiceChatProtocol.Offer offer;
    final VoiceChatAudio audio;
    private volatile DatagramSocket socket;
    volatile boolean connected;
    volatile boolean closed;

    VoiceChatSession(VoiceChatProtocol.Offer offer) {
        this.offer = offer;
        audio = new VoiceChatAudio(() -> closed, this::sendMicrophone, Math.min(1275, offer.mtu - 64));
    }

    void start() {
        startWorker("Voice chat UDP", this::run);
    }

    static void startWorker(String name, Runnable worker) {
        Thread thread = new Thread(worker, name);
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        try (DatagramSocket connection = new DatagramSocket()) {
            socket = connection;
            if (closed) {
                return;
            }
            InetSocketAddress endpoint = new InetSocketAddress(offer.host, offer.port);
            if (endpoint.isUnresolved()) {
                throw new IOException("Could not resolve the voice server");
            }
            connection.connect(endpoint);
            connection.setSoTimeout(200);
            byte[] data = new byte[offer.mtu + 4];
            DatagramPacket datagram = new DatagramPacket(data, data.length);
            byte[] authentication = VoiceChatProtocol.writeAuthentication(offer);
            int nextHandshake = VoiceChatProtocol.AUTHENTICATE;
            long nextAttempt = 0;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            long keepAliveTimeout = TimeUnit.MILLISECONDS.toNanos(Math.max(5000L, 10L * offer.keepAliveMillis));

            while (!closed && System.nanoTime() - deadline < 0) {
                long now = System.nanoTime();
                if (!connected && (nextAttempt == 0 || now - nextAttempt >= 0)) {
                    send(nextHandshake, nextHandshake == VoiceChatProtocol.AUTHENTICATE ? authentication : EMPTY);
                    nextAttempt = now + TimeUnit.SECONDS.toNanos(1);
                }

                datagram.setLength(data.length);
                try {
                    connection.receive(datagram);
                } catch (SocketTimeoutException ignored) {
                    continue;
                }

                try (DataInputStream packet = VoiceChatProtocol.readServerDatagram(offer, data, datagram.getLength())) {
                    int type = packet.readUnsignedByte();
                    if (type == VoiceChatProtocol.AUTHENTICATE_ACK && nextHandshake == VoiceChatProtocol.AUTHENTICATE) {
                        nextHandshake = VoiceChatProtocol.CHECK_CONNECTION;
                        nextAttempt = 0;
                    } else if (type == VoiceChatProtocol.CHECK_CONNECTION_ACK && nextHandshake == VoiceChatProtocol.CHECK_CONNECTION && !connected) {
                        connected = true;
                        deadline = System.nanoTime() + keepAliveTimeout;
                        audio.start();
                    } else if (type == VoiceChatProtocol.KEEP_ALIVE && connected) {
                        send(VoiceChatProtocol.KEEP_ALIVE, EMPTY);
                        deadline = System.nanoTime() + keepAliveTimeout;
                    } else if (connected && type >= VoiceChatProtocol.ENTITY_SOUND && type <= VoiceChatProtocol.LOCATION_SOUND) {
                        audio.enqueue(readSound(type, packet));
                    }
                } catch (IOException | GeneralSecurityException ignored) {
                    // Ignore corrupt datagrams and packets encrypted with another session's key.
                }
            }

            if (!closed) {
                LOGGER.info("Voice chat connection timed out");
            }
        } catch (IOException | GeneralSecurityException ex) {
            if (!closed) {
                LOGGER.warn("Voice chat connection failed", ex);
            }
        } finally {
            close();
        }
    }

    private VoiceChatAudio.Sound readSound(int type, DataInputStream packet) throws IOException {
        UUID channel = VoiceChatProtocol.readUuid(packet);
        UUID sender = VoiceChatProtocol.readUuid(packet);
        VoiceChatAudio.Position position = null;
        if (type == VoiceChatProtocol.LOCATION_SOUND) {
            position = new VoiceChatAudio.Position(packet.readDouble(), packet.readDouble(), packet.readDouble());
            if (!position.isFinite()) {
                throw new IOException("Invalid sound position");
            }
        }
        byte[] opus = VoiceChatProtocol.readBytes(packet, 1275);
        long sequence = packet.readLong();
        float distance = type == VoiceChatProtocol.STATIC_SOUND ? 0 : packet.readFloat();
        if (type != VoiceChatProtocol.STATIC_SOUND && (!Float.isFinite(distance) || distance <= 0)) {
            throw new IOException("Invalid voice distance");
        }
        return new VoiceChatAudio.Sound(channel, sender, type, position, opus, sequence, distance);
    }

    void sendMicrophone(byte[] opus, int length, long sequence) throws IOException, GeneralSecurityException {
        send(VoiceChatProtocol.MICROPHONE, VoiceChatProtocol.writeMicrophone(opus, length, sequence));
    }

    private void send(int type, byte[] payload) throws IOException, GeneralSecurityException {
        DatagramSocket connection = socket;
        if (closed || connection == null) {
            return;
        }
        byte[] data = VoiceChatProtocol.writeClientDatagram(offer, type, payload);
        if (data.length <= offer.mtu) {
            connection.send(new DatagramPacket(data, data.length));
        }
    }

    @Override
    public void close() {
        closed = true;
        DatagramSocket connection = socket;
        if (connection != null) {
            connection.close();
        }
        audio.close();
    }
}
