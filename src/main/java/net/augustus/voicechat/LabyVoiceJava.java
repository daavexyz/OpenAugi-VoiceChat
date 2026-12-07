package net.augustus.voicechat;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class LabyVoiceJava {
    private static final boolean WINDOWS = File.separatorChar == '\\';
    private static final String JAVA = WINDOWS ? "java.exe" : "java";
    private static final Pattern VERSION = Pattern.compile("^(?:java|openjdk) version \"(?:1\\.)?(\\d+)");

    private LabyVoiceJava() {
    }

    static Path find(Path gameDirectory) throws InterruptedException {
        Set<Path> candidates = new LinkedHashSet<>();
        Path configured = path(System.getenv("OPENAUGI_JAVA25"));
        if (configured != null) {
            candidates.add(Files.isDirectory(configured) ? executable(configured) : configured);
        }
        candidates.add(executable(gameDirectory.resolve("openaugi-jdk25")));
        Path instance = path(System.getenv("INST_DIR"));
        if (instance != null && instance.getParent() != null
                && instance.getParent().endsWith("instances") && instance.getParent().getParent() != null) {
            Path prism = instance.getParent().getParent();
            candidates.add(executable(prism.resolve("openaugi-jdk25")));
            addInstallations(candidates, prism.resolve("java"));
        }
        Path javaHome = path(System.getenv("JAVA_HOME"));
        if (javaHome != null) {
            candidates.add(executable(javaHome));
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String entry : path.split(Pattern.quote(File.pathSeparator))) {
                Path directory = path(entry);
                if (directory != null && directory.isAbsolute()) {
                    candidates.add(directory.resolve(JAVA));
                }
            }
        }
        Path programFiles = WINDOWS ? path(System.getenv("ProgramFiles")) : null;
        if (programFiles != null) {
            addInstallations(candidates, programFiles.resolve("Eclipse Adoptium"));
            addInstallations(candidates, programFiles.resolve("Java"));
            addInstallations(candidates, programFiles.resolve("Microsoft"));
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate) && supportsBridge(candidate)) {
                return candidate.toAbsolutePath();
            }
        }
        return null;
    }

    private static Path executable(Path installation) {
        return installation.resolve("bin").resolve(JAVA);
    }

    private static void addInstallations(Set<Path> candidates, Path directory) {
        if (Files.isDirectory(directory)) {
            try (Stream<Path> installs = Files.list(directory)) {
                installs.filter(Files::isDirectory).map(LabyVoiceJava::executable).forEach(candidates::add);
            } catch (IOException ignored) {
                // Continue with the remaining Java locations.
            }
        }
    }

    private static Path path(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return Paths.get(value.trim());
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    private static boolean supportsBridge(Path executable) throws InterruptedException {
        Process check = null;
        try {
            check = new ProcessBuilder(executable.toAbsolutePath().toString(), "-version")
                    .redirectErrorStream(true).start();
            check.getOutputStream().close();
            try (BufferedReader output = new BufferedReader(
                    new InputStreamReader(check.getInputStream(), StandardCharsets.UTF_8))) {
                if (!check.waitFor(5, TimeUnit.SECONDS) || check.exitValue() != 0) {
                    return false;
                }
                String line;
                while ((line = output.readLine()) != null) {
                    Matcher version = VERSION.matcher(line);
                    if (version.find()) {
                        return Integer.parseInt(version.group(1)) >= 25;
                    }
                }
            }
        } catch (IOException | NumberFormatException ignored) {
            // This executable could not report a usable Java version.
        } finally {
            if (check != null && check.isAlive()) {
                check.destroyForcibly();
            }
        }
        return false;
    }
}
