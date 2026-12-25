package net.augustus.utils;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.augustus.modules.fun.skinderp.MinecraftSkinUploader;
import net.augustus.ui.account.AccountEntry;
import net.augustus.ui.account.AccountManagerScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.IImageBuffer;
import net.minecraft.client.renderer.ThreadDownloadImageData;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

public class MinotarAvatarCache {
   public static final Map headCache = new HashMap();
   public static final Map skinCache = new HashMap();
   public static final Map avatarCache = new HashMap();
   private static final Map<String, ResourceLocation> dynamicAvatarLocations = new HashMap<>();

   public static ResourceLocation getAvatar(String str, int n) {
      ResourceLocation location = (ResourceLocation)avatarCache.get(str);
      if (location != null) {
         return location;
      } else {
         String str2 = "https://minotar.net/avatar/" + str + "/" + n + ".png";
         ResourceLocation location2 = new ResourceLocation("skins/" + str);
         ThreadDownloadImageData threadDownloadImageData = new ThreadDownloadImageData((File)null, str2, (ResourceLocation)null, (IImageBuffer)null);
         Minecraft.getMinecraft().getTextureManager().loadTexture(location2, threadDownloadImageData);
         avatarCache.put(str, location2);
         AbstractClientPlayer.getDownloadImageSkin(location2, str);
         return location2;
      }
   }

   public static void updateAvatarFromSkin(String username, BufferedImage skinImage) {
      if (username == null || username.isEmpty() || skinImage == null) {
         return;
      }
      BufferedImage head = MinecraftSkinUploader.extractSkinHead(skinImage);
      if (head == null) {
         return;
      }
      Minecraft mc = Minecraft.getMinecraft();
      mc.addScheduledTask(() -> {
         ResourceLocation previous = dynamicAvatarLocations.get(username);
         if (previous != null) {
            mc.getTextureManager().deleteTexture(previous);
         }
         ResourceLocation location = new ResourceLocation(
            "augustus/account_avatars/" + username.toLowerCase(Locale.ROOT) + "_" + System.currentTimeMillis()
         );
         mc.getTextureManager().loadTexture(location, new DynamicTexture(head));
         dynamicAvatarLocations.put(username, location);
         avatarCache.put(username, location);
      });
   }

   public static void preloadAccountAvatars() {
      for (Object obj : AccountManagerScreen.accounts) {
         AccountEntry accountEntry = (AccountEntry)obj;
         ScaledResolution sr = new ScaledResolution(Minecraft.getMinecraft());

         try {
            getAvatar(accountEntry.getUsername(), accountEntry.getRenderHeight() * sr.getScaleFactor());
         } catch (Exception e) {
            System.err.println("Failed to load Skins!");
         }
      }
   }
}
