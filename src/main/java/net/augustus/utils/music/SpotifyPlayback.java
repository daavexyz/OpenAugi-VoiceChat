package net.augustus.utils.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

public final class SpotifyPlayback {
   private static final String FIELD_SEPARATOR = "\u001f";
   private static final String MPRIS_FORMAT = String.join(FIELD_SEPARATOR, "{{status}}", "{{mpris:trackid}}",
      "{{title}}", "{{artist}}", "{{album}}", "{{position}}", "{{mpris:length}}", "{{mpris:artUrl}}");
   private static final int COVER_LIMIT = 1024 * 1024;
   private static final int PROCESS_LIMIT = 2 * COVER_LIMIT;

   private final String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
   private volatile Snapshot current;
   private volatile String status = "Looking for Spotify...";
   private volatile boolean coverEnabled;
   private volatile File logFile;
   private String windowsCommand;
   private volatile Process windowsProcess;
   private boolean windowsProcessCover;
   private long windowsStartedAt;
   private boolean windowsBackoff;
   private long windowsRetryAt;
   private int windowsFailures;
   private boolean closed;
   private Thread shutdownHook;
   private volatile WindowsState windowsState;

   public boolean isWindows() {
      return os.startsWith("windows");
   }

   public Snapshot getCurrent() {
      return current;
   }

   public String getStatus() {
      return status;
   }

   public void setCoverEnabled(boolean enabled) {
      coverEnabled = enabled;
   }

   /** Where PowerShell errors of the Windows media session are appended. */
   public void setLogFile(File file) {
      logFile = file;
   }

   /** Stops the Windows media session helper. */
   public synchronized void close() {
      closed = true;
      stopWindowsProcess();
      Thread hook = shutdownHook;
      shutdownHook = null;
      if (hook != null && hook != Thread.currentThread()) {
         try {
            Runtime.getRuntime().removeShutdownHook(hook);
         } catch (IllegalStateException shuttingDown) {
            // The hook is running or about to run; it only repeats this cleanup.
         }
      }
   }

   public void poll() {
      try {
         Sample sample;
         if (isWindows()) {
            sample = readWindows();
         } else if (os.startsWith("linux")) {
            sample = readLinux();
         } else {
            status = "Spotify HUD supports Linux and Windows";
            return;
         }

         if (sample == CONNECTING) {
            status = "Connecting to Spotify...";
            current = null;
            return;
         }
         if (sample == null || sample.title.isEmpty() || "Stopped".equalsIgnoreCase(sample.status)
               || "Closed".equalsIgnoreCase(sample.status)) {
            status = "Waiting for Spotify";
            current = null;
            return;
         }
         current = new Snapshot(sample, current, System.nanoTime());
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
      } catch (IOException | RuntimeException unavailable) {
         status = isWindows() ? "Spotify media session unavailable" : "Spotify unavailable (check playerctl)";
         current = null;
      }
   }

   private Sample readLinux() throws IOException, InterruptedException {
      String output = run(new ProcessBuilder("playerctl", "--player=spotify,spotifyd,librespot",
         "metadata", "--format", MPRIS_FORMAT), 1500);
      if (output == null) {
         return null;
      }
      String[] fields = output.split(FIELD_SEPARATOR, -1);
      if (fields.length != 8) {
         return null;
      }
      return new Sample(fields[0], fields[1], fields[2], fields[3], fields[4],
         microsecondsToMillis(fields[5]), microsecondsToMillis(fields[6]), fields[7].trim());
   }

   /*
    * Windows: one long-running PowerShell process prints one JSON line per second. Starting PowerShell for every
    * poll was slow, and it never got EOF on stdin, so each query hung until the timeout.
    */
   private synchronized Sample readWindows() throws IOException {
      if (closed) {
         return null;
      }
      long now = System.nanoTime();
      Process process = windowsProcess;
      if (process != null && windowsProcessCover != coverEnabled) {
         // The cover setting is passed at start, so restart with the new one.
         stopWindowsProcess();
         process = null;
      } else if (process != null && !process.isAlive()) {
         failWindows(now);
         throw new IOException("Media session helper exited");
      }
      if (process == null) {
         if (windowsBackoff && now - windowsRetryAt < 0) {
            throw new IOException("Waiting before restarting the media session helper");
         }
         windowsBackoff = false;
         startWindowsProcess(now);
         return CONNECTING;
      }

      WindowsState state = windowsState;
      if (state == null) {
         if (now - windowsStartedAt > TimeUnit.SECONDS.toNanos(20)) {
            failWindows(now);
            throw new IOException("Media session helper did not answer");
         }
         return CONNECTING;
      }
      if (now - state.receivedAt > TimeUnit.SECONDS.toNanos(10)) {
         failWindows(now);
         throw new IOException("Media session helper stopped answering");
      }
      windowsFailures = 0;
      if (state.error != null) {
         throw new IOException(state.error);
      }
      Sample sample = state.sample;
      if (sample != null && "Playing".equalsIgnoreCase(sample.status) && sample.positionMs > 0) {
         long elapsed = TimeUnit.NANOSECONDS.toMillis(now - state.receivedAt);
         long position = sample.positionMs + elapsed;
         if (sample.durationMs > 0) {
            position = Math.min(sample.durationMs, position);
         }
         sample = new Sample(sample.status, sample.id, sample.title, sample.artist, sample.album,
            position, sample.durationMs, sample.cover);
      }
      return sample;
   }

   /** Stops the helper and waits 4, 8, 16 and then 30 seconds before the next start. */
   private void failWindows(long now) {
      stopWindowsProcess();
      windowsFailures++;
      windowsBackoff = true;
      windowsRetryAt = now + TimeUnit.SECONDS.toNanos(Math.min(30L, 2L << Math.min(4, windowsFailures)));
   }

   private void startWindowsProcess(long now) throws IOException {
      if (windowsCommand == null) {
         try (InputStream script = SpotifyPlayback.class.getResourceAsStream("/assets/augustus/music/spotify-session.ps1")) {
            if (script == null) {
               throw new IOException("Missing Windows media session script");
            }
            String text = new String(readLimited(script, 16 * 1024), StandardCharsets.UTF_8);
            windowsCommand = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_16LE));
         }
      }

      ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
         "-WindowStyle", "Hidden", "-EncodedCommand", windowsCommand);
      boolean cover = coverEnabled;
      builder.environment().put("OPENAUGI_MUSIC_COVER", cover ? "1" : "0");
      builder.environment().put("OPENAUGI_MUSIC_PARENT", currentProcessId());
      // stderr carries CLIXML records, so it must not be mixed into the JSON on stdout.
      builder.redirectError(errorLog());
      windowsState = null;
      windowsStartedAt = now;
      windowsProcessCover = cover;
      Process process = builder.start();
      // PowerShell reads stdin until EOF before it runs the command.
      process.getOutputStream().close();
      windowsProcess = process;
      if (shutdownHook == null) {
         // Java does not end child processes on exit; the script also stops once the game process is gone.
         shutdownHook = new Thread(this::close, "OpenAugi Music Session Shutdown");
         Runtime.getRuntime().addShutdownHook(shutdownHook);
      }
      Thread reader = new Thread(() -> readWindowsOutput(process), "OpenAugi Music Session");
      reader.setDaemon(true);
      reader.start();
   }

   private ProcessBuilder.Redirect errorLog() {
      File file = logFile;
      if (file != null) {
         try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null) {
               parent.mkdirs();
            }
            if (file.length() > 256 * 1024) {
               file.delete();
            }
            return ProcessBuilder.Redirect.appendTo(file);
         } catch (SecurityException ignored) {
            // Fall through to discarding the output.
         }
      }
      return ProcessBuilder.Redirect.to(new File("NUL"));
   }

   private void stopWindowsProcess() {
      Process process = windowsProcess;
      windowsProcess = null;
      windowsState = null;
      if (process != null) {
         process.destroyForcibly();
      }
   }

   private void readWindowsOutput(Process process) {
      // The script sends a cover once per track; [0] is that track, [1] the Base64 image.
      String[] cover = new String[2];
      String lastError = null;
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
         String line;
         while ((line = reader.readLine()) != null) {
            if (windowsProcess != process) {
               return;
            }
            WindowsState state = parseWindowsLine(line.trim(), cover);
            if (state != null && state.error != null && !state.error.equals(lastError)) {
               System.err.println("[OpenAugi Music] " + state.error);
            }
            lastError = state == null ? lastError : state.error;
            if (state != null && windowsProcess == process) {
               windowsState = state;
            }
         }
      } catch (IOException | RuntimeException ignored) {
         // The poll thread notices the dead process and restarts it.
      }
   }

   static WindowsState parseWindowsLine(String line, String[] cover) {
      if (!line.startsWith("{") || line.length() > PROCESS_LIMIT) {
         return null;
      }
      long now = System.nanoTime();
      JsonObject json = JsonParser.parseString(line).getAsJsonObject();
      if (json.has("error")) {
         cover[0] = null;
         cover[1] = null;
         return new WindowsState(null, "Spotify media session error: " + json.get("error").getAsString(), now);
      }
      if (!json.has("id")) {
         cover[0] = null;
         cover[1] = null;
         return new WindowsState(null, null, now);
      }
      String track = json.get("id").getAsString();
      if (json.has("cover")) {
         cover[0] = track;
         cover[1] = json.get("cover").getAsString();
      }
      Sample sample = new Sample(json.get("status").getAsString(), track, json.get("title").getAsString(),
         json.get("artist").getAsString(), json.get("album").getAsString(),
         json.get("position").getAsLong(), json.get("duration").getAsLong(),
         track.equals(cover[0]) ? cover[1] : "");
      return new WindowsState(sample, null, now);
   }

   private static String currentProcessId() {
      String name = ManagementFactory.getRuntimeMXBean().getName();
      int at = name.indexOf('@');
      String id = at > 0 ? name.substring(0, at) : "";
      return id.matches("\\d{1,10}") ? id : "0";
   }

   private static long microsecondsToMillis(String value) {
      try {
         return Long.parseLong(value.trim()) / 1000;
      } catch (NumberFormatException missing) {
         return -1;
      }
   }

   private static String run(ProcessBuilder builder, long timeoutMs) throws IOException, InterruptedException {
      builder.redirectErrorStream(true);
      Process process = builder.start();
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
      try (InputStream input = process.getInputStream()) {
         ByteArrayOutputStream output = new ByteArrayOutputStream();
         byte[] buffer = new byte[8192];
         while (process.isAlive()) {
            if (System.nanoTime() >= deadline) {
               throw new IOException("Spotify media session query timed out");
            }
            int available = input.available();
            if (available == 0) {
               process.waitFor(25, TimeUnit.MILLISECONDS);
               continue;
            }
            int bytes = input.read(buffer, 0, Math.min(available, buffer.length));
            if (bytes > 0) {
               output.write(buffer, 0, bytes);
               if (output.size() > PROCESS_LIMIT) {
                  throw new IOException("Spotify media session response too large");
               }
            }
         }
         if (process.exitValue() != 0) {
            return null;
         }
         output.write(readLimited(input, PROCESS_LIMIT - output.size()));
         // Preserve the final field delimiter when MPRIS has no artwork.
         return new String(output.toByteArray(), StandardCharsets.UTF_8).replaceFirst("[\\r\\n]+$", "");
      } finally {
         process.destroyForcibly();
      }
   }

   static byte[] readLimited(InputStream input, int limit) throws IOException {
      ByteArrayOutputStream output = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int bytes;
      while ((bytes = input.read(buffer)) != -1) {
         if (Thread.currentThread().isInterrupted() || output.size() + bytes > limit) {
            throw new IOException("Media read interrupted or too large");
         }
         output.write(buffer, 0, bytes);
      }
      return output.toByteArray();
   }

   static byte[] download(URL url, int limit) throws IOException {
      HttpURLConnection connection = (HttpURLConnection) url.openConnection();
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(2500);
      connection.setReadTimeout(3500);
      connection.setRequestProperty("User-Agent", "OpenAugi Music Player (https://github.com/daavexyz/OpenAugi-VoiceChat)");
      try {
         int response = connection.getResponseCode();
         if (response == HttpURLConnection.HTTP_NOT_FOUND) {
            return new byte[0];
         }
         if (response != HttpURLConnection.HTTP_OK) {
            throw new IOException("Media request returned HTTP " + response);
         }
         try (InputStream input = connection.getInputStream()) {
            return readLimited(input, limit);
         }
      } finally {
         connection.disconnect();
      }
   }

   public BufferedImage loadCover(String source) throws IOException {
      byte[] bytes;
      if (isWindows()) {
         bytes = Base64.getDecoder().decode(source);
      } else {
         URL url = new URL(source);
         String host = url.getHost().toLowerCase(Locale.ROOT);
         if (!"https".equals(url.getProtocol())) {
            return null;
         }
         if ("open.spotify.com".equals(host) && url.getPath().matches("/image/[a-fA-F0-9]+")) {
            url = new URL("https://i.scdn.co" + url.getPath());
         } else if (!("i.scdn.co".equals(host) || host.endsWith(".spotifycdn.com"))) {
            return null;
         }
         bytes = download(url, COVER_LIMIT);
      }
      try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
         java.util.Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
         if (!readers.hasNext()) {
            return null;
         }
         ImageReader reader = readers.next();
         try {
            reader.setInput(input, true, true);
            int size = Math.max(reader.getWidth(0), reader.getHeight(0));
            if (size > 4096) {
               return null;
            }
            int step = Math.max(1, (size + 127) / 128);
            ImageReadParam parameters = reader.getDefaultReadParam();
            parameters.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, parameters);
         } finally {
            reader.dispose();
         }
      }
   }

   private static final Sample CONNECTING = new Sample("", "", "", "", "", 0, 0, "");

   static final class WindowsState {
      final Sample sample;
      final String error;
      final long receivedAt;

      WindowsState(Sample sample, String error, long receivedAt) {
         this.sample = sample;
         this.error = error;
         this.receivedAt = receivedAt;
      }
   }

   static final class Sample {
      final String status, id, title, artist, album, cover;
      final long positionMs, durationMs;

      Sample(String status, String id, String title, String artist, String album,
             long positionMs, long durationMs, String cover) {
         this.status = status;
         this.id = id;
         this.title = title.trim();
         this.artist = artist.trim();
         this.album = album.trim();
         this.positionMs = positionMs;
         this.durationMs = Math.max(0, durationMs);
         this.cover = cover;
      }
   }

   public static final class Snapshot {
      public final String key, title, artist, album, cover;
      public final long durationMs;
      public final boolean playing, estimatedPosition;
      private final long positionMs, sampledAtNanos;

      private Snapshot(Sample sample, Snapshot previous, long now) {
         this.title = sample.title;
         this.artist = sample.artist;
         this.album = sample.album;
         this.cover = sample.cover;
         this.key = String.join(FIELD_SEPARATOR, sample.id, title, artist, album);
         this.durationMs = sample.durationMs;
         this.playing = "Playing".equalsIgnoreCase(sample.status);
         this.estimatedPosition = sample.positionMs <= 0;
         this.positionMs = estimatedPosition && previous != null && previous.key.equals(key)
            && (previous.estimatedPosition || sample.positionMs < 0)
            ? previous.positionAt(now) : Math.max(0, sample.positionMs);
         this.sampledAtNanos = now;
      }

      public long positionAt(long now) {
         long elapsed = playing ? TimeUnit.NANOSECONDS.toMillis(Math.max(0, now - sampledAtNanos)) : 0;
         long position = positionMs + elapsed;
         return durationMs > 0 ? Math.min(durationMs, position) : position;
      }
   }
}
