package net.augustus.ui.theme;

import java.awt.Color;
import java.awt.Font;
import java.util.HashMap;
import java.util.Map;
import net.augustus.font.FontManager;
import net.augustus.utils.render.GlStateSaver;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.SlickException;
import org.newdawn.slick.UnicodeFont;
import org.newdawn.slick.font.effects.ColorEffect;

/**
 * Rubik text for the Modern design. Glyphs are rasterised at the real pixel size
 * ({@code size * pixelsPerUnit}) so text stays sharp at every interface scale.
 */
public final class ModernFont {
   private static final Map<String, ModernFont> CACHE = new HashMap<>();
   private static final Map<String, Font> BASE_FONTS = new HashMap<>();
   private static final String EXTRA_GLYPHS = "…‹›•×–—✓→←↑↓·°‘’“”";

   private final UnicodeFont font;
   private final float scale;
   private final float capTop;
   private final float baseline;
   private final GlStateSaver state = GlStateSaver.create();

   private ModernFont(Font base, float size, float scale) {
      this.scale = scale;
      this.font = new UnicodeFont(base.deriveFont(Font.PLAIN, Math.max(4.0F, size * scale)));
      this.font.addAsciiGlyphs();
      this.font.addGlyphs(0x00A0, 0x024F);
      this.font.addGlyphs(EXTRA_GLYPHS);
      this.font.getEffects().add(new ColorEffect(Color.WHITE));
      this.load();
      this.baseline = this.font.getAscent();
      this.capTop = this.font.getYOffset("H");
   }

   /** Returns the cached font for {@code size} units drawn at {@code pixelsPerUnit}. */
   public static ModernFont regular(float size, float pixelsPerUnit) {
      return get("rubik.ttf", size, pixelsPerUnit);
   }

   public static ModernFont bold(float size, float pixelsPerUnit) {
      return get("rubik-bold.ttf", size, pixelsPerUnit);
   }

   private static ModernFont get(String file, float size, float pixelsPerUnit) {
      float scale = Math.max(0.5F, Math.round(pixelsPerUnit * 20.0F) / 20.0F);
      String key = file + '|' + size + '|' + scale;
      ModernFont cached = CACHE.get(key);
      if (cached == null) {
         Font base = BASE_FONTS.get(file);
         if (base == null) {
            try {
               base = FontManager.loadRawFontResource(file);
            } catch (Exception exception) {
               base = new Font("SansSerif", Font.PLAIN, 12);
            }
            BASE_FONTS.put(file, base);
         }
         cached = new ModernFont(base, size, scale);
         CACHE.put(key, cached);
      }
      return cached;
   }

   public float width(String text) {
      return text == null || text.isEmpty() ? 0 : this.font.getWidth(text) / this.scale;
   }

   /** Distance from the draw position to the baseline. */
   public float ascent() {
      return this.baseline / this.scale;
   }

   /** Height of capital letters. */
   public float capHeight() {
      return (this.baseline - this.capTop) / this.scale;
   }

   public void draw(String text, float x, float y, int color) {
      if (text == null || text.isEmpty() || (color >>> 24) < 4) {
         return;
      }
      GL11.glPushMatrix();
      GL11.glScaled(1.0 / this.scale, 1.0 / this.scale, 1.0);
      this.state.setBlend(true);
      this.state.setLighting(false);
      this.state.setTexture2D(false);
      this.state.setAlpha(false);
      this.font.drawString(Math.round(x * this.scale), Math.round(y * this.scale), text, new org.newdawn.slick.Color(color));
      GL11.glDisable(GL11.GL_TEXTURE_2D);
      GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
      GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
      OpenGlHelper.glBlendFunc(GlStateManager.getBlendSrcFactor(), GlStateManager.getBlendDstFactor(),
         GlStateManager.getBlendSrcFactorAlpha(), GlStateManager.getBlendDstFactorAlpha());
      this.state.restoreAlpha();
      this.state.restoreTexture2D();
      this.state.restoreLighting();
      this.state.restoreBlend();
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
      GL11.glPopMatrix();
      GlStateManager.bindTexture(0);
      this.load();
   }

   /** Draws {@code text} with its capital letters vertically centred on {@code centerY}. */
   public void drawMiddle(String text, float x, float centerY, int color) {
      this.draw(text, x, centerY - (this.baseline + this.capTop) / (2.0F * this.scale), color);
   }

   public void drawCentered(String text, float centerX, float centerY, int color) {
      this.drawMiddle(text, centerX - this.width(text) / 2.0F, centerY, color);
   }

   public void drawRight(String text, float right, float centerY, int color) {
      this.drawMiddle(text, right - this.width(text), centerY, color);
   }

   /** Shortens {@code text} with an ellipsis so it fits into {@code maxWidth}. */
   public String fit(String text, float maxWidth) {
      if (this.width(text) <= maxWidth) {
         return text;
      }
      String ellipsis = "…";
      float limit = maxWidth - this.width(ellipsis);
      int end = text.length();
      while (end > 0 && this.width(text.substring(0, end)) > limit) {
         end--;
      }
      return text.substring(0, end).trim() + ellipsis;
   }

   private void load() {
      try {
         this.font.loadGlyphs();
      } catch (SlickException exception) {
         throw new IllegalStateException(exception);
      }
   }
}
