package net.augustus.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.EnumChatFormatting;

public final class ClanTag {
   private static final Pattern SUFFIX = Pattern.compile("(?:^|[^A-Za-z0-9_])([A-Za-z0-9_]+)\\s*\\[([^\\[\\]\\s]+)\\]\\s*$");
   private static final Pattern FORMATTING_CODE = Pattern.compile("(?i)§[0-9a-fk-or]");
   private static final Pattern COLOR_OR_RESET = Pattern.compile("(?i)§[0-9a-fr]");
   private static final Pattern THROUGH_LAST_COLOR = Pattern.compile("(?i)^.*§[0-9a-fr]");

   private final String displayName;
   private final String tag;
   private final int start;
   private final int end;

   private ClanTag(String displayName, Matcher suffix) {
      this.displayName = displayName;
      this.tag = suffix.group(2);
      this.start = suffix.start(2);
      this.end = suffix.end(2);
   }

   public static ClanTag find(String displayName, String playerName) {
      Matcher suffix = SUFFIX.matcher(EnumChatFormatting.getTextWithoutFormattingCodes(displayName));
      return suffix.find() && playerName.equals(suffix.group(1)) ? new ClanTag(displayName, suffix) : null;
   }

   public String getTag() {
      return this.tag;
   }

   public static String withoutBrackets(String tag) {
      if (tag.length() >= 2 && tag.startsWith("[") && tag.endsWith("]")) {
         return tag.substring(1, tag.length() - 1);
      }
      return tag;
   }

   public String withColor(EnumChatFormatting color) {
      // Translate the tag's visible offsets back into the formatted text.
      int formattedStart = this.start;
      int formattedEnd = this.end;
      Matcher formatting = FORMATTING_CODE.matcher(this.displayName);
      while (formatting.find() && formatting.start() < formattedEnd) {
         if (formatting.start() <= formattedStart) {
            formattedStart += 2;
         }
         formattedEnd += 2;
      }

      String prefix = this.displayName.substring(0, formattedStart);
      String inheritedStyles = THROUGH_LAST_COLOR.matcher(FontRenderer.getFormatFromString(prefix)).replaceFirst("");
      String tagText = this.displayName.substring(formattedStart, formattedEnd);
      String coloredTag = COLOR_OR_RESET.matcher(tagText).replaceAll(color.toString());
      String originalFormat = FontRenderer.getFormatFromString(this.displayName.substring(0, formattedEnd));
      return prefix + color + inheritedStyles + coloredTag + EnumChatFormatting.RESET + originalFormat + this.displayName.substring(formattedEnd);
   }
}
