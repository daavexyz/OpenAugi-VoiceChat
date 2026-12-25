package net.augustus.ui.account;

import java.awt.Color;
import java.awt.Component;
import java.awt.HeadlessException;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import net.augustus.modules.fun.skinderp.MinecraftSkinUploader;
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
import org.lwjgl.opengl.GL11;

public class AccountSkinScreen extends AugustusGuiScreen {
   private static File lastSkinDirectory;

   private final AccountEntry account;
   private final AtomicBoolean fileDialogOpen = new AtomicBoolean(false);

   private GuiTextField sourceField;
   private GuiButton loadButton;
   private GuiButton browseButton;
   private GuiButton variantButton;
   private GuiButton uploadButton;
   private GuiButton backButton;

   private CompletableFuture<?> activeTask;
   private int skinLoadGeneration = 0;

   private MinecraftSkinUploader.SkinData previewSkin;
   private BufferedImage pendingPreviewImage;
   private String loadedSourceInput = "";
   private String selectedVariant = "classic";
   private boolean variantManuallyChosen = false;
   private String statusText = "Loading current skin...";
   private int statusColor = 0xFF9EA1AA;

   private ResourceLocation previewTextureLocation;
   private int previewTexWidth = 64;
   private int previewTexHeight = 64;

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

   public AccountSkinScreen(GuiScreen parentScreen, AccountEntry account) {
      super(parentScreen);
      this.account = account;
      this.disableDefaultBackground();
   }

   @Override
   public void initContent() {
      super.initContent();
      NO_TOGGLE_SCREENS.add(this);
      this.panelWidth = Math.min(this.width - 20, 384);
      this.panelHeight = Math.min(this.height - 20, 224);
      this.panelX = (this.width - this.panelWidth) / 2;
      this.panelY = (this.height - this.panelHeight) / 2;

      this.previewWidth = 104;
      this.previewX = this.panelX + 12;
      this.previewY = this.panelY + 42;
      this.previewHeight = this.panelHeight - 54;

      this.rightX = this.previewX + this.previewWidth + 12;
      this.rightWidth = this.panelX + this.panelWidth - 12 - this.rightX;

      String existingInput = this.sourceField != null ? this.sourceField.getText() : "";
      boolean wasFocused = this.sourceField != null && this.sourceField.isFocused();
      int loadBtnWidth = 44;
      int fieldWidth = Math.max(80, this.rightWidth - loadBtnWidth - 4);
      this.sourceField = new GuiTextField(900, this.mc.fontRendererObj, this.rightX, this.previewY + 12, fieldWidth, 20);
      this.sourceField.setMaxStringLength(1337);
      this.sourceField.setText(existingInput);
      this.sourceField.setFocused(wasFocused);

      this.loadButton = this.addButton(this.rightX + fieldWidth + 4, this.previewY + 12, loadBtnWidth, 20, "Load", b -> this.onLoadClicked());
      this.browseButton = this.addButton(this.rightX, this.previewY + 38, this.rightWidth, 20, "Choose .png file...", b -> this.onBrowseClicked());
      this.variantButton = this.addButton(this.rightX, this.previewY + 64, this.rightWidth, 20, this.getVariantLabel(), b -> this.onToggleVariant());

      int actionY = this.panelY + this.panelHeight - 32;
      int cancelWidth = 72;
      int uploadWidth = Math.max(90, this.rightWidth - cancelWidth - 6);
      this.backButton = this.addButton(this.rightX, actionY, cancelWidth, 20, "Back", b -> this.navigateBack());
      this.uploadButton = this.addButton(this.rightX + cancelWidth + 6, actionY, uploadWidth, 20, "Upload Skin", b -> this.onUploadClicked());

      if (this.previewSkin == null && !this.isBusy()) {
         this.startLoadCurrentAccountSkin();
      }
      this.updateButtonStates();
   }

   @Override
   public void onGuiClosed() {
      super.onGuiClosed();
      this.releasePreviewTexture();
   }

   @Override
   public void updateScreen() {
      super.updateScreen();
      if (this.sourceField != null) {
         this.sourceField.updateCursorCounter();
      }
      this.applyPendingPreviewTexture();
      this.updateButtonStates();
   }

   @Override
   public void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
      super.mouseClicked(mouseX, mouseY, mouseButton);
      if (this.sourceField != null) {
         this.sourceField.mouseClicked(mouseX, mouseY, mouseButton);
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

      this.applyPendingPreviewTexture();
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
      this.drawPreviewBox(modern, sr.getScaleFactor());
      this.drawControlsAndStatus(modern, sr.getScaleFactor());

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

      String title = "Change Skin";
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

   private void drawPreviewBox(boolean modern, int scale) {
      if (this.previewTextureLocation != null) {
         int bodyScale = this.previewHeight >= 135 ? 3 : 2;
         int drawHeight = 32 * bodyScale;
         int centerX = this.previewX + this.previewWidth / 2;
         int topY = this.previewY + Math.max(8, (this.previewHeight - 20 - drawHeight) / 2);
         boolean slim = "slim".equals(this.selectedVariant);
         this.drawSkinFigure(centerX, topY, bodyScale, slim);
      } else {
         String placeholder = this.isBusy() ? "Loading..." : "No preview";
         if (modern) {
            ModernFont font = ModernFont.regular(9.5F, scale);
            font.drawCentered(placeholder, this.previewX + this.previewWidth / 2.0F, this.previewY + this.previewHeight / 2.0F - 6, ModernUi.FAINT);
         } else {
            this.drawCenteredString(placeholder, this.previewX + this.previewWidth / 2.0F, this.previewY + this.previewHeight / 2.0F - 4, 0x808080);
         }
      }

      String caption = this.previewSkin != null && this.previewSkin.label != null ? this.previewSkin.label : "";
      if (!caption.isEmpty()) {
         int captionY = this.previewY + this.previewHeight - 14;
         if (modern) {
            ModernFont font = ModernFont.regular(8.5F, scale);
            String fit = font.fit(caption, this.previewWidth - 10);
            font.drawCentered(fit, this.previewX + this.previewWidth / 2.0F, captionY + 3, ModernUi.MUTED);
         } else {
            String fit = this.fontRendererObj.trimStringToWidth(caption, this.previewWidth - 8);
            this.drawCenteredString(fit, this.previewX + this.previewWidth / 2.0F, captionY, 0xB0B0B0);
         }
      }
   }

   private void drawSkinFigure(int centerX, int topY, int s, boolean slim) {
      this.mc.getTextureManager().bindTexture(this.previewTextureLocation);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

      float tw = (float)this.previewTexWidth;
      float th = (float)this.previewTexHeight;
      boolean hasOverlays = this.previewTexHeight >= 64;
      int armW = slim ? 3 : 4;
      int torsoX = centerX - 4 * s;
      int torsoY = topY + 8 * s;
      int legsY = torsoY + 12 * s;
      int rightArmX = torsoX - armW * s;
      int leftArmX = torsoX + 8 * s;

      // Head + Hat
      Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 8.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);
      Gui.drawScaledCustomSizeModalRect(centerX - 4 * s, topY, 40.0F, 8.0F, 8, 8, 8 * s, 8 * s, tw, th);

      // Torso
      Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 20.0F, 20.0F, 8, 12, 8 * s, 12 * s, tw, th);
      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(torsoX, torsoY, 20.0F, 36.0F, 8, 12, 8 * s, 12 * s, tw, th);
      }

      // Arms
      Gui.drawScaledCustomSizeModalRect(rightArmX, torsoY, 44.0F, 20.0F, armW, 12, armW * s, 12 * s, tw, th);
      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(rightArmX, torsoY, 44.0F, 36.0F, armW, 12, armW * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(leftArmX, torsoY, 36.0F, 52.0F, armW, 12, armW * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(leftArmX, torsoY, 52.0F, 52.0F, armW, 12, armW * s, 12 * s, tw, th);
      } else {
         Gui.drawScaledCustomSizeModalRect(leftArmX, torsoY, 44.0F, 20.0F, armW, 12, armW * s, 12 * s, tw, th);
      }

      // Legs
      Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 4.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
      if (hasOverlays) {
         Gui.drawScaledCustomSizeModalRect(torsoX, legsY, 4.0F, 36.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 20.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 4.0F, 52.0F, 4, 12, 4 * s, 12 * s, tw, th);
      } else {
         Gui.drawScaledCustomSizeModalRect(torsoX + 4 * s, legsY, 4.0F, 20.0F, 4, 12, 4 * s, 12 * s, tw, th);
      }
   }

   private void drawControlsAndStatus(boolean modern, int scale) {
      if (modern) {
         ModernFont labelFont = ModernFont.regular(9.5F, scale);
         labelFont.draw("Skin source (player name, file or URL)", this.rightX, this.previewY, ModernUi.MUTED);
      } else {
         this.fontRendererObj.drawStringWithShadow("Skin source (player name, file or URL)", this.rightX, this.previewY + 1, 0xCCCCCC);
      }

      int statusTop = this.previewY + 90;
      int statusBottom = this.panelY + this.panelHeight - 36;
      if (this.statusText != null && !this.statusText.isEmpty() && statusBottom > statusTop + 8) {
         List<String> wrapped = this.fontRendererObj.listFormattedStringToWidth(this.statusText, Math.max(40, this.rightWidth));
         int maxLines = Math.max(1, (statusBottom - statusTop) / 10);
         for (int i = 0; i < Math.min(wrapped.size(), maxLines); i++) {
            this.fontRendererObj.drawStringWithShadow(wrapped.get(i), this.rightX, statusTop + i * 10, this.statusColor);
         }
      }
   }

   private void startLoadCurrentAccountSkin() {
      final int gen = ++this.skinLoadGeneration;
      this.setStatus("Loading current skin...", new Color(180, 185, 195));
      this.activeTask = CompletableFuture.runAsync(() -> {
         try {
            MinecraftSkinUploader.SkinData data = AccountAuthenticator.fetchAccountSkin(this.account);
            this.mc.addScheduledTask(() -> {
               if (gen != this.skinLoadGeneration) {
                  return;
               }
               this.applyLoadedSkin(data, "", true);
               this.setStatus("Ready. Pick a .png file or enter a player name.", new Color(165, 175, 190));
            });
         } catch (Exception e) {
            this.mc.addScheduledTask(() -> {
               if (gen != this.skinLoadGeneration) {
                  return;
               }
               this.setStatus("Could not load current skin (" + e.getMessage() + "). Pick a new skin.", new Color(235, 195, 100));
            });
         }
      });
   }

   private void onBrowseClicked() {
      if (this.isBusy() || !this.fileDialogOpen.compareAndSet(false, true)) {
         return;
      }
      this.setStatus("Waiting for file selection...", new Color(220, 200, 120));
      CompletableFuture.runAsync(() -> {
         try {
            JFileChooser chooser = new JFileChooser() {
               @Override
               protected JDialog createDialog(Component parent) throws HeadlessException {
                  JDialog dialog = super.createDialog(parent);
                  dialog.setAlwaysOnTop(true);
                  return dialog;
               }
            };
            chooser.setDialogTitle("Select Skin PNG (64x64 or 64x32)");
            chooser.setFileFilter(new FileNameExtensionFilter("PNG Skin Files (*.png)", "png"));
            File startDir = resolveInitialSkinDirectory();
            if (startDir != null) {
               chooser.setCurrentDirectory(startDir);
            }
            int choice = chooser.showOpenDialog(null);
            if (choice == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
               File chosen = chooser.getSelectedFile();
               lastSkinDirectory = chosen.getParentFile();
               MinecraftSkinUploader.SkinData data = MinecraftSkinUploader.loadSkinFromFile(chosen);
               this.mc.addScheduledTask(() -> {
                  this.skinLoadGeneration++;
                  this.sourceField.setText(chosen.getAbsolutePath());
                  this.applyLoadedSkin(data, chosen.getAbsolutePath(), false);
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
      File customSkins = new File(ClientPaths.CLIENT_DIR, "customskins");
      if (customSkins.isDirectory()) {
         return customSkins;
      }
      File skinDerp = new File(ClientPaths.CLIENT_DIR, "skinderp");
      if (skinDerp.isDirectory()) {
         return skinDerp;
      }
      File downloads = new File(System.getProperty("user.home"), "Downloads");
      if (downloads.isDirectory()) {
         return downloads;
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
      boolean needLoadFromInput = !input.isEmpty() && !input.equals(this.loadedSourceInput);
      if (!needLoadFromInput && this.previewSkin == null) {
         this.setStatus("Choose a .png file or enter a player name / URL first.", new Color(240, 110, 110));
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
         this.pendingPreviewImage = skin.image;
      }
   }

   private void applyPendingPreviewTexture() {
      BufferedImage img = this.pendingPreviewImage;
      if (img == null) {
         return;
      }
      this.pendingPreviewImage = null;
      this.releasePreviewTexture();
      this.previewTexWidth = img.getWidth();
      this.previewTexHeight = img.getHeight();
      this.previewTextureLocation = new ResourceLocation("augustus/skin_preview/" + System.nanoTime());
      this.mc.getTextureManager().loadTexture(this.previewTextureLocation, new DynamicTexture(img));
   }

   private void releasePreviewTexture() {
      if (this.previewTextureLocation != null && this.mc != null) {
         this.mc.getTextureManager().deleteTexture(this.previewTextureLocation);
         this.previewTextureLocation = null;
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
      if (this.uploadButton != null) {
         this.uploadButton.enabled = !busy;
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
