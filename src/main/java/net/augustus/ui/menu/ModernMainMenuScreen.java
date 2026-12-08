package net.augustus.ui.menu;

import net.augustus.Augustus;
import net.augustus.font.FontManager;
import net.augustus.ui.theme.LiquidGlass;
import net.augustus.ui.theme.UiTheme;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.renderer.GlStateManager;

final class ModernMainMenuScreen extends AbstractMainMenuScreen {
   private static final int PANEL_HEIGHT = 144;
   private static final int THEME_WIDTH = 126;
   private int panelX;
   private int panelY;
   private int panelWidth;
   private int actionX;
   private int actionWidth;
   private int themeX;
   private int themeY;

   @Override
   public void initContent() {
      this.panelWidth = Math.min(380, this.width - 24);
      this.panelX = (this.width - this.panelWidth) / 2;
      this.panelY = Math.max(8, (this.height - PANEL_HEIGHT - 30) / 2);
      this.actionWidth = this.panelWidth * 43 / 100;
      this.actionX = this.panelX + this.panelWidth - this.actionWidth - 14;
      this.addButton(this.actionX, this.panelY + 16, this.actionWidth, 24, this.singleplayerLabel,
         button -> this.openScreen(new GuiSelectWorld(this)));
      this.addButton(this.actionX, this.panelY + 45, this.actionWidth, 24, this.multiplayerLabel,
         button -> this.openScreen(new GuiMultiplayer(this)));
      this.addButton(this.actionX, this.panelY + 74, this.actionWidth, 24, "Client Settings",
         button -> this.openScreen(new ClientTabContainerScreen(this, 0)));
      int halfWidth = (this.actionWidth - 5) / 2;
      this.addButton(this.actionX, this.panelY + 103, halfWidth, 24, this.optionsLabel,
         button -> this.openScreen(new GuiOptions(this, this.mc.gameSettings)));
      this.addButton(this.actionX + halfWidth + 5, this.panelY + 103, this.actionWidth - halfWidth - 5, 24,
         this.quitLabel, button -> this.mc.shutdown());

      this.themeX = (this.width - THEME_WIDTH) / 2;
      this.themeY = this.panelY + PANEL_HEIGHT + 9;
      this.addButton(this.themeX + 3, this.themeY + 3, THEME_WIDTH / 2 - 4, 17, UiTheme.LEGACY.label(), button -> {
         UiTheme.LEGACY.select();
         this.openScreen(createMainMenuScreen());
      });
   }

   @Override
   protected void drawMenuDetails() {
   }

   @Override
   public void drawContent(int mouseX, int mouseY, float partialTicks) {
      this.drawGradientRect(0, 0, this.width, this.height, 0x58081529, 0x7C06101C);
      boolean backdrop = LiquidGlass.captureBackdrop(this.mc);
      LiquidGlass.panel(this.panelX, this.panelY, this.panelX + this.panelWidth, this.panelY + PANEL_HEIGHT, 16, backdrop);
      LiquidGlass.control(this.actionX, this.panelY + 16, this.actionX + this.actionWidth, this.panelY + 40, 7, LiquidGlass.SELECTED);

      Augustus client = Augustus.getInstance();
      String name = client.getName();
      float maxTitleWidth = this.actionX - this.panelX - 30;
      float titleScale = Math.min(1.7F, maxTitleWidth / FontManager.rubikBold32.getStringWidth(name));
      GlStateManager.pushMatrix();
      GlStateManager.translate(this.panelX + 17, this.panelY + 50, 0);
      GlStateManager.scale(titleScale, titleScale, 1);
      FontManager.rubikBold32.drawString(name, 0, 0, LiquidGlass.TEXT);
      GlStateManager.popMatrix();
      this.fontRendererObj.drawString(client.getVersion(), this.panelX + 18, this.panelY + 83, LiquidGlass.ACCENT);

      LiquidGlass.panel(this.themeX, this.themeY, this.themeX + THEME_WIDTH, this.themeY + 23, 10, backdrop);
      int modernX = this.themeX + THEME_WIDTH / 2;
      LiquidGlass.control(modernX, this.themeY + 3, this.themeX + THEME_WIDTH - 3, this.themeY + 20, 7, LiquidGlass.SELECTED);
      this.fontRendererObj.drawString(UiTheme.MODERN.label(), modernX + (THEME_WIDTH / 2 - 3
         - this.fontRendererObj.getStringWidth(UiTheme.MODERN.label())) / 2, this.themeY + 8, LiquidGlass.TEXT);
   }
}
