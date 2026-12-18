package net.augustus.ui.theme;

import java.nio.ByteBuffer;
import net.augustus.render.RenderUtil;
import net.augustus.utils.render.RenderSystemAssetLoader;
import net.augustus.utils.shader.ShaderProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GLContext;

/**
 * Palette and drawing primitives of the Modern design: dark neutral surfaces, hairline borders,
 * one blue accent and green/red module states. Every Modern screen draws through this class.
 */
public final class ModernUi {
   public static final int TEXT = 0xFFF4F5F7;
   public static final int MUTED = 0xFF9EA1AA;
   public static final int FAINT = 0xFF676A74;
   public static final int ACCENT = 0xFF5B8CFF;
   public static final int ACCENT_SOFT = 0x335B8CFF;
   public static final int ENABLED = 0xFF2DB46A;
   public static final int DISABLED = 0xFFE5484D;
   public static final int DIVIDER = 0x14FFFFFF;
   public static final int BORDER = 0x1CFFFFFF;
   public static final int PANEL = 0xEB121317;
   public static final int SIDEBAR = 0x660A0B0E;
   public static final int SURFACE = 0xFF1B1C21;
   public static final int SURFACE_HOVER = 0xFF22242A;
   public static final int CONTROL = 0xFF25272D;
   public static final int HOVER = 0xFF2E3037;
   public static final int SELECTED = 0x3D5B8CFF;
   public static final int SCRIM = 0x99050608;
   public static final int TOOLTIP = 0xF7202127;
   public static final int BUTTON = 0xB8141519;
   public static final int BUTTON_HOVER = 0xD626282F;
   public static final int BUTTON_DISABLED = 0x80141519;
   public static final int SWITCH_OFF = 0xFF3A3C44;

   private static ShaderProgram shader;
   private static boolean shaderUnavailable;
   private static int backdropTexture;
   private static int backdropWidth;
   private static int backdropHeight;

   private ModernUi() {
   }

   /** Copies the current framebuffer so that {@link #panel} and {@link #frosted} can blur it. */
   public static boolean captureBackdrop(Minecraft minecraft) {
      if (!getShader()) {
         return false;
      }
      Framebuffer framebuffer = minecraft.getFramebuffer();
      int width = OpenGlHelper.isFramebufferEnabled() ? framebuffer.framebufferWidth : minecraft.displayWidth;
      int height = OpenGlHelper.isFramebufferEnabled() ? framebuffer.framebufferHeight : minecraft.displayHeight;
      if (width <= 0 || height <= 0) {
         return false;
      }

      int previousUnit = GlStateManager.getActiveTextureUnit();
      GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
      int previousTexture = GlStateManager.getBoundTexture();
      if (backdropTexture == 0) {
         backdropTexture = GL11.glGenTextures();
         GlStateManager.bindTexture(backdropTexture);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
      } else {
         GlStateManager.bindTexture(backdropTexture);
      }
      if (width != backdropWidth || height != backdropHeight) {
         GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, width, height, 0, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, (ByteBuffer)null);
         backdropWidth = width;
         backdropHeight = height;
      }
      GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
      GlStateManager.bindTexture(previousTexture);
      GlStateManager.setActiveTexture(previousUnit);
      return true;
   }

   /** Flat rounded fill. */
   public static void control(float left, float top, float right, float bottom, float radius, int color) {
      surface(left, top, right, bottom, radius, color, 0, 0, false, 0);
   }

   /** Rounded fill with a one pixel border. */
   public static void outlined(float left, float top, float right, float bottom, float radius, int color, int border) {
      surface(left, top, right, bottom, radius, color, border, 1, false, 0);
   }

   /** Large window surface; blurs the captured backdrop when available. */
   public static void panel(float left, float top, float right, float bottom, float radius, boolean backdropCaptured) {
      surface(left, top, right, bottom, radius, PANEL, BORDER, 1, backdropCaptured, 0);
   }

   /** Blurred backdrop tinted with {@code tint}; falls back to a plain fill. */
   public static void frosted(float left, float top, float right, float bottom, float radius, int tint, boolean backdropCaptured) {
      surface(left, top, right, bottom, radius, tint, 0, 0, backdropCaptured, 0);
   }

   /** Soft drop shadow that fades out over {@code feather} units beyond the given rectangle. */
   public static void shadow(float left, float top, float right, float bottom, float radius, float feather, int color) {
      if (!getShader()) {
         return;
      }
      surface(left - feather, top - feather, right + feather, bottom + feather, radius + feather, color, 0, 0, false, feather);
   }

   /** Anti-aliased stroke with round caps, drawn as a rotated capsule. */
   public static void line(float x1, float y1, float x2, float y2, float width, int color) {
      float dx = x2 - x1;
      float dy = y2 - y1;
      float length = (float)Math.sqrt(dx * dx + dy * dy);
      if (!getShader()) {
         RenderUtil.drawLine(x1, y1, x2, y2, Math.max(1.0F, width), color);
         return;
      }
      float half = width / 2.0F;
      GlStateManager.pushMatrix();
      try {
         GlStateManager.translate((x1 + x2) / 2.0F, (y1 + y2) / 2.0F, 0);
         GlStateManager.rotate((float)Math.toDegrees(Math.atan2(dy, dx)), 0, 0, 1);
         surface(-length / 2.0F - half, -half, length / 2.0F + half, half, half, color, 0, 0, false, 0);
      } finally {
         GlStateManager.popMatrix();
      }
   }

   /** Connected strokes through {@code points} (x0, y0, x1, y1, ...). */
   public static void polyline(float width, int color, float... points) {
      for (int i = 2; i + 1 < points.length; i += 2) {
         line(points[i - 2], points[i - 1], points[i], points[i + 1], width, color);
      }
   }

   /** Circle outline approximated by short strokes. */
   public static void ring(float centerX, float centerY, float radius, float width, int color) {
      arc(centerX, centerY, radius, 0, 360, width, color);
   }

   /** Arc from {@code startDegrees} to {@code endDegrees}, clockwise in screen space. */
   public static void arc(float centerX, float centerY, float radius, float startDegrees, float endDegrees, float width, int color) {
      int segments = Math.max(6, (int)(Math.abs(endDegrees - startDegrees) / 15.0F));
      float previousX = 0;
      float previousY = 0;
      for (int i = 0; i <= segments; i++) {
         double angle = Math.toRadians(startDegrees + (endDegrees - startDegrees) * i / segments);
         float x = centerX + (float)Math.cos(angle) * radius;
         float y = centerY + (float)Math.sin(angle) * radius;
         if (i > 0) {
            line(previousX, previousY, x, y, width, color);
         }
         previousX = x;
         previousY = y;
      }
   }

   /** Rectangle with one colour per corner (top-left, top-right, bottom-right, bottom-left). */
   public static void gradient(float left, float top, float right, float bottom, int topLeft, int topRight, int bottomRight, int bottomLeft) {
      boolean blend = GlStateManager.isBlendEnabled();
      boolean alpha = GlStateManager.isAlphaEnabled();
      GlStateManager.disableTexture2D();
      GlStateManager.disableAlpha();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GlStateManager.shadeModel(GL11.GL_SMOOTH);
      Tessellator tessellator = Tessellator.getInstance();
      WorldRenderer vertices = tessellator.getWorldRenderer();
      vertices.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
      vertex(vertices, right, top, topRight);
      vertex(vertices, left, top, topLeft);
      vertex(vertices, left, bottom, bottomLeft);
      vertex(vertices, right, bottom, bottomRight);
      tessellator.draw();
      GlStateManager.shadeModel(GL11.GL_FLAT);
      GlStateManager.enableTexture2D();
      if (alpha) {
         GlStateManager.enableAlpha();
      }
      if (!blend) {
         GlStateManager.disableBlend();
      }
      GlStateManager.color(1, 1, 1, 1);
   }

   public static int withAlpha(int color, float alpha) {
      int value = Math.max(0, Math.min(255, Math.round((color >>> 24) * alpha)));
      return (value << 24) | (color & 0xFFFFFF);
   }

   public static int mix(int from, int to, float progress) {
      float t = Math.max(0, Math.min(1, progress));
      int a = Math.round((from >>> 24) + ((to >>> 24) - (from >>> 24)) * t);
      int r = Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
      int g = Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
      int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
      return (a << 24) | (r << 16) | (g << 8) | b;
   }

   private static void vertex(WorldRenderer vertices, float x, float y, int color) {
      vertices.pos(x, y, 0).color((color >> 16) & 255, (color >> 8) & 255, color & 255, color >>> 24).endVertex();
   }

   private static void surface(float left, float top, float right, float bottom, float radius, int color, int border,
                               float borderWidth, boolean backdropCaptured, float feather) {
      if (left >= right || top >= bottom) {
         return;
      }
      radius = Math.max(0, Math.min(radius, Math.min(right - left, bottom - top) / 2));
      if (!getShader()) {
         RenderUtil.drawRoundedRectGl(left, top, right, bottom, radius, 6, true, true, true, true, color);
         if (borderWidth > 0 && (border >>> 24) > 0) {
            RenderUtil.drawRoundedRectOutline(left, top, right, bottom, radius, 6, 1, border);
         }
         return;
      }

      boolean blend = GlStateManager.isBlendEnabled();
      boolean alpha = GlStateManager.isAlphaEnabled();
      int source = GlStateManager.getBlendSrcFactor();
      int destination = GlStateManager.getBlendDstFactor();
      int sourceAlpha = GlStateManager.getBlendSrcFactorAlpha();
      int destinationAlpha = GlStateManager.getBlendDstFactorAlpha();
      int previousUnit = GlStateManager.getActiveTextureUnit();
      GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
      int previousTexture = GlStateManager.getBoundTexture();
      if (backdropCaptured) {
         GlStateManager.bindTexture(backdropTexture);
      }
      GlStateManager.disableAlpha();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

      shader.bind();
      try {
         shader.setUniform2f("size", right - left, bottom - top);
         shader.setUniform1f("radius", radius);
         shader.setUniform4f("tint", channel(color, 16), channel(color, 8), channel(color, 0), channel(color, 24));
         shader.setUniform4f("border", channel(border, 16), channel(border, 8), channel(border, 0), channel(border, 24));
         shader.setUniform1f("borderWidth", borderWidth);
         shader.setUniform1f("feather", feather);
         shader.setUniform1i("frosted", backdropCaptured ? 1 : 0);
         shader.setUniform1f("blur", 5.0F);
         shader.setUniform1i("backdrop", 0);
         shader.setUniform2f("backdropSize", backdropWidth, backdropHeight);

         WorldRenderer vertices = Tessellator.getInstance().getWorldRenderer();
         vertices.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
         vertices.pos(left, bottom, 0).tex(0, 1).endVertex();
         vertices.pos(right, bottom, 0).tex(1, 1).endVertex();
         vertices.pos(right, top, 0).tex(1, 0).endVertex();
         vertices.pos(left, top, 0).tex(0, 0).endVertex();
         Tessellator.getInstance().draw();
      } finally {
         shader.unbind();
         GlStateManager.bindTexture(previousTexture);
         GlStateManager.setActiveTexture(previousUnit);
         GlStateManager.tryBlendFuncSeparate(source, destination, sourceAlpha, destinationAlpha);
         if (alpha) {
            GlStateManager.enableAlpha();
         }
         if (!blend) {
            GlStateManager.disableBlend();
         }
      }
   }

   private static float channel(int color, int shift) {
      return ((color >>> shift) & 255) / 255.0F;
   }

   private static boolean getShader() {
      if (shader == null && !shaderUnavailable) {
         if (!GLContext.getCapabilities().OpenGL20) {
            shaderUnavailable = true;
            return false;
         }
         try {
            shader = new ShaderProgram(RenderSystemAssetLoader.loadAssetString("roundrect.vert"),
               RenderSystemAssetLoader.loadAssetString("modernui.frag"));
         } catch (Exception exception) {
            shaderUnavailable = true;
            System.err.println("[ModernUi] " + exception.getMessage());
         }
      }
      return shader != null;
   }
}
