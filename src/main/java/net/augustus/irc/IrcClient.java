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
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    public void send(String username, String message, Path gameDirectory) {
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
            connect(username, gameDirectory);
        }
        if (channel != null && channel.isOpen() && !text.isEmpty()) {
            Channel current = channel;
            Session active = session;
            current.eventLoop().execute(() -> active.submit(current, text));
        }
    }

    private void connect(String username, Path gameDirectory) {
        try {
            URI address = endpoint();
            int port = address.getPort() == -1 ? 443 : address.getPort();
            CompletableFuture<IrcDevice> device = IrcDevice.exists(gameDirectory)
                    ? CompletableFuture.supplyAsync(() -> loadDevice(gameDirectory, realm(address))) : null;
            Session next = new Session(username, chat, device);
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

    public static String deviceCode(Path gameDirectory) throws IOException, InterruptedException {
        return IrcDevice.load(gameDirectory, realm(endpoint()), true).code;
    }

    private static URI endpoint() {
        URI address = URI.create(System.getProperty("openaugi.ircUrl", DEFAULT_URL));
        if (!"wss".equals(address.getScheme()) || address.getHost() == null || address.getRawUserInfo() != null
                || address.getRawFragment() != null || address.getPort() > 65535 || address.getPort() == 0) {
            throw new IllegalArgumentException("The IRC address must be a secure WebSocket URL (wss://)");
        }
        return address;
    }

    private static String realm(URI address) {
        return address.getHost().toLowerCase(Locale.ROOT) + ":" + (address.getPort() == -1 ? 443 : address.getPort());
    }

    private static IrcDevice loadDevice(Path gameDirectory, String realm) {
        try {
            return IrcDevice.load(gameDirectory, realm, false);
        } catch (IOException | RuntimeException ex) {
            LOGGER.debug("Could not read the IRC device key", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        return null;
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
        private static final Pattern RANK_ACCOUNT = Pattern.compile("oa([a-f0-9]{12})([oamv])[a-f0-9]{16}");
        private final Queue<String> pending = new ArrayDeque<>();
        private final Consumer<String> chat;
        private final String baseNick;
        private final CompletableFuture<IrcDevice> device;
        private String nick;
        private String rankNamespace;
        private String ownAccount = "";
        private boolean offersAccountTag;
        private boolean offersSasl;
        private boolean authenticating;
        private boolean authenticationChallengeSeen;
        private boolean capabilitiesFinished;
        private boolean joined;
        private boolean ended;
        private int nickRetries;

        Session(String username, Consumer<String> chat, CompletableFuture<IrcDevice> device) {
            String clean = username.replaceAll("[^A-Za-z0-9_]", "");
            if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
                clean = "Player" + clean;
            }
            baseNick = clean.substring(0, Math.min(24, clean.length()));
            nick = baseNick;
            this.chat = chat;
            this.device = device;
        }

        @Override
        public void userEventTriggered(ChannelHandlerContext context, Object event) throws Exception {
            if (event == WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
                write(context.channel(), "CAP LS 302");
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
            String account = "";
            if (line.startsWith("@")) {
                int tagsEnd = line.indexOf(' ');
                if (tagsEnd < 0) {
                    return;
                }
                for (String tag : line.substring(1, tagsEnd).split(";")) {
                    if (tag.startsWith("account=")) {
                        account = tag.substring("account=".length());
                    }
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
                case "CAP":
                    handleCapabilities(channel, parts, trailing);
                    break;
                case "AUTHENTICATE":
                    if (authenticating && !authenticationChallengeSeen && parts.length > 1 && "+".equals(parts[1])) {
                        authenticationChallengeSeen = true;
                        device.thenAccept(credentials -> context.executor().execute(() -> {
                            if (ended || !authenticating) {
                                return;
                            }
                            if (credentials == null) {
                                write(channel, "AUTHENTICATE *");
                                finishCapabilities(channel);
                                chat.accept("IRC device key unavailable. Joining as a guest.");
                            } else {
                                String request = "\0openaugi-device\0" + credentials.password;
                                write(channel, "AUTHENTICATE " + Base64.getEncoder().encodeToString(
                                        request.getBytes(StandardCharsets.US_ASCII)));
                            }
                        }));
                    }
                    break;
                case "900":
                    if (authenticating && parts.length > 3) {
                        ownAccount = parts[3];
                    }
                    break;
                case "903":
                    finishCapabilities(channel);
                    break;
                case "904":
                case "905":
                case "906":
                case "907":
                    if (authenticating) {
                        ownAccount = "";
                        finishCapabilities(channel);
                        chat.accept("IRC rank unavailable. Joining as a guest.");
                    }
                    break;
                case "005":
                    for (String token : parts) {
                        if (token.matches("OPENAUGIRANKS=[a-f0-9]{12}")) {
                            rankNamespace = token.substring("OPENAUGIRANKS=".length());
                        }
                    }
                    break;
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
                        chat.accept(rank(account) + plainText(sender) + ": " + plainText(trailing));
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

        private void handleCapabilities(Channel channel, String[] parts, String trailing) {
            if (parts.length < 3 || capabilitiesFinished) {
                return;
            }
            if ("LS".equals(parts[2])) {
                for (String capability : trailing.split(" ")) {
                    offersAccountTag |= "account-tag".equals(capability);
                    offersSasl |= "sasl".equals(capability) || capability.startsWith("sasl=")
                            && Arrays.asList(capability.substring(5).split(",")).contains("PLAIN");
                }
                if (parts.length > 3 && "*".equals(parts[3])) {
                    return;
                }
                String request = offersAccountTag ? "account-tag" : "";
                if (device != null && offersSasl) {
                    request = request.isEmpty() ? "sasl" : request + " sasl";
                }
                if (request.isEmpty()) {
                    finishCapabilities(channel);
                } else {
                    write(channel, "CAP REQ :" + request);
                }
            } else if ("ACK".equals(parts[2])) {
                if (device != null && Arrays.asList(trailing.split(" ")).contains("sasl")) {
                    authenticating = true;
                    write(channel, "AUTHENTICATE PLAIN");
                } else {
                    finishCapabilities(channel);
                }
            } else if ("NAK".equals(parts[2])) {
                finishCapabilities(channel);
            }
        }

        private void finishCapabilities(Channel channel) {
            if (!capabilitiesFinished) {
                capabilitiesFinished = true;
                authenticating = false;
                write(channel, "CAP END");
            }
        }

        private String rank(String account) {
            Matcher match = RANK_ACCOUNT.matcher(account);
            if (rankNamespace == null || !match.matches() || !rankNamespace.equals(match.group(1))) {
                return "";
            }
            switch (match.group(2)) {
                case "o": return "[Owner] ";
                case "a": return "[Admin] ";
                case "m": return "[Mod] ";
                case "v": return "[VIP] ";
                default: return "";
            }
        }

        private void sendMessage(Channel channel, String message) {
            write(channel, "PRIVMSG " + ROOM + " :" + message).addListener(result -> {
                if (result.isSuccess()) {
                    chat.accept(rank(ownAccount) + nick + ": " + message);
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
