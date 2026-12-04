package net.augustus.utils;

import net.augustus.Augustus;
import net.augustus.ui.UiIconResources;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.awt.AWTException;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.TrayIcon.MessageType;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;

public class SystemTrayNotifier {
   private static final Logger LOGGER = LogManager.getLogger();
   private static volatile TrayIcon trayIcon;

   public static void displayNotification(String title, String message) {
      TrayIcon icon = trayIcon;
      if (icon != null) {
         icon.displayMessage(title, message, MessageType.INFO);
      }
   }

   public static void init() {
      if (!SystemTray.isSupported()) {
         return;
      }

      try (InputStream resource = UiIconResources.class.getResourceAsStream("/assets/augustus/pictures/logoWindows.png")) {
         if (resource == null) {
            return;
         }

         BufferedImage image = ImageIO.read(resource);
         if (image == null) {
            return;
         }

         TrayIcon icon = new TrayIcon(image, "Augustus Message");
         icon.setImageAutoSize(true);
         icon.setToolTip("Message from " + Augustus.getInstance().getName() + " hack client");
         SystemTray.getSystemTray().add(icon);
         trayIcon = icon;
      } catch (AWTException | IOException | SecurityException | UnsupportedOperationException ex) {
         LOGGER.debug("System tray notifications are unavailable", ex);
      }
   }
}
