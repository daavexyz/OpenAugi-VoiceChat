package net.augustus.modules.fun.skinderp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.HeadlessException;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import net.augustus.utils.interfaces.MC;

public class MinecraftSkinUploader implements MC {
   private static final int MAX_UPLOADS_PER_MINUTE = 20;
   private static final int MAX_SKIN_DOWNLOAD_BYTES = 2 * 1024 * 1024;
   private static final int CONNECT_TIMEOUT_MS = 10000;
   private static final int READ_TIMEOUT_MS = 10000;
   private static final String PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";
   private static final String SKINS_URL = "https://api.minecraftservices.com/minecraft/profile/skins";
   private static final String CAPES_ACTIVE_URL = "https://api.minecraftservices.com/minecraft/profile/capes/active";
   private static long rateLimitWindowStartMs = System.currentTimeMillis();
   private static int uploadsInCurrentWindow = 0;

   public static final class UnauthorizedException extends IOException {
      public UnauthorizedException(String message) {
         super(message);
      }
   }

   public static final class SkinData {
      public final byte[] pngBytes;
      public final BufferedImage image;
      public final String variant;
      public final String label;
      public final String sourceUrl;

      public SkinData(byte[] pngBytes, BufferedImage image, String variant, String label, String sourceUrl) {
         this.pngBytes = pngBytes;
         this.image = image;
         this.variant = normalizeVariant(variant);
         this.label = label;
         this.sourceUrl = sourceUrl;
      }
   }

   public static final class CapeInfo {
      public final String id;
      public final String alias;
      public final String url;
      public final boolean active;

      public CapeInfo(String id, String alias, String url, boolean active) {
         this.id = id;
         this.alias = alias;
         this.url = url;
         this.active = active;
      }
   }

   public static final class AccountAppearance {
      public final SkinData skin;
      public final List<CapeInfo> capes;
      public final String activeCapeId;

      public AccountAppearance(SkinData skin, List<CapeInfo> capes, String activeCapeId) {
         this.skin = skin;
         this.capes = capes != null ? capes : Collections.emptyList();
         this.activeCapeId = activeCapeId;
      }
   }

   public static final class UploadResult {
      public final boolean success;
      public final boolean unauthorized;
      public final boolean rateLimited;
      public final int statusCode;
      public final String message;
      public final String profileName;
      public final String skinUrl;
      public final String variant;

      private UploadResult(
         boolean success,
         boolean unauthorized,
         boolean rateLimited,
         int statusCode,
         String message,
         String profileName,
         String skinUrl,
         String variant
      ) {
         this.success = success;
         this.unauthorized = unauthorized;
         this.rateLimited = rateLimited;
         this.statusCode = statusCode;
         this.message = message;
         this.profileName = profileName;
         this.skinUrl = skinUrl;
         this.variant = variant;
      }

      public static UploadResult ok(int statusCode, String profileName, String skinUrl, String variant) {
         return ok(statusCode, "Skin updated successfully!", profileName, skinUrl, variant);
      }

      public static UploadResult ok(int statusCode, String message, String profileName, String skinUrl, String variant) {
         return new UploadResult(true, false, false, statusCode, message, profileName, skinUrl, variant);
      }

      public static UploadResult fail(int statusCode, boolean unauthorized, boolean rateLimited, String message) {
         return new UploadResult(false, unauthorized, rateLimited, statusCode, message, null, null, null);
      }
   }

   public static String normalizeVariant(String variant) {
      return variant != null && variant.trim().equalsIgnoreCase("slim") ? "slim" : "classic";
   }

   private static String readStream(InputStream stream) throws IOException {
      if (stream == null) {
         return "";
      }
      BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) {
         sb.append(line);
      }
      return sb.toString();
   }

   private static String readErrorResponse(HttpURLConnection conn) {
      try (InputStream errorStream = conn.getErrorStream()) {
         String body = readStream(errorStream);
         if (!body.isEmpty()) {
            return body;
         }
      } catch (IOException ignored) {
      }
      return "Unknown error";
   }

   private static String extractApiErrorMessage(String rawBody) {
      if (rawBody == null || rawBody.trim().isEmpty()) {
         return "Unknown error";
      }
      try {
         JsonElement parsed = JsonParser.parseString(rawBody);
         if (parsed.isJsonObject()) {
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("errorMessage") && !obj.get("errorMessage").isJsonNull()) {
               return obj.get("errorMessage").getAsString();
            }
            if (obj.has("error") && !obj.get("error").isJsonNull()) {
               return obj.get("error").getAsString();
            }
         }
      } catch (RuntimeException ignored) {
      }
      return rawBody;
   }

   private static synchronized void recordSuccessfulUpload() {
      uploadsInCurrentWindow++;
   }

   public static synchronized int getRemainingUploads() {
      return System.currentTimeMillis() - rateLimitWindowStartMs >= 60000L ? MAX_UPLOADS_PER_MINUTE : Math.max(0, MAX_UPLOADS_PER_MINUTE - uploadsInCurrentWindow);
   }

   private static synchronized boolean checkRateLimit() {
      long currentTimeMs = System.currentTimeMillis();
      if (currentTimeMs - rateLimitWindowStartMs >= 60000L) {
         uploadsInCurrentWindow = 0;
         rateLimitWindowStartMs = currentTimeMs;
      }
      return uploadsInCurrentWindow < MAX_UPLOADS_PER_MINUTE;
   }

   public static synchronized long getRateLimitResetMs() {
      long elapsed = System.currentTimeMillis() - rateLimitWindowStartMs;
      return elapsed >= 60000L ? 0L : 60000L - elapsed;
   }

   /** Validates PNG bytes as a 64x64 or 64x32 Minecraft skin texture. */
   public static BufferedImage decodeAndValidateSkin(byte[] pngBytes) throws IOException {
      if (pngBytes == null || pngBytes.length == 0) {
         throw new IOException("Skin file is empty.");
      }
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(pngBytes));
      if (image == null || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
         throw new IOException("Invalid skin dimensions (must be a 64x64 or 64x32 PNG).");
      }
      return image;
   }

   public static SkinData loadSkinFromFile(File file) throws IOException {
      if (file == null || !file.isFile()) {
         throw new IOException("Skin file not found.");
      }
      if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
         throw new IOException("Skin file must be a .png image.");
      }
      if (file.length() > MAX_SKIN_DOWNLOAD_BYTES) {
         throw new IOException("Skin file is too large.");
      }
      byte[] bytes = Files.readAllBytes(file.toPath());
      BufferedImage image = decodeAndValidateSkin(bytes);
      return new SkinData(bytes, image, "classic", file.getName(), null);
   }

   public static SkinData loadSkinFromUrl(String urlText, String variant, String label) throws IOException {
      if (urlText == null || urlText.trim().isEmpty()) {
         throw new IOException("Skin URL is empty.");
      }
      String trimmed = urlText.trim();
      if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
         throw new IOException("Skin URL must start with http:// or https://.");
      }
      byte[] bytes = downloadBytes(trimmed);
      BufferedImage image = decodeAndValidateSkin(bytes);
      return new SkinData(bytes, image, variant, label != null ? label : trimmed, trimmed);
   }

   public static SkinData loadSkinFromUsername(String username) throws IOException {
      if (username == null || username.trim().isEmpty()) {
         throw new IOException("Enter a player name, .png path, or URL.");
      }
      String cleaned = username.trim();
      if (!cleaned.matches("[A-Za-z0-9_]{1,16}")) {
         throw new IOException("Invalid Minecraft username: " + cleaned);
      }

      String lookupUrl = "https://api.mojang.com/users/profiles/minecraft/" + URLEncoder.encode(cleaned, "UTF-8");
      JsonObject profileLookup = getJson(lookupUrl, null);
      if (profileLookup == null || !profileLookup.has("id")) {
         throw new IOException("Player not found: " + cleaned);
      }

      String uuid = profileLookup.get("id").getAsString();
      String resolvedName = profileLookup.has("name") ? profileLookup.get("name").getAsString() : cleaned;
      JsonObject sessionProfile = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid, null);
      if (sessionProfile == null || !sessionProfile.has("properties")) {
         throw new IOException("Could not load textures for " + resolvedName + ".");
      }

      JsonArray properties = sessionProfile.getAsJsonArray("properties");
      for (JsonElement element : properties) {
         if (!element.isJsonObject()) {
            continue;
         }
         JsonObject prop = element.getAsJsonObject();
         if (!prop.has("name") || !"textures".equals(prop.get("name").getAsString()) || !prop.has("value")) {
            continue;
         }
         String decoded = new String(Base64.getDecoder().decode(prop.get("value").getAsString()), StandardCharsets.UTF_8);
         JsonObject texturesObj = JsonParser.parseString(decoded).getAsJsonObject();
         JsonObject textures = texturesObj.getAsJsonObject("textures");
         if (textures != null && textures.has("SKIN")) {
            JsonObject skinObj = textures.getAsJsonObject("SKIN");
            String skinUrl = skinObj.get("url").getAsString();
            String variant = "classic";
            if (skinObj.has("metadata") && skinObj.get("metadata").isJsonObject()) {
               JsonObject metadata = skinObj.getAsJsonObject("metadata");
               if (metadata.has("model") && "slim".equalsIgnoreCase(metadata.get("model").getAsString())) {
                  variant = "slim";
               }
            }
            return loadSkinFromUrl(skinUrl, variant, "Player: " + resolvedName);
         }
      }
      throw new IOException(resolvedName + " uses a default skin (no custom skin URL).");
   }

   /** Fetches the currently active skin, variant, and owned Mojang capes of a Microsoft profile. */
   public static AccountAppearance fetchAccountAppearance(String accessToken) throws IOException {
      if (accessToken == null || accessToken.trim().isEmpty()) {
         throw new IOException("No access token available.");
      }
      JsonObject profile = getJson(PROFILE_URL, accessToken);
      if (profile == null) {
         throw new IOException("Profile not found.");
      }

      SkinData activeSkinData = null;
      if (profile.has("skins") && profile.get("skins").isJsonArray()) {
         JsonArray skins = profile.getAsJsonArray("skins");
         JsonObject activeSkin = null;
         for (JsonElement element : skins) {
            if (!element.isJsonObject()) {
               continue;
            }
            JsonObject candidate = element.getAsJsonObject();
            if (activeSkin == null) {
               activeSkin = candidate;
            }
            if (candidate.has("state") && "ACTIVE".equalsIgnoreCase(candidate.get("state").getAsString())) {
               activeSkin = candidate;
               break;
            }
         }
         if (activeSkin != null && activeSkin.has("url")) {
            String url = activeSkin.get("url").getAsString();
            String variant = activeSkin.has("variant") ? activeSkin.get("variant").getAsString() : "classic";
            activeSkinData = loadSkinFromUrl(url, variant, "Current skin");
         }
      }

      List<CapeInfo> capes = new ArrayList<>();
      String activeCapeId = null;
      if (profile.has("capes") && profile.get("capes").isJsonArray()) {
         for (JsonElement element : profile.getAsJsonArray("capes")) {
            if (!element.isJsonObject()) {
               continue;
            }
            JsonObject obj = element.getAsJsonObject();
            String id = obj.has("id") && !obj.get("id").isJsonNull() ? obj.get("id").getAsString() : "";
            String alias = obj.has("alias") && !obj.get("alias").isJsonNull() ? obj.get("alias").getAsString() : id;
            String url = obj.has("url") && !obj.get("url").isJsonNull() ? obj.get("url").getAsString() : "";
            boolean active = obj.has("state") && "ACTIVE".equalsIgnoreCase(obj.get("state").getAsString());
            if (!id.isEmpty()) {
               capes.add(new CapeInfo(id, alias, url, active));
               if (active) {
                  activeCapeId = id;
               }
            }
         }
      }

      if (activeSkinData == null && capes.isEmpty()) {
         throw new IOException("Profile has no skin data.");
      }
      return new AccountAppearance(activeSkinData, capes, activeCapeId);
   }

   /** Fetches the currently active skin and variant of a Microsoft Minecraft profile. */
   public static SkinData fetchAccountSkin(String accessToken) throws IOException {
      AccountAppearance appearance = fetchAccountAppearance(accessToken);
      if (appearance.skin == null) {
         throw new IOException("No active skin found.");
      }
      return appearance.skin;
   }

   public static BufferedImage downloadCapeImage(String urlString) throws IOException {
      if (urlString == null || urlString.trim().isEmpty()) {
         throw new IOException("Cape URL is empty.");
      }
      byte[] bytes = downloadBytes(urlString.trim());
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
      if (img == null || img.getWidth() < 22 || img.getHeight() < 17) {
         throw new IOException("Invalid cape image.");
      }
      return img;
   }

   /** Extracts the 10x16 front face of a Mojang/OptiFine cape image for crisp 2D preview rendering. */
   public static BufferedImage extractCapeFront(BufferedImage capeImage) {
      if (capeImage == null || capeImage.getWidth() < 22 || capeImage.getHeight() < 17) {
         return null;
      }
      int w = capeImage.getWidth();
      int h = capeImage.getHeight();
      int sx;
      int sy;
      int sw;
      int sh;
      if (w == h * 2) {
         sx = Math.max(0, w / 64);
         sy = Math.max(0, h / 32);
         sw = Math.max(1, (w * 10) / 64);
         sh = Math.max(1, (h * 16) / 32);
      } else {
         int unit = Math.max(1, w / 22);
         sx = unit;
         sy = unit;
         sw = Math.min(w - sx, 10 * unit);
         sh = Math.min(h - sy, 16 * unit);
      }
      BufferedImage front = new BufferedImage(40, 64, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = front.createGraphics();
      try {
         g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
         g.drawImage(capeImage, 0, 0, 40, 64, sx, sy, sx + sw, sy + sh, null);
      } finally {
         g.dispose();
      }
      return front;
   }

   public static UploadResult setAccountCape(String accessToken, String capeId) {
      if (accessToken == null || accessToken.trim().isEmpty()) {
         return UploadResult.fail(401, true, false, "No Microsoft access token available.");
      }
      boolean removeCape = capeId == null || capeId.trim().isEmpty();
      HttpURLConnection conn = null;
      try {
         conn = (HttpURLConnection)new URL(CAPES_ACTIVE_URL).openConnection();
         conn.setRequestMethod(removeCape ? "DELETE" : "PUT");
         conn.setRequestProperty("Authorization", "Bearer " + accessToken);
         conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
         conn.setReadTimeout(READ_TIMEOUT_MS);
         if (!removeCape) {
            JsonObject payload = new JsonObject();
            payload.addProperty("capeId", capeId.trim());
            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream out = conn.getOutputStream()) {
               out.write(body);
            }
         }
         int responseCode = conn.getResponseCode();
         if (responseCode == 200 || responseCode == 204) {
            return UploadResult.ok(responseCode, removeCape ? "Cape hidden!" : "Cape updated!", null, null, null);
         }
         if (responseCode == 429) {
            return UploadResult.fail(responseCode, false, true, "Mojang rate limit exceeded. Wait a moment and try again.");
         }
         if (responseCode == 401) {
            return UploadResult.fail(responseCode, true, false, "Authentication failed! Token expired or invalid.");
         }
         String msg = extractApiErrorMessage(readErrorResponse(conn));
         return UploadResult.fail(responseCode, false, false, "Cape update failed (HTTP " + responseCode + "): " + msg);
      } catch (IOException e) {
         return UploadResult.fail(-1, false, false, "Error updating cape: " + e.getMessage());
      } finally {
         if (conn != null) {
            conn.disconnect();
         }
      }
   }

   /**
    * Opens a native file chooser dialog. Uses zenity/kdialog on Linux to avoid AWT/Swing hangs under
    * Wayland + LWJGL 2, and falls back to JFileChooser on other platforms.
    */
   public static File choosePngFileNative(File startDir, String title) throws IOException {
      String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
      if (os.contains("linux") || os.contains("nix") || os.contains("nux")) {
         File zenityResult = tryLinuxCommandChooser(
            new String[]{
               "zenity",
               "--file-selection",
               "--title=" + title,
               "--file-filter=PNG Skin Files (*.png) | *.png *.PNG"
            },
            startDir,
            true
         );
         if (zenityResult != UNSUPPORTED_DIALOG_TOOL) {
            return zenityResult;
         }
         File kdialogResult = tryLinuxCommandChooser(
            new String[]{
               "kdialog",
               "--title",
               title,
               "--getopenfilename",
               startDir != null && startDir.isDirectory() ? startDir.getAbsolutePath() : System.getProperty("user.home", "."),
               "*.png *.PNG|PNG Skin Files"
            },
            null,
            false
         );
         if (kdialogResult != UNSUPPORTED_DIALOG_TOOL) {
            return kdialogResult;
         }
      }

      AtomicReference<File> chosenRef = new AtomicReference<>();
      AtomicReference<Throwable> errorRef = new AtomicReference<>();
      Runnable openSwing = () -> {
         try {
            JFileChooser chooser = new JFileChooser() {
               @Override
               protected JDialog createDialog(Component parent) throws HeadlessException {
                  JDialog dialog = super.createDialog(parent);
                  dialog.setAlwaysOnTop(true);
                  return dialog;
               }
            };
            chooser.setDialogTitle(title);
            chooser.setFileFilter(new FileNameExtensionFilter("PNG Skin Files (*.png)", "png"));
            if (startDir != null && startDir.isDirectory()) {
               chooser.setCurrentDirectory(startDir);
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
               chosenRef.set(chooser.getSelectedFile());
            }
         } catch (Throwable t) {
            errorRef.set(t);
         }
      };

      try {
         if (SwingUtilities.isEventDispatchThread()) {
            openSwing.run();
         } else {
            SwingUtilities.invokeAndWait(openSwing);
         }
      } catch (Exception e) {
         throw new IOException("Could not open file chooser: " + e.getMessage(), e);
      }
      if (errorRef.get() != null) {
         throw new IOException("File chooser failed: " + errorRef.get().getMessage(), errorRef.get());
      }
      return chosenRef.get();
   }

   private static final File UNSUPPORTED_DIALOG_TOOL = new File("__UNSUPPORTED_DIALOG_TOOL__");

   private static File tryLinuxCommandChooser(String[] baseArgs, File startDir, boolean appendFilenameFlag) {
      List<String> cmd = new ArrayList<>();
      Collections.addAll(cmd, baseArgs);
      if (appendFilenameFlag && startDir != null && startDir.isDirectory()) {
         String path = startDir.getAbsolutePath();
         cmd.add("--filename=" + (path.endsWith(File.separator) ? path : path + File.separator));
      }
      try {
         ProcessBuilder pb = new ProcessBuilder(cmd);
         pb.redirectErrorStream(false);
         Process process = pb.start();
         String stdout;
         try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            stdout = reader.readLine();
         }
         if (!process.waitFor(5, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            return null;
         }
         int exit = process.exitValue();
         if (exit == 0 && stdout != null && !stdout.trim().isEmpty()) {
            return new File(stdout.trim());
         }
         if (exit == 1 || exit == 5) {
            return null;
         }
         return null;
      } catch (IOException e) {
         return UNSUPPORTED_DIALOG_TOOL;
      } catch (InterruptedException e) {
         Thread.currentThread().interrupt();
         return null;
      }
   }

   public static boolean uploadSkin(File file, String str) {
      if (mc.getSession() == null) {
         System.err.println("[SkinUpload] No active session!");
         return false;
      }
      String token = mc.getSession().getToken();
      if (token == null || token.isEmpty()) {
         System.err.println("[SkinUpload] No access token available!");
         return false;
      }
      try {
         SkinData skin = loadSkinFromFile(file);
         UploadResult result = uploadSkinBytes(token, skin.pngBytes, str, file.getName());
         if (!result.success) {
            System.err.println("[SkinUpload] " + result.message);
         }
         return result.success;
      } catch (IOException e) {
         System.err.println("[SkinUpload] " + e.getMessage());
         return false;
      }
   }

   public static UploadResult uploadSkinBytes(String accessToken, byte[] pngBytes, String variant, String filename) {
      if (!checkRateLimit()) {
         return UploadResult.fail(429, false, true, "Rate limit exceeded! Maximum 20 uploads per minute.");
      }
      if (accessToken == null || accessToken.trim().isEmpty()) {
         return UploadResult.fail(401, true, false, "No Microsoft access token available.");
      }

      try {
         decodeAndValidateSkin(pngBytes);
      } catch (IOException e) {
         return UploadResult.fail(400, false, false, e.getMessage());
      }

      String normalizedVariant = normalizeVariant(variant);
      String safeFilename = (filename == null || filename.trim().isEmpty()) ? "skin.png" : filename.replaceAll("[\"\\r\\n]", "_");
      if (!safeFilename.toLowerCase(Locale.ROOT).endsWith(".png")) {
         safeFilename = safeFilename + ".png";
      }
      String boundary = "----OpenAugiBoundary" + System.currentTimeMillis();

      HttpURLConnection conn = null;
      try {
         conn = (HttpURLConnection)new URL(SKINS_URL).openConnection();
         conn.setRequestMethod("POST");
         conn.setDoOutput(true);
         conn.setRequestProperty("Authorization", "Bearer " + accessToken);
         conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
         conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
         conn.setReadTimeout(READ_TIMEOUT_MS);

         try (OutputStream outputStream = conn.getOutputStream(); DataOutputStream out = new DataOutputStream(outputStream)) {
            out.writeBytes("--" + boundary + "\r\n");
            out.writeBytes("Content-Disposition: form-data; name=\"variant\"\r\n\r\n");
            out.writeBytes(normalizedVariant + "\r\n");
            out.writeBytes("--" + boundary + "\r\n");
            out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"" + safeFilename + "\"\r\n");
            out.writeBytes("Content-Type: image/png\r\n\r\n");
            out.write(pngBytes);
            out.writeBytes("\r\n");
            out.writeBytes("--" + boundary + "--\r\n");
            out.flush();
         }

         int responseCode = conn.getResponseCode();
         if (responseCode == 200 || responseCode == 204) {
            recordSuccessfulUpload();
            String profileName = null;
            String skinUrl = null;
            String appliedVariant = normalizedVariant;
            try (InputStream in = conn.getInputStream()) {
               String body = readStream(in);
               if (!body.isEmpty()) {
                  JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
                  if (obj.has("name") && !obj.get("name").isJsonNull()) {
                     profileName = obj.get("name").getAsString();
                  }
                  if (obj.has("skins") && obj.get("skins").isJsonArray()) {
                     for (JsonElement element : obj.getAsJsonArray("skins")) {
                        if (!element.isJsonObject()) {
                           continue;
                        }
                        JsonObject skin = element.getAsJsonObject();
                        if (skin.has("state") && "ACTIVE".equalsIgnoreCase(skin.get("state").getAsString())) {
                           if (skin.has("url")) {
                              skinUrl = skin.get("url").getAsString();
                           }
                           if (skin.has("variant")) {
                              appliedVariant = normalizeVariant(skin.get("variant").getAsString());
                           }
                           break;
                        }
                     }
                  }
               }
            } catch (Exception ignored) {
            }
            System.out.println("[SkinUpload] Skin uploaded successfully!");
            return UploadResult.ok(responseCode, profileName, skinUrl, appliedVariant);
         }
         if (responseCode == 429) {
            return UploadResult.fail(responseCode, false, true, "Mojang rate limit exceeded. Wait a moment and try again.");
         }
         if (responseCode == 401) {
            return UploadResult.fail(responseCode, true, false, "Authentication failed! Token expired or invalid.");
         }
         String msg = extractApiErrorMessage(readErrorResponse(conn));
         return UploadResult.fail(responseCode, false, false, "Upload failed (HTTP " + responseCode + "): " + msg);
      } catch (IOException e) {
         return UploadResult.fail(-1, false, false, "Error uploading skin: " + e.getMessage());
      } finally {
         if (conn != null) {
            conn.disconnect();
         }
      }
   }

   /** Renders an 8x8 head with hat overlay scaled to 64x64 for crisp avatar display. */
   public static BufferedImage extractSkinHead(BufferedImage skinImage) {
      if (skinImage == null) {
         return null;
      }
      BufferedImage head = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = head.createGraphics();
      try {
         g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
         g.drawImage(skinImage, 0, 0, 64, 64, 8, 8, 16, 16, null);
         g.drawImage(skinImage, 0, 0, 64, 64, 40, 8, 48, 16, null);
      } finally {
         g.dispose();
      }
      return head;
   }

   private static JsonObject getJson(String urlString, String bearerToken) throws IOException {
      HttpURLConnection conn = (HttpURLConnection)new URL(urlString).openConnection();
      try {
         conn.setRequestMethod("GET");
         conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
         conn.setReadTimeout(READ_TIMEOUT_MS);
         if (bearerToken != null && !bearerToken.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
         }
         int status = conn.getResponseCode();
         if (status == 204 || status == 404) {
            return null;
         }
         if (status == 401) {
            throw new UnauthorizedException("Unauthorized (HTTP 401)");
         }
         if (status != 200) {
            throw new IOException("HTTP " + status + ": " + extractApiErrorMessage(readErrorResponse(conn)));
         }
         try (InputStream in = conn.getInputStream()) {
            return JsonParser.parseString(readStream(in)).getAsJsonObject();
         }
      } finally {
         conn.disconnect();
      }
   }

   private static byte[] downloadBytes(String urlString) throws IOException {
      HttpURLConnection conn = (HttpURLConnection)new URL(urlString).openConnection();
      try {
         conn.setInstanceFollowRedirects(true);
         conn.setRequestMethod("GET");
         conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
         conn.setReadTimeout(READ_TIMEOUT_MS);
         conn.setRequestProperty("User-Agent", "OpenAugi-SkinClient");
         int status = conn.getResponseCode();
         if (status != 200) {
            throw new IOException("Failed to download texture (HTTP " + status + ").");
         }
         try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
               total += read;
               if (total > MAX_SKIN_DOWNLOAD_BYTES) {
                  throw new IOException("Downloaded texture exceeds 2 MB limit.");
               }
               out.write(buffer, 0, read);
            }
            return out.toByteArray();
         }
      } finally {
         conn.disconnect();
      }
   }
}
