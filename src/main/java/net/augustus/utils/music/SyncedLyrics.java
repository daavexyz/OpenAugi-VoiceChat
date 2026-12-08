package net.augustus.utils.music;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SyncedLyrics {
   private static final Pattern TIME = Pattern.compile("\\[(\\d{1,4}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
   private static final Pattern OFFSET = Pattern.compile("(?im)^\\[offset:([+-]?\\d{1,7})\\]\\s*$");
   private final long[] timestamps;
   private final List<String> lines;

   private SyncedLyrics(TreeMap<Long, String> lyrics) {
      timestamps = new long[lyrics.size()];
      lines = new ArrayList<>(lyrics.size());
      int index = 0;
      for (Map.Entry<Long, String> line : lyrics.entrySet()) {
         timestamps[index++] = line.getKey();
         lines.add(line.getValue());
      }
   }

   public static SyncedLyrics fetch(SpotifyPlayback.Snapshot track) throws IOException {
      if (track.artist.isEmpty()) {
         return parse("");
      }
      String query = "track_name=" + URLEncoder.encode(track.title, "UTF-8")
         + "&artist_name=" + URLEncoder.encode(track.artist, "UTF-8");
      if (!track.album.isEmpty()) {
         query += "&album_name=" + URLEncoder.encode(track.album, "UTF-8");
      }
      long seconds = Math.round(track.durationMs / 1000.0);
      if (seconds > 0 && seconds <= 3600) {
         query += "&duration=" + seconds;
      }
      byte[] response = SpotifyPlayback.download(new URL("https://lrclib.net/api/get?" + query), 512 * 1024);
      if (response.length == 0) {
         return parse("");
      }
      JsonElement synced = JsonParser.parseString(new String(response, StandardCharsets.UTF_8))
         .getAsJsonObject().get("syncedLyrics");
      return parse(synced == null || synced.isJsonNull() ? "" : synced.getAsString());
   }

   static SyncedLyrics parse(String lrc) {
      Matcher offsetTag = OFFSET.matcher(lrc);
      long offset = offsetTag.find() ? Long.parseLong(offsetTag.group(1)) : 0;
      TreeMap<Long, String> lyrics = new TreeMap<>();
      for (String line : lrc.split("\\r?\\n")) {
         Matcher tags = TIME.matcher(line.trim());
         List<Long> times = new ArrayList<>();
         int end = 0;
         while (tags.find() && tags.start() == end) {
            String fraction = tags.group(3);
            int millis = fraction == null ? 0 : Integer.parseInt((fraction + "000").substring(0, 3));
            long time = Long.parseLong(tags.group(1)) * 60000 + Integer.parseInt(tags.group(2)) * 1000 + millis;
            times.add(time - offset);
            end = tags.end();
         }
         for (long time : times) {
            lyrics.put(time, line.trim().substring(end).trim());
         }
      }
      return new SyncedLyrics(lyrics);
   }

   public boolean isEmpty() {
      return lines.isEmpty() || lines.stream().allMatch(String::isEmpty);
   }

   public List<String> at(long positionMs, boolean includeNext) {
      int index = java.util.Arrays.binarySearch(timestamps, positionMs);
      if (index < 0) {
         index = -index - 2;
      }
      String current = index < 0 ? "" : lines.get(index);
      if (includeNext) {
         for (int next = index + 1; next < lines.size(); next++) {
            if (!lines.get(next).isEmpty()) {
               return java.util.Arrays.asList(current, lines.get(next));
            }
         }
      }
      return Collections.singletonList(current);
   }
}
