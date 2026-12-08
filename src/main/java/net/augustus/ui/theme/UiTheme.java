package net.augustus.ui.theme;

import net.augustus.Augustus;
import net.augustus.ClientManagers;
import net.augustus.config.ConfigManager;

public enum UiTheme {
   LEGACY("Legacy"),
   MODERN("Modern");

   private final String label;

   UiTheme(String label) {
      this.label = label;
   }

   public String label() {
      return this.label;
   }

   public static UiTheme current() {
      ConfigManager config = Augustus.getInstance().getConfigManager();
      return config != null && MODERN.label.equals(config.clientSettingsConfig.uiTheme.getValue()) ? MODERN : LEGACY;
   }

   public static boolean isModern() {
      return ClientManagers.moduleManager != null && !ClientManagers.moduleManager.invisMode.isToggled()
         && current() == MODERN;
   }

   public void select() {
      if (this != current()) {
         ConfigManager config = Augustus.getInstance().getConfigManager();
         config.clientSettingsConfig.uiTheme.setValue(this.label);
         config.saveAllAsync();
      }
   }
}
