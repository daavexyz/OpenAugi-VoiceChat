package net.augustus.modules.render;

import java.awt.Color;
import java.util.Arrays;
import java.util.Locale;
import net.augustus.modules.Categorys;
import net.augustus.modules.Module;
import net.augustus.settings.DynamicSettingList;
import net.augustus.settings.SettingGroup;
import net.augustus.settings.StringValue;
import net.augustus.settings.TextInputSetting;
import net.augustus.utils.ClanTag;
import net.minecraft.util.EnumChatFormatting;

public class ClanTagColors extends Module {
   private static final String[] COLORS = Arrays.stream(EnumChatFormatting.values())
      .filter(EnumChatFormatting::isColor)
      .map(color -> color.name().toLowerCase(Locale.ROOT).replace('_', ' '))
      .toArray(String[]::new);

   private final DynamicSettingList clanColors;

   public ClanTagColors() {
      super("ClanTagColors", "Clan-Tag-Farben", new Color(85, 255, 255), Categorys.RENDER);
      this.clanColors = (DynamicSettingList)new DynamicSettingList(this, "Clan colors", index -> new ClanColorEntry(this, index), 0, 50)
         .markVisualOnly();
   }

   public String colorClanTag(String displayName, String playerName) {
      if (!this.isToggled() || this.clanColors.getEntryCount() == 0) {
         return displayName;
      }

      ClanTag clanTag = ClanTag.find(displayName, playerName);
      if (clanTag != null) {
         for (int index = 0; index < this.clanColors.getEntryCount(); index++) {
            ClanColorEntry entry = (ClanColorEntry)this.clanColors.getEntry(index);
            if (clanTag.getTag().equalsIgnoreCase(ClanTag.withoutBrackets(entry.tag.getValue().trim()))) {
               EnumChatFormatting color = EnumChatFormatting.getValueByName(entry.color.getSelectedValue().replace(' ', '_'));
               if (color != null && color.isColor()) {
                  return clanTag.withColor(color);
               }
            }
         }
      }
      return displayName;
   }

   @Override
   public void onEnable() {
   }

   @Override
   public void onDisable() {
   }

   @Override
   public void updateEventSubscriptions() {
   }

   private static class ClanColorEntry extends SettingGroup {
      private final TextInputSetting tag;
      private final StringValue color;

      private ClanColorEntry(ClanTagColors module, int index) {
         super(module, "Clan_" + index, true);
         this.markVisualOnly();
         this.tag = (TextInputSetting)new TextInputSetting(module, "Tag_" + index, this).markVisualOnly();
         this.color = (StringValue)new StringValue(module, "Color_" + index, "aqua", COLORS, this).markVisualOnly();
      }
   }
}
