package net.augustus.irc;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketClientProtocolConfig;
import io.netty.handler.codec.http.websocketx.WebSocketClientProtocolHandler;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslProvider;
import io.netty.handler.timeout.ReadTimeoutHandler;
import net.minecraft.network.NetworkManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.net.ssl.SSLParameters;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class IrcClient {
    private static final Logger LOGGER = LogManager.getLogger("OpenAugi IRC");
    private static final String DEFAULT_URL = "wss://irc.davexoxo.icu/webirc";
    private static final String ROOM = "#openaugi";
    private static final int MAX_FRAME = 8192;
    private static final int MAX_MESSAGE_BYTES = 380;
    private final Consumer<String> chat;
    private Channel channel;
    private Session session;

    public IrcClient(Consumer<String> chat) {
        this.chat = chat;
    }

    public void send(String username, String message) {
        String text = plainText(message).trim();
        if (!message.isEmpty() && text.isEmpty()) {
            chat.accept("Enter a message.");
            return;
        }
        if (text.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            chat.accept("IRC messages can be up to " + MAX_MESSAGE_BYTES + " UTF-8 bytes.");
            return;
        }
        if (channel == null || !channel.isOpen()) {
            connect(username);
        }
        if (channel != null && channel.isOpen() && !text.isEmpty()) {
            Channel current = channel;
            Session active = session;
            current.eventLoop().execute(() -> active.submit(current, text));
        }
    }

    private void connect(String username) {
        try {
            URI address = URI.create(System.getProperty("openaugi.ircUrl", DEFAULT_URL));
            if (!"wss".equals(address.getScheme()) || address.getHost() == null || address.getRawUserInfo() != null
                    || address.getRawFragment() != null || address.getPort() > 65535 || address.getPort() == 0) {
                chat.accept("The IRC address must be a secure WebSocket URL (wss://).");
                return;
            }
            int port = address.getPort() == -1 ? 443 : address.getPort();
            Session next = new Session(username, chat);
            WebSocketClientProtocolConfig websocket = WebSocketClientProtocolConfig.newBuilder()
                    .webSocketUri(address)
                    .subprotocol("text.ircv3.net")
                    .maxFramePayloadLength(MAX_FRAME)
                    .handshakeTimeoutMillis(10_000)
                    .build();
            ChannelFuture connected = new Bootstrap()
                    .group((EventLoopGroup) NetworkManager.CLIENT_NIO_EVENTLOOP.getValue())
                    .channel(NioSocketChannel.class)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 8000)
                    .handler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel socket) throws Exception {
                            SslContext ssl = SslContextBuilder.forClient().sslProvider(SslProvider.JDK).build();
                            SslHandler tls = ssl.newHandler(socket.alloc(), address.getHost(), port);
                            SSLParameters parameters = tls.engine().getSSLParameters();
                            parameters.setEndpointIdentificationAlgorithm("HTTPS");
                            tls.engine().setSSLParameters(parameters);
                            socket.pipeline().addLast(tls, new ReadTimeoutHandler(180), new HttpClientCodec(),
                                    new HttpObjectAggregator(MAX_FRAME), new WebSocketClientProtocolHandler(websocket),
                                    new WebSocketFrameAggregator(MAX_FRAME), next);
                        }
                    })
                    .connect(address.getHost(), port);
            channel = connected.channel();
            session = next;
            chat.accept("Connecting to " + ROOM + "...");
            connected.addListener(result -> {
                if (!result.isSuccess()) {
                    LOGGER.debug("Could not connect to IRC", result.cause());
                    next.end("Could not connect to IRC.");
                }
            });
        } catch (RuntimeException ex) {
            LOGGER.debug("Could not start IRC", ex);
            chat.accept("Could not connect to IRC. Check the IRC address and game log.");
        }
    }

    public void disconnect() {
        Channel current = channel;
        channel = null;
        session = null;
        if (current != null) {
            current.close();
        }
    }

    private static String plainText(String text) {
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (!Character.isISOControl(character) && character != '§') {
                clean.append(character);
            }
        }
        return clean.toString();
    }

    static final class Session extends SimpleChannelInboundHandler<TextWebSocketFrame> {
        private final Queue<String> pending = new ArrayDeque<>();
        private final Consumer<String> chat;
        private final String baseNick;
        private String nick;
        private boolean joined;
        private boolean ended;
        private int nickRetries;

        Session(String username, Consumer<String> chat) {
            String clean = username.replaceAll("[^A-Za-z0-9_]", "");
            if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
                clean = "Player" + clean;
            }
            baseNick = clean.substring(0, Math.min(24, clean.length()));
            nick = baseNick;
            this.chat = chat;
        }

        @Override
        public void userEventTriggered(ChannelHandlerContext context, Object event) throws Exception {
            if (event == WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
                write(context.channel(), "NICK " + nick);
                write(context.channel(), "USER openaugi 0 * :OpenAugi IRC");
                context.executor().schedule(() -> {
                    if (!joined && !ended) {
                        fail(context, "IRC did not finish joining " + ROOM + ".");
                    }
                }, 12, TimeUnit.SECONDS);
            }
            super.userEventTriggered(context, event);
        }

        void submit(Channel channel, String message) {
            if (ended) {
                chat.accept("IRC disconnected before the message was sent.");
            } else if (joined) {
                sendMessage(channel, message);
            } else if (pending.size() < 8) {
                pending.add(message);
            } else {
                chat.accept("IRC is still connecting. Try again once it joins.");
            }
        }

        @Override
        protected void channelRead0(ChannelHandlerContext context, TextWebSocketFrame frame) {
            String line = frame.text();
            if (line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0 || line.indexOf('\0') >= 0) {
                return;
            }
            if (line.startsWith("@")) {
                int tagsEnd = line.indexOf(' ');
                if (tagsEnd < 0) {
                    return;
                }
                line = line.substring(tagsEnd + 1);
            }
            String sender = "";
            if (line.startsWith(":")) {
                int prefixEnd = line.indexOf(' ');
                if (prefixEnd < 0) {
                    return;
                }
                int nickEnd = line.indexOf('!');
                sender = line.substring(1, nickEnd > 0 && nickEnd < prefixEnd ? nickEnd : prefixEnd);
                line = line.substring(prefixEnd + 1);
            }
            int trailingStart = line.indexOf(" :");
            String trailing = trailingStart < 0 ? "" : line.substring(trailingStart + 2);
            String[] parts = (trailingStart < 0 ? line : line.substring(0, trailingStart)).split(" +");
            if (parts.length == 0) {
                return;
            }
            Channel channel = context.channel();
            switch (parts[0]) {
                case "PING":
                    if (!trailing.isEmpty() || parts.length > 1) {
                        write(channel, "PONG :" + (trailing.isEmpty() ? parts[1] : trailing));
                    }
                    break;
                case "001":
                    if (parts.length > 1) {
                        nick = parts[1];
                    }
                    write(channel, "JOIN " + ROOM);
                    break;
                case "433":
                    if (++nickRetries > 3) {
                        fail(context, "Could not choose an IRC nickname.");
                    } else {
                        nick = baseNick + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
                        write(channel, "NICK " + nick);
                    }
                    break;
                case "JOIN":
                    if (!joined && sender.equalsIgnoreCase(nick) && ROOM.equalsIgnoreCase(parts.length > 1 ? parts[1] : trailing)) {
                        joined = true;
                        chat.accept("Joined " + ROOM + " as " + nick + ".");
                        String message;
                        while ((message = pending.poll()) != null) {
                            sendMessage(channel, message);
                        }
                    }
                    break;
                case "PRIVMSG":
                    if (joined && parts.length > 1 && ROOM.equalsIgnoreCase(parts[1]) && !sender.isEmpty()) {
                        chat.accept(plainText(sender) + ": " + plainText(trailing));
                    }
                    break;
                case "KICK":
                    if (parts.length > 2 && ROOM.equalsIgnoreCase(parts[1]) && nick.equalsIgnoreCase(parts[2])) {
                        fail(context, "Removed from " + ROOM + ".");
                    }
                    break;
                case "404":
                    chat.accept("The IRC server rejected the message.");
                    break;
                case "403":
                case "405":
                case "471":
                case "473":
                case "474":
                case "475":
                case "477":
                    fail(context, "Could not join " + ROOM + ".");
                    break;
                case "ERROR":
                    fail(context, "IRC server closed the connection.");
                    break;
                default:
                    break;
            }
        }

        private void sendMessage(Channel channel, String message) {
            write(channel, "PRIVMSG " + ROOM + " :" + message).addListener(result -> {
                if (result.isSuccess()) {
                    chat.accept(nick + ": " + message);
                }
            });
        }

        private static ChannelFuture write(Channel channel, String line) {
            return channel.writeAndFlush(new TextWebSocketFrame(line));
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) throws Exception {
            end(joined ? "Disconnected from IRC." : "IRC connection closed.");
            super.channelInactive(context);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext context, Throwable cause) {
            LOGGER.debug("IRC connection failed", cause);
            fail(context, "IRC connection failed. See the game log.");
        }

        private void fail(ChannelHandlerContext context, String reason) {
            end(reason);
            context.close();
        }

        private void end(String reason) {
            if (!ended) {
                ended = true;
                pending.clear();
                chat.accept(reason);
            }
        }
    }
}
