package net.augustus.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

public final class ClientUpdater {
    private static final String REPOSITORY = "daavexyz/OpenAugi-VoiceChat";
    private static final URI LATEST = URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
    private static final String ASSET_NAME = "OpenAugustus.jar";
    private static final String HELPER_ENTRY = "openaugi-updater.jar";
    private static final String RELEASE_ATTRIBUTE = "OpenAugi-Release-Tag";
    private static final String CLIENT_LOCK = "client.lock";
    private static final Pattern TAG = Pattern.compile("b(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})-voicechat\\.(\\d{1,9})");
    private static final Pattern DIGEST = Pattern.compile("sha256:([a-fA-F0-9]{64})");
    private static final long MAX_JAR_SIZE = 768L * 1024 * 1024;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final long LOG_LIMIT = 256 * 1024;
    // Windows can keep the JAR locked for a moment after the game exits (process teardown, antivirus, launcher).
    private static final long INSTALL_WAIT_SECONDS = 120;
    private static FileLock clientLock;

    private ClientUpdater() {
    }

    public static void start(Class<?> mainClass) {
        try {
            Path target = Paths.get(mainClass.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
            if (!Files.isRegularFile(target)) {
                return;
            }
            String tag = releaseTag(target);
            if (tag == null || clientLock != null) {
                return;
            }
            Path state = stateDirectory(target);
            Files.createDirectories(state);
            FileChannel channel = openLock(state.resolve(CLIENT_LOCK));
            try {
                // Keep the shared lock until the game JVM exits and releases its JAR handles.
                clientLock = channel.tryLock(0, Long.MAX_VALUE, true);
            } finally {
                if (clientLock == null) {
                    channel.close();
                }
            }
            if (clientLock != null && Boolean.parseBoolean(System.getProperty("openaugi.autoUpdate", "true"))) {
                Thread bootstrap = new Thread(() -> launchWorker(target, state, tag), "OpenAugi update bootstrap");
                bootstrap.setDaemon(true);
                bootstrap.start();
            }
        } catch (Exception ex) {
            System.err.println("[OpenAugi Update] Could not initialize: " + ex.getMessage());
        }
    }

    private static Path stateDirectory(Path target) {
        return target.resolveSibling("." + target.getFileName() + ".openaugi-update");
    }

    private static FileChannel openLock(Path path) throws IOException {
        return FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
    }

    private static void launchWorker(Path target, Path state, String tag) {
        try {
            Path helper = state.resolve("updater-" + tag + ".jar");
            if (!Files.isRegularFile(helper, LinkOption.NOFOLLOW_LINKS)) {
                Path temp = Files.createTempFile(state, "updater-", ".tmp");
                try (JarFile client = new JarFile(target.toFile());
                     InputStream bundled = client.getInputStream(client.getJarEntry(HELPER_ENTRY))) {
                    Files.copy(bundled, temp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp, helper, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            deleteOldHelpers(state, helper);
            Path log = state.resolve("update.log");
            try {
                if (Files.isRegularFile(log) && Files.size(log) > LOG_LIMIT) {
                    Files.deleteIfExists(log);
                }
            } catch (IOException ignored) {
                // Windows: a worker from an earlier start still has it open.
            }
            Path bin = Paths.get(System.getProperty("java.home"), "bin");
            boolean windows = File.separatorChar == '\\';
            Path java = bin.resolve(windows ? "javaw.exe" : "java");
            if (windows && !Files.isRegularFile(java)) {
                java = bin.resolve("java.exe");
            }
            new ProcessBuilder(java.toString(), "-jar", helper.toString(), target.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                    .start();
        } catch (IOException | RuntimeException ex) {
            System.err.println("[OpenAugi Update] Could not start: " + describe(ex));
        }
    }

    /** Removes helpers of earlier releases; one that is still running stays until next time. */
    private static void deleteOldHelpers(Path state, Path current) {
        try (DirectoryStream<Path> helpers = Files.newDirectoryStream(state, "updater-*.jar")) {
            for (Path helper : helpers) {
                if (!helper.getFileName().equals(current.getFileName())) {
                    try {
                        Files.deleteIfExists(helper);
                    } catch (IOException ignored) {
                        // In use by a running worker.
                    }
                }
            }
        } catch (IOException ignored) {
            // Cleanup only.
        }
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            return;
        }
        Path target = Paths.get(args[0]);
        Path state = stateDirectory(target);
        try (FileChannel worker = openLock(state.resolve("worker.lock")); FileLock lease = worker.tryLock()) {
            if (lease == null) {
                return;
            }
            String installed = releaseTag(target);
            if (installed == null) {
                return;
            }
            Release release = fetchRelease(installed);
            Path staged = state.resolve("download.jar");
            if (release == null) {
                Files.deleteIfExists(staged);
                return;
            }
            if (isStaged(staged, release)) {
                log("Using the already downloaded " + release.tag);
            } else {
                download(release, staged);
            }
            log("Downloaded " + release.tag + "; it is installed when the game closes");
            // A failed install keeps the verified download for the next start.
            install(target, staged, installed, release.tag);
            Files.deleteIfExists(staged);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            log("Failed: " + describe(ex));
        }
    }

    private static void log(String message) {
        System.out.println("[" + Instant.now() + "] [OpenAugi Update] " + message);
    }

    private static String describe(Throwable ex) {
        return ex.getClass().getSimpleName() + ": " + ex.getMessage();
    }

    /** Whether a download from an earlier run is complete and matches the release. */
    static boolean isStaged(Path staged, Release release) {
        try {
            if (!Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS) || Files.size(staged) != release.size) {
                return false;
            }
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(staged)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    sha256.update(buffer, 0, read);
                }
            }
            return MessageDigest.isEqual(hex(release.digest), sha256.digest()) && release.tag.equals(releaseTag(staged));
        } catch (IOException | NoSuchAlgorithmException | RuntimeException ex) {
            return false;
        }
    }

    private static byte[] hex(String digest) {
        byte[] bytes = new byte[digest.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(digest.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static Release fetchRelease(String installed) throws IOException {
        HttpURLConnection connection = connect(LATEST, "application/vnd.github+json");
        try (InputStream input = connection.getInputStream()) {
            ByteArrayOutputStream json = new ByteArrayOutputStream();
            copy(input, json, 1024 * 1024, null);
            return parseRelease(new String(json.toByteArray(), StandardCharsets.UTF_8), installed);
        } finally {
            connection.disconnect();
        }
    }

    static Release parseRelease(String json, String installed) throws IOException {
        JsonObject metadata = JsonParser.parseString(json).getAsJsonObject();
        if (metadata.get("draft").getAsBoolean() || metadata.get("prerelease").getAsBoolean()) {
            return null;
        }
        String tag = metadata.get("tag_name").getAsString();
        if (!isNewer(tag, installed)) {
            return null;
        }
        URI assetUrl = URI.create("https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + ASSET_NAME);
        for (JsonElement entry : metadata.getAsJsonArray("assets")) {
            JsonObject asset = entry.getAsJsonObject();
            if (ASSET_NAME.equals(asset.get("name").getAsString())) {
                long size = asset.get("size").getAsLong();
                JsonElement digestValue = asset.get("digest");
                Matcher digest = DIGEST.matcher(digestValue != null && digestValue.isJsonPrimitive()
                        ? digestValue.getAsString() : "");
                if (size <= 0 || size > MAX_JAR_SIZE || !digest.matches()
                        || !assetUrl.toString().equals(asset.get("browser_download_url").getAsString())) {
                    throw new IOException("Invalid download metadata for " + tag);
                }
                return new Release(tag, assetUrl, size, digest.group(1));
            }
        }
        throw new IOException("Missing " + ASSET_NAME + " for " + tag);
    }

    static boolean isNewer(String candidate, String installed) {
        Matcher next = TAG.matcher(candidate);
        Matcher current = TAG.matcher(installed);
        if (!next.matches() || !current.matches()) {
            return false;
        }
        for (int i = 1; i <= next.groupCount(); i++) {
            int difference = Integer.compare(Integer.parseInt(next.group(i)), Integer.parseInt(current.group(i)));
            if (difference != 0) {
                return difference > 0;
            }
        }
        return false;
    }

    private static HttpURLConnection connect(URI uri, String accept) throws IOException {
        for (int redirect = 0; redirect <= 3; redirect++) {
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getPort() != -1
                    || !("api.github.com".equals(host) || "github.com".equals(host)
                    || "release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host))) {
                throw new IOException("Unexpected GitHub download location");
            }
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("Accept", accept);
            connection.setRequestProperty("User-Agent", "OpenAugi-Updater");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            try {
                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_OK) {
                    return connection;
                }
                String location = connection.getHeaderField("Location");
                if ((status == 301 || status == 302 || status == 303 || status == 307 || status == 308) && location != null) {
                    uri = uri.resolve(location);
                } else {
                    throw new IOException("GitHub update request returned HTTP " + status);
                }
            } catch (IOException | RuntimeException ex) {
                connection.disconnect();
                throw ex;
            }
            connection.disconnect();
        }
        throw new IOException("Too many GitHub download redirects");
    }

    private static void download(Release release, Path staged) throws IOException {
        log("Downloading " + release.tag);
        HttpURLConnection connection = connect(release.url, "application/octet-stream");
        try (InputStream input = connection.getInputStream()) {
            saveDownload(input, staged, release);
        } finally {
            connection.disconnect();
        }
    }

    static void saveDownload(InputStream input, Path staged, Release release) throws IOException {
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        Files.deleteIfExists(staged);
        long length;
        try (OutputStream output = Files.newOutputStream(staged, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            length = copy(input, output, release.size, sha256);
        }
        byte[] expected = hex(release.digest);
        if (length != release.size || !MessageDigest.isEqual(expected, sha256.digest()) || !release.tag.equals(releaseTag(staged))) {
            throw new IOException("Downloaded JAR failed size, SHA-256 or release validation");
        }
    }

    private static long copy(InputStream input, OutputStream output, long limit, MessageDigest digest) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                throw new IOException("GitHub response exceeds the expected size");
            }
            output.write(buffer, 0, read);
            if (digest != null) {
                digest.update(buffer, 0, read);
            }
        }
        return total;
    }

    static void install(Path target, Path staged, String installed, String next) throws IOException, InterruptedException {
        try (FileChannel active = openLock(stateDirectory(target).resolve(CLIENT_LOCK)); FileLock exclusive = active.lock()) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(INSTALL_WAIT_SECONDS);
            boolean reported = false;
            while (true) {
                try {
                    if (!installed.equals(releaseTag(target))) {
                        log("Skipped " + next + " because the installed JAR changed");
                        return;
                    }
                    Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    log("Installed " + next);
                    return;
                } catch (NoSuchFileException ex) {
                    throw ex;
                } catch (FileSystemException ex) {
                    // Windows: "being used by another process" (sharing violation) or "access denied" while the
                    // game is still shutting down or another program reads the JAR. Linux never gets here.
                    if (System.nanoTime() - deadline >= 0) {
                        throw ex;
                    }
                    if (!reported) {
                        reported = true;
                        log("Game JAR is still in use, retrying for up to " + INSTALL_WAIT_SECONDS + " s: " + describe(ex));
                    }
                    Thread.sleep(1000);
                }
            }
        }
    }

    private static String releaseTag(Path path) throws IOException {
        try (JarFile jar = new JarFile(path.toFile())) {
            Manifest manifest = jar.getManifest();
            String tag = manifest == null ? null : manifest.getMainAttributes().getValue(RELEASE_ATTRIBUTE);
            return tag != null && TAG.matcher(tag).matches()
                    && jar.getJarEntry("net/minecraft/client/main/Main.class") != null
                    && jar.getJarEntry("openaugi-laby-voice-bridge.jar") != null
                    && jar.getJarEntry(HELPER_ENTRY) != null ? tag : null;
        }
    }

    static final class Release {
        final String tag;
        final URI url;
        final long size;
        final String digest;

        Release(String tag, URI url, long size, String digest) {
            this.tag = tag;
            this.url = url;
            this.size = size;
            this.digest = digest;
        }
    }
}
