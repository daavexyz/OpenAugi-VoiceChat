package net.augustus.ui.menu;

import net.augustus.Augustus;
import net.augustus.ClientManagers;
import net.augustus.ui.theme.ModernFont;
import net.augustus.ui.theme.ModernUi;
import net.augustus.ui.theme.UiTheme;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.gui.ScaledResolution;

/** Modern title screen: a centred title over a single column of large buttons. */
final class ModernMainMenuScreen extends AbstractMainMenuScreen {
   private static final int COLUMN_WIDTH = 224;
   private static final int BUTTON_HEIGHT = 24;
   private static final int GAP = 6;
   private static final int TITLE_HEIGHT = 70;
   private static final int SWITCH_WIDTH = 136;
   private static final int SWITCH_HEIGHT = 24;
   private int centerX;
   private int titleY;
   private int switchX;
   private int switchY;

   @Override
   public void initContent() {
      int columnWidth = Math.min(COLUMN_WIDTH, this.width - 24);
      int columnX = (this.width - columnWidth) / 2;
      int blockHeight = TITLE_HEIGHT + 4 * BUTTON_HEIGHT + 3 * GAP;
      this.centerX = this.width / 2;
      this.titleY = Math.max(8, (this.height - blockHeight) / 2 - 12);
      int y = this.titleY + TITLE_HEIGHT;
      this.addButton(columnX, y, columnWidth, BUTTON_HEIGHT, this.singleplayerLabel,
         button -> this.openScreen(new GuiSelectWorld(this)));
      y += BUTTON_HEIGHT + GAP;
      this.addButton(columnX, y, columnWidth, BUTTON_HEIGHT, this.multiplayerLabel,
         button -> this.openScreen(new GuiMultiplayer(this)));
      y += BUTTON_HEIGHT + GAP;
      this.addButton(columnX, y, columnWidth, BUTTON_HEIGHT, "Client Settings",
         button -> this.openScreen(new ClientTabContainerScreen(this, 0)));
      y += BUTTON_HEIGHT + GAP;
      int halfWidth = (columnWidth - GAP) / 2;
      this.addButton(columnX, y, halfWidth, BUTTON_HEIGHT, this.optionsLabel,
         button -> this.openScreen(new GuiOptions(this, this.mc.gameSettings)));
      this.addButton(columnX + halfWidth + GAP, y, columnWidth - halfWidth - GAP, BUTTON_HEIGHT, this.quitLabel,
         button -> this.mc.shutdown());

      this.switchX = (this.width - SWITCH_WIDTH) / 2;
      // Leaves room for the credits line underneath on narrow windows.
      this.switchY = this.height - SWITCH_HEIGHT - 24;
      this.addButton(this.switchX + 3, this.switchY + 3, SWITCH_WIDTH / 2 - 4, SWITCH_HEIGHT - 6, UiTheme.LEGACY.label(), button -> {
         UiTheme.LEGACY.select();
         this.openScreen(createMainMenuScreen());
      });
   }

   @Override
   protected void drawMenuDetails() {
   }

   @Override
   public void drawContent(int mouseX, int mouseY, float partialTicks) {
      this.drawGradientRect(0, 0, this.width, this.height, 0x33000000, 0xA0000000);
      float scale = new ScaledResolution(this.mc).getScaleFactor();
      Augustus client = Augustus.getInstance();

      ModernFont title = ModernFont.bold(34, scale);
      String name = title.fit(client.getName(), this.width - 24);
      title.drawCentered(name, this.centerX, this.titleY + 20, ModernUi.TEXT);
      ModernFont small = ModernFont.regular(9.5F, scale);
      String version = client.getVersion();
      float pillWidth = small.width(version) + 18;
      float pillTop = this.titleY + 40;
      ModernUi.outlined(this.centerX - pillWidth / 2.0F, pillTop, this.centerX + pillWidth / 2.0F, pillTop + 15, 7.5F,
         ModernUi.withAlpha(ModernUi.ACCENT, 0.18F), ModernUi.withAlpha(ModernUi.ACCENT, 0.45F));
      small.drawCentered(version, this.centerX, pillTop + 7.5F, 0xFFC9D8FF);

      ModernUi.outlined(this.switchX, this.switchY, this.switchX + SWITCH_WIDTH, this.switchY + SWITCH_HEIGHT, 9,
         ModernUi.BUTTON, ModernUi.BORDER);
      float modernLeft = this.switchX + SWITCH_WIDTH / 2.0F + 1;
      ModernUi.control(modernLeft, this.switchY + 3, this.switchX + SWITCH_WIDTH - 3, this.switchY + SWITCH_HEIGHT - 3, 6, ModernUi.ACCENT);
      ModernFont label = ModernFont.regular(10, scale);
      label.drawCentered(UiTheme.MODERN.label(), (modernLeft + this.switchX + SWITCH_WIDTH - 3) / 2.0F, this.switchY + SWITCH_HEIGHT / 2.0F, 0xFFFFFFFF);

      String user = client.getUsername();
      if (user != null && !user.isEmpty()) {
         small.drawMiddle(user, 8, 10, ModernUi.MUTED);
      }
      String loaded = ClientManagers.moduleManager.getModules().size() + " mods";
      small.drawRight(loaded, this.width - 8, 10, ModernUi.FAINT);
      small.drawRight("Created by " + client.getAuthors(), this.width - 8, this.height - 10, ModernUi.FAINT);
   }
}
