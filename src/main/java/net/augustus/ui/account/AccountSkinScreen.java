package net.augustus.ui.account;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import net.augustus.Augustus;
import net.augustus.ClientManagers;
import net.augustus.modules.fun.skinderp.MinecraftSkinUploader;
import net.augustus.modules.render.CustomCape;
import net.augustus.render.RenderUtil;
import net.augustus.ui.AugustusGuiScreen;
import net.augustus.ui.theme.ModernFont;
import net.augustus.ui.theme.ModernUi;
import net.augustus.ui.theme.UiTheme;
import net.augustus.utils.MinotarAvatarCache;
import net.augustus.utils.file.ClientPaths;
import net.augustus.utils.render.BlurShadowManager;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

public class AccountSkinScreen extends AugustusGuiScreen {
   private enum Tab {
      SKIN,
      LOCAL,
      ACCOUNT_CAPES,
      CLIENT_CAPES
   }

   private static final class LocalSkinItem {
      final File file;
      final String sourceTag;
      final BufferedImage skinImage;
      final BufferedImage headImage;
      final byte[] pngBytes;
      ResourceLocation headTexture;

      LocalSkinItem(File file, String sourceTag, BufferedImage skinImage, BufferedImage headImage, byte[] pngBytes) {
         this.file = file;
         this.sourceTag = sourceTag;
         this.skinImage = skinImage;
         this.headImage = headImage;
         this.pngBytes = pngBytes;
      }
   }

   private static final class ClientCapeItem {
      final String name;
      final boolean mojang;
      final ResourceLocation mojangResource;
      final File customFile;
      BufferedImage frontPreview;
      ResourceLocation previewTexture;

      ClientCapeItem(String name, boolean mojang, ResourceLocation mojangResource, File customFile) {
         this.name = name;
         this.mojang = mojang;
         this.mojangResource = mojangResource;
         this.customFile = customFile;
      }
   }

   private static final int LIST_ROW_HEIGHT = 24;
   private static File lastSkinDirectory;

   private final AccountEntry account;
   private final AtomicBoolean fileDialogOpen = new AtomicBoolean(false);
   private final List<ResourceLocation> ownedDynamicTextures = new ArrayList<>();
   private final Map<String, ResourceLocation> accountCapeTextures = new HashMap<>();
   private final List<MinecraftSkinUploader.CapeInfo> accountCapes = new ArrayList<>();
   private final List<LocalSkinItem> localSkins = new ArrayList<>();
   private final List<ClientCapeItem> clientCapes = new ArrayList<>();

   private Tab activeTab = Tab.SKIN;
   private boolean previewBackView = false;
   private boolean clientCapesShowMojang = true;

   private GuiTextField sourceField;
   private GuiButton flipPreviewButton;
   private GuiButton tabSkinButton;
   private GuiButton tabLocalButton;
   private GuiButton tabAccountCapesButton;
   private GuiButton tabClientCapesButton;

   private GuiButton loadButton;
   private GuiButton browseButton;
   private GuiButton variantButton;
   private GuiButton primaryActionButton;
   private GuiButton secondaryActionButton;
   private GuiButton clientSourceToggleButton;
   private GuiButton clientDisableButton;
   private GuiButton backButton;

   private CompletableFuture<?> activeTask;
   private int skinLoadGeneration = 0;

   private MinecraftSkinUploader.SkinData previewSkin;
   private BufferedImage pendingPreviewSkinImage;
   private BufferedImage pendingPreviewCapeImage;
   private String previewCapeLabel = "";
   private String loadedSourceInput = "";
   private String selectedVariant = "classic";
   private boolean variantManuallyChosen = false;

   private String activeAccountCapeId = "";
   private String selectedAccountCapeId = "";
   private int selectedLocalIndex = -1;
   private int listScrollOffset = 0;

   private String statusText = "Loading profile...";
   private int statusColor = 0xFF9EA1AA;

   private ResourceLocation previewSkinTexture;
   private int previewSkinWidth = 64;
   private int previewSkinHeight = 64;
   private ResourceLocation previewCapeTexture;

   private int panelX;
   private int panelY;
   private int panelWidth;
   private int panelHeight;
   private int previewX;
   private int previewY;
   private int previewWidth;
   private int previewHeight;
   private int rightX;
   private int rightWidth;
   private int listX;
   private int listY;
   private int listWidth;
   private int listHeight;

   public AccountSkinScreen(GuiScreen parentScreen, AccountEntry account) {
      super(parentScreen);
      this.account = account;
      this.disableDefaultBackground();
   }

   @Override
   public void initContent() {
      super.initContent();
      NO_TOGGLE_SCREENS.add(this);

      this.panelWidth = Math.min(this.width - 20, 448);
      this.panelHeight = Math.min(this.height - 20, 254);
      this.panelX = (this.width - this.panelWidth) / 2;
      this.panelY = (this.height - this.panelHeight) / 2;

      this.previewWidth = 108;
      this.previewX = this.panelX + 12;
      this.previewY = this.panelY + 42;
      this.previewHeight = this.panelHeight - 54;

      this.rightX = this.previewX + this.previewWidth + 12;
      this.rightWidth = this.panelX + this.panelWidth - 12 - this.rightX;

      this.listX = this.rightX;
      this.listWidth = this.rightWidth;

      this.rebuildControls();

      if (this.previewSkin == null && !this.isBusy()) {
         this.startLoadAccountAppearance();
      }
      if (this.localSkins.isEmpty()) {
         this.scanLocalSkinsAsync();
      }
      if (this.clientCapes.isEmpty()) {
         this.rebuildClientCapeList();
      }
   }

   private void rebuildControls() {
      this.buttonList.clear();
      if (this.getParentScreen() != null) {
         this.addButton(5, this.height - 26, 20, 20, "<-", b -> this.navigateBack());
      }

      this.flipPreviewButton = this.addButton(
         this.previewX + this.previewWidth - 42,
         this.previewY + 4,
         38,
         16,
         this.previewBackView ? "Front" : "Back",
         b -> this.togglePreviewSide()
      );

      int tabGap = 4;
      int tabW = (this.rightWidth - tabGap * 3) / 4;
      int tab4W = this.rightWidth - (tabW + tabGap) * 3;
      this.tabSkinButton = this.addButton(this.rightX, this.previewY, tabW, 18, "Skin", b -> this.switchTab(Tab.SKIN));
      this.tabLocalButton = this.addButton(this.rightX + (tabW + tabGap), this.previewY, tabW, 18, "Local", b -> this.switchTab(Tab.LOCAL));
      this.tabAccountCapesButton = this.addButton(this.rightX + (tabW + tabGap) * 2, this.previewY, tabW, 18, "Capes", b -> this.switchTab(Tab.ACCOUNT_CAPES));
      this.tabClientCapesButton = this.addButton(this.rightX + (tabW + tabGap) * 3, this.previewY, tab4W, 18, "Client", b -> this.switchTab(Tab.CLIENT_CAPES));

      int actionY = this.panelY + this.panelHeight - 30;
      int backW = 64;
      int actionW = Math.max(96, this.rightWidth - backW - 6);
      this.backButton = this.addButton(this.rightX, actionY, backW, 20, "Back", b -> this.navigateBack());

      String existingInput = this.sourceField != null ? this.sourceField.getText() : "";
      boolean wasFocused = this.sourceField != null && this.sourceField.isFocused();

      this.loadButton = null;
      this.browseButton = null;
      this.variantButton = null;
      this.primaryActionButton = null;
      this.secondaryActionButton = null;
      this.clientSourceToggleButton = null;
      this.clientDisableButton = null;
      this.sourceField = null;

      if (this.activeTab == Tab.SKIN) {
         int fieldTop = this.previewY + 34;
         int loadW = 46;
         int fieldW = Math.max(80, this.rightWidth - loadW - 4);
         this.sourceField = new GuiTextField(900, this.mc.fontRendererObj, this.rightX, fieldTop, fieldW, 20);
         this.sourceField.setMaxStringLength(1337);
         this.sourceField.setText(existingInput);
         this.sourceField.setFocused(wasFocused);

         this.loadButton = this.addButton(this.rightX + fieldW + 4, fieldTop, loadW, 20, "Load", b -> this.onLoadClicked());
         this.browseButton = this.addButton(this.rightX, fieldTop + 26, this.rightWidth, 20, "Choose .png file...", b -> this.onBrowseClicked());
         this.variantButton = this.addButton(this.rightX, fieldTop + 52, this.rightWidth, 20, this.getVariantLabel(), b -> this.onToggleVariant());
         this.primaryActionButton = this.addButton(this.rightX + backW + 6, actionY, actionW, 20, "Upload Skin", b -> this.onUploadClicked());
      } else if (this.activeTab == Tab.LOCAL) {
         int topBarY = this.previewY + 24;
         int refreshW = 64;
         int modelW = this.rightWidth - refreshW - 4;
         this.variantButton = this.addButton(this.rightX, topBarY, modelW, 18, this.getVariantLabel(), b -> this.onToggleVariant());
         this.secondaryActionButton = this.addButton(this.rightX + modelW + 4, topBarY, refreshW, 18, "Refresh", b -> this.scanLocalSkinsAsync());
         this.listY = topBarY + 22;
         this.listHeight = Math.max(48, actionY - this.listY - 22);
         this.primaryActionButton = this.addButton(this.rightX + backW + 6, actionY, actionW, 20, "Upload Skin", b -> this.onUploadClicked());
      } else if (this.activeTab == Tab.ACCOUNT_CAPES) {
         int topBarY = this.previewY + 24;
         int refreshW = 64;
         int switchW = this.rightWidth - refreshW - 4;
         this.secondaryActionButton = this.addButton(this.rightX, topBarY, switchW, 18, "Open Client Capes ->", b -> this.switchTab(Tab.CLIENT_CAPES));
         this.loadButton = this.addButton(this.rightX + switchW + 4, topBarY, refreshW, 18, "Refresh", b -> this.startLoadAccountAppearance());
         this.listY = topBarY + 22;
         this.listHeight = Math.max(48, actionY - this.listY - 22);
         this.primaryActionButton = this.addButton(this.rightX + backW + 6, actionY, actionW, 20, "Apply Account Cape", b -> this.onApplyAccountCapeClicked());
      } else {
         int topBarY = this.previewY + 24;
         int disableW = 76;
         int srcW = this.rightWidth - disableW - 4;
         this.clientSourceToggleButton = this.addButton(
            this.rightX,
            topBarY,
            srcW,
            18,
            this.getClientCapeSourceLabel(),
            b -> this.onToggleClientCapeSource()
         );
         this.clientDisableButton = this.addButton(
            this.rightX + srcW + 4,
            topBarY,
            disableW,
            18,
            "Disable",
            b -> this.onDisableClientCapeClicked()
         );
         this.listY = topBarY + 22;
         this.listHeight = Math.max(48, actionY - this.listY - 22);
         this.primaryActionButton = this.addButton(this.rightX + backW + 6, actionY, actionW, 20, "Open ClickGUI Hint", b -> {});
         this.primaryActionButton.visible = false;
      }

      this.clampListScroll();
      this.updateButtonStates();
   }

   private void switchTab(Tab tab) {
      if (this.activeTab == tab) {
         return;
      }
      this.activeTab = tab;
      this.listScrollOffset = 0;
      if (tab == Tab.ACCOUNT_CAPES || tab == Tab.CLIENT_CAPES) {
         this.previewBackView = true;
         if (tab == Tab.CLIENT_CAPES) {
            this.rebuildClientCapeList();
            this.syncPreviewToActiveClientCape();
         } else {
            this.syncPreviewToSelectedAccountCape();
         }
      } else {
         this.previewBackView = false;
      }
      this.rebuildControls();
   }

   private void togglePreviewSide() {
      this.previewBackView = !this.previewBackView;
      if (this.flipPreviewButton != null) {
         this.flipPreviewButton.displayString = this.previewBackView ? "Front" : "Back";
      }
   }

   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      this.releaseAllOwnedTextures();
   }

   @Override
   public void updateScreen() {
      super.updateScreen();
      if (this.sourceField != null) {
         this.sourceField.updateCursorCounter();
      }
      this.applyPendingTextures();
      this.updateButtonStates();
   }

   @Override
   public void handleMouseInput() throws IOException {
      super.handleMouseInput();
      int wheel = Mouse.getEventDWheel();
      if (wheel != 0 && this.hasListTab()) {
         ScaledResolution sr = new ScaledResolution(this.mc);
         int mouseX = Mouse.getEventX() * sr.getScaledWidth() / this.mc.displayWidth;
         int mouseY = sr.getScaledHeight() - Mouse.getEventY() * sr.getScaledHeight() / this.mc.displayHeight - 1;
         if (mouseX >= this.listX && mouseX <= this.listX + this.listWidth && mouseY >= this.listY && mouseY <= this.listY + this.listHeight) {
            this.listScrollOffset -= Integer.signum(wheel) * 28;
            this.clampListScroll();
         }
      }
   }

   @Override
   public void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
      super.mouseClicked(mouseX, mouseY, mouseButton);
      if (this.sourceField != null) {
         this.sourceField.mouseClicked(mouseX, mouseY, mouseButton);
      }
      if (mouseButton == 0 && this.hasListTab()) {
         if (mouseX >= this.listX && mouseX <= this.listX + this.listWidth && mouseY >= this.listY && mouseY <= this.listY + this.listHeight) {
            int clickedIndex = (mouseY - this.listY + this.listScrollOffset) / LIST_ROW_HEIGHT;
            this.handleListRowClick(clickedIndex);
         }
      }
   }

   @Override
   public void keyTyped(char typedChar, int keyCode) throws IOException {
      if (keyCode == 1) {
         this.navigateBack();
         return;
      }
      if (this.sourceField != null && this.sourceField.isFocused() && (keyCode == 28 || keyCode == 156)) {
         this.onLoadClicked();
         return;
      }
      super.keyTyped(typedChar, keyCode);
      if (this.sourceField != null) {
         this.sourceField.textboxKeyTyped(typedChar, keyCode);
      }
   }

   @Override
   public void drawScreen(int mouseX, int mouseY, float partialTicks) {
      this.drawDefaultBackground();
      BlurShadowManager.flushRenderQueues(new ScaledResolution(this.mc), true);

      this.applyPendingTextures();
      this.updateButtonStates();

      boolean modern = UiTheme.isModern();
      boolean backdrop = modern && ModernUi.captureBackdrop(this.mc);
      ScaledResolution sr = new ScaledResolution(this.mc);

      if (modern) {
         ModernUi.panel(this.panelX, this.panelY, this.panelX + this.panelWidth, this.panelY + this.panelHeight, 10, backdrop);
         ModernUi.outlined(this.previewX, this.previewY, this.previewX + this.previewWidth, this.previewY + this.previewHeight, 8, ModernUi.SURFACE, ModernUi.BORDER);
      } else {
         RenderUtil.drawRect(this.panelX, this.panelY, this.panelX + this.panelWidth, this.panelY + this.panelHeight, new Color(16, 16, 20, 225).getRGB());
         RenderUtil.drawRectOutline(this.panelX, this.panelY, this.panelX + this.panelWidth, this.panelY + this.panelHeight, 1.0F, new Color(255, 255, 255, 38).getRGB());
         RenderUtil.drawRect(this.previewX, this.previewY, this.previewX + this.previewWidth, this.previewY + this.previewHeight, new Color(0, 0, 0, 120).getRGB());
      }

      this.drawHeader(modern, sr.getScaleFactor());
      this.drawActiveTabHighlight(modern);
      this.drawPreviewBox(modern, sr.getScaleFactor());
      this.drawTabBody(mouseX, mouseY, modern, sr.getScaleFactor());
      this.drawStatusLine(modern, sr.getScaleFactor());

      if (this.sourceField != null) {
         this.sourceField.drawTextBox();
         if (this.sourceField.getText().isEmpty() && !this.sourceField.isFocused()) {
            this.fontRendererObj.drawStringWithShadow("Name, .png path or URL", this.sourceField.xPosition + 4, this.sourceField.yPosition + 6, 0xFF7B7F8B);
         }
      }

      super.drawScreen(mouseX, mouseY, partialTicks);
   }

   private void drawHeader(boolean modern, int scale) {
      int avatarSize = 22;
      int textX = this.panelX + 14;
      ResourceLocation avatar = (ResourceLocation)MinotarAvatarCache.avatarCache.get(this.account.getUsername());
      if (avatar != null) {
         GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
         this.mc.getTextureManager().bindTexture(avatar);
         GlStateManager.enableBlend();
         Gui.drawModalRectWithCustomSizedTexture(this.panelX + 12, this.panelY + 10, 0.0F, 0.0F, avatarSize, avatarSize, (float)avatarSize, (float)avatarSize);
         textX = this.panelX + 12 + avatarSize + 8;
      }

      String title = "Skin & Cape";
      String subtitle = this.account.getUsername() + " · " + this.account.getLoginType().getDisplayName();
      if (modern) {
         ModernFont titleFont = ModernFont.bold(13, scale);
         ModernFont subFont = ModernFont.regular(9.5F, scale);
         titleFont.draw(title, textX, this.panelY + 9, ModernUi.TEXT);
         subFont.draw(subFont.fit(subtitle, this.panelX + this.panelWidth - textX - 12), textX, this.panelY + 24, ModernUi.MUTED);
         RenderUtil.drawRect(this.panelX + 12, this.panelY + 37, this.panelX + this.panelWidth - 12, this.panelY + 38, ModernUi.DIVIDER);
      } else {
         this.fontRendererObj.drawStringWithShadow(title, textX, this.panelY + 11, 0xFFFFFF);
         String fitSub = this.fontRendererObj.trimStringToWidth(subtitle, Math.max(40, this.panelX + this.panelWidth - textX - 12));
         this.fontRendererObj.drawStringWithShadow(fitSub, textX, this.panelY + 23, 0xAAAAAA);
         RenderUtil.drawRect(this.panelX + 12, this.panelY + 37, this.panelX + this.panelWidth - 12, this.panelY + 38, 0x28FFFFFF);
      }
   }

   private void drawActiveTabHighlight(boolean modern) {
      GuiButton activeBtn = this.tabSkinButton;
      if (this.activeTab == Tab.LOCAL) {
         activeBtn = this.tabLocalButton;
      } else if (this.activeTab == Tab.ACCOUNT_CAPES) {
         activeBtn = this.tabAccountCapesButton;
      } else if (this.activeTab == Tab.CLIENT_CAPES) {
         activeBtn = this.tabClientCapesButton;
      }
      if (activeBtn == null) {
         return;
      }
      int barColor = modern ? ModernUi.ACCENT : 0xFF5B8CFF;
      RenderUtil.drawRect(activeBtn.xPosition + 2, activeBtn.yPosition + activeBtn.height - 2, activeBtn.xPosition + activeBtn.width - 2, activeBtn.yPosition + activeBtn.height, barColor);
   }

   private void drawPreviewBox(boolean modern, int scale) {
      if (this.previewSkinTexture != null) {
         int bodyScale = this.previewHeight >= 156 ? 3 : 2;
         int drawHeight = 32 * bodyScale;
         int centerX = this.previewX + this.previewWidth / 2;
         int topY = this.previewY + 22 + Math.max(2, (this.previewHeight - 40 - drawHeight) / 2);
         boolean slim = "slim".equals(this.selectedVariant);
         this.drawSkinFigure(centerX, topY, bodyScale, slim, this.previewBackView);
      } else {
         String placeholder = this.isBusy() ? "Loading..." : "No preview";
         if (modern) {
            ModernFont font = ModernFont.regular(9.5F, scale);
            font.drawCentered(placeholder, this.previewX + this.previewWidth / 2.0F, this.previewY + this.previewHeight / 2.0F, ModernUi.FAINT);
         } else {
            this.drawCenteredString(placeholder, this.previewX + this.previewWidth / 2.0F, this.previewY + this.previewHeight / 2.0F - 4, 0x808080);
         }
      }

      String caption = this.previewBackView && this.previewCapeLabel != null && !this.previewCapeLabel.isEmpty()
         ? this.previewCapeLabel
         : (this.previewSkin != null && this.previewSkin.label != null ? this.previewSkin.label : "");
      if (!caption.isEmpty()) {
         int captionY = this.previewY + this.previewHeight - 14;
         if (modern) {
            ModernFont font = ModernFont.regular(8.5F, scale);
            font.drawCentered(font.fit(caption, this.previewWidth - 10), this.previewX + this.previewWidth / 2.0F, captionY + 3, ModernUi.MUTED);
         } else {
            this.drawCenteredString(this.fontRendererObj.trimStringToWidth(caption, this.previewWidth - 8), this.previewX + this.previewWidth / 2.0F, captionY, 0xB0B0B0);
         }
      }
   }

   private void drawSkinFigure(int centerX, int topY, int s, boolean slim, boolean backView) {
      this.mc.getTextureManager().bindTexture(this.previewSkinTexture);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

      float tw = (float)this.previewSkinWidth;
      float th = (float)this.previewSkinHeight;
      boolean hasOverlays = this.previewSkinHeight >= 64;
      int armW = slim ? 3 : 4;
      int torsoX = centerX - 4 * s;
      int torsoY = topY + 8 * s;
      int legsY = torsoY + 12 * s;
      int leftSideX = torsoX - armW * s;
      int rightSideX = torsoX + 8 * s;

      if (!backView) {
         Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 8.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 40.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);

         Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 20.0F, 20.0F, 8, 12, 8 * s, 12 * s, tw, th);
         if (hasOverlays) {
            Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 20.0F, 36.0F, 8, 12, 8 * s, 12 * s, tw, th);
         }

         Gui.drawScaledCustomSizeModalRect(leftSideX, torsoY, 44.0F, 20.0F, armW, 12, armW * s, 12 * s, tw, th);
         if (hasOverlays) {
            Gui.drawScaledCustomSizeModalRect(leftSideX, torsoY, 44.0F, 36.0F, armW, 12, armW * s, 12 * s, tw, th);
            Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, 36.0F, 52.0F, armW, 12, armW * s, 12 * s, tw, th);
            Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, 52.0F, 52.0F, armW, 12, armW * s, 12 * s, tw, th);
         } else {
            Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, 44.0F, 20.0F, armW, 12, armW * s, 12 * s, tw, th);
         }

         Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 4.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
         if (hasOverlays) {
            Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 4.0F, 36.0F, 4, 12, 4 * s, 12 * s, tw, th);
            Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 20.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
            Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 4.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
         } else {
            Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 4.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
         }
         return;
      }

      // Back view
      Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 24.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);
      Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 56.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);

      Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 32.0F, 20.0F, 8, 12, 8 * s, 12 * s, tw, th);
      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 32.0F, 36.0F, 8, 12, 8 * s, 12 * s, tw, th);
      }

      int rightArmBackU = 48 + armW;
      int leftArmBackU = 40 + armW;
      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(leftSideX, torsoY, (float)leftArmBackU, 52.0F, armW, 12, armW * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(leftSideX, torsoY, (float)(leftArmBackU + 16), 52.0F, armW, 12, armW * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, (float)rightArmBackU, 20.0F, armW, 12, armW * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, (float)rightArmBackU, 36.0F, armW, 12, armW * s, 12 * s, tw, th);
      } else {
         Gui.drawScaledCustomSizeModalRect(leftSideX, torsoY, 52.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(rightSideX, torsoY, 52.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
      }

      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 28.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 12.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 12.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 12.0F, 36.0F, 4, 12, 4 * s, 12 * s, tw, th);
      } else {
         Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 12.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 12.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
      }

      if (this.previewCapeTexture != null) {
         this.mc.getTextureManager().bindTexture(this.previewCapeTexture);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
         GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
         GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
         Gui.drawModalRectWithCustomSizedTexture(centerX - 5 * s, torsoY, 0.0F, 0.0F, 10 * s, 16 * s, (float)(10 * s), (float)(16 * s));
      }
   }

   private void drawTabBody(int mouseX, int mouseY, boolean modern, int scale) {
      if (this.activeTab == Tab.SKIN) {
         if (modern) {
            ModernFont labelFont = ModernFont.regular(9.5F, scale);
            labelFont.draw("Skin source (player name, file or URL)", this.rightX, this.previewY + 23, ModernUi.MUTED);
         } else {
            this.fontRendererObj.drawStringWithShadow("Skin source (player name, file or URL)", this.rightX, this.previewY + 23, 0xCCCCCC);
         }
         return;
      }

      if (modern) {
         ModernUi.outlined(this.listX, this.listY, this.listX + this.listWidth, this.listY + this.listHeight, 7, ModernUi.SURFACE, ModernUi.BORDER);
      } else {
         RenderUtil.drawRect(this.listX, this.listY, this.listX + this.listWidth, this.listY + this.listHeight, new Color(0, 0, 0, 120).getRGB());
      }

      int totalRows = this.getListItemCount();
      if (totalRows == 0) {
         String emptyMsg = this.activeTab == Tab.LOCAL
            ? "No 64x64 / 64x32 .png skins found in Downloads or customskins"
            : (this.activeTab == Tab.ACCOUNT_CAPES ? "No Mojang capes owned on this account" : "No client capes available");
         List<String> wrapped = this.fontRendererObj.listFormattedStringToWidth(emptyMsg, Math.max(40, this.listWidth - 16));
         for (int i = 0; i < wrapped.size(); i++) {
            this.drawCenteredString(wrapped.get(i), this.listX + this.listWidth / 2.0F, this.listY + this.listHeight / 2.0F - wrapped.size() * 5 + i * 10, 0x8C909C);
         }
         return;
      }

      AugustusGuiScreen.enableScissor(this.listX + 2, this.listY + 2, this.listX + this.listWidth - 2, this.listY + this.listHeight - 2);
      try {
         for (int i = 0; i < totalRows; i++) {
            int rowY = this.listY + 2 + i * LIST_ROW_HEIGHT - this.listScrollOffset;
            if (rowY + LIST_ROW_HEIGHT < this.listY || rowY > this.listY + this.listHeight) {
               continue;
            }
            boolean hovered = mouseX >= this.listX + 2 && mouseX <= this.listX + this.listWidth - 6 && mouseY >= Math.max(this.listY, rowY) && mouseY < Math.min(this.listY + this.listHeight, rowY + LIST_ROW_HEIGHT - 2);
            this.drawListRow(i, this.listX + 4, rowY, this.listWidth - 12, LIST_ROW_HEIGHT - 2, hovered, modern, scale);
         }
      } finally {
         AugustusGuiScreen.disableScissor();
      }

      int contentHeight = totalRows * LIST_ROW_HEIGHT;
      if (contentHeight > this.listHeight) {
         int trackX = this.listX + this.listWidth - 5;
         int thumbH = Math.max(14, (this.listHeight * this.listHeight) / contentHeight);
         int maxScroll = Math.max(1, contentHeight - this.listHeight + 4);
         int thumbY = this.listY + 2 + ((this.listHeight - 4 - thumbH) * this.listScrollOffset) / maxScroll;
         RenderUtil.drawRect(trackX, this.listY + 2, trackX + 3, this.listY + this.listHeight - 2, 0x22FFFFFF);
         RenderUtil.drawRect(trackX, thumbY, trackX + 3, thumbY + thumbH, modern ? ModernUi.ACCENT : 0xAAFFFFFF);
      }
   }

   private void drawListRow(int index, int x, int y, int w, int h, boolean hovered, boolean modern, int scale) {
      boolean selected = false;
      String primary = "";
      String secondary = "";
      ResourceLocation icon = null;
      boolean isCapeIcon = false;

      if (this.activeTab == Tab.LOCAL) {
         LocalSkinItem item = this.localSkins.get(index);
         selected = index == this.selectedLocalIndex;
         primary = item.file.getName();
         secondary = item.sourceTag;
         icon = item.headTexture;
      } else if (this.activeTab == Tab.ACCOUNT_CAPES) {
         if (index == 0) {
            selected = this.selectedAccountCapeId == null || this.selectedAccountCapeId.isEmpty();
            primary = "No Cape (Hidden)";
            secondary = (this.activeAccountCapeId == null || this.activeAccountCapeId.isEmpty()) ? "Currently active" : "Remove cape";
         } else {
            MinecraftSkinUploader.CapeInfo cape = this.accountCapes.get(index - 1);
            selected = cape.id.equals(this.selectedAccountCapeId);
            primary = cape.alias;
            secondary = cape.id.equals(this.activeAccountCapeId) ? "Active on account" : "Owned Mojang cape";
            icon = this.accountCapeTextures.get(cape.id);
            isCapeIcon = true;
         }
      } else {
         ClientCapeItem item = this.clientCapes.get(index);
         CustomCape customCape = ClientManagers.moduleManager.customCape;
         boolean isCurrentSelected = customCape != null
            && customCape.isToggled()
            && (item.mojang ? "Mojang".equals(customCape.type.getSelectedValue()) && item.name.equals(customCape.mojangCapes.getSelectedValue())
                            : "LabyMod".equals(customCape.type.getSelectedValue()) && item.name.equals(customCape.labyModCapes.getSelectedValue()));
         selected = isCurrentSelected;
         primary = item.name;
         secondary = item.mojang ? "Client Mojang Cape" : "Client Custom Cape";
         icon = item.previewTexture;
         isCapeIcon = true;
      }

      int bg = selected
         ? (modern ? ModernUi.SELECTED : new Color(65, 115, 225, 140).getRGB())
         : (hovered ? (modern ? ModernUi.SURFACE_HOVER : new Color(255, 255, 255, 32).getRGB()) : new Color(255, 255, 255, 12).getRGB());
      if (modern) {
         ModernUi.control(x, y, x + w, y + h, 5, bg);
      } else {
         RenderUtil.drawRect(x, y, x + w, y + h, bg);
      }

      int textX = x + 6;
      if (icon != null) {
         GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
         this.mc.getTextureManager().bindTexture(icon);
         GlStateManager.enableBlend();
         if (isCapeIcon) {
            int iconH = h - 4;
            int iconW = Math.max(8, (iconH * 10) / 16);
            Gui.drawModalRectWithCustomSizedTexture(x + 6, y + 2, 0.0F, 0.0F, iconW, iconH, (float)iconW, (float)iconH);
            textX = x + 10 + iconW;
         } else {
            int iconSize = h - 4;
            Gui.drawModalRectWithCustomSizedTexture(x + 4, y + 2, 0.0F, 0.0F, iconSize, iconSize, (float)iconSize, (float)iconSize);
            textX = x + 8 + iconSize;
         }
      }

      int maxTextW = Math.max(40, x + w - textX - 6);
      if (modern) {
         ModernFont titleFont = ModernFont.regular(9.5F, scale);
         ModernFont subFont = ModernFont.regular(8.0F, scale);
         String line = titleFont.fit(primary, maxTextW);
         titleFont.draw(line, textX, y + 2, selected ? ModernUi.TEXT : 0xFFE2E5EC);
         if (!secondary.isEmpty()) {
            subFont.draw(subFont.fit(secondary, maxTextW), textX, y + 12, selected ? 0xFFB8D0FF : ModernUi.MUTED);
         }
      } else {
         String fitPrimary = this.fontRendererObj.trimStringToWidth(primary, maxTextW);
         this.fontRendererObj.drawStringWithShadow(fitPrimary, textX, y + 3, selected ? 0xFFFFFF : 0xDDDDDD);
         if (!secondary.isEmpty()) {
            String fitSub = this.fontRendererObj.trimStringToWidth(secondary, maxTextW);
            this.fontRendererObj.drawStringWithShadow(fitSub, textX, y + 13, selected ? 0x99CCFF : 0x8E929B);
         }
      }
   }

   private void drawStatusLine(boolean modern, int scale) {
      int actionY = this.panelY + this.panelHeight - 30;
      int statusTop = this.activeTab == Tab.SKIN ? (this.previewY + 112) : (actionY - 18);
      int statusBottom = actionY - 4;
      if (this.statusText != null && !this.statusText.isEmpty() && statusBottom > statusTop) {
         List<String> wrapped = this.fontRendererObj.listFormattedStringToWidth(this.statusText, Math.max(40, this.rightWidth));
         int maxLines = Math.max(1, (statusBottom - statusTop) / 10);
         for (int i = 0; i < Math.min(wrapped.size(), maxLines); i++) {
            this.fontRendererObj.drawStringWithShadow(wrapped.get(i), this.rightX, statusTop + i * 10, this.statusColor);
         }
      }
   }

   private void handleListRowClick(int index) {
      int count = this.getListItemCount();
      if (index < 0 || index >= count) {
         return;
      }
      if (this.activeTab == Tab.LOCAL) {
         this.selectedLocalIndex = index;
         LocalSkinItem item = this.localSkins.get(index);
         MinecraftSkinUploader.SkinData data = new MinecraftSkinUploader.SkinData(item.pngBytes, item.skinImage, this.selectedVariant, item.file.getName(), null);
         this.applyLoadedSkin(data, item.file.getAbsolutePath(), false);
         if (this.sourceField != null) {
            this.sourceField.setText(item.file.getAbsolutePath());
         }
         this.previewBackView = false;
         if (this.flipPreviewButton != null) {
            this.flipPreviewButton.displayString = "Back";
         }
         this.setStatus("Selected " + item.file.getName() + ". Click Upload Skin to apply.", new Color(120, 220, 150));
      } else if (this.activeTab == Tab.ACCOUNT_CAPES) {
         if (index == 0) {
            this.selectedAccountCapeId = "";
         } else {
            this.selectedAccountCapeId = this.accountCapes.get(index - 1).id;
         }
         this.previewBackView = true;
         if (this.flipPreviewButton != null) {
            this.flipPreviewButton.displayString = "Front";
         }
         this.syncPreviewToSelectedAccountCape();
         String alias = index == 0 ? "No Cape" : this.accountCapes.get(index - 1).alias;
         this.setStatus("Selected account cape: " + alias + ". Click Apply Account Cape.", new Color(170, 200, 245));
      } else {
         ClientCapeItem item = this.clientCapes.get(index);
         CustomCape customCape = ClientManagers.moduleManager.customCape;
         if (customCape != null) {
            customCape.type.setSelectedValue(item.mojang ? "Mojang" : "LabyMod");
            if (item.mojang) {
               customCape.mojangCapes.setSelectedValue(item.name);
            } else {
               customCape.labyModCapes.setSelectedValue(item.name);
            }
            customCape.setToggled(true, false);
            Augustus.getInstance().getConfigManager().saveAllAsync();
            this.previewBackView = true;
            if (this.flipPreviewButton != null) {
               this.flipPreviewButton.displayString = "Front";
            }
            if (item.frontPreview != null) {
               this.pendingPreviewCapeImage = item.frontPreview;
               this.previewCapeLabel = "Client: " + item.name;
            }
            this.setStatus("Client cape set to " + item.name + " (CustomCape enabled).", new Color(100, 225, 130));
            AccountAuthenticator.playSuccessSound();
         }
      }
   }

   private void startLoadAccountAppearance() {
      if (this.isBusy()) {
         return;
      }
      final int gen = ++this.skinLoadGeneration;
      this.setStatus("Loading profile skin & capes...", new Color(180, 185, 195));
      this.activeTask = CompletableFuture.runAsync(() -> {
         try {
            MinecraftSkinUploader.AccountAppearance appearance = AccountAuthenticator.fetchAccountAppearance(this.account);
            Map<String, BufferedImage> capeFronts = new HashMap<>();
            for (MinecraftSkinUploader.CapeInfo cape : appearance.capes) {
               if (cape.url != null && !cape.url.isEmpty()) {
                  try {
                     BufferedImage full = MinecraftSkinUploader.downloadCapeImage(cape.url);
                     BufferedImage front = MinecraftSkinUploader.extractCapeFront(full);
                     if (front != null) {
                        capeFronts.put(cape.id, front);
                     }
                  } catch (IOException ignored) {
                  }
               }
            }

            this.mc.addScheduledTask(() -> {
               if (gen != this.skinLoadGeneration) {
                  return;
               }
               if (appearance.skin != null) {
                  this.applyLoadedSkin(appearance.skin, "", true);
               }
               this.accountCapes.clear();
               this.accountCapes.addAll(appearance.capes);
               this.activeAccountCapeId = appearance.activeCapeId != null ? appearance.activeCapeId : "";
               this.selectedAccountCapeId = this.activeAccountCapeId;
               this.accountCapeTextures.clear();
               for (Map.Entry<String, BufferedImage> entry : capeFronts.entrySet()) {
                  ResourceLocation tex = this.registerOwnedDynamicTexture("augustus/acc_cape/" + entry.getKey() + "_" + System.nanoTime(), entry.getValue());
                  this.accountCapeTextures.put(entry.getKey(), tex);
               }
               if (this.activeTab == Tab.ACCOUNT_CAPES) {
                  this.syncPreviewToSelectedAccountCape();
               }
               String capeMsg = appearance.capes.isEmpty() ? "no Mojang capes owned" : appearance.capes.size() + " Mojang cape(s)";
               this.setStatus("Loaded profile (" + capeMsg + ").", new Color(165, 175, 190));
            });
         } catch (Exception e) {
            this.mc.addScheduledTask(() -> {
               if (gen != this.skinLoadGeneration) {
                  return;
               }
               this.setStatus("Could not load profile (" + e.getMessage() + ").", new Color(235, 195, 100));
            });
         }
      });
   }

   private void scanLocalSkinsAsync() {
      CompletableFuture.runAsync(() -> {
         List<LocalSkinItem> found = new ArrayList<>();
         Set<String> seenPaths = new LinkedHashSet<>();

         List<File> roots = new ArrayList<>();
         roots.add(new File(ClientPaths.CLIENT_DIR, "customskins"));
         roots.add(new File(ClientPaths.CLIENT_DIR, "skinderp"));
         String home = System.getProperty("user.home", "");
         if (!home.isEmpty()) {
            roots.add(new File(home, "Downloads"));
            roots.add(new File(home, "Pictures"));
            roots.add(new File(home, "Bilder"));
         }

         for (File dir : roots) {
            if (!dir.isDirectory()) {
               continue;
            }
            File[] files = dir.listFiles();
            if (files == null) {
               continue;
            }
            Arrays.sort(files, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));
            for (File f : files) {
               if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
                  continue;
               }
               String abs = f.getAbsolutePath();
               if (!seenPaths.add(abs)) {
                  continue;
               }
               try {
                  MinecraftSkinUploader.SkinData data = MinecraftSkinUploader.loadSkinFromFile(f);
                  BufferedImage head = MinecraftSkinUploader.extractSkinHead(data.image);
                  found.add(new LocalSkinItem(f, dir.getName(), data.image, head, data.pngBytes));
                  if (found.size() >= 100) {
                     break;
                  }
               } catch (IOException ignored) {
               }
            }
            if (found.size() >= 100) {
               break;
            }
         }

         this.mc.addScheduledTask(() -> {
            this.localSkins.clear();
            this.localSkins.addAll(found);
            for (LocalSkinItem item : this.localSkins) {
               if (item.headImage != null) {
                  item.headTexture = this.registerOwnedDynamicTexture("augustus/local_head/" + System.nanoTime() + "_" + item.file.getName().hashCode(), item.headImage);
               }
            }
            this.selectedLocalIndex = -1;
            this.clampListScroll();
         });
      });
   }

   private void rebuildClientCapeList() {
      this.clientCapes.clear();
      CustomCape customCape = ClientManagers.moduleManager.customCape;
      if (customCape == null) {
         return;
      }
      if (this.clientCapesShowMojang) {
         for (String name : customCape.mojangCapes.getOptions()) {
            ResourceLocation res = (ResourceLocation)customCape.mojangCapeResources.get(name);
            ClientCapeItem item = new ClientCapeItem(name, true, res, null);
            this.loadClientCapeThumb(item);
            this.clientCapes.add(item);
         }
      } else {
         File customDir = new File(ClientPaths.CLIENT_DIR, "customcapes");
         for (String name : customCape.labyModCapes.getOptions()) {
            File file = new File(customDir, name + ".png");
            ClientCapeItem item = new ClientCapeItem(name, false, null, file);
            this.loadClientCapeThumb(item);
            this.clientCapes.add(item);
         }
      }
      this.clampListScroll();
   }

   private void loadClientCapeThumb(ClientCapeItem item) {
      try {
         BufferedImage raw = null;
         if (item.mojangResource != null) {
            try (InputStream in = this.mc.getResourceManager().getResource(item.mojangResource).getInputStream()) {
               raw = ImageIO.read(in);
            }
         } else if (item.customFile != null && item.customFile.isFile()) {
            raw = ImageIO.read(item.customFile);
         }
         if (raw != null) {
            BufferedImage front = MinecraftSkinUploader.extractCapeFront(raw);
            if (front != null) {
               item.frontPreview = front;
               item.previewTexture = this.registerOwnedDynamicTexture("augustus/client_cape/" + item.name.hashCode() + "_" + System.nanoTime(), front);
            }
         }
      } catch (Exception ignored) {
      }
   }

   private void onToggleClientCapeSource() {
      this.clientCapesShowMojang = !this.clientCapesShowMojang;
      if (this.clientSourceToggleButton != null) {
         this.clientSourceToggleButton.displayString = this.getClientCapeSourceLabel();
      }
      this.listScrollOffset = 0;
      this.rebuildClientCapeList();
   }

   private String getClientCapeSourceLabel() {
      return this.clientCapesShowMojang ? "Pack: Mojang Capes" : "Pack: Custom Capes";
   }

   private void onDisableClientCapeClicked() {
      CustomCape customCape = ClientManagers.moduleManager.customCape;
      if (customCape != null) {
         customCape.setToggled(false, false);
         Augustus.getInstance().getConfigManager().saveAllAsync();
         this.previewCapeTexture = null;
         this.previewCapeLabel = "Client Cape: Off";
         this.setStatus("Disabled client CustomCape.", new Color(220, 200, 120));
      }
   }

   private void onBrowseClicked() {
      if (this.isBusy() || !this.fileDialogOpen.compareAndSet(false, true)) {
         return;
      }
      this.setStatus("Opening file picker...", new Color(220, 200, 120));
      CompletableFuture.runAsync(() -> {
         try {
            File startDir = resolveInitialSkinDirectory();
            File chosen = MinecraftSkinUploader.choosePngFileNative(startDir, "Select Skin PNG (64x64 or 64x32)");
            if (chosen != null) {
               lastSkinDirectory = chosen.getParentFile();
               MinecraftSkinUploader.SkinData data = MinecraftSkinUploader.loadSkinFromFile(chosen);
               this.mc.addScheduledTask(() -> {
                  this.skinLoadGeneration++;
                  if (this.sourceField != null) {
                     this.sourceField.setText(chosen.getAbsolutePath());
                  }
                  this.applyLoadedSkin(data, chosen.getAbsolutePath(), false);
                  this.previewBackView = false;
                  if (this.flipPreviewButton != null) {
                     this.flipPreviewButton.displayString = "Back";
                  }
                  this.setStatus("Loaded " + chosen.getName() + ". Click Upload Skin to apply.", new Color(120, 220, 150));
               });
            } else {
               this.mc.addScheduledTask(() -> this.setStatus("File selection cancelled.", new Color(170, 175, 185)));
            }
         } catch (Exception e) {
            this.mc.addScheduledTask(() -> {
               this.setStatus("Failed to read skin: " + e.getMessage(), new Color(240, 110, 110));
               AccountAuthenticator.playFailureSound();
            });
         } finally {
            this.fileDialogOpen.set(false);
         }
      });
   }

   private static File resolveInitialSkinDirectory() {
      if (lastSkinDirectory != null && lastSkinDirectory.isDirectory()) {
         return lastSkinDirectory;
      }
      File downloads = new File(System.getProperty("user.home"), "Downloads");
      if (downloads.isDirectory()) {
         return downloads;
      }
      File customSkins = new File(ClientPaths.CLIENT_DIR, "customskins");
      if (customSkins.isDirectory()) {
         return customSkins;
      }
      File skinDerp = new File(ClientPaths.CLIENT_DIR, "skinderp");
      if (skinDerp.isDirectory()) {
         return skinDerp;
      }
      return null;
   }

   private void onLoadClicked() {
      if (this.isBusy()) {
         return;
      }
      String input = this.sourceField != null ? this.sourceField.getText().trim() : "";
      if (input.isEmpty()) {
         this.setStatus("Enter a player name, .png path, or URL first.", new Color(240, 110, 110));
         AccountAuthenticator.playFailureSound();
         return;
      }
      this.skinLoadGeneration++;
      this.setStatus("Loading skin...", new Color(235, 195, 100));
      this.activeTask = CompletableFuture.runAsync(() -> {
         try {
            MinecraftSkinUploader.SkinData data = loadSkinFromInput(input, this.selectedVariant);
            this.mc.addScheduledTask(() -> {
               boolean updateVariant = isPlayerLookupInput(input);
               this.applyLoadedSkin(data, input, updateVariant);
               this.setStatus("Loaded \"" + data.label + "\". Click Upload Skin to apply.", new Color(120, 220, 150));
            });
         } catch (Exception e) {
            this.mc.addScheduledTask(() -> {
               this.setStatus("Could not load skin: " + e.getMessage(), new Color(240, 110, 110));
               AccountAuthenticator.playFailureSound();
            });
         }
      });
   }

   private void onUploadClicked() {
      if (this.isBusy()) {
         return;
      }
      String input = this.sourceField != null ? this.sourceField.getText().trim() : "";
      boolean needLoadFromInput = this.activeTab == Tab.SKIN && !input.isEmpty() && !input.equals(this.loadedSourceInput);
      if (!needLoadFromInput && this.previewSkin == null) {
         this.setStatus("Pick a skin first.", new Color(240, 110, 110));
         AccountAuthenticator.playFailureSound();
         return;
      }

      this.skinLoadGeneration++;
      String variantToUpload = this.selectedVariant;
      MinecraftSkinUploader.SkinData existingSkin = this.previewSkin;

      this.setStatus(needLoadFromInput ? "Loading & uploading skin..." : "Uploading skin...", new Color(235, 195, 100));
      this.activeTask = CompletableFuture.runAsync(() -> {
         MinecraftSkinUploader.SkinData skinToUpload = existingSkin;
         String resolvedInput = this.loadedSourceInput;
         String finalVariant = variantToUpload;
         if (needLoadFromInput) {
            try {
               skinToUpload = loadSkinFromInput(input, variantToUpload);
               resolvedInput = input;
               if (!this.variantManuallyChosen && isPlayerLookupInput(input)) {
                  finalVariant = skinToUpload.variant;
               }
            } catch (Exception e) {
               this.mc.addScheduledTask(() -> {
                  this.setStatus("Could not load skin: " + e.getMessage(), new Color(240, 110, 110));
                  AccountAuthenticator.playFailureSound();
               });
               return;
            }
         }

         final MinecraftSkinUploader.SkinData appliedSkin = skinToUpload;
         final String appliedInput = resolvedInput;
         final String appliedVariant = finalVariant;
         MinecraftSkinUploader.UploadResult result = AccountAuthenticator.changeAccountSkin(
            this.account,
            appliedSkin.pngBytes,
            appliedVariant,
            appliedSkin.label
         );

         this.mc.addScheduledTask(() -> {
            this.applyLoadedSkin(appliedSkin, appliedInput, false);
            this.selectedVariant = MinecraftSkinUploader.normalizeVariant(appliedVariant);
            if (this.variantButton != null) {
               this.variantButton.displayString = this.getVariantLabel();
            }
            if (result.success) {
               String msg = "Skin updated for " + this.account.getUsername() + "!";
               this.setStatus(msg, new Color(100, 225, 130));
               if (AccountManagerScreen.instance != null) {
                  AccountManagerScreen.instance.setStatus(msg, Color.GREEN);
               }
               AccountAuthenticator.playSuccessSound();
            } else {
               this.setStatus(result.message, new Color(240, 110, 110));
               AccountAuthenticator.playFailureSound();
            }
         });
      });
   }

   private void onApplyAccountCapeClicked() {
      if (this.isBusy()) {
         return;
      }
      if (this.accountCapes.isEmpty()) {
         this.setStatus("This account has no Mojang capes. Try the Client tab!", new Color(235, 195, 100));
         AccountAuthenticator.playFailureSound();
         return;
      }
      final String targetCapeId = this.selectedAccountCapeId != null ? this.selectedAccountCapeId : "";
      this.setStatus(targetCapeId.isEmpty() ? "Removing account cape..." : "Updating account cape...", new Color(235, 195, 100));
      this.activeTask = CompletableFuture.runAsync(() -> {
         MinecraftSkinUploader.UploadResult result = AccountAuthenticator.changeAccountCape(this.account, targetCapeId);
         this.mc.addScheduledTask(() -> {
            if (result.success) {
               this.activeAccountCapeId = targetCapeId;
               String msg = targetCapeId.isEmpty()
                  ? "Cape removed for " + this.account.getUsername() + "!"
                  : "Account cape updated for " + this.account.getUsername() + "!";
               this.setStatus(msg, new Color(100, 225, 130));
               if (AccountManagerScreen.instance != null) {
                  AccountManagerScreen.instance.setStatus(msg, Color.GREEN);
               }
               AccountAuthenticator.playSuccessSound();
            } else {
               this.setStatus(result.message, new Color(240, 110, 110));
               AccountAuthenticator.playFailureSound();
            }
         });
      });
   }

   private void syncPreviewToSelectedAccountCape() {
      if (this.selectedAccountCapeId == null || this.selectedAccountCapeId.isEmpty()) {
         this.previewCapeTexture = null;
         this.previewCapeLabel = "Account: No Cape";
         return;
      }
      this.previewCapeTexture = this.accountCapeTextures.get(this.selectedAccountCapeId);
      String alias = "Account Cape";
      for (MinecraftSkinUploader.CapeInfo c : this.accountCapes) {
         if (c.id.equals(this.selectedAccountCapeId)) {
            alias = c.alias;
            break;
         }
      }
      this.previewCapeLabel = "Cape: " + alias;
   }

   private void syncPreviewToActiveClientCape() {
      CustomCape customCape = ClientManagers.moduleManager.customCape;
      if (customCape == null || !customCape.isToggled()) {
         this.previewCapeTexture = null;
         this.previewCapeLabel = "Client Cape: Off";
         return;
      }
      boolean isMojang = "Mojang".equals(customCape.type.getSelectedValue());
      String name = isMojang ? customCape.mojangCapes.getSelectedValue() : customCape.labyModCapes.getSelectedValue();
      for (ClientCapeItem item : this.clientCapes) {
         if (item.mojang == isMojang && item.name.equals(name)) {
            this.previewCapeTexture = item.previewTexture;
            this.previewCapeLabel = "Client: " + item.name;
            return;
         }
      }
   }

   private static boolean isPlayerLookupInput(String input) {
      String lower = input.toLowerCase(Locale.ROOT);
      return !lower.startsWith("http://")
         && !lower.startsWith("https://")
         && !lower.endsWith(".png")
         && !input.contains("/")
         && !input.contains("\\");
   }

   private static MinecraftSkinUploader.SkinData loadSkinFromInput(String input, String currentVariant) throws IOException {
      String trimmed = input.trim();
      if (trimmed.startsWith("~/")) {
         trimmed = System.getProperty("user.home") + trimmed.substring(1);
      }
      if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
         return MinecraftSkinUploader.loadSkinFromUrl(trimmed, currentVariant, "Skin URL");
      }
      File candidate = new File(trimmed);
      if (candidate.exists() || trimmed.toLowerCase(Locale.ROOT).endsWith(".png") || trimmed.contains("/") || trimmed.contains("\\")) {
         return MinecraftSkinUploader.loadSkinFromFile(candidate);
      }
      return MinecraftSkinUploader.loadSkinFromUsername(trimmed);
   }

   private void onToggleVariant() {
      this.variantManuallyChosen = true;
      this.selectedVariant = "slim".equals(this.selectedVariant) ? "classic" : "slim";
      if (this.variantButton != null) {
         this.variantButton.displayString = this.getVariantLabel();
      }
   }

   private String getVariantLabel() {
      return "slim".equals(this.selectedVariant) ? "Model: Slim (Alex)" : "Model: Classic (Steve)";
   }

   private void applyLoadedSkin(MinecraftSkinUploader.SkinData skin, String sourceInput, boolean updateVariant) {
      this.previewSkin = skin;
      this.loadedSourceInput = sourceInput != null ? sourceInput : "";
      if (updateVariant && !this.variantManuallyChosen && skin != null) {
         this.selectedVariant = MinecraftSkinUploader.normalizeVariant(skin.variant);
         if (this.variantButton != null) {
            this.variantButton.displayString = this.getVariantLabel();
         }
      }
      if (skin != null && skin.image != null) {
         this.pendingPreviewSkinImage = skin.image;
      }
   }

   private void applyPendingTextures() {
      if (this.pendingPreviewSkinImage != null) {
         BufferedImage img = this.pendingPreviewSkinImage;
         this.pendingPreviewSkinImage = null;
         this.previewSkinWidth = img.getWidth();
         this.previewSkinHeight = img.getHeight();
         this.previewSkinTexture = this.registerOwnedDynamicTexture("augustus/skin_preview/" + System.nanoTime(), img);
      }
      if (this.pendingPreviewCapeImage != null) {
         BufferedImage img = this.pendingPreviewCapeImage;
         this.pendingPreviewCapeImage = null;
         this.previewCapeTexture = this.registerOwnedDynamicTexture("augustus/cape_preview/" + System.nanoTime(), img);
      }
   }

   private ResourceLocation registerOwnedDynamicTexture(String name, BufferedImage img) {
      ResourceLocation loc = new ResourceLocation(name);
      this.mc.getTextureManager().loadTexture(loc, new DynamicTexture(img));
      this.ownedDynamicTextures.add(loc);
      return loc;
   }

   private void releaseAllOwnedTextures() {
      if (this.mc != null) {
         for (ResourceLocation loc : this.ownedDynamicTextures) {
            this.mc.getTextureManager().deleteTexture(loc);
         }
      }
      this.ownedDynamicTextures.clear();
      this.accountCapeTextures.clear();
      this.previewSkinTexture = null;
      this.previewCapeTexture = null;
   }

   private boolean hasListTab() {
      return this.activeTab == Tab.LOCAL || this.activeTab == Tab.ACCOUNT_CAPES || this.activeTab == Tab.CLIENT_CAPES;
   }

   private int getListItemCount() {
      if (this.activeTab == Tab.LOCAL) {
         return this.localSkins.size();
      }
      if (this.activeTab == Tab.ACCOUNT_CAPES) {
         return 1 + this.accountCapes.size();
      }
      if (this.activeTab == Tab.CLIENT_CAPES) {
         return this.clientCapes.size();
      }
      return 0;
   }

   private void clampListScroll() {
      int totalHeight = this.getListItemCount() * LIST_ROW_HEIGHT + 4;
      int maxScroll = Math.max(0, totalHeight - this.listHeight);
      if (this.listScrollOffset < 0) {
         this.listScrollOffset = 0;
      } else if (this.listScrollOffset > maxScroll) {
         this.listScrollOffset = maxScroll;
      }
   }

   private boolean isBusy() {
      return (this.activeTask != null && !this.activeTask.isDone()) || this.fileDialogOpen.get();
   }

   private void updateButtonStates() {
      boolean busy = this.isBusy();
      if (this.loadButton != null) {
         this.loadButton.enabled = !busy;
      }
      if (this.browseButton != null) {
         this.browseButton.enabled = !busy;
      }
      if (this.variantButton != null) {
         this.variantButton.enabled = !busy;
      }
      if (this.secondaryActionButton != null) {
         this.secondaryActionButton.enabled = !busy;
      }
      if (this.primaryActionButton != null) {
         this.primaryActionButton.enabled = !busy;
      }
      if (this.backButton != null) {
         this.backButton.enabled = true;
      }
   }

   private void setStatus(String text, Color color) {
      this.statusText = text;
      this.statusColor = color != null ? color.getRGB() : 0xFFFFFFFF;
   }
}
