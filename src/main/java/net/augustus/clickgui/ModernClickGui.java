package net.augustus.clickgui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.augustus.Augustus;
import net.augustus.ClientManagers;
import net.augustus.clickgui.ModernGuiKit.Rect;
import net.augustus.clickgui.ModernGuiKit.Scroller;
import net.augustus.events.listeners.ClickGuiListener;
import net.augustus.modules.Categorys;
import net.augustus.modules.EntityRotationModule;
import net.augustus.modules.Module;
import net.augustus.modules.RotationModule;
import net.augustus.settings.SettingVisibilityRegistry;
import net.augustus.ui.config.ConfigSystemPanel;
import net.augustus.ui.theme.ModernFont;
import net.augustus.ui.theme.ModernIcon;
import net.augustus.ui.theme.ModernUi;
import net.augustus.utils.input.KeyboardInputUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Modern ClickGUI: a mod menu with a category sidebar, search, filters and a card or list view.
 * Module options open in {@link ModernSettingsView}. The Legacy windows are not used here.
 */
final class ModernClickGui {
   private static final float SIDEBAR_WIDTH = 214;
   private static final float HEADER_HEIGHT = 78;
   private static final float CARD_MIN_WIDTH = 172;
   private static final float CARD_HEIGHT = 164;
   private static final float LIST_ROW_HEIGHT = 56;
   private static final float GAP = 12;
   private static final float NAV_ITEM = 34;
   private static final long OPEN_ANIMATION_MS = 260L;

   private enum Filter {
      ALL("All"),
      ENABLED("Enabled"),
      DISABLED("Disabled");

      final String label;

      Filter(String label) {
         this.label = label;
      }
   }

   private final ClickGuiScreen screen;
   private final MainClickGuiWindow window;
   private final ConfigSystemPanel configs;
   private final ModernGuiKit kit = new ModernGuiKit();
   private final ModernSettingsView settingsView;
   private final StringBuilder query = new StringBuilder();
   private final Scroller gridScroll = new Scroller();
   private final Scroller navScroll = new Scroller();
   private final List<Module> results = new ArrayList<>();
   private Rect gridArea;
   private Rect navArea;
   private Rect settingsArea;
   private Categorys category;
   private Filter filter = Filter.ALL;
   private boolean listView;
   private boolean searchFocused;
   private Module openModule;
   private boolean configsOpen;
   private boolean previousConfigVisibility;
   private long openedAt;
   private int totalCount;
   private int enabledCount;

   ModernClickGui(ClickGuiScreen screen, MainClickGuiWindow window, ConfigSystemPanel configs) {
      this.screen = screen;
      this.window = window;
      this.configs = configs;
      this.settingsView = new ModernSettingsView(this.kit, this::closeModule);
   }

   void open() {
      this.openedAt = System.currentTimeMillis();
      this.query.setLength(0);
      this.searchFocused = false;
      this.closeModule();
      this.gridScroll.reset();
   }

   void close() {
      this.closeConfigs();
      this.closeModule();
      this.searchFocused = false;
      this.kit.drag = null;
   }

   static float interfaceScale(int displayWidth, int displayHeight) {
      float scale = displayHeight / 900.0F;
      scale = Math.min(scale, displayWidth / 760.0F);
      scale = Math.min(scale, displayHeight / 470.0F);
      return Math.max(0.5F, Math.round(Math.min(4.0F, scale) * 20.0F) / 20.0F);
   }

   // ------------------------------------------------------------------ drawing

   void draw(Minecraft mc, int guiMouseX, int guiMouseY, float partialTicks) {
      float scale = interfaceScale(mc.displayWidth, mc.displayHeight);
      float width = mc.displayWidth / scale;
      float height = mc.displayHeight / scale;
      float progress = Math.min(1.0F, (System.currentTimeMillis() - this.openedAt) / (float)OPEN_ANIMATION_MS);
      float eased = 1.0F - (float)Math.pow(1.0F - progress, 3);
      float zoom = 0.965F + 0.035F * eased;
      float offset = (1.0F - eased) * 10.0F;

      if (this.configsOpen && !this.configs.isVisible()) {
         this.closeConfigs();
      }
      this.refreshVisibility();
      boolean backdrop = ModernUi.captureBackdrop(mc);
      this.kit.setTransform(width / 2.0F, height / 2.0F, zoom, offset);
      this.kit.begin(scale, Mouse.getX(), mc.displayHeight - Mouse.getY() - 1);
      this.kit.blocked = this.configsOpen;
      if (this.kit.drag != null) {
         if (Mouse.isButtonDown(0)) {
            this.kit.drag.update(this.kit.mouseX, this.kit.mouseY);
         } else {
            this.kit.drag = null;
         }
      }

      ScaledResolution resolution = new ScaledResolution(mc);
      GlStateManager.pushMatrix();
      try {
         float factor = scale / resolution.getScaleFactor();
         GlStateManager.scale(factor, factor, 1);
         ModernUi.frosted(0, 0, width, height, 0, ModernUi.withAlpha(0xFF06070A, 0.25F + 0.3F * eased), backdrop);

         GlStateManager.pushMatrix();
         GlStateManager.translate(width / 2.0F, height / 2.0F + offset, 0);
         GlStateManager.scale(zoom, zoom, 1);
         GlStateManager.translate(-width / 2.0F, -height / 2.0F, 0);
         this.drawShell(width, height, backdrop);
         this.kit.drawTooltip();
         GlStateManager.popMatrix();

         if (this.configsOpen) {
            ModernUi.control(0, 0, width, height, 0, 0x8A000000);
         }
      } finally {
         GlStateManager.popMatrix();
      }

      if (this.configsOpen) {
         this.configs.setGlassBackdrop(backdrop);
         this.configs.drawWindow(guiMouseX, guiMouseY, partialTicks);
      }
   }

   private void drawShell(float width, float height, boolean backdrop) {
      float shellWidth = Math.min(1100, width - 64);
      float shellHeight = Math.min(680, height - 56);
      float left = (width - shellWidth) / 2.0F;
      float top = (height - shellHeight) / 2.0F;
      Rect shell = new Rect(left, top, left + shellWidth, top + shellHeight);
      Rect sidebar = new Rect(shell.left, shell.top, shell.left + SIDEBAR_WIDTH, shell.bottom);
      Rect content = new Rect(sidebar.right, shell.top, shell.right, shell.bottom);

      ModernUi.shadow(shell.left, shell.top, shell.right, shell.bottom, 18, 40, 0x99000000);
      ModernUi.panel(shell.left, shell.top, shell.right, shell.bottom, 18, backdrop);
      this.kit.pushClip(sidebar);
      ModernUi.control(shell.left, shell.top, shell.right, shell.bottom, 18, ModernUi.SIDEBAR);
      this.kit.popClip();
      ModernUi.control(sidebar.right - 0.5F, shell.top + 1, sidebar.right + 0.5F, shell.bottom - 1, 0, ModernUi.DIVIDER);

      this.drawSidebar(sidebar);
      Rect close = new Rect(content.right - 50, content.top + 22, content.right - 18, content.top + 54);
      if (this.openModule != null) {
         this.settingsArea = content;
         this.settingsView.draw(content, close.left - 10);
      } else {
         this.settingsArea = null;
         this.drawModules(content, close.left - 12);
      }
      this.kit.iconButton(close, ModernIcon.CLOSE, "Close", (button, x, y) -> this.screen.closeModern());
   }

   // ------------------------------------------------------------------ sidebar

   private void drawSidebar(Rect sidebar) {
      float x = sidebar.left + 16;
      float right = sidebar.right - 16;
      float y = sidebar.top + 22;

      Augustus client = Augustus.getInstance();
      String name = client.getName();
      Rect logo = new Rect(x, y, x + 34, y + 34);
      ModernUi.control(logo.left, logo.top, logo.right, logo.bottom, 10, ModernUi.ACCENT);
      this.kit.bold(17).drawCentered(name.isEmpty() ? "A" : name.substring(0, 1).toUpperCase(Locale.ROOT), logo.centerX(), logo.centerY(), 0xFFFFFFFF);
      this.kit.bold(15).drawMiddle(this.kit.bold(15).fit(name, right - x - 46), x + 46, y + 10, ModernUi.TEXT);
      this.kit.regular(11).drawMiddle(this.kit.regular(11).fit(client.getVersion(), right - x - 46), x + 46, y + 25, ModernUi.MUTED);
      y += 34 + 20;

      this.drawSearch(new Rect(x, y, right, y + 36));
      y += 36 + 22;

      this.kit.bold(10).drawMiddle("CATEGORIES", x + 2, y, ModernUi.FAINT);
      y += 12;

      float bottomTop = sidebar.bottom - 14 - 3 * NAV_ITEM - 10;
      this.navArea = new Rect(sidebar.left, y, sidebar.right, bottomTop - 8);
      List<CategoryTabButton> tabs = this.categoryTabs();
      List<Categorys> entries = new ArrayList<>();
      entries.add(null);
      for (CategoryTabButton tab : tabs) {
         if (this.countModules(tab.getCategorys(), false) > 0) {
            entries.add(tab.getCategorys());
         }
      }
      this.navScroll.limit(entries.size() * (NAV_ITEM + 2), this.navArea.height());
      this.navScroll.step(this.kit.delta);

      this.kit.pushClip(this.navArea);
      float itemY = this.navArea.top - this.navScroll.current;
      for (Categorys entry : entries) {
         Rect item = new Rect(x - 6, itemY, right + 6, itemY + NAV_ITEM);
         itemY += NAV_ITEM + 2;
         if (item.bottom < this.navArea.top || item.top > this.navArea.bottom) {
            continue;
         }
         boolean selected = this.category == entry;
         String label = entry == null ? "All Mods" : categoryLabel(entry);
         String count = String.valueOf(this.countModules(entry, false));
         this.navItem(item, ModernIcon.forCategory(entry), label, count, selected, (button, mouseX, mouseY) -> this.selectCategory(entry));
      }
      this.kit.popClip();

      ModernUi.control(x - 2, bottomTop, right + 2, bottomTop + 1, 0, ModernUi.DIVIDER);
      float actionY = bottomTop + 10;
      this.navItem(new Rect(x - 6, actionY, right + 6, actionY + NAV_ITEM), ModernIcon.FOLDER, "Configs", null, this.configsOpen,
         (button, mouseX, mouseY) -> this.toggleConfigs());
      actionY += NAV_ITEM + 2;
      this.navItem(new Rect(x - 6, actionY, right + 6, actionY + NAV_ITEM), ModernIcon.MIC, "Voice Chat", null, false,
         (button, mouseX, mouseY) -> this.screen.openVoiceChat());
      actionY += NAV_ITEM + 2;
      this.navItem(new Rect(x - 6, actionY, right + 6, actionY + NAV_ITEM), ModernIcon.LAYERS, "Legacy design", null, false,
         (button, mouseX, mouseY) -> this.screen.useLegacyDesign());
   }

   private void navItem(Rect item, ModernIcon icon, String label, String count, boolean selected, ModernGuiKit.Click click) {
      float hover = this.kit.animate("nav:" + label, this.kit.hovered(item) ? 1 : 0, 18);
      if (selected) {
         ModernUi.control(item.left, item.top, item.right, item.bottom, 10, ModernUi.SELECTED);
         ModernUi.control(item.left, item.centerY() - 8, item.left + 3, item.centerY() + 8, 1.5F, ModernUi.ACCENT);
      } else if (hover > 0.01F) {
         ModernUi.control(item.left, item.top, item.right, item.bottom, 10, ModernUi.withAlpha(0x12FFFFFF, hover));
      }
      int color = selected ? ModernUi.TEXT : ModernUi.mix(ModernUi.MUTED, ModernUi.TEXT, hover);
      icon.draw(item.left + 20, item.centerY(), 17, 1.6F, selected ? ModernUi.ACCENT : color);
      (selected ? this.kit.bold(13) : this.kit.regular(13)).drawMiddle(label, item.left + 40, item.centerY(), color);
      if (count != null) {
         ModernFont font = this.kit.regular(11);
         float pillWidth = Math.max(24, font.width(count) + 12);
         Rect pill = new Rect(item.right - 8 - pillWidth, item.centerY() - 9, item.right - 8, item.centerY() + 9);
         ModernUi.control(pill.left, pill.top, pill.right, pill.bottom, 9, selected ? 0x265B8CFF : 0x10FFFFFF);
         font.drawCentered(count, pill.centerX(), pill.centerY(), selected ? ModernUi.TEXT : ModernUi.MUTED);
      }
      this.kit.click(item, click);
   }

   private void drawSearch(Rect box) {
      boolean hovered = this.kit.hovered(box);
      int fill = this.searchFocused ? 0xFF1D1E24 : hovered ? ModernUi.HOVER : ModernUi.CONTROL;
      ModernUi.outlined(box.left, box.top, box.right, box.bottom, 10, fill,
         this.searchFocused ? ModernUi.withAlpha(ModernUi.ACCENT, 0.85F) : ModernUi.BORDER);
      ModernIcon.SEARCH.draw(box.left + 18, box.centerY(), 15, 1.6F, this.searchFocused ? ModernUi.TEXT : ModernUi.MUTED);
      ModernFont font = this.kit.regular(12.5F);
      float textLeft = box.left + 34;
      float textRight = box.right - (this.query.length() > 0 ? 30 : 12);
      String text = this.query.toString();
      if (text.isEmpty() && !this.searchFocused) {
         font.drawMiddle("Search mods", textLeft, box.centerY(), ModernUi.FAINT);
         ModernFont hint = this.kit.regular(10);
         String shortcut = "Ctrl F";
         float hintWidth = hint.width(shortcut) + 10;
         Rect chip = new Rect(box.right - 10 - hintWidth, box.centerY() - 8, box.right - 10, box.centerY() + 8);
         ModernUi.outlined(chip.left, chip.top, chip.right, chip.bottom, 5, 0x00000000, ModernUi.BORDER);
         hint.drawCentered(shortcut, chip.centerX(), chip.centerY(), ModernUi.FAINT);
      } else {
         String visible = text;
         while (!visible.isEmpty() && font.width(visible) > textRight - textLeft - 4) {
            visible = visible.substring(1);
         }
         font.drawMiddle(visible, textLeft, box.centerY(), ModernUi.TEXT);
         if (this.searchFocused && System.currentTimeMillis() / 530L % 2L == 0L) {
            float caretX = textLeft + font.width(visible) + 1;
            ModernUi.control(caretX, box.centerY() - 7, caretX + 1.2F, box.centerY() + 7, 0, ModernUi.ACCENT);
         }
      }
      this.kit.click(box, (button, mouseX, mouseY) -> {
         this.searchFocused = true;
      });
      if (this.query.length() > 0) {
         Rect clear = new Rect(box.right - 28, box.centerY() - 10, box.right - 8, box.centerY() + 10);
         boolean clearHovered = this.kit.hovered(clear);
         if (clearHovered) {
            ModernUi.control(clear.left, clear.top, clear.right, clear.bottom, 10, 0x1AFFFFFF);
         }
         ModernIcon.CLOSE.draw(clear.centerX(), clear.centerY(), 12, 1.6F, clearHovered ? ModernUi.TEXT : ModernUi.MUTED);
         this.kit.click(clear, (button, mouseX, mouseY) -> this.setQuery(""));
      }
   }

   // ------------------------------------------------------------------ module grid

   private void drawModules(Rect content, float controlsRight) {
      this.refreshResults();
      float left = content.left + 30;
      float headerCenter = content.top + HEADER_HEIGHT / 2.0F;
      String title = this.query.length() > 0 ? "Search results" : this.category == null ? "All Mods" : categoryLabel(this.category);
      this.kit.bold(22).drawMiddle(title, left, headerCenter - 9, ModernUi.TEXT);
      String subtitle = this.totalCount + (this.totalCount == 1 ? " mod" : " mods") + "  ·  " + this.enabledCount + " enabled";
      if (this.query.length() > 0) {
         subtitle = "“" + this.query + "”  ·  " + subtitle;
      }
      this.kit.regular(12).drawMiddle(subtitle, left, headerCenter + 13, ModernUi.MUTED);

      Rect views = new Rect(controlsRight - 74, headerCenter - 16, controlsRight, headerCenter + 16);
      ModernUi.control(views.left, views.top, views.right, views.bottom, 10, ModernUi.CONTROL);
      Rect gridButton = new Rect(views.left + 3, views.top + 3, views.left + 37, views.bottom - 3);
      Rect listButton = new Rect(views.left + 37, views.top + 3, views.right - 3, views.bottom - 3);
      this.segment(gridButton, !this.listView, ModernIcon.GRID, null, "Cards", (button, x, y) -> this.setListView(false));
      this.segment(listButton, this.listView, ModernIcon.LIST, null, "List", (button, x, y) -> this.setListView(true));

      ModernFont filterFont = this.kit.regular(12);
      float filterWidth = 6;
      for (Filter value : Filter.values()) {
         filterWidth += filterFont.width(value.label) + 26;
      }
      Rect filters = new Rect(views.left - 12 - filterWidth, views.top, views.left - 12, views.bottom);
      ModernUi.control(filters.left, filters.top, filters.right, filters.bottom, 10, ModernUi.CONTROL);
      float segmentX = filters.left + 3;
      for (Filter value : Filter.values()) {
         float segmentWidth = filterFont.width(value.label) + 26;
         Rect segment = new Rect(segmentX, filters.top + 3, segmentX + segmentWidth, filters.bottom - 3);
         this.segment(segment, this.filter == value, null, value.label, null, (button, x, y) -> {
            this.filter = value;
            this.gridScroll.reset();
         });
         segmentX += segmentWidth;
      }

      ModernUi.control(content.left, content.top + HEADER_HEIGHT, content.right, content.top + HEADER_HEIGHT + 1, 0, ModernUi.DIVIDER);
      Rect body = new Rect(content.left + 30, content.top + HEADER_HEIGHT + 1, content.right - 24, content.bottom - 1);
      this.gridArea = body;
      if (this.results.isEmpty()) {
         this.drawEmpty(body);
         return;
      }

      float innerWidth = body.width() - 6;
      int columns = this.listView ? 1 : Math.max(1, (int)((innerWidth + GAP) / (CARD_MIN_WIDTH + GAP)));
      float cardWidth = (innerWidth - GAP * (columns - 1)) / columns;
      float rowHeight = this.listView ? LIST_ROW_HEIGHT : CARD_HEIGHT;
      int rows = (this.results.size() + columns - 1) / columns;
      float contentHeight = 18 + rows * (rowHeight + GAP) - GAP + 18;
      this.gridScroll.limit(contentHeight, body.height());
      this.gridScroll.step(this.kit.delta);

      this.kit.pushClip(new Rect(content.left + 1, body.top, content.right - 1, body.bottom));
      float top = body.top + 18 - this.gridScroll.current;
      for (int i = 0; i < this.results.size(); i++) {
         int column = i % columns;
         int row = i / columns;
         float cardLeft = body.left + column * (cardWidth + GAP);
         float cardTop = top + row * (rowHeight + GAP);
         if (cardTop > body.bottom) {
            break;
         }
         if (cardTop + rowHeight < body.top) {
            continue;
         }
         Rect card = new Rect(cardLeft, cardTop, cardLeft + cardWidth, cardTop + rowHeight);
         if (this.listView) {
            this.drawRow(card, this.results.get(i));
         } else {
            this.drawCard(card, this.results.get(i));
         }
      }
      this.kit.popClip();
      this.kit.scrollbar(new Rect(body.left, body.top + 6, body.right + 14, body.bottom - 6), this.gridScroll, contentHeight);
   }

   private void drawEmpty(Rect body) {
      float centerY = body.centerY() - 20;
      ModernUi.control(body.centerX() - 28, centerY - 28, body.centerX() + 28, centerY + 28, 28, 0x0DFFFFFF);
      ModernIcon.SEARCH.draw(body.centerX(), centerY, 26, 2, ModernUi.FAINT);
      this.kit.bold(15).drawCentered("No mods found", body.centerX(), centerY + 50, ModernUi.TEXT);
      this.kit.regular(12).drawCentered("Try another search, category or filter.", body.centerX(), centerY + 70, ModernUi.MUTED);
   }

   private void drawCard(Rect card, Module module) {
      boolean enabled = module.isToggled();
      boolean hovered = this.kit.hovered(card);
      float hover = this.kit.animate(module, hovered ? 1 : 0, 16);
      float state = this.kit.animate("state:" + module.getName(), enabled ? 1 : 0, 14);

      if (hover > 0.01F) {
         ModernUi.shadow(card.left, card.top + 4, card.right, card.bottom + 2, 12, 14, ModernUi.withAlpha(0x66000000, hover));
      }
      int fill = ModernUi.mix(ModernUi.SURFACE, ModernUi.SURFACE_HOVER, hover);
      int border = ModernUi.mix(ModernUi.BORDER, ModernUi.withAlpha(ModernUi.ENABLED, 0.42F), state);
      ModernUi.outlined(card.left, card.top, card.right, card.bottom, 12, fill, border);

      float iconY = card.top + 44;
      int tile = ModernUi.mix(0x0FFFFFFF, ModernUi.withAlpha(ModernUi.ENABLED, 0.16F), state);
      ModernUi.control(card.centerX() - 24, iconY - 24, card.centerX() + 24, iconY + 24, 14, tile);
      ModernIcon.forModule(module).draw(card.centerX(), iconY, 26, 1.8F, ModernUi.mix(ModernUi.TEXT, 0xFF6FE3A0, state));

      int key = module.getKeyCode();
      if (key != 0) {
         ModernFont keyFont = this.kit.regular(10);
         String keyName = this.kit.regular(10).fit(KeyboardInputUtil.getKeyDisplayName(key), 54);
         float chipWidth = keyFont.width(keyName) + 12;
         ModernUi.outlined(card.left + 10, card.top + 10, card.left + 10 + chipWidth, card.top + 28, 6, 0x0AFFFFFF, ModernUi.BORDER);
         keyFont.drawCentered(keyName, card.left + 10 + chipWidth / 2.0F, card.top + 19, ModernUi.MUTED);
      }

      ModernFont nameFont = this.kit.bold(13.5F);
      String name = nameFont.fit(module.getModuleName(), card.width() - 20);
      nameFont.drawCentered(name, card.centerX(), card.top + 86, ModernUi.TEXT);
      this.kit.regular(11).drawCentered(categoryLabel(module.getCategorys()), card.centerX(), card.top + 104, ModernUi.MUTED);
      if (!name.equals(module.getModuleName()) && this.kit.hovered(card.left, card.top + 76, card.right, card.top + 96)) {
         this.kit.tooltip(module, module.getModuleName());
      } else if (hovered && !module.getDescription().isEmpty()) {
         this.kit.tooltip(module, module.getDescription());
      }

      Rect options = new Rect(card.left + 10, card.bottom - 40, card.left + 42, card.bottom - 10);
      Rect status = new Rect(options.right + 6, options.top, card.right - 10, options.bottom);
      boolean optionsHovered = this.kit.hovered(options);
      ModernUi.control(options.left, options.top, options.right, options.bottom, 9, optionsHovered ? ModernUi.HOVER : ModernUi.CONTROL);
      ModernIcon.GEAR.draw(options.centerX(), options.centerY(), 15, 1.5F, optionsHovered ? ModernUi.TEXT : ModernUi.MUTED);
      this.kit.statusButton(status, enabled, state, this.kit.hovered(status));

      this.kit.click(card, (button, x, y) -> {
         if (button == 1) {
            this.openModule(module);
         } else if (button == 0) {
            this.toggle(module);
         }
      });
      this.kit.click(options, (button, x, y) -> this.openModule(module));
      if (optionsHovered) {
         this.kit.tooltip(options, "Options");
      }
   }

   private void drawRow(Rect row, Module module) {
      boolean enabled = module.isToggled();
      float hover = this.kit.animate(module, this.kit.hovered(row) ? 1 : 0, 16);
      float state = this.kit.animate("state:" + module.getName(), enabled ? 1 : 0, 14);
      ModernUi.outlined(row.left, row.top, row.right, row.bottom, 12, ModernUi.mix(ModernUi.SURFACE, ModernUi.SURFACE_HOVER, hover),
         ModernUi.mix(ModernUi.BORDER, ModernUi.withAlpha(ModernUi.ENABLED, 0.35F), state));

      float iconX = row.left + 30;
      ModernUi.control(iconX - 18, row.centerY() - 18, iconX + 18, row.centerY() + 18, 11,
         ModernUi.mix(0x0FFFFFFF, ModernUi.withAlpha(ModernUi.ENABLED, 0.16F), state));
      ModernIcon.forModule(module).draw(iconX, row.centerY(), 19, 1.6F, ModernUi.mix(ModernUi.TEXT, 0xFF6FE3A0, state));

      Rect toggle = new Rect(row.right - 18 - 40, row.centerY() - 11, row.right - 18, row.centerY() + 11);
      Rect options = new Rect(toggle.left - 14 - 32, row.centerY() - 16, toggle.left - 14, row.centerY() + 16);
      float textLeft = row.left + 60;
      float textRight = options.left - 12;
      int key = module.getKeyCode();
      if (key != 0) {
         ModernFont keyFont = this.kit.regular(10.5F);
         String keyName = keyFont.fit(KeyboardInputUtil.getKeyDisplayName(key), 70);
         float chipWidth = keyFont.width(keyName) + 14;
         Rect chip = new Rect(options.left - 10 - chipWidth, row.centerY() - 10, options.left - 10, row.centerY() + 10);
         ModernUi.outlined(chip.left, chip.top, chip.right, chip.bottom, 6, 0x0AFFFFFF, ModernUi.BORDER);
         keyFont.drawCentered(keyName, chip.centerX(), chip.centerY(), ModernUi.MUTED);
         textRight = chip.left - 12;
      }
      this.kit.bold(13.5F).drawMiddle(this.kit.bold(13.5F).fit(module.getModuleName(), textRight - textLeft), textLeft, row.centerY() - 8,
         ModernUi.TEXT);
      String detail = module.getDescription().isEmpty() ? categoryLabel(module.getCategorys()) : module.getDescription();
      this.kit.regular(11.5F).drawMiddle(this.kit.regular(11.5F).fit(detail, textRight - textLeft), textLeft, row.centerY() + 9, ModernUi.MUTED);

      boolean optionsHovered = this.kit.hovered(options);
      ModernUi.control(options.left, options.top, options.right, options.bottom, 9, optionsHovered ? ModernUi.HOVER : ModernUi.CONTROL);
      ModernIcon.GEAR.draw(options.centerX(), options.centerY(), 15, 1.5F, optionsHovered ? ModernUi.TEXT : ModernUi.MUTED);
      ModernGuiKit.switchControl(toggle, state);

      this.kit.click(row, (button, x, y) -> {
         if (button == 1) {
            this.openModule(module);
         } else if (button == 0) {
            this.toggle(module);
         }
      });
      this.kit.click(options, (button, x, y) -> this.openModule(module));
   }

   // ------------------------------------------------------------------ shared widgets

   private void segment(Rect segment, boolean selected, ModernIcon icon, String label, String tooltip, ModernGuiKit.Click click) {
      boolean hovered = this.kit.hovered(segment);
      if (selected) {
         ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0xFF373941);
      } else if (hovered) {
         ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0x0FFFFFFF);
      }
      int color = selected || hovered ? ModernUi.TEXT : ModernUi.MUTED;
      if (icon != null) {
         icon.draw(segment.centerX(), segment.centerY(), 16, 1.5F, color);
      } else {
         (selected ? this.kit.bold(12) : this.kit.regular(12)).drawCentered(label, segment.centerX(), segment.centerY(), color);
      }
      if (hovered && tooltip != null) {
         this.kit.tooltip(segment, tooltip);
      }
      this.kit.click(segment, click);
   }

   // ------------------------------------------------------------------ state

   private void refreshVisibility() {
      SettingVisibilityRegistry.registerAll();
      ClickGuiListener.postClickGuiUpdate();
      for (Object entry : ClientManagers.moduleManager.getModules()) {
         if (entry instanceof RotationModule) {
            ((RotationModule)entry).initVisibilityConditions();
         } else if (entry instanceof EntityRotationModule) {
            ((EntityRotationModule)entry).initVisibilityConditions();
         }
      }
   }

   @SuppressWarnings("unchecked")
   private List<CategoryTabButton> categoryTabs() {
      return (List<CategoryTabButton>)this.window.getCategoryTabs();
   }

   private int countModules(Categorys only, boolean enabledOnly) {
      int count = 0;
      for (CategoryTabButton tab : this.categoryTabs()) {
         if (only != null && tab.getCategorys() != only) {
            continue;
         }
         for (Object entry : tab.getModules()) {
            Module module = (Module)entry;
            if (!module.isHiddenInGui() && (!enabledOnly || module.isToggled())) {
               count++;
            }
         }
      }
      return count;
   }

   private void refreshResults() {
      this.results.clear();
      this.totalCount = 0;
      this.enabledCount = 0;
      String search = this.query.toString().trim().toLowerCase(Locale.ROOT);
      for (CategoryTabButton tab : this.categoryTabs()) {
         if (this.category != null && tab.getCategorys() != this.category) {
            continue;
         }
         for (Object entry : tab.getModules()) {
            Module module = (Module)entry;
            if (module.isHiddenInGui() || !matches(module, search)) {
               continue;
            }
            this.totalCount++;
            if (module.isToggled()) {
               this.enabledCount++;
            }
            if (this.filter == Filter.ENABLED && !module.isToggled() || this.filter == Filter.DISABLED && module.isToggled()) {
               continue;
            }
            this.results.add(module);
         }
      }
      this.results.sort(Comparator.comparing(module -> module.getModuleName().toLowerCase(Locale.ROOT)));
   }

   private static boolean matches(Module module, String search) {
      return search.isEmpty() || module.getModuleName().toLowerCase(Locale.ROOT).contains(search)
         || module.getName().toLowerCase(Locale.ROOT).contains(search);
   }

   private void toggle(Module module) {
      module.toggle();
      ClickGuiListener.postClickGuiRender();
   }

   private void selectCategory(Categorys selected) {
      this.category = selected;
      this.closeModule();
      this.gridScroll.reset();
      if (selected != null) {
         for (CategoryTabButton tab : this.categoryTabs()) {
            if (tab.getCategorys() == selected) {
               this.window.setSelectedCategory(tab);
            }
         }
      }
   }

   private void setListView(boolean list) {
      if (this.listView != list) {
         this.listView = list;
         this.gridScroll.reset();
      }
   }

   private void setQuery(String text) {
      this.query.setLength(0);
      this.query.append(text);
      this.gridScroll.reset();
   }

   private void openModule(Module module) {
      this.searchFocused = false;
      this.openModule = module;
      this.settingsView.open(module);
   }

   private void closeModule() {
      if (this.openModule != null) {
         this.settingsView.close();
         this.openModule = null;
      }
   }

   private void toggleConfigs() {
      if (this.configsOpen) {
         this.closeConfigs();
         return;
      }
      this.searchFocused = false;
      this.kit.drag = null;
      this.previousConfigVisibility = this.configs.isVisible();
      this.configsOpen = true;
      if (this.configs.closed || this.configs.getX() < 0 || this.configs.getY() < 0) {
         this.configs.resetWindow(this.configs.getName());
      }
      this.configs.setVisible(true);
      this.configs.onPanelOpened();
   }

   private void closeConfigs() {
      if (this.configsOpen) {
         this.configs.mouseReleased(0, 0, 0);
         this.configs.setVisible(this.previousConfigVisibility);
         this.configsOpen = false;
      }
   }

   static String categoryLabel(Categorys category) {
      String name = category.name();
      return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
   }

   // ------------------------------------------------------------------ input

   private void syncEventMouse() {
      Minecraft mc = Minecraft.getMinecraft();
      this.kit.updateMouse(Mouse.getEventX(), mc.displayHeight - Mouse.getEventY() - 1);
   }

   void mouseClicked(int guiMouseX, int guiMouseY, int button) throws IOException {
      if (this.configsOpen) {
         int pixelX = Mouse.getEventX();
         int pixelY = Minecraft.getMinecraft().displayHeight - Mouse.getEventY() - 1;
         boolean inside = pixelX >= this.configs.getX() && pixelY >= this.configs.getY()
            && pixelX < this.configs.getX() + this.configs.getWidth() && pixelY < this.configs.getY() + this.configs.getHeight();
         if (inside) {
            this.configs.mouseClicked(guiMouseX, guiMouseY, button);
         } else {
            this.closeConfigs();
         }
         return;
      }
      this.syncEventMouse();
      this.searchFocused = false;
      if (this.openModule != null && this.settingsView.interceptClick(this.kit.mouseX, this.kit.mouseY, button)) {
         return;
      }
      this.kit.dispatch(this.kit.mouseX, this.kit.mouseY, button);
   }

   void mouseReleased(int guiMouseX, int guiMouseY, int button) {
      if (this.configsOpen) {
         this.configs.mouseReleased(guiMouseX, guiMouseY, button);
         return;
      }
      this.syncEventMouse();
      this.kit.drag = null;
      if (this.openModule != null) {
         this.settingsView.mouseReleased(this.kit.mouseX, this.kit.mouseY, button);
      }
   }

   void mouseClickMove(int guiMouseX, int guiMouseY, int button, long elapsed) {
      if (this.configsOpen) {
         this.configs.mouseClickMove(guiMouseX, guiMouseY, button, elapsed);
         return;
      }
      this.syncEventMouse();
      if (this.openModule != null) {
         this.settingsView.mouseClickMove(this.kit.mouseX, this.kit.mouseY, button, elapsed);
      }
   }

   void mouseWheel(int delta) {
      if (this.configsOpen || delta == 0) {
         return;
      }
      this.syncEventMouse();
      float amount = -Math.signum(delta) * 64.0F * Math.max(1, Math.abs(delta) / 120);
      float x = this.kit.mouseX;
      float y = this.kit.mouseY;
      if (this.navArea != null && this.navArea.contains(x, y)) {
         this.navScroll.scrollBy(amount);
      } else if (this.openModule != null && this.settingsArea != null && this.settingsArea.contains(x, y)) {
         this.settingsView.scrollBy(amount);
      } else if (this.openModule == null && this.gridArea != null && this.gridArea.contains(x, y)) {
         this.gridScroll.scrollBy(amount);
      }
   }

   /** Returns true when the key was used and the screen must not handle it. */
   boolean keyTyped(char character, int key) throws IOException {
      if (this.configsOpen) {
         if (key == Keyboard.KEY_ESCAPE) {
            this.closeConfigs();
         } else {
            this.configs.keyTyped(character, key);
         }
         return true;
      }
      if (this.searchFocused) {
         this.searchKey(character, key);
         return true;
      }
      if (this.openModule != null && this.settingsView.keyTyped(character, key)) {
         return true;
      }
      if (key == Keyboard.KEY_F && GuiScreen.isCtrlKeyDown()) {
         this.searchFocused = true;
         return true;
      }
      if (key == Keyboard.KEY_ESCAPE) {
         if (this.openModule != null) {
            this.closeModule();
            return true;
         }
         if (this.query.length() > 0) {
            this.setQuery("");
            return true;
         }
         return false;
      }
      // Type-to-search stays off with GuiMove, so movement keys keep walking (Ctrl+F still works).
      if (this.openModule == null && Character.isLetterOrDigit(character) && !GuiScreen.isCtrlKeyDown()
         && !ClientManagers.moduleManager.guiMove.isToggled()) {
         this.searchFocused = true;
         this.searchKey(character, key);
         return true;
      }
      return false;
   }

   private void searchKey(char character, int key) {
      if (this.openModule != null) {
         this.closeModule();
      }
      switch (key) {
         case Keyboard.KEY_ESCAPE:
            if (this.query.length() > 0) {
               this.setQuery("");
            } else {
               this.searchFocused = false;
            }
            return;
         case Keyboard.KEY_RETURN:
         case Keyboard.KEY_NUMPADENTER:
         case Keyboard.KEY_TAB:
            this.searchFocused = false;
            return;
         case Keyboard.KEY_BACK:
            if (this.query.length() > 0) {
               if (GuiScreen.isCtrlKeyDown()) {
                  String text = this.query.toString().trim();
                  int cut = text.lastIndexOf(' ');
                  this.setQuery(cut < 0 ? "" : text.substring(0, cut + 1));
               } else {
                  this.setQuery(this.query.substring(0, this.query.length() - 1));
               }
            }
            return;
         default:
            break;
      }
      if (GuiScreen.isKeyComboCtrlV(key)) {
         this.setQuery(this.query + ChatAllowedCharacters.filterAllowedCharacters(GuiScreen.getClipboardString()));
      } else if (GuiScreen.isKeyComboCtrlA(key)) {
         this.setQuery("");
      } else if (ChatAllowedCharacters.isAllowedCharacter(character) && this.query.length() < 48) {
         this.setQuery(this.query.toString() + character);
      }
      if (this.query.length() > 48) {
         this.setQuery(this.query.substring(0, 48));
      }
   }

   void tick() {
   }

   boolean isTyping() {
      return this.searchFocused || this.openModule != null && this.settingsView.isTyping();
   }
}
