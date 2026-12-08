package net.augustus.config;

import net.augustus.modules.AbstractFeature;
import net.augustus.settings.property.StringProperty;
import net.augustus.ui.theme.UiTheme;

public class ClientSettingsConfigFile extends AbstractFeatureConfigFile {
   public static final AbstractFeature abstractFeature = new AbstractFeature(null);
   public final StringProperty uiTheme = new StringProperty(abstractFeature, "UiTheme", UiTheme.LEGACY.label());

   @Override
   public String getSubDirectory() {
      return "settings";
   }

   @Override
   public String getName() {
      return "Client_Settings";
   }

   public ClientSettingsConfigFile() {
      super(new AbstractFeature[]{abstractFeature});
   }

   @Override
   public boolean alwaysReserializeOnSave() {
      return true;
   }

   @Override
   public boolean markLoadedEvenIfEmpty() {
      return true;
   }
}
