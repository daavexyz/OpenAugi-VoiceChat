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

public final class LiquidGlass {
   public static final int TEXT = 0xFFF2F7FC;
   public static final int MUTED = 0xFFB2C4D7;
   public static final int ACCENT = 0xFF9CE4F3;
   public static final int DIVIDER = 0x466F96B6;
   public static final int PANEL = 0xBE101C2D;
   public static final int CONTROL = 0x324D708C;
   public static final int HOVER = 0x545F90B2;
   public static final int SELECTED = 0x72528FAA;

   private static ShaderProgram shader;
   private static boolean shaderUnavailable;
   private static int backdropTexture;
   private static int backdropWidth;
   private static int backdropHeight;

   private LiquidGlass() {
   }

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

   public static void control(float left, float top, float right, float bottom, float radius, int color) {
      surface(left, top, right, bottom, radius, color, false);
   }

   public static void panel(float left, float top, float right, float bottom, float radius, boolean backdropCaptured) {
      surface(left, top, right, bottom, radius, PANEL, backdropCaptured);
   }

   private static void surface(float left, float top, float right, float bottom, float radius, int color, boolean backdropCaptured) {
      if (left >= right || top >= bottom) {
         return;
      }
      radius = Math.max(0, Math.min(radius, Math.min(right - left, bottom - top) / 2));
      if (!getShader()) {
         RenderUtil.drawRoundedRectGl(left, top, right, bottom, radius, 6, true, true, true, true, color);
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
         shader.setUniform4f("tint", ((color >>> 16) & 255) / 255.0F, ((color >>> 8) & 255) / 255.0F,
            (color & 255) / 255.0F, (color >>> 24) / 255.0F);
         shader.setUniform1i("frosted", backdropCaptured ? 1 : 0);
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

   private static boolean getShader() {
      if (shader == null && !shaderUnavailable) {
         if (!GLContext.getCapabilities().OpenGL20) {
            shaderUnavailable = true;
            return false;
         }
         try {
            shader = new ShaderProgram(RenderSystemAssetLoader.loadAssetString("roundrect.vert"),
               RenderSystemAssetLoader.loadAssetString("liquidglass.frag"));
         } catch (Exception exception) {
            shaderUnavailable = true;
            System.err.println("[LiquidGlass] " + exception.getMessage());
         }
      }
      return shader != null;
   }
}
