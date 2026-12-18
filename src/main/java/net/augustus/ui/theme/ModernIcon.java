package net.augustus.ui.theme;

import net.augustus.modules.Categorys;
import net.augustus.modules.Module;
import net.minecraft.client.renderer.GlStateManager;

/** Line icons of the Modern design, drawn on a 24 × 24 grid with anti-aliased strokes. */
public enum ModernIcon {
   SWORD, CROSSHAIR, CURSOR, KEYS, CLOCK, MOTION, PERSON, EYE, CUBE, DOTS, STAR, ARMOR, POTION, MUSIC, CHAT,
   LOCATION, MIC, GRID, LIST, SEARCH, GEAR, BACK, CLOSE, CHECK, FOLDER, LAYERS, RESET, KEYBOARD, PLAY, GLOBE, POWER;

   public static ModernIcon forCategory(Categorys category) {
      if (category == null) {
         return GRID;
      }
      switch (category) {
         case COMBAT:
            return SWORD;
         case LEGIT:
            return CURSOR;
         case LATENCY:
            return CLOCK;
         case MOVEMENT:
            return MOTION;
         case PLAYER:
            return PERSON;
         case RENDER:
            return EYE;
         case WORLD:
            return CUBE;
         case FUN:
            return STAR;
         case MISC:
         default:
            return DOTS;
      }
   }

   public static ModernIcon forModule(Module module) {
      switch (module.getName()) {
         case "ArmorStatus":
         case "NoArmorOverlay":
            return ARMOR;
         case "Crosshair":
         case "TargetHud":
         case "KillAura":
         case "AimAssist":
            return CROSSHAIR;
         case "KeyStrokes":
         case "CPSCounter":
            return KEYS;
         case "Coordinates":
         case "MiniMap":
         case "Waypoints":
            return LOCATION;
         case "PotionHUD":
         case "CenteredPotionInventory":
            return POTION;
         case "MusicPlayer":
            return MUSIC;
         case "GoldSpawnTimer":
         case "Timer":
            return CLOCK;
         case "CustomZoom":
         case "Freelook":
         case "FullBright":
            return EYE;
         case "VoiceChat":
            return MIC;
         case "Chat":
         case "IRC":
            return CHAT;
         case "ClickGui":
            return GRID;
         default:
            return forCategory(module.getCategorys());
      }
   }

   /**
    * Draws the icon centred on ({@code centerX}, {@code centerY}).
    *
    * @param size   icon edge length in the caller's units
    * @param stroke line width in the caller's units
    */
   public void draw(float centerX, float centerY, float size, float stroke, int color) {
      float unit = size / 24.0F;
      float w = stroke / unit;
      GlStateManager.pushMatrix();
      try {
         GlStateManager.translate(centerX - size / 2.0F, centerY - size / 2.0F, 0);
         GlStateManager.scale(unit, unit, 1);
         this.paint(w, color);
      } finally {
         GlStateManager.popMatrix();
      }
   }

   private void paint(float w, int c) {
      switch (this) {
         case SWORD:
            ModernUi.polyline(w, c, 19.5F, 4.5F, 19.5F, 8.5F, 10.5F, 17.5F, 6.5F, 13.5F, 15.5F, 4.5F, 19.5F, 4.5F);
            ModernUi.line(5, 13, 11, 19, w, c);
            ModernUi.line(7.5F, 16.5F, 4, 20, w, c);
            break;
         case CROSSHAIR:
            ModernUi.ring(12, 12, 6.5F, w, c);
            ModernUi.line(12, 2.5F, 12, 7, w, c);
            ModernUi.line(12, 17, 12, 21.5F, w, c);
            ModernUi.line(2.5F, 12, 7, 12, w, c);
            ModernUi.line(17, 12, 21.5F, 12, w, c);
            break;
         case CURSOR:
            ModernUi.polyline(w, c, 6, 3.5F, 6, 19, 10.5F, 14.8F, 13.3F, 20.5F, 15.8F, 19.4F, 13.1F, 13.8F, 18.8F, 13.8F, 6, 3.5F);
            break;
         case KEYS:
            box(9, 3.5F, 15, 9.5F, w, c);
            box(2.5F, 12.5F, 8.5F, 18.5F, w, c);
            box(9, 12.5F, 15, 18.5F, w, c);
            box(15.5F, 12.5F, 21.5F, 18.5F, w, c);
            break;
         case CLOCK:
            ModernUi.ring(12, 12, 8.5F, w, c);
            ModernUi.polyline(w, c, 12, 7.5F, 12, 12, 15.5F, 14);
            break;
         case MOTION:
            ModernUi.polyline(w, c, 5, 6, 11, 12, 5, 18);
            ModernUi.polyline(w, c, 12.5F, 6, 18.5F, 12, 12.5F, 18);
            break;
         case PERSON:
            ModernUi.ring(12, 8, 3.8F, w, c);
            ModernUi.arc(12, 21.5F, 7.5F, 200, 340, w, c);
            break;
         case EYE:
            ModernUi.polyline(w, c, 2.5F, 12, 7, 7.5F, 12, 6, 17, 7.5F, 21.5F, 12, 17, 16.5F, 12, 18, 7, 16.5F, 2.5F, 12);
            ModernUi.ring(12, 12, 2.8F, w, c);
            break;
         case CUBE:
            ModernUi.polyline(w, c, 12, 3, 20, 7.5F, 20, 16.5F, 12, 21, 4, 16.5F, 4, 7.5F, 12, 3);
            ModernUi.polyline(w, c, 4, 7.5F, 12, 12, 20, 7.5F);
            ModernUi.line(12, 12, 12, 21, w, c);
            break;
         case DOTS:
            dot(6, 12, w * 0.85F, c);
            dot(12, 12, w * 0.85F, c);
            dot(18, 12, w * 0.85F, c);
            break;
         case STAR:
            ModernUi.polyline(w, c, 12, 3, 14.6F, 9, 21, 9.4F, 16, 13.6F, 17.6F, 20, 12, 16.5F, 6.4F, 20, 8, 13.6F, 3, 9.4F,
               9.4F, 9, 12, 3);
            break;
         case ARMOR:
            ModernUi.polyline(w, c, 8, 4, 4, 6, 2.5F, 11, 6, 12.5F, 7, 11, 7, 20.5F, 17, 20.5F, 17, 11, 18, 12.5F, 21.5F, 11,
               20, 6, 16, 4, 14, 7.5F, 10, 7.5F, 8, 4);
            break;
         case POTION:
            ModernUi.line(8, 3, 16, 3, w, c);
            ModernUi.polyline(w, c, 10, 3, 10, 9, 5, 16, 5, 19, 7, 21, 17, 21, 19, 19, 19, 16, 14, 9, 14, 3);
            ModernUi.line(7, 15, 17, 15, w, c);
            break;
         case MUSIC:
            ModernUi.polyline(w, c, 9, 17, 9, 5.5F, 20, 3, 20, 15);
            ModernUi.ring(6.5F, 17.5F, 2.7F, w, c);
            ModernUi.ring(17.5F, 15.5F, 2.7F, w, c);
            break;
         case CHAT:
            ModernUi.polyline(w, c, 3.5F, 5, 20.5F, 5, 20.5F, 16, 11, 16, 6, 20.5F, 6, 16, 3.5F, 16, 3.5F, 5);
            break;
         case LOCATION:
            ModernUi.polyline(w, c, 12, 21.5F, 6, 13.5F, 5.2F, 9.5F, 7.5F, 5.2F, 12, 3.5F, 16.5F, 5.2F, 18.8F, 9.5F, 18, 13.5F, 12, 21.5F);
            ModernUi.ring(12, 10, 2.6F, w, c);
            break;
         case MIC:
            ModernUi.polyline(w, c, 9, 6.5F, 9, 11, 10, 13.2F, 12, 14, 14, 13.2F, 15, 11, 15, 6.5F, 14, 4, 12, 3.2F, 10, 4, 9, 6.5F);
            ModernUi.arc(12, 11, 6.5F, 0, 180, w, c);
            ModernUi.line(12, 17.5F, 12, 21, w, c);
            break;
         case GRID:
            box(4, 4, 10.5F, 10.5F, w, c);
            box(13.5F, 4, 20, 10.5F, w, c);
            box(4, 13.5F, 10.5F, 20, w, c);
            box(13.5F, 13.5F, 20, 20, w, c);
            break;
         case LIST:
            dot(5, 6.5F, w * 0.7F, c);
            dot(5, 12, w * 0.7F, c);
            dot(5, 17.5F, w * 0.7F, c);
            ModernUi.line(9.5F, 6.5F, 20, 6.5F, w, c);
            ModernUi.line(9.5F, 12, 20, 12, w, c);
            ModernUi.line(9.5F, 17.5F, 20, 17.5F, w, c);
            break;
         case SEARCH:
            ModernUi.ring(10.5F, 10.5F, 6.2F, w, c);
            ModernUi.line(15.2F, 15.2F, 20, 20, w, c);
            break;
         case GEAR:
            ModernUi.ring(12, 12, 3.2F, w, c);
            ModernUi.ring(12, 12, 7.2F, w, c);
            for (int i = 0; i < 8; i++) {
               double angle = Math.PI / 4.0 * i;
               float cos = (float)Math.cos(angle);
               float sin = (float)Math.sin(angle);
               ModernUi.line(12 + cos * 7.2F, 12 + sin * 7.2F, 12 + cos * 9.6F, 12 + sin * 9.6F, w * 1.35F, c);
            }
            break;
         case BACK:
            ModernUi.polyline(w, c, 14.5F, 5.5F, 8, 12, 14.5F, 18.5F);
            break;
         case CLOSE:
            ModernUi.line(6.5F, 6.5F, 17.5F, 17.5F, w, c);
            ModernUi.line(17.5F, 6.5F, 6.5F, 17.5F, w, c);
            break;
         case CHECK:
            ModernUi.polyline(w, c, 5, 12.5F, 10, 17.5F, 19, 7);
            break;
         case FOLDER:
            ModernUi.polyline(w, c, 3, 6, 9.5F, 6, 11.5F, 8.5F, 21, 8.5F, 21, 19, 3, 19, 3, 6);
            break;
         case LAYERS:
            ModernUi.polyline(w, c, 12, 3.5F, 21, 8, 12, 12.5F, 3, 8, 12, 3.5F);
            ModernUi.polyline(w, c, 3, 12, 12, 16.5F, 21, 12);
            ModernUi.polyline(w, c, 3, 16, 12, 20.5F, 21, 16);
            break;
         case RESET:
            ModernUi.arc(12, 12, 7.5F, 210, 500, w, c);
            ModernUi.polyline(w, c, 4.5F, 4.5F, 5.2F, 8.6F, 9.3F, 8.2F);
            break;
         case KEYBOARD:
            box(2.5F, 6, 21.5F, 18, w, c);
            ModernUi.line(7, 14, 17, 14, w, c);
            dot(6.5F, 10, w * 0.6F, c);
            dot(10.2F, 10, w * 0.6F, c);
            dot(13.8F, 10, w * 0.6F, c);
            dot(17.5F, 10, w * 0.6F, c);
            break;
         case PLAY:
            ModernUi.polyline(w, c, 7, 4.5F, 19, 12, 7, 19.5F, 7, 4.5F);
            break;
         case GLOBE:
            ModernUi.ring(12, 12, 8.5F, w, c);
            ModernUi.line(3.5F, 12, 20.5F, 12, w, c);
            ModernUi.polyline(w, c, 12, 3.5F, 9, 8, 8.2F, 12, 9, 16, 12, 20.5F);
            ModernUi.polyline(w, c, 12, 3.5F, 15, 8, 15.8F, 12, 15, 16, 12, 20.5F);
            break;
         case POWER:
            ModernUi.arc(12, 13, 7.5F, -50, 230, w, c);
            ModernUi.line(12, 3.5F, 12, 11, w, c);
            break;
      }
   }

   private static void box(float left, float top, float right, float bottom, float w, int c) {
      ModernUi.polyline(w, c, left, top, right, top, right, bottom, left, bottom, left, top);
   }

   private static void dot(float x, float y, float radius, int c) {
      ModernUi.control(x - radius, y - radius, x + radius, y + radius, radius, c);
   }
}
