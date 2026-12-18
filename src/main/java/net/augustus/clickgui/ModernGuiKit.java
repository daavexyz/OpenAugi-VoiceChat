package net.augustus.clickgui;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.augustus.ui.theme.ModernFont;
import net.augustus.ui.theme.ModernIcon;
import net.augustus.ui.theme.ModernUi;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;

/**
 * Immediate-mode helpers for the Modern ClickGUI. Widgets register click areas while they draw;
 * clicks resolve against the areas of the previous frame, topmost first.
 */
final class ModernGuiKit {
   interface Click {
      void run(int button, float mouseX, float mouseY) throws IOException;
   }

   interface Drag {
      void update(float mouseX, float mouseY);
   }

   static final class Rect {
      final float left;
      final float top;
      final float right;
      final float bottom;

      Rect(float left, float top, float right, float bottom) {
         this.left = left;
         this.top = top;
         this.right = right;
         this.bottom = bottom;
      }

      float width() {
         return this.right - this.left;
      }

      float height() {
         return this.bottom - this.top;
      }

      float centerX() {
         return (this.left + this.right) / 2.0F;
      }

      float centerY() {
         return (this.top + this.bottom) / 2.0F;
      }

      boolean contains(float x, float y) {
         return x >= this.left && x < this.right && y >= this.top && y < this.bottom;
      }

      Rect inset(float x, float y) {
         return new Rect(this.left + x, this.top + y, this.right - x, this.bottom - y);
      }

      Rect intersect(Rect other) {
         return new Rect(Math.max(this.left, other.left), Math.max(this.top, other.top),
            Math.min(this.right, other.right), Math.min(this.bottom, other.bottom));
      }
   }

   /** Smooth scrolling state of one scrollable area. */
   static final class Scroller {
      float target;
      float current;
      float max;

      void scrollBy(float amount) {
         this.target = Math.max(0, Math.min(this.max, this.target + amount));
      }

      void limit(float content, float viewport) {
         this.max = Math.max(0, content - viewport);
         this.target = Math.max(0, Math.min(this.max, this.target));
         this.current = Math.max(0, Math.min(this.max, this.current));
      }

      void reset() {
         this.target = 0;
         this.current = 0;
      }

      void step(float delta) {
         this.current += (this.target - this.current) * (1 - (float)Math.exp(-delta * 18.0));
         if (Math.abs(this.target - this.current) < 0.05F) {
            this.current = this.target;
         }
      }
   }

   private static final class Hit {
      final Rect area;
      final Click click;

      Hit(Rect area, Click click) {
         this.area = area;
         this.click = click;
      }
   }

   private final List<Hit> hits = new ArrayList<>();
   private final Deque<Rect> clips = new ArrayDeque<>();
   private final Map<Object, Float> values = new HashMap<>();
   private long lastFrame;
   float delta;
   float scale = 1.0F;
   float mouseX;
   float mouseY;
   float width;
   float height;
   boolean blocked;
   Drag drag;
   private Object tooltipKey;
   private String tooltipText;
   private long tooltipSince;
   private boolean tooltipSeen;
   private float zoom = 1.0F;
   private float zoomX;
   private float zoomY;
   private float offsetY;

   /** Starts a frame. {@code pixelX}/{@code pixelY} are the mouse position in window pixels. */
   void begin(float pixelsPerUnit, float pixelX, float pixelY) {
      Minecraft mc = Minecraft.getMinecraft();
      long now = System.nanoTime();
      this.delta = this.lastFrame == 0 ? 0 : Math.min(0.1F, (now - this.lastFrame) / 1.0E9F);
      this.lastFrame = now;
      this.scale = pixelsPerUnit;
      this.width = mc.displayWidth / pixelsPerUnit;
      this.height = mc.displayHeight / pixelsPerUnit;
      this.hits.clear();
      this.clips.clear();
      this.tooltipSeen = false;
      this.updateMouse(pixelX, pixelY);
   }

   /** Applies the open animation: zoom around a point plus a vertical offset. */
   void setTransform(float centerX, float centerY, float zoom, float offsetY) {
      this.zoomX = centerX;
      this.zoomY = centerY;
      this.zoom = zoom;
      this.offsetY = offsetY;
   }

   void updateMouse(float pixelX, float pixelY) {
      this.mouseX = this.toLocalX(pixelX / this.scale);
      this.mouseY = this.toLocalY(pixelY / this.scale);
   }

   float toLocalX(float screenX) {
      return this.zoomX + (screenX - this.zoomX) / this.zoom;
   }

   float toLocalY(float screenY) {
      return this.zoomY + (screenY - this.offsetY - this.zoomY) / this.zoom;
   }

   private float toScreenX(float localX) {
      return this.zoomX + (localX - this.zoomX) * this.zoom;
   }

   private float toScreenY(float localY) {
      return this.zoomY + (localY - this.zoomY) * this.zoom + this.offsetY;
   }

   ModernFont regular(float size) {
      return ModernFont.regular(size, this.scale * this.zoom);
   }

   ModernFont bold(float size) {
      return ModernFont.bold(size, this.scale * this.zoom);
   }

   boolean hovered(Rect rect) {
      return !this.blocked && this.drag == null && rect.contains(this.mouseX, this.mouseY) && this.insideClip(this.mouseX, this.mouseY);
   }

   boolean hovered(float left, float top, float right, float bottom) {
      return this.hovered(new Rect(left, top, right, bottom));
   }

   /** Registers a click area clipped to the current scissor. */
   void click(Rect rect, Click click) {
      Rect clip = this.clips.peek();
      this.hits.add(new Hit(clip == null ? rect : rect.intersect(clip), click));
   }

   boolean dispatch(float mouseX, float mouseY, int button) throws IOException {
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (hit.area.contains(mouseX, mouseY)) {
            hit.click.run(button, mouseX, mouseY);
            return true;
         }
      }
      return false;
   }

   void pushClip(Rect rect) {
      Rect current = this.clips.peek();
      Rect next = current == null ? rect : current.intersect(rect);
      this.clips.push(next);
      this.applyClip(next);
   }

   void popClip() {
      this.clips.pop();
      Rect current = this.clips.peek();
      if (current == null) {
         GL11.glDisable(GL11.GL_SCISSOR_TEST);
      } else {
         this.applyClip(current);
      }
   }

   private boolean insideClip(float x, float y) {
      Rect clip = this.clips.peek();
      return clip == null || clip.contains(x, y);
   }

   private void applyClip(Rect rect) {
      int displayHeight = Minecraft.getMinecraft().displayHeight;
      int left = Math.round(this.toScreenX(rect.left) * this.scale);
      int right = Math.round(this.toScreenX(rect.right) * this.scale);
      int top = Math.round(this.toScreenY(rect.top) * this.scale);
      int bottom = Math.round(this.toScreenY(rect.bottom) * this.scale);
      GL11.glEnable(GL11.GL_SCISSOR_TEST);
      GL11.glScissor(left, displayHeight - bottom, Math.max(0, right - left), Math.max(0, bottom - top));
   }

   /** Moves a stored value towards {@code target}; {@code speed} is the rate per second. */
   float animate(Object key, float target, float speed) {
      Float stored = this.values.get(key);
      float value = stored == null ? target : stored;
      value += (target - value) * (1 - (float)Math.exp(-this.delta * speed));
      if (Math.abs(target - value) < 0.002F) {
         value = target;
      }
      this.values.put(key, value);
      return value;
   }

   /** Shows {@code text} near the mouse after a short hover delay. */
   void tooltip(Object key, String text) {
      if (text == null || text.trim().isEmpty() || this.blocked) {
         return;
      }
      this.tooltipSeen = true;
      // Rects are rebuilt every frame, so they only identify a tooltip together with its text.
      boolean same = key instanceof Rect ? this.tooltipKey instanceof Rect && text.equals(this.tooltipText)
         : Objects.equals(key, this.tooltipKey) && text.equals(this.tooltipText);
      if (!same) {
         this.tooltipKey = key;
         this.tooltipSince = System.currentTimeMillis();
      }
      this.tooltipText = text;
   }

   void drawTooltip() {
      if (!this.tooltipSeen) {
         this.tooltipKey = null;
         return;
      }
      if (System.currentTimeMillis() - this.tooltipSince < 450L) {
         return;
      }
      ModernFont font = this.regular(11.5F);
      List<String> lines = this.wrap(font, this.tooltipText, 260);
      float lineHeight = 15;
      float textWidth = 0;
      for (String line : lines) {
         textWidth = Math.max(textWidth, font.width(line));
      }
      float boxWidth = textWidth + 20;
      float boxHeight = lines.size() * lineHeight + 12;
      float x = Math.min(this.mouseX + 12, this.width - boxWidth - 6);
      float y = this.mouseY + 16;
      if (y + boxHeight > this.height - 6) {
         y = this.mouseY - boxHeight - 8;
      }
      ModernUi.shadow(x, y, x + boxWidth, y + boxHeight, 8, 10, 0x66000000);
      ModernUi.outlined(x, y, x + boxWidth, y + boxHeight, 8, 0xF7202127, ModernUi.BORDER);
      for (int i = 0; i < lines.size(); i++) {
         font.drawMiddle(lines.get(i), x + 10, y + 6 + lineHeight * i + lineHeight / 2.0F, ModernUi.TEXT);
      }
   }

   List<String> wrap(ModernFont font, String text, float maxWidth) {
      List<String> lines = new ArrayList<>();
      for (String paragraph : text.split("\n")) {
         StringBuilder line = new StringBuilder();
         for (String word : paragraph.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (font.width(candidate) > maxWidth && line.length() > 0) {
               lines.add(line.toString());
               line = new StringBuilder(word);
            } else {
               line = new StringBuilder(candidate);
            }
         }
         lines.add(line.toString());
      }
      return lines;
   }

   /** Re-applies the current scissor after foreign code changed GL scissor state. */
   void restoreClip() {
      Rect current = this.clips.peek();
      if (current == null) {
         GL11.glDisable(GL11.GL_SCISSOR_TEST);
      } else {
         this.applyClip(current);
      }
   }

   // ------------------------------------------------------------------ shared widgets

   void iconButton(Rect button, ModernIcon icon, String tooltip, Click click) {
      boolean hovered = this.hovered(button);
      ModernUi.control(button.left, button.top, button.right, button.bottom, 10, hovered ? ModernUi.HOVER : ModernUi.CONTROL);
      icon.draw(button.centerX(), button.centerY(), 15, 1.7F, hovered ? ModernUi.TEXT : ModernUi.MUTED);
      if (hovered) {
         this.tooltip(button, tooltip);
      }
      this.click(button, click);
   }

   /** Large ENABLED / DISABLED pill; {@code state} animates between the two looks. */
   void statusButton(Rect status, boolean enabled, float state, boolean hovered) {
      int off = ModernUi.withAlpha(ModernUi.DISABLED, hovered ? 0.26F : 0.17F);
      int on = hovered ? 0xFF35C477 : ModernUi.ENABLED;
      ModernUi.control(status.left, status.top, status.right, status.bottom, 9, ModernUi.mix(off, on, state));
      int textColor = ModernUi.mix(0xFFFF8E92, 0xFFFFFFFF, state);
      this.bold(11).drawCentered(enabled ? "ENABLED" : "DISABLED", status.centerX(), status.centerY(), textColor);
   }

   static void switchControl(Rect toggle, float state) {
      ModernUi.control(toggle.left, toggle.top, toggle.right, toggle.bottom, toggle.height() / 2.0F,
         ModernUi.mix(0xFF3A3C44, ModernUi.ENABLED, state));
      float knob = toggle.height() - 6;
      float knobLeft = toggle.left + 3 + (toggle.width() - knob - 6) * state;
      ModernUi.shadow(knobLeft, toggle.top + 3, knobLeft + knob, toggle.bottom - 3, knob / 2.0F, 3, 0x40000000);
      ModernUi.control(knobLeft, toggle.top + 3, knobLeft + knob, toggle.bottom - 3, knob / 2.0F,
         ModernUi.mix(0xFFC9CCD3, 0xFFFFFFFF, state));
   }

   /** Chevron pointing right at {@code open = 0} and down at {@code open = 1}. */
   static void chevron(float centerX, float centerY, float size, float open, float stroke, int color) {
      double angle = Math.toRadians(90.0 * open);
      float cos = (float)Math.cos(angle);
      float sin = (float)Math.sin(angle);
      float unit = size / 8.0F;
      float[] base = {-2, -4, 2, 0, -2, 4};
      float[] points = new float[6];
      for (int i = 0; i < 6; i += 2) {
         float x = base[i] * unit;
         float y = base[i + 1] * unit;
         points[i] = centerX + x * cos - y * sin;
         points[i + 1] = centerY + x * sin + y * cos;
      }
      ModernUi.polyline(stroke, color, points);
   }

   /** Thin scroll indicator along the right edge of {@code area}. */
   void scrollbar(Rect area, Scroller scroller, float content) {
      if (scroller.max <= 0) {
         return;
      }
      float track = area.height();
      float thumb = Math.max(28, track * track / content);
      float y = area.top + (track - thumb) * (scroller.current / scroller.max);
      ModernUi.control(area.right - 4, y, area.right - 1, y + thumb, 1.5F, 0x33FFFFFF);
   }
}
