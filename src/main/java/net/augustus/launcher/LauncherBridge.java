package net.augustus.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.augustus.ui.account.AccountLoginType;
import net.augustus.ui.account.MicrosoftLoginSteps;
import net.lenni0451.commons.httpclient.HttpResponse;
import net.lenni0451.commons.httpclient.exceptions.HttpRequestException;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.step.AbstractStep;
import net.raphimc.minecraftauth.step.java.StepMCProfile;
import net.raphimc.minecraftauth.step.java.session.StepFullJavaSession;
import net.raphimc.minecraftauth.step.msa.StepMsaDeviceCode;

/**
 * Headless entry point for the OpenAugi Launcher. It runs on the game's Java 8 runtime against
 * OpenAugustus.jar and reuses the alt manager's Microsoft login and its account file
 * (augustus/settings/Accounts.json), so the launcher and the game share one account list.
 *
 * <p>Usage: {@code LauncherBridge <accounts|login|session|remove> --gameDir DIR [--name NAME --type TYPE]}.
 * Every result is one JSON object per line on stdout. Only the "session" event carries a token, and
 * it is meant for the launcher process that reads the pipe.
 */
public final class LauncherBridge {
   private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().create();
   private static final Gson LINE = new GsonBuilder().disableHtmlEscaping().create();
   private static final int KEPT_BACKUPS = 10;
   private static PrintStream protocol;

   private LauncherBridge() {
   }

   public static void main(String[] args) {
      try {
         protocol = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
      } catch (IOException e) {
         throw new IllegalStateException(e);
      }
      // Libraries log to System.out; keep the protocol stream clean.
      System.setOut(System.err);
      int exit = 0;
      try {
         run(args);
      } catch (BridgeException e) {
         error(e.code, e.getMessage());
         exit = 1;
      } catch (Throwable t) {
         t.printStackTrace();
         error("internal", t.toString());
         exit = 1;
      }
      protocol.flush();
      System.exit(exit);
   }

   private static void run(String[] args) throws Exception {
      if (args.length == 0) {
         throw new BridgeException("usage", "Missing command.");
      }
      Map<String, String> options = options(Arrays.copyOfRange(args, 1, args.length));
      String gameDir = options.get("gameDir");
      if (gameDir == null || gameDir.isEmpty()) {
         throw new BridgeException("usage", "Missing --gameDir.");
      }
      File file = new File(new File(new File(gameDir, "augustus"), "settings"), "Accounts.json");
      switch (args[0]) {
         case "accounts":
            listAccounts(file);
            break;
         case "login":
            login(file);
            break;
         case "session":
            session(file, required(options, "name"), required(options, "type"));
            break;
         case "remove":
            remove(file, required(options, "name"), required(options, "type"));
            break;
         default:
            throw new BridgeException("usage", "Unknown command " + args[0] + ".");
      }
   }

   private static void listAccounts(File file) throws IOException {
      JsonArray list = new JsonArray();
      for (JsonElement element : readAccounts(file)) {
         if (!element.isJsonObject()) {
            continue;
         }
         JsonObject entry = element.getAsJsonObject();
         String type = string(entry, "Type");
         JsonObject account = new JsonObject();
         account.addProperty("name", string(entry, "Name"));
         account.addProperty("type", type);
         account.addProperty("supported", isSupported(type));
         account.addProperty("loggedIn", entry.has("LoggedIn") && entry.get("LoggedIn").getAsBoolean());
         account.addProperty("lastLogin", entry.has("LastLoginTime") ? entry.get("LastLoginTime").getAsLong() : 0L);
         list.add(account);
      }
      JsonObject event = event("accounts");
      event.add("accounts", list);
      emit(event);
   }

   private static void login(File file) throws Exception {
      AbstractStep<?, StepFullJavaSession.FullJavaSession> step = MinecraftAuth.JAVA_DEVICE_CODE_LOGIN;
      StepFullJavaSession.FullJavaSession session;
      try {
         session = step.getFromInput(MinecraftAuth.createHttpClient(), new StepMsaDeviceCode.MsaDeviceCodeCallback(code -> {
            JsonObject event = event("code");
            event.addProperty("userCode", code.getUserCode());
            event.addProperty("verificationUri", code.getVerificationUri());
            event.addProperty("directUri", code.getDirectVerificationUri());
            event.addProperty("expiresAt", code.getExpireTimeMs());
            emit(event);
         }));
      } catch (Exception e) {
         e.printStackTrace();
         throw new BridgeException("auth_failed", describe(e));
      }
      String name = session.getMcProfile().getName();
      String type = AccountLoginType.MICROSOFT_DEVICE_CODE.name();
      // Re-read: the login can take minutes and the game may have saved in between.
      JsonArray accounts = readAccounts(file);
      JsonObject entry = find(accounts, name, type);
      if (entry == null) {
         entry = newEntry(name, type);
         JsonArray updated = new JsonArray();
         updated.add(entry);
         updated.addAll(accounts);
         accounts = updated;
      }
      entry.addProperty("Name", name);
      entry.addProperty("LastLoginTime", System.currentTimeMillis());
      entry.addProperty("Working", true);
      entry.add("AccountData", step.toJson(session));
      writeAccounts(file, accounts);
      JsonObject event = event("account");
      event.addProperty("name", name);
      event.addProperty("type", type);
      emit(event);
   }

   private static void session(File file, String name, String type) throws Exception {
      JsonArray accounts = readAccounts(file);
      JsonObject entry = find(accounts, name, type);
      if (entry == null) {
         throw new BridgeException("not_found", "Account " + name + " was not found.");
      }
      AccountLoginType loginType = loginType(type);
      JsonObject data = entry.has("AccountData") && entry.get("AccountData").isJsonObject() ? entry.getAsJsonObject("AccountData") : null;
      if (data == null) {
         throw new BridgeException("auth_failed", "The account has no saved login.");
      }

      String profileName;
      String uuid;
      String accessToken;
      if (loginType == AccountLoginType.MICROSOFT_ACCESS_TOKEN) {
         accessToken = string(data, "Token");
         JsonObject profile;
         try {
            profile = fetchProfile(accessToken);
         } catch (IOException e) {
            throw new BridgeException("network", describe(e));
         }
         profileName = string(profile, "name");
         uuid = string(profile, "id");
         data.addProperty("username", profileName);
         data.addProperty("uuid", uuid);
      } else {
         AbstractStep<?, StepFullJavaSession.FullJavaSession> step = loginType == null ? null : MicrosoftLoginSteps.forType(loginType);
         if (step == null) {
            throw new BridgeException("unsupported", "Only Microsoft accounts can start the game.");
         }
         StepFullJavaSession.FullJavaSession session;
         try {
            session = step.refresh(MinecraftAuth.createHttpClient(), step.fromJson(data));
         } catch (StepMCProfile.ProfileNotFoundException e) {
            throw new BridgeException("no_profile", "This account does not own Minecraft.");
         } catch (Exception e) {
            e.printStackTrace();
            if (isConnectionProblem(e)) {
               throw new BridgeException("network", describe(e));
            }
            entry.addProperty("Working", false);
            writeAccounts(file, accounts);
            throw new BridgeException("auth_failed", describe(e));
         }
         StepMCProfile.MCProfile profile = session.getMcProfile();
         profileName = profile.getName();
         uuid = profile.getId().toString().replace("-", "");
         accessToken = profile.getMcToken().getAccessToken();
         entry.add("AccountData", step.toJson(session));
      }

      // The game signs in to the entry marked LoggedIn when it loads the alt manager.
      for (JsonElement element : accounts) {
         if (element.isJsonObject()) {
            element.getAsJsonObject().addProperty("LoggedIn", element == entry);
         }
      }
      entry.addProperty("Name", profileName);
      entry.addProperty("LastLoginTime", System.currentTimeMillis());
      entry.addProperty("Working", true);
      writeAccounts(file, accounts);

      JsonObject event = event("session");
      event.addProperty("name", profileName);
      event.addProperty("uuid", uuid);
      event.addProperty("accessToken", accessToken);
      emit(event);
   }

   private static void remove(File file, String name, String type) throws IOException {
      JsonArray accounts = readAccounts(file);
      JsonObject entry = find(accounts, name, type);
      if (entry == null) {
         throw new BridgeException("not_found", "Account " + name + " was not found.");
      }
      accounts.remove(entry);
      writeAccounts(file, accounts);
      emit(event("removed"));
   }

   private static JsonObject fetchProfile(String accessToken) throws IOException {
      HttpURLConnection connection = (HttpURLConnection)new URL("https://api.minecraftservices.com/minecraft/profile").openConnection();
      try {
         connection.setRequestProperty("Authorization", "Bearer " + accessToken);
         connection.setConnectTimeout(10000);
         connection.setReadTimeout(10000);
         int status = connection.getResponseCode();
         if (status == 401) {
            throw new BridgeException("auth_failed", "The saved access token has expired.");
         }
         if (status == 404) {
            throw new BridgeException("no_profile", "This account does not own Minecraft.");
         }
         if (status >= 500 || status == 429) {
            throw new BridgeException("network", "Minecraft services answered HTTP " + status + ".");
         }
         if (status != 200) {
            throw new BridgeException("auth_failed", "Minecraft services answered HTTP " + status + ".");
         }
         try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
         }
      } finally {
         connection.disconnect();
      }
   }

   static boolean isSupported(String type) {
      AccountLoginType loginType = loginType(type);
      return loginType == AccountLoginType.MICROSOFT_ACCESS_TOKEN || loginType != null && MicrosoftLoginSteps.forType(loginType) != null;
   }

   private static AccountLoginType loginType(String type) {
      try {
         return AccountLoginType.valueOf(type);
      } catch (IllegalArgumentException | NullPointerException e) {
         return null;
      }
   }

   static JsonArray readAccounts(File file) throws IOException {
      if (!file.isFile()) {
         return new JsonArray();
      }
      String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
      if (text.trim().isEmpty()) {
         return new JsonArray();
      }
      JsonElement parsed;
      try {
         parsed = JsonParser.parseString(text);
      } catch (RuntimeException e) {
         throw new BridgeException("bad_file", "Accounts.json could not be read: " + e.getMessage());
      }
      if (!parsed.isJsonArray()) {
         throw new BridgeException("bad_file", "Accounts.json does not hold an account list.");
      }
      return parsed.getAsJsonArray();
   }

   /**
    * Writes like the client does: an atomic replace, then a timestamped backup of the new contents. The game
    * restores the newest backup when the file is missing, so the backup must never hold an older list.
    */
   static void writeAccounts(File file, JsonArray accounts) throws IOException {
      File dir = file.getParentFile();
      Files.createDirectories(dir.toPath());
      byte[] content = PRETTY.toJson(accounts).getBytes(StandardCharsets.UTF_8);
      File temp = new File(dir, file.getName() + ".launcher.tmp");
      Files.write(temp.toPath(), content);
      try {
         Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
         Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
      File backups = new File(new File(dir, "backups"), "Accounts");
      Files.createDirectories(backups.toPath());
      Files.write(new File(backups, System.currentTimeMillis() + ".json").toPath(), content);
      pruneBackups(backups);
   }

   private static void pruneBackups(File backups) {
      File[] files = backups.listFiles((dir, name) -> name.matches("\\d+\\.json"));
      if (files == null || files.length <= KEPT_BACKUPS) {
         return;
      }
      Arrays.sort(files, (a, b) -> Long.compare(stamp(a), stamp(b)));
      for (int i = 0; i < files.length - KEPT_BACKUPS; i++) {
         files[i].delete();
      }
   }

   private static long stamp(File file) {
      String name = file.getName();
      return Long.parseLong(name.substring(0, name.length() - 5));
   }

   static JsonObject find(JsonArray accounts, String name, String type) {
      for (JsonElement element : accounts) {
         if (element.isJsonObject()) {
            JsonObject entry = element.getAsJsonObject();
            if (name.equals(string(entry, "Name")) && type.equals(string(entry, "Type"))) {
               return entry;
            }
         }
      }
      return null;
   }

   static JsonObject newEntry(String name, String type) {
      JsonObject entry = new JsonObject();
      entry.addProperty("Name", name);
      entry.addProperty("Type", type);
      entry.addProperty("LastLoginTime", 0L);
      entry.addProperty("PlayTime", 0L);
      entry.addProperty("Marked", false);
      entry.addProperty("Working", true);
      entry.addProperty("LoggedIn", false);
      entry.add("AccountData", new JsonObject());
      entry.add("Banned", new JsonArray());
      entry.add("Unbanned", new JsonArray());
      return entry;
   }

   private static String string(JsonObject object, String key) {
      JsonElement value = object.get(key);
      return value == null || value.isJsonNull() ? "" : value.getAsString();
   }

   private static String required(Map<String, String> options, String key) {
      String value = options.get(key);
      if (value == null || value.isEmpty()) {
         throw new BridgeException("usage", "Missing --" + key + ".");
      }
      return value;
   }

   private static Map<String, String> options(String[] args) {
      Map<String, String> options = new HashMap<>();
      for (int i = 0; i + 1 < args.length; i += 2) {
         if (!args[i].startsWith("--")) {
            throw new BridgeException("usage", "Unexpected argument " + args[i] + ".");
         }
         options.put(args[i].substring(2), args[i + 1]);
      }
      return options;
   }

   /** Connection failures, rate limits and server errors say nothing about whether the saved login still works. */
   static boolean isConnectionProblem(Throwable error) {
      for (Throwable cause = error; cause != null; cause = cause.getCause()) {
         if (cause instanceof HttpRequestException) {
            HttpResponse response = ((HttpRequestException)cause).getResponse();
            int status = response == null ? 0 : response.getStatusCode();
            return status >= 500 || status == 429;
         }
         if (cause instanceof IOException) {
            return true;
         }
      }
      return false;
   }

   private static String describe(Throwable t) {
      String message = t.getMessage();
      return message == null || message.isEmpty() ? t.getClass().getSimpleName() : message;
   }

   private static JsonObject event(String name) {
      JsonObject event = new JsonObject();
      event.addProperty("event", name);
      return event;
   }

   private static void error(String code, String message) {
      JsonObject event = event("error");
      event.addProperty("code", code);
      event.addProperty("message", message);
      emit(event);
   }

   private static synchronized void emit(JsonObject event) {
      protocol.println(LINE.toJson(event));
   }

   static final class BridgeException extends RuntimeException {
      final String code;

      BridgeException(String code, String message) {
         super(message);
         this.code = code;
      }
   }
}
