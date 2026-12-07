package net.augustus.irc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IrcDevice {
    private static final String KEY_FILE = "openaugi-irc-device.key";
    private static final String DOMAIN = "OpenAugi IRC device v1";
    private static final Pattern IDENTIFIER = Pattern.compile(
            "(?i)(?<![0-9a-f])(?:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|[0-9a-f]{32})(?![0-9a-f])");

    final String password;
    public final String code;

    private IrcDevice(String password, String code) {
        this.password = password;
        this.code = code;
    }

    private static Path keyPath(Path gameDirectory) {
        return gameDirectory.resolve("config").resolve(KEY_FILE);
    }

    static boolean exists(Path gameDirectory) {
        return Files.isRegularFile(keyPath(gameDirectory), LinkOption.NOFOLLOW_LINKS);
    }

    static synchronized IrcDevice load(Path gameDirectory, String realm, boolean create)
            throws IOException, InterruptedException {
        Path file = keyPath(gameDirectory);
        if (!create && !exists(gameDirectory)) {
            return null;
        }
        String machine = machineId();
        if (!exists(gameDirectory)) {
            if (!create) {
                return null;
            }
            Files.createDirectories(file.getParent());
            try (FileChannel channel = FileChannel.open(file.resolveSibling(KEY_FILE + ".lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock lock = channel.lock()) {
                if (!exists(gameDirectory)) {
                    if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("IRC device key is not a regular file");
                    }
                    createKey(file);
                }
            }
        }
        byte[] key = new byte[32];
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            int offset = 0;
            while (offset < key.length) {
                int count = input.read(key, offset, key.length - offset);
                if (count < 0) {
                    throw new IOException("Incomplete IRC device key");
                }
                offset += count;
            }
            if (input.read() != -1) {
                throw new IOException("Invalid IRC device key length");
            }
        }
        return derive(key, machine, realm);
    }

    private static void createKey(Path file) throws IOException {
        Path directory = file.getParent();
        Path temp = Files.getFileStore(directory).supportsFileAttributeView("posix")
                ? Files.createTempFile(directory, ".openaugi-irc-", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : Files.createTempFile(directory, ".openaugi-irc-", ".tmp");
        try {
            byte[] generated = new byte[32];
            new SecureRandom().nextBytes(generated);
            Files.write(temp, generated, StandardOpenOption.WRITE);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static IrcDevice derive(byte[] key, String machine, String realm) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            String password = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal((DOMAIN + '\0' + realm + '\0' + machine).getBytes(StandardCharsets.UTF_8)));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(password.getBytes(StandardCharsets.US_ASCII));
            StringBuilder code = new StringBuilder(64);
            for (byte value : digest) {
                code.append(Character.forDigit((value & 0xFF) >>> 4, 16));
                code.append(Character.forDigit(value & 0xF, 16));
            }
            return new IrcDevice(password, code.toString());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String machineId() throws IOException, InterruptedException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            return identifier(command("reg.exe", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid", "/reg:64"));
        }
        if (os.startsWith("mac")) {
            String result = command("/usr/sbin/ioreg", "-rd1", "-c", "IOPlatformExpertDevice");
            for (String line : result.split("\\r?\\n")) {
                if (line.contains("\"IOPlatformUUID\"")) {
                    return identifier(line);
                }
            }
            throw new IOException("macOS did not provide a platform UUID");
        }
        for (String location : new String[]{"/etc/machine-id", "/var/lib/dbus/machine-id"}) {
            Path file = Paths.get(location);
            if (Files.isRegularFile(file) && Files.size(file) <= 128) {
                try {
                    return identifier(new String(Files.readAllBytes(file), StandardCharsets.US_ASCII));
                } catch (IOException ignored) {
                    // Some installations provide the ID at only one of these paths.
                }
            }
        }
        throw new IOException("No stable system ID is available");
    }

    private static String identifier(String result) throws IOException {
        Matcher match = IDENTIFIER.matcher(result);
        if (match.find()) {
            String value = match.group().replace("-", "").toLowerCase(Locale.ROOT);
            if (!value.matches("0{32}|f{32}")) {
                return value;
            }
        }
        throw new IOException("The OS did not provide a usable system ID");
    }

    private static String command(String... args) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) {
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Could not read the OS device ID");
            }
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = output.read(buffer)) != -1 && result.size() + count <= 32 * 1024) {
                result.write(buffer, 0, count);
            }
            return new String(result.toByteArray(), StandardCharsets.US_ASCII);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
