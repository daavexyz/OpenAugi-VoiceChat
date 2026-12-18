package net.augustus.modules.render;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.augustus.events.listeners.RenderListener;
import net.augustus.modules.Categorys;
import net.augustus.modules.Module;
import net.augustus.render.RenderUtil;
import net.augustus.ui.theme.ModernUi;
import net.augustus.ui.theme.UiTheme;
import net.augustus.settings.BooleanValue;
import net.augustus.settings.ColorSetting;
import net.augustus.settings.DoubleValue;
import net.augustus.utils.music.SpotifyPlayback;
import net.augustus.utils.music.SpotifyPlayback.Snapshot;
import net.augustus.utils.music.SyncedLyrics;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StringUtils;
import net.optifine.render.GlBlendState;

public final class MusicPlayer extends Module implements RenderListener {
   private static final ResourceLocation COVER_TEXTURE = new ResourceLocation("augustus", "music/spotify_cover");
   private static final int PADDING = 6;
   private static final int COVER_SIZE = 30;
   private static final int ROW_HEIGHT = 11;

   private final BooleanValue showTitle = new BooleanValue(this, "ShowTitle", true);
   private final BooleanValue showArtist = new BooleanValue(this, "ShowArtist", true);
   private final BooleanValue showAlbum = new BooleanValue(this, "ShowAlbum", false);
   private final BooleanValue showCover = new BooleanValue(this, "ShowCover", true);
   private final BooleanValue showProgress = new BooleanValue(this, "ShowProgress", true);
   private final BooleanValue showTime = new BooleanValue(this, "ShowTime", true);
   private final BooleanValue showPaused = new BooleanValue(this, "ShowPaused", true);
   private final BooleanValue hideWhenIdle = new BooleanValue(this, "HideWhenIdle", false);
   private final BooleanValue lyricsSync = new BooleanValue(this, "LyricsSync", false);
   private final BooleanValue showNextLyric = new BooleanValue(this, "ShowNextLyric", false);
   private final DoubleValue lyricsOffset = new DoubleValue(this, "LyricsOffset", 0.0, -300.0, 300.0, 1);
   private final DoubleValue posX = new DoubleValue(this, "PosX", 3.0, 0.0, 100.0, 1);
   private final DoubleValue posY = new DoubleValue(this, "PosY", 26.0, 0.0, 100.0, 1);
   private final DoubleValue width = new DoubleValue(this, "Width", 172.0, 105.0, 320.0, 0);
   private final DoubleValue scale = new DoubleValue(this, "Scale", 1.0, 0.5, 2.0, 2);
   private final ColorSetting backgroundColor = new ColorSetting(this, "BackgroundColor", new Color(23, 30, 40, 226));
   private final ColorSetting titleColor = new ColorSetting(this, "TitleColor", new Color(246, 248, 252));
   private final ColorSetting detailColor = new ColorSetting(this, "DetailColor", new Color(174, 184, 197));
   private final ColorSetting lyricsColor = new ColorSetting(this, "LyricsColor", new Color(224, 242, 235));
   private final ColorSetting progressColor = new ColorSetting(this, "ProgressColor", new Color(119, 222, 164));
   private final GlBlendState savedBlend = new GlBlendState(false);

   private ScheduledThreadPoolExecutor worker;
   private SpotifyPlayback playback;
   private String lyricsTrack;
   private Future<SyncedLyrics> lyricsRequest;
   private SyncedLyrics lyrics;
   private String coverSource;
   private Future<BufferedImage> coverRequest;
   private boolean coverLoaded;
   private boolean lyricsFailed;

   public MusicPlayer() {
      super("MusicPlayer", "Music Player", new Color(119, 222, 164), Categorys.RENDER);
      setDescription("Shows the local Spotify desktop session in the HUD.");
      showTitle.withDisplayName("Show Title");
      showArtist.withDisplayName("Show Artist");
      showAlbum.withDisplayName("Show Album");
      showCover.withDisplayName("Show Cover");
      showProgress.withDisplayName("Show Progress");
      showTime.withDisplayName("Show Time");
      showPaused.withDisplayName("Show Pause Status");
      hideWhenIdle.withDisplayName("Hide When Idle");
      lyricsSync.withDisplayName("Lyrics Sync");
      lyricsSync.setDescription("Looks up synced lyrics on LRCLIB using the current track's metadata.");
      showNextLyric.withDisplayName("Show Next Lyric");
      showNextLyric.withVisibility(lyricsSync::getValue);
      lyricsOffset.named("Lyrics Offset (s)").visibleWhen(lyricsSync::getValue);
      lyricsOffset.setDescription("Positive values show lyrics earlier. Negative values delay them.");
      posX.named("X Position");
      posY.named("Y Position");
      backgroundColor.withDisplayName("Background Color");
      titleColor.withDisplayName("Title Color");
      detailColor.withDisplayName("Detail Color");
      lyricsColor.withDisplayName("Lyrics Color");
      lyricsColor.withVisibility(lyricsSync::getValue);
      progressColor.withDisplayName("Progress Color");
      progressColor.withVisibility(showProgress::getValue);
   }

   @Override
   public String getModuleName() {
      String name = super.getModuleName();
      return "MusicPlayer".equals(name) ? "Music Player" : name;
   }

   @Override
   public void onEnable() {
      if (worker != null) {
         return;
      }
      SpotifyPlayback session = new SpotifyPlayback();
      session.setCoverEnabled(showCover.getValue());
      session.setLogFile(new File(mc.mcDataDir, "logs/openaugi-music.log"));
      playback = session;
      worker = new ScheduledThreadPoolExecutor(3, task -> {
         Thread thread = new Thread(task, "OpenAugi Music Player");
         thread.setDaemon(true);
         return thread;
      });
      worker.setRemoveOnCancelPolicy(true);
      worker.scheduleWithFixedDelay(session::poll, 0, 750, TimeUnit.MILLISECONDS);
   }

   @Override
   public void onDisable() {
      if (worker != null) {
         worker.shutdownNow();
         worker = null;
      }
      if (playback != null) {
         playback.close();
      }
      playback = null;
      clearLyrics();
      clearCover();
   }

   @Override
   public void updateEventSubscriptions() {
      toggleEventSubscription(32);
   }

   @Override
   public void onRender2DPost(float partialTicks, ScaledResolution resolution) {
      if (playback == null) {
         return;
      }
      playback.setCoverEnabled(showCover.getValue());
      Snapshot track = playback.getCurrent();
      updateLyrics(track);
      updateCover(track);

      if (track == null && hideWhenIdle.getValue()) {
         return;
      }

      int title = titleColor.getColorInt((byte) 0);
      int detail = detailColor.getColorInt((byte) 0);
      boolean hasTrack = track != null;
      long position = hasTrack ? track.positionAt(System.nanoTime()) : 0;
      List<Row> metadata = new ArrayList<>(4);
      if (hasTrack) {
         if (showTitle.getValue()) {
            metadata.add(new Row(track.title, title));
         }
         if (showArtist.getValue() && !track.artist.isEmpty()) {
            metadata.add(new Row(track.artist, detail));
         }
         if (showAlbum.getValue() && !track.album.isEmpty()) {
            metadata.add(new Row(track.album, detail));
         }
         if (showPaused.getValue() && !track.playing) {
            metadata.add(new Row("Paused", detail));
         }
      } else {
         metadata.add(new Row(playback.getStatus(), detail));
      }

      String time = hasTrack && showTime.getValue() ? timeLabel(track, position) : "";
      boolean progress = hasTrack && showProgress.getValue() && track.durationMs > 0;
      List<Row> lyricRows = hasTrack && lyricsSync.getValue() ? getLyricRows(position, detail) : Collections.emptyList();
      int headerHeight = Math.max(metadata.size() * ROW_HEIGHT, coverLoaded ? COVER_SIZE : 0);
      int height = 2 * PADDING + headerHeight + (time.isEmpty() ? 0 : ROW_HEIGHT + 2)
         + (progress ? 5 : 0) + (lyricRows.isEmpty() ? 0 : 5 + ROW_HEIGHT * lyricRows.size());
      if (height == 2 * PADDING) {
         return;
      }

      double hudScale = Math.min(scale.getValue(true), Math.min(resolution.getScaledWidth() / 105.0,
         resolution.getScaledHeight() / (double) height));
      if (!(hudScale > 0)) {
         return;
      }
      int panelWidth = Math.min((int) width.getValue(true), (int) (resolution.getScaledWidth() / hudScale));
      double x = (resolution.getScaledWidth() - panelWidth * hudScale) * posX.getValue(true) / 100;
      double y = (resolution.getScaledHeight() - height * hudScale) * posY.getValue(true) / 100;

      GlStateManager.getBlendState(savedBlend);
      GlStateManager.pushMatrix();
      try {
         GlStateManager.translate(x, y, 0);
         GlStateManager.scale(hudScale, hudScale, 1);
         int panelColor = backgroundColor.getColorInt((byte) 0);
         if (UiTheme.isModern()) {
            ModernUi.control(0, 0, panelWidth, height, 8, panelColor);
         } else {
            RenderUtil.drawRoundedRect(0, 0, panelWidth, height, 5, 6, panelColor);
         }
         if (coverLoaded) {
            drawCover();
         }
         int textX = coverLoaded ? 2 * PADDING + COVER_SIZE : PADDING;
         int rowY = PADDING + (headerHeight - metadata.size() * ROW_HEIGHT) / 2 + 1;
         for (Row row : metadata) {
            drawText(row.text, textX, rowY, panelWidth - textX - PADDING, row.color);
            rowY += ROW_HEIGHT;
         }

         rowY = PADDING + headerHeight;
         if (!time.isEmpty()) {
            rowY += 2;
            int timeX = Math.max(PADDING, panelWidth - PADDING - mc.fontRendererObj.getStringWidth(time));
            drawText(time, timeX, rowY, panelWidth - timeX - PADDING, detail);
            rowY += ROW_HEIGHT;
         }
         if (progress) {
            float end = panelWidth - PADDING;
            float filled = PADDING + (end - PADDING) * position / track.durationMs;
            RenderUtil.drawRect(PADDING, rowY + 2, end, rowY + 4, 0x526E7E90);
            if (filled > PADDING) {
               RenderUtil.drawRect(PADDING, rowY + 2, filled, rowY + 4, progressColor.getColorInt((byte) 0));
            }
            rowY += 5;
         }
         if (!lyricRows.isEmpty()) {
            rowY += 5;
            for (Row row : lyricRows) {
               drawText(row.text, PADDING, rowY, panelWidth - 2 * PADDING, row.color);
               rowY += ROW_HEIGHT;
            }
         }
      } finally {
         GlStateManager.popMatrix();
         GlStateManager.setBlendState(savedBlend);
         RenderUtil.resetGlColorState();
      }
   }

   private void updateLyrics(Snapshot track) {
      if (track == null || !lyricsSync.getValue()) {
         clearLyrics();
         return;
      }
      if (!track.key.equals(lyricsTrack)) {
         clearLyrics();
         lyricsTrack = track.key;
         lyricsRequest = worker.submit(() -> SyncedLyrics.fetch(track));
      }
      if (lyricsRequest != null && lyricsRequest.isDone()) {
         lyrics = completed(lyricsRequest);
         lyricsFailed = lyrics == null;
         lyricsRequest = null;
      }
   }

   private void clearLyrics() {
      if (lyricsRequest != null) {
         lyricsRequest.cancel(true);
         lyricsRequest = null;
      }
      lyricsTrack = null;
      lyrics = null;
      lyricsFailed = false;
   }

   private List<Row> getLyricRows(long position, int detail) {
      if (lyricsFailed) {
         return Collections.singletonList(new Row("Lyrics unavailable", detail));
      }
      if (lyrics == null) {
         return Collections.singletonList(new Row("Looking up lyrics...", detail));
      }
      if (lyrics.isEmpty()) {
         return Collections.singletonList(new Row("No synced lyrics", detail));
      }
      long offset = Math.round(lyricsOffset.getValue(true) * 1000);
      List<Row> result = new ArrayList<>(2);
      List<String> lines = lyrics.at(position + offset, showNextLyric.getValue());
      result.add(new Row(lines.get(0), lyricsColor.getColorInt((byte) 0)));
      if (showNextLyric.getValue()) {
         result.add(new Row(lines.size() > 1 ? lines.get(1) : "", detail));
      }
      return result;
   }

   private void updateCover(Snapshot track) {
      if (track == null || !showCover.getValue() || track.cover.isEmpty()) {
         clearCover();
         return;
      }
      if (!track.cover.equals(coverSource)) {
         clearCover();
         SpotifyPlayback session = playback;
         coverSource = track.cover;
         coverRequest = worker.submit(() -> session.loadCover(track.cover));
      }
      if (coverRequest != null && coverRequest.isDone()) {
         BufferedImage image = completed(coverRequest);
         coverRequest = null;
         if (image != null) {
            coverLoaded = mc.getTextureManager().loadTexture(COVER_TEXTURE, new DynamicTexture(image));
         }
      }
   }

   private void clearCover() {
      if (coverRequest != null) {
         coverRequest.cancel(true);
         coverRequest = null;
      }
      coverSource = null;
      if (coverLoaded) {
         mc.getTextureManager().deleteTexture(COVER_TEXTURE);
         coverLoaded = false;
      }
   }

   private void drawCover() {
      GlStateManager.color(1, 1, 1, 1);
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      mc.getTextureManager().bindTexture(COVER_TEXTURE);
      Gui.drawScaledCustomSizeModalRect(PADDING, PADDING, 0, 0, COVER_SIZE, COVER_SIZE,
         COVER_SIZE, COVER_SIZE, COVER_SIZE, COVER_SIZE);
   }

   private void drawText(String text, int x, int y, int maxWidth, int color) {
      if (text.isEmpty() || maxWidth <= 0 || (color >>> 24) < 4) {
         return;
      }
      FontRenderer font = mc.fontRendererObj;
      String plainText = StringUtils.stripControlCodes(text).replace('§', ' ').replace('\n', ' ').replace('\r', ' ');
      if (font.getStringWidth(plainText) > maxWidth) {
         plainText = font.trimStringToWidth(plainText, Math.max(0, maxWidth - font.getStringWidth("..."))) + "...";
      }
      font.drawStringWithShadow(plainText, x, y, color);
   }

   private static String timeLabel(Snapshot track, long position) {
      String elapsed = (track.estimatedPosition ? "~" : "") + clock(position);
      return track.durationMs > 0 ? elapsed + " / " + clock(track.durationMs) : elapsed;
   }

   private static String clock(long millis) {
      long seconds = millis / 1000;
      long remainder = seconds % 60;
      return seconds / 60 + (remainder < 10 ? ":0" : ":") + remainder;
   }

   private static <T> T completed(Future<T> request) {
      try {
         return request.get();
      } catch (ExecutionException unavailable) {
         return null;
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
         return null;
      }
   }

   private static final class Row {
      final String text;
      final int color;

      Row(String text, int color) {
         this.text = text;
         this.color = color;
      }
   }
}
