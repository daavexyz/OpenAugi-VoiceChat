package net.augustus.clickgui;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.augustus.Augustus;
import net.augustus.clickgui.ModernGuiKit.Rect;
import net.augustus.clickgui.ModernGuiKit.Scroller;
import net.augustus.clickgui.components.TextFieldComponent;
import net.augustus.config.ClipboardConfigCodec;
import net.augustus.events.listeners.ClickGuiListener;
import net.augustus.font.FontManager;
import net.augustus.modules.Module;
import net.augustus.modules.render.CustomClientColor;
import net.augustus.settings.ActionSetting;
import net.augustus.settings.BooleanValue;
import net.augustus.settings.ColorSetting;
import net.augustus.settings.DoubleValue;
import net.augustus.settings.DynamicSettingList;
import net.augustus.settings.KeybindSetting;
import net.augustus.settings.MultiOptionSetting;
import net.augustus.settings.RangeSetting;
import net.augustus.settings.SelectableOption;
import net.augustus.settings.Setting;
import net.augustus.settings.SettingGroup;
import net.augustus.settings.StringValue;
import net.augustus.settings.TextInputSetting;
import net.augustus.settings.TextLabelSetting;
import net.augustus.ui.theme.ModernFont;
import net.augustus.ui.theme.ModernIcon;
import net.augustus.ui.theme.ModernUi;
import net.augustus.utils.ChatUtil;
import net.augustus.utils.audio.ClientSounds;
import net.augustus.utils.input.KeyboardInputUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

/**
 * Options page of one module in the Modern ClickGUI. Common setting types get native rows (label on the
 * left, control on the right); any other type is drawn by its Legacy renderer so every option stays usable.
 * Values are written through the same setters and change notifications the Legacy controls use.
 */
final class ModernSettingsView {
   private static final float HEADER_HEIGHT = 78;
   private static final float ROW = 46;
   private static final float PAD = 18;
   private static final float GAP = 18;
   private static final float MAX_WIDTH = 880;
   private static final float INDENT = 16;
   private static final float CHIP_HEIGHT = 28;
   private static final float CHIP_GAP = 8;
   private static final float PICKER_HEIGHT = 128;
   private static final float VALUE_BOX = 62;

   private interface NumberAccess {
      double get();

      void set(double value);
   }

   /** Paints rows from {@code (x, y)} and returns their height. Also used to measure. */
   private interface Painter {
      float paint(float x, float y, float width);
   }

   /** The colour a picker edits: the primary or the fade colour of a {@link ColorSetting}. */
   private interface ColorTarget {
      float[] hsb();

      int alpha();

      void apply(float hue, float saturation, float brightness, int alpha);
   }

   private static final class NumberSpec {
      final Object key;
      final String label;
      final double min;
      final double max;
      final int decimals;
      final NumberAccess access;

      NumberSpec(Object key, String label, double min, double max, int decimals, NumberAccess access) {
         this.key = key;
         this.label = label;
         this.min = min;
         this.max = max;
         this.decimals = decimals;
         this.access = access;
      }
   }

   /** Value key for widgets that are rebuilt every frame: an owner object plus a part name. */
   private static final class Key {
      private final Object owner;
      private final String part;

      Key(Object owner, String part) {
         this.owner = owner;
         this.part = part;
      }

      @Override
      public boolean equals(Object other) {
         if (!(other instanceof Key)) {
            return false;
         }
         Key key = (Key)other;
         // Owners are settings (identity) or other keys (value), so nested keys built per frame still match.
         return Objects.equals(key.owner, this.owner) && key.part.equals(this.part);
      }

      @Override
      public int hashCode() {
         return Objects.hashCode(this.owner) * 31 + this.part.hashCode();
      }
   }

   private enum ColorMode {
      STATIC("Static"),
      RAINBOW("Rainbow"),
      FADE("Fade"),
      ASTOLFO("Astolfo"),
      CLIENT("Client");

      final String label;

      ColorMode(String label) {
         this.label = label;
      }
   }

   private final ModernGuiKit kit;
   private final Runnable onBack;
   private final Scroller scroll = new Scroller();
   private final Set<Object> expanded = Collections.newSetFromMap(new IdentityHashMap<>());
   private final Map<Setting, float[]> legacyOrigins = new IdentityHashMap<>();
   private final Map<Object, Long> actionFlash = new IdentityHashMap<>();
   private final Map<Object, Rect> areas = new HashMap<>();
   private final StringBuilder editText = new StringBuilder();
   private Module module;
   private Rect body;
   private boolean measuring;
   private int rowIndex;
   private boolean bindingModule;
   private KeybindSetting bindingSetting;
   private Rect bindArea;
   private Object dragKey;
   private Object editKey;
   private Rect editArea;
   private boolean editNumeric;
   private boolean editLive;
   private boolean editFresh;
   private Consumer<String> editCommit;
   private NumberSpec hoveredNumber;
   private long resetArmedUntil;
   private String notice;
   private long noticeUntil;

   ModernSettingsView(ModernGuiKit kit, Runnable onBack) {
      this.kit = kit;
      this.onBack = onBack;
   }

   void open(Module module) {
      this.close();
      this.module = module;
      this.scroll.reset();
   }

   void close() {
      if (this.module == null) {
         return;
      }
      this.finishEdit(true);
      this.bindingModule = false;
      this.bindingSetting = null;
      for (Setting setting : this.legacyOrigins.keySet()) {
         setting.onGuiClosed();
      }
      this.legacyOrigins.clear();
      this.expanded.clear();
      this.areas.clear();
      this.dragKey = null;
      this.kit.drag = null;
      this.resetArmedUntil = 0;
      this.notice = null;
      this.module = null;
   }

   boolean isTyping() {
      return this.editKey != null || this.bindingModule || this.bindingSetting != null || this.legacyFocused();
   }

   // ------------------------------------------------------------------ frame

   void draw(Rect content, float controlsRight) {
      if (this.module == null) {
         return;
      }
      this.hoveredNumber = null;
      this.editArea = null;
      this.bindArea = null;
      this.legacyOrigins.clear();
      for (Object entry : this.module.getSettings()) {
         ((Setting)entry).updateVisibility();
      }

      this.drawHeader(content, controlsRight);
      ModernUi.control(content.left, content.top + HEADER_HEIGHT, content.right, content.top + HEADER_HEIGHT + 1, 0, ModernUi.DIVIDER);
      this.body = new Rect(content.left + 30, content.top + HEADER_HEIGHT + 1, content.right - 24, content.bottom - 1);
      this.scroll.step(this.kit.delta);
      float width = Math.min(MAX_WIDTH, this.body.width() - 6);
      float start = this.body.top + 18 - this.scroll.current;

      this.kit.pushClip(new Rect(content.left + 1, this.body.top, content.right - 1, this.body.bottom));
      float y = this.drawGeneral(this.body.left, start, width);
      y = this.drawOptions(this.body.left, y, width);
      this.kit.popClip();

      float contentHeight = y - start - GAP + 24;
      this.scroll.limit(contentHeight, this.body.height());
      this.kit.scrollbar(new Rect(this.body.left, this.body.top + 6, this.body.right + 14, this.body.bottom - 6), this.scroll, contentHeight);
   }

   private void drawHeader(Rect content, float controlsRight) {
      Module module = this.module;
      float centerY = content.top + HEADER_HEIGHT / 2.0F;
      float left = content.left + 30;
      Rect back = new Rect(left, centerY - 17, left + 34, centerY + 17);
      this.kit.iconButton(back, ModernIcon.BACK, "Back to mods", (button, x, y) -> this.onBack.run());

      boolean enabled = module.isToggled();
      float state = this.kit.animate("state:" + module.getName(), enabled ? 1 : 0, 14);
      Rect tile = new Rect(back.right + 14, centerY - 21, back.right + 56, centerY + 21);
      ModernUi.control(tile.left, tile.top, tile.right, tile.bottom, 12, ModernUi.mix(0x0FFFFFFF, ModernUi.withAlpha(ModernUi.ENABLED, 0.16F), state));
      ModernIcon.forModule(module).draw(tile.centerX(), tile.centerY(), 22, 1.8F, ModernUi.mix(ModernUi.TEXT, 0xFF6FE3A0, state));

      Rect status = new Rect(controlsRight - 112, centerY - 17, controlsRight, centerY + 17);
      this.kit.statusButton(status, enabled, state, this.kit.hovered(status));
      this.kit.click(status, (button, x, y) -> {
         module.toggle();
         ClickGuiListener.postClickGuiRender();
      });

      ModernFont bindFont = this.kit.regular(12);
      String bindText = this.bindingModule ? "Press a key…" : "Bind: " + keyName(module.getKeyCode());
      float bindWidth = Math.max(104, bindFont.width(bindText) + 46);
      Rect bind = new Rect(status.left - 10 - bindWidth, status.top, status.left - 10, status.bottom);
      this.bindButton(bind, bindText, this.bindingModule, "Keybind. Esc removes it; a mouse button can be bound too.", (button, x, y) -> {
         this.finishEdit(true);
         this.bindingSetting = null;
         this.bindingModule = true;
      });
      if (this.bindingModule) {
         this.bindArea = bind;
      }

      Rect reset = new Rect(bind.left - 10 - 34, status.top, bind.left - 10, status.bottom);
      boolean armed = System.currentTimeMillis() < this.resetArmedUntil;
      boolean resetHovered = this.kit.hovered(reset);
      int resetFill = armed ? ModernUi.withAlpha(ModernUi.DISABLED, resetHovered ? 0.32F : 0.22F) : resetHovered ? ModernUi.HOVER : ModernUi.CONTROL;
      ModernUi.control(reset.left, reset.top, reset.right, reset.bottom, 10, resetFill);
      ModernIcon.RESET.draw(reset.centerX(), reset.centerY(), 15, 1.7F, armed ? 0xFFFF8E92 : resetHovered ? ModernUi.TEXT : ModernUi.MUTED);
      if (resetHovered) {
         this.kit.tooltip(reset, armed ? "Click again to reset every option of this mod" : "Reset options to defaults");
      }
      this.kit.click(reset, (button, x, y) -> {
         if (System.currentTimeMillis() < this.resetArmedUntil) {
            this.resetArmedUntil = 0;
            this.resetAll();
            this.notice("Options reset to defaults");
         } else {
            this.resetArmedUntil = System.currentTimeMillis() + 3000L;
         }
      });

      float textLeft = tile.right + 14;
      float textRight = reset.left - 16;
      ModernFont title = this.kit.bold(20);
      title.drawMiddle(title.fit(module.getModuleName(), textRight - textLeft), textLeft, centerY - 9, ModernUi.TEXT);
      ModernFont small = this.kit.regular(12);
      boolean showNotice = this.notice != null && System.currentTimeMillis() < this.noticeUntil;
      String subtitle = ModernClickGui.categoryLabel(module.getCategorys());
      if (showNotice) {
         subtitle = this.notice;
      } else if (!module.getDescription().isEmpty()) {
         subtitle = subtitle + "  ·  " + module.getDescription();
      }
      String fitted = small.fit(subtitle, textRight - textLeft);
      small.drawMiddle(fitted, textLeft, centerY + 13, showNotice ? ModernUi.ACCENT : ModernUi.MUTED);
      if (!showNotice && !fitted.equals(subtitle) && this.kit.hovered(textLeft, centerY + 4, textRight, centerY + 22)) {
         this.kit.tooltip("module-description", module.getDescription());
      }
   }

   private void bindButton(Rect button, String text, boolean listening, String tooltip, ModernGuiKit.Click click) {
      boolean hovered = this.kit.hovered(button);
      int fill = listening ? ModernUi.withAlpha(ModernUi.ACCENT, 0.16F) : hovered ? ModernUi.HOVER : ModernUi.CONTROL;
      ModernUi.outlined(button.left, button.top, button.right, button.bottom, 9, fill,
         listening ? ModernUi.withAlpha(ModernUi.ACCENT, 0.85F) : ModernUi.BORDER);
      ModernIcon.KEYBOARD.draw(button.left + 17, button.centerY(), 15, 1.5F, listening ? ModernUi.ACCENT : ModernUi.MUTED);
      ModernFont font = this.kit.regular(12);
      font.drawMiddle(font.fit(text, button.width() - 40), button.left + 32, button.centerY(), listening || hovered ? ModernUi.TEXT : ModernUi.MUTED);
      if (hovered && tooltip != null) {
         this.kit.tooltip(button, tooltip);
      }
      this.kit.click(button, click);
   }

   // ------------------------------------------------------------------ sections

   private float drawGeneral(float x, float y, float width) {
      Module module = this.module;
      boolean editing = Augustus.getInstance().isConfigEditingEnabled();
      y = this.sectionLabel("GENERAL", x, y);
      return this.card(x, y, width, (left, top, w) -> {
         float h = 0;
         h += this.switchRow(left, top + h, w, "Show in ArrayList", "Lists the mod in the ArrayList HUD while it is enabled.",
            "general:arraylist", module.isShownInArrayList(), true, () -> module.setShowInArrayList(!module.isShownInArrayList()));
         h += this.switchRow(left, top + h, w, "Toggle sound", "Plays a sound when the mod is turned on or off.",
            "general:sound", module.isToggleSoundEnabled(), true, () -> module.setToggleSoundEnabled(!module.isToggleSoundEnabled()));
         h += this.switchRow(left, top + h, w, "Hold to activate", "The mod is only active while its keybind is held down.",
            "general:hold", module.isKeyHoldMode(), true, () -> module.setKeyHoldMode(!module.isKeyHoldMode()));
         h += this.switchRow(left, top + h, w, "Load from config",
            editing ? "Loaded configs may change the options of this mod." : "Turn on config editing to change this.",
            "general:config", module.isLoadFromConfig(), editing, () -> module.setLoadFromConfig(!module.isLoadFromConfig()));
         return h;
      }) + GAP;
   }

   private float drawOptions(float x, float y, float width) {
      List<Setting> settings = this.visible(this.module.getSettings());
      boolean locked = this.module.isLoadFromConfig() && !Augustus.getInstance().isConfigEditingEnabled() && this.hasConfigManaged(this.module.getSettings());
      if (locked) {
         y = this.banner(x, y, width, "Some options are managed by the loaded config. Turn on config editing to change them.");
      }
      if (settings.isEmpty()) {
         if (!locked) {
            y = this.sectionLabel("OPTIONS", x, y);
            y = this.card(x, y, width, this::emptyRow) + GAP;
         }
         return y;
      }

      List<Setting> loose = new ArrayList<>();
      boolean labelled = false;
      for (Setting setting : settings) {
         if (setting instanceof SettingGroup) {
            if (!loose.isEmpty()) {
               y = this.looseCard(loose, x, y, width, !labelled);
               loose = new ArrayList<>();
            }
            labelled = true;
            SettingGroup group = (SettingGroup)setting;
            y = this.card(x, y, width, (left, top, w) -> this.groupBody(group, left, top, w, 0)) + GAP;
         } else {
            loose.add(setting);
         }
      }
      if (!loose.isEmpty()) {
         y = this.looseCard(loose, x, y, width, !labelled);
      }
      return y;
   }

   private float looseCard(List<Setting> settings, float x, float y, float width, boolean label) {
      if (label) {
         y = this.sectionLabel("OPTIONS", x, y);
      }
      return this.card(x, y, width, (left, top, w) -> {
         float h = 0;
         for (Setting setting : settings) {
            h += this.settingRow(setting, left, top + h, w, 0);
         }
         return h;
      }) + GAP;
   }

   private float groupBody(SettingGroup group, float x, float y, float width, int depth) {
      float h = this.groupHeader(group, x, y, width, depth);
      if (group.isExpanded()) {
         float childLeft = depth == 0 ? x : x + INDENT;
         float childWidth = width - (childLeft - x);
         for (Setting child : this.visible(group.getChildren())) {
            h += this.settingRow(child, childLeft, y + h, childWidth, depth + 1);
         }
      }
      return h;
   }

   private float groupHeader(SettingGroup group, float x, float y, float width, int depth) {
      float h = depth == 0 ? 50 : 42;
      if (!this.beginRow(x, y, width, h)) {
         return h;
      }
      float centerY = y + h / 2.0F;
      Rect hit = new Rect(x, y, x + width, y + h);
      boolean hovered = this.kit.hovered(hit);
      float open = this.kit.animate(new Key(group, "open"), group.isExpanded() ? 1 : 0, 18);
      ModernGuiKit.chevron(x + PAD + 4, centerY, 11, open, 1.6F, hovered ? ModernUi.TEXT : ModernUi.MUTED);

      int count = this.visible(group.getChildren()).size();
      ModernFont small = this.kit.regular(11);
      String countText = count + (count == 1 ? " option" : " options");
      float countWidth = small.width(countText);
      small.drawRight(countText, x + width - PAD, centerY, ModernUi.FAINT);

      ModernFont font = depth == 0 ? this.kit.bold(14) : this.kit.bold(12.5F);
      String title = name(group);
      float titleLeft = x + PAD + 20;
      String fitted = font.fit(title, x + width - PAD - countWidth - 16 - titleLeft);
      font.drawMiddle(fitted, titleLeft, centerY, depth == 0 || hovered ? ModernUi.TEXT : ModernUi.MUTED);
      if (hovered && group.hasDescription()) {
         this.kit.tooltip(group, group.getDescription());
      }
      this.kit.click(hit, (button, mouseX, mouseY) -> group.setExpanded(!group.isExpanded()));
      return h;
   }

   private float settingRow(Setting setting, float x, float y, float width, int depth) {
      if (setting instanceof SettingGroup) {
         return this.groupBody((SettingGroup)setting, x, y, width, depth);
      } else if (setting instanceof BooleanValue) {
         BooleanValue value = (BooleanValue)setting;
         return this.switchRow(x, y, width, name(setting), setting.getDescription(), setting, value.getValue(), true,
            () -> value.setValue(!value.getValue()));
      } else if (setting instanceof DoubleValue) {
         return this.numberRow(this.doubleSpec((DoubleValue)setting), setting.getDescription(), x, y, width);
      } else if (setting instanceof RangeSetting) {
         return this.rangeRow((RangeSetting)setting, x, y, width);
      } else if (setting instanceof StringValue) {
         return this.choiceRow((StringValue)setting, x, y, width);
      } else if (setting instanceof MultiOptionSetting) {
         return this.multiRow((MultiOptionSetting)setting, x, y, width);
      } else if (setting instanceof ColorSetting) {
         return this.colorRow((ColorSetting)setting, x, y, width);
      } else if (setting instanceof KeybindSetting) {
         return this.keybindRow((KeybindSetting)setting, x, y, width);
      } else if (setting instanceof ActionSetting) {
         return this.actionRow((ActionSetting)setting, x, y, width);
      } else if (setting instanceof TextLabelSetting) {
         return this.textRow((TextLabelSetting)setting, x, y, width);
      } else if (setting instanceof TextInputSetting) {
         return this.inputRow((TextInputSetting)setting, x, y, width);
      }
      return this.legacyRow(setting, x, y, width);
   }

   // ------------------------------------------------------------------ layout helpers

   /** Draws a card around the rows of {@code painter}; rows are measured first so the card fits them. */
   private float card(float x, float y, float width, Painter painter) {
      int savedRow = this.rowIndex;
      boolean outer = this.measuring;
      this.measuring = true;
      this.rowIndex = 0;
      float height = painter.paint(x, y, width);
      this.measuring = outer;
      this.rowIndex = 0;
      if (!outer) {
         if (this.onScreen(y, height)) {
            ModernUi.outlined(x, y, x + width, y + height, 12, ModernUi.SURFACE, ModernUi.BORDER);
         }
         painter.paint(x, y, width);
      }
      this.rowIndex = savedRow;
      return y + height;
   }

   /** Starts a row. Returns true when it has to be drawn; draws the divider to the previous row. */
   private boolean beginRow(float x, float y, float width, float height) {
      int index = this.rowIndex++;
      if (this.measuring || !this.onScreen(y, height)) {
         return false;
      }
      if (index > 0) {
         ModernUi.control(x + PAD, y, x + width - PAD, y + 1, 0, ModernUi.DIVIDER);
      }
      return true;
   }

   private boolean onScreen(float y, float height) {
      return y + height >= this.body.top && y <= this.body.bottom;
   }

   private float sectionLabel(String text, float x, float y) {
      if (this.onScreen(y, 22)) {
         this.kit.bold(10).drawMiddle(text, x + 4, y + 8, ModernUi.FAINT);
      }
      return y + 22;
   }

   private float banner(float x, float y, float width, String text) {
      ModernFont font = this.kit.regular(12);
      List<String> lines = this.kit.wrap(font, text, width - 64);
      float height = 22 + lines.size() * 16;
      if (this.onScreen(y, height)) {
         ModernUi.outlined(x, y, x + width, y + height, 12, 0x145B8CFF, 0x335B8CFF);
         ModernIcon.LAYERS.draw(x + 24, y + height / 2.0F, 16, 1.5F, ModernUi.ACCENT);
         for (int i = 0; i < lines.size(); i++) {
            font.drawMiddle(lines.get(i), x + 46, y + 19 + i * 16, ModernUi.TEXT);
         }
      }
      return y + height + GAP;
   }

   private float emptyRow(float x, float y, float width) {
      if (this.beginRow(x, y, width, ROW)) {
         this.kit.regular(12.5F).drawMiddle("This mod has no extra options.", x + PAD, y + ROW / 2.0F, ModernUi.MUTED);
      }
      return ROW;
   }

   private void label(String text, String description, float x, float centerY, float maxWidth, Object key, int color) {
      ModernFont font = this.kit.regular(13);
      String fitted = font.fit(text, Math.max(24, maxWidth));
      font.drawMiddle(fitted, x, centerY, color);
      boolean described = description != null && !description.trim().isEmpty();
      boolean cut = !fitted.equals(text);
      if ((described || cut) && this.kit.hovered(x - 4, centerY - 11, x + font.width(fitted) + 4, centerY + 11)) {
         this.kit.tooltip(key, cut && described ? text + "\n" + description : described ? description : text);
      }
   }

   // ------------------------------------------------------------------ rows

   private float switchRow(float x, float y, float width, String label, String description, Object key, boolean value, boolean enabled, Runnable toggle) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      float centerY = y + ROW / 2.0F;
      Rect toggleRect = new Rect(x + width - PAD - 40, centerY - 11, x + width - PAD, centerY + 11);
      float state = this.kit.animate(key, value ? 1 : 0, 16);
      this.label(label, description, x + PAD, centerY, toggleRect.left - 16 - (x + PAD), key, enabled ? ModernUi.TEXT : ModernUi.FAINT);
      ModernGuiKit.switchControl(toggleRect, state);
      if (!enabled) {
         ModernUi.control(toggleRect.left, toggleRect.top, toggleRect.right, toggleRect.bottom, 11, 0x991B1C21);
         return ROW;
      }
      this.kit.click(new Rect(x, y, x + width, y + ROW), (button, mouseX, mouseY) -> {
         if (button == 0) {
            toggle.run();
         }
      });
      return ROW;
   }

   private float numberRow(NumberSpec spec, String description, float x, float y, float width) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      if (this.kit.hovered(x, y, x + width, y + ROW)) {
         this.hoveredNumber = spec;
      }
      this.numberLine(spec, description, x + PAD, x + width - PAD, y + ROW / 2.0F, 13, ModernUi.TEXT);
      return ROW;
   }

   /** Label, slider and value box of a number on one line. */
   private void numberLine(NumberSpec spec, String description, float left, float right, float centerY, float labelSize, int labelColor) {
      Rect box = new Rect(right - VALUE_BOX, centerY - 14, right, centerY + 14);
      float sliderWidth = Math.max(110, Math.min(300, (right - left) * 0.38F));
      Rect track = new Rect(box.left - 16 - sliderWidth, centerY - 2.5F, box.left - 16, centerY + 2.5F);
      if (labelSize == 13) {
         this.label(spec.label, description, left, centerY, track.left - 24 - left, spec.key, labelColor);
      } else {
         ModernFont font = this.kit.regular(labelSize);
         font.drawMiddle(font.fit(spec.label, track.left - 24 - left), left, centerY, labelColor);
      }
      this.slider(spec, track);
      this.valueBox(box, spec.key, format(spec.access.get(), spec.decimals), text -> this.applyTyped(spec, text));
   }

   private void slider(NumberSpec spec, Rect track) {
      Key trackKey = new Key(spec.key, "track");
      this.areas.put(trackKey, track);
      float fraction = fraction(spec.access.get(), spec.min, spec.max);
      Rect hit = new Rect(track.left - 8, track.centerY() - 12, track.right + 8, track.centerY() + 12);
      boolean active = this.kit.drag != null && trackKey.equals(this.dragKey);
      float grow = this.kit.animate(new Key(spec.key, "knob"), active || this.kit.hovered(hit) ? 1 : 0, 20);
      ModernUi.control(track.left, track.top, track.right, track.bottom, 2.5F, 0xFF33353D);
      float knobX = track.left + track.width() * fraction;
      ModernUi.control(track.left, track.top, knobX, track.bottom, 2.5F, ModernUi.ACCENT);
      float radius = 6.5F + 1.5F * grow;
      ModernUi.shadow(knobX - radius, track.centerY() - radius + 1, knobX + radius, track.centerY() + radius + 1, radius, 4, 0x55000000);
      ModernUi.control(knobX - radius, track.centerY() - radius, knobX + radius, track.centerY() + radius, radius, 0xFFFFFFFF);
      this.kit.click(hit, (button, mouseX, mouseY) -> {
         if (button == 0) {
            this.startDrag(trackKey, (dragX, dragY) -> {
               Rect current = this.areas.getOrDefault(trackKey, track);
               spec.access.set(round(spec.min + (spec.max - spec.min) * fraction(dragX, current.left, current.right), spec.decimals));
            }, mouseX, mouseY);
         }
      });
   }

   private void valueBox(Rect box, Object key, String text, Consumer<String> commit) {
      Key boxKey = new Key(key, "box");
      boolean editing = boxKey.equals(this.editKey);
      boolean hovered = this.kit.hovered(box);
      ModernUi.outlined(box.left, box.top, box.right, box.bottom, 8, editing ? 0xFF1D1E24 : hovered ? ModernUi.HOVER : ModernUi.CONTROL,
         editing ? ModernUi.withAlpha(ModernUi.ACCENT, 0.85F) : ModernUi.BORDER);
      ModernFont font = this.kit.regular(12);
      if (editing) {
         this.editArea = box;
         this.drawEditText(font, this.editText.toString(), box, true);
      } else {
         font.drawCentered(font.fit(text, box.width() - 10), box.centerX(), box.centerY(), ModernUi.TEXT);
         if (hovered) {
            this.kit.tooltip(boxKey, "Click to type a value");
         }
      }
      this.kit.click(box, (button, mouseX, mouseY) -> {
         if (button == 0 && !boxKey.equals(this.editKey)) {
            this.beginEdit(boxKey, text, true, false, commit);
         }
      });
   }

   private void drawEditText(ModernFont font, String text, Rect box, boolean centered) {
      String shown = text;
      while (!shown.isEmpty() && font.width(shown) > box.width() - 16) {
         shown = shown.substring(1);
      }
      float width = font.width(shown);
      float textLeft = centered ? box.centerX() - width / 2.0F : box.left + 10;
      if (this.editFresh && !shown.isEmpty()) {
         ModernUi.control(textLeft - 2, box.centerY() - 8, textLeft + width + 2, box.centerY() + 8, 3, ModernUi.withAlpha(ModernUi.ACCENT, 0.35F));
      }
      font.drawMiddle(shown, textLeft, box.centerY(), ModernUi.TEXT);
      if (System.currentTimeMillis() / 530L % 2L == 0L) {
         float caretX = textLeft + width + 1;
         ModernUi.control(caretX, box.centerY() - 7, caretX + 1.2F, box.centerY() + 7, 0, ModernUi.ACCENT);
      }
   }

   private float rangeRow(RangeSetting range, float x, float y, float width) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      float centerY = y + ROW / 2.0F;
      float left = x + PAD;
      float right = x + width - PAD;
      double low = range.min.getMinValue();
      double high = range.min.getMaxValue();
      int decimals = range.getDecimalPlaces();
      Rect maxBox = new Rect(right - VALUE_BOX, centerY - 14, right, centerY + 14);
      float sliderWidth = Math.max(100, Math.min(260, (right - left) * 0.32F));
      Rect track = new Rect(maxBox.left - 14 - sliderWidth, centerY - 2.5F, maxBox.left - 14, centerY + 2.5F);
      Rect minBox = new Rect(track.left - 14 - VALUE_BOX, centerY - 14, track.left - 14, centerY + 14);
      this.label(name(range), range.getDescription(), left, centerY, minBox.left - 20 - left, range, ModernUi.TEXT);

      Key trackKey = new Key(range, "track");
      this.areas.put(trackKey, track);
      float from = fraction(range.getMinValue(), low, high);
      float to = fraction(range.getMaxValue(), low, high);
      float fromX = track.left + track.width() * from;
      float toX = track.left + track.width() * to;
      Rect hit = new Rect(track.left - 8, centerY - 12, track.right + 8, centerY + 12);
      boolean active = this.kit.drag != null && this.dragKey instanceof Key && ((Key)this.dragKey).owner == range;
      float grow = this.kit.animate(new Key(range, "knob"), active || this.kit.hovered(hit) ? 1 : 0, 20);
      ModernUi.control(track.left, track.top, track.right, track.bottom, 2.5F, 0xFF33353D);
      ModernUi.control(fromX, track.top, toX, track.bottom, 2.5F, ModernUi.ACCENT);
      float radius = 6.5F + 1.5F * grow;
      for (float knobX : new float[] {fromX, toX}) {
         ModernUi.shadow(knobX - radius, centerY - radius + 1, knobX + radius, centerY + radius + 1, radius, 4, 0x55000000);
         ModernUi.control(knobX - radius, centerY - radius, knobX + radius, centerY + radius, radius, 0xFFFFFFFF);
      }
      this.kit.click(hit, (button, mouseX, mouseY) -> {
         if (button != 0) {
            return;
         }
         boolean lower = Math.abs(mouseX - fromX) < Math.abs(mouseX - toX) || fromX == toX && mouseX < fromX;
         Key key = new Key(range, lower ? "min-drag" : "max-drag");
         this.startDrag(key, (dragX, dragY) -> {
            Rect current = this.areas.getOrDefault(trackKey, track);
            double value = low + (high - low) * fraction(dragX, current.left, current.right);
            if (lower) {
               this.setRangeMin(range, value);
            } else {
               this.setRangeMax(range, value);
            }
         }, mouseX, mouseY);
      });
      this.valueBox(minBox, new Key(range, "min"), format(range.getMinValue(), decimals), text -> {
         Double value = parse(text);
         if (value != null) {
            this.setRangeMin(range, value);
         }
      });
      this.valueBox(maxBox, new Key(range, "max"), format(range.getMaxValue(), decimals), text -> {
         Double value = parse(text);
         if (value != null) {
            this.setRangeMax(range, value);
         }
      });
      return ROW;
   }

   private float choiceRow(StringValue value, float x, float y, float width) {
      String[] options = value.getOptions();
      String selected = value.getSelectedValue();
      ModernFont font = this.kit.regular(12);
      float segmentsWidth = 6;
      float longest = 0;
      for (String option : options) {
         float optionWidth = font.width(pretty(option));
         segmentsWidth += optionWidth + 24;
         longest = Math.max(longest, optionWidth);
      }
      String label = name(value);
      float labelWidth = Math.min(220, this.kit.regular(13).width(label));
      boolean segmented = options.length > 0 && options.length <= 5 && segmentsWidth <= width - 2 * PAD - labelWidth - 24;
      boolean open = !segmented && this.expanded.contains(value);
      float chipsHeight = open ? this.chips(x + PAD, 0, x + width - PAD, labels(options), null, false, null, false) : 0;
      float height = ROW + (open ? chipsHeight + 14 : 0);
      if (!this.beginRow(x, y, width, height)) {
         return height;
      }
      float centerY = y + ROW / 2.0F;
      float right = x + width - PAD;
      if (segmented) {
         Rect bar = new Rect(right - segmentsWidth, centerY - 16, right, centerY + 16);
         ModernUi.control(bar.left, bar.top, bar.right, bar.bottom, 10, ModernUi.CONTROL);
         float segmentX = bar.left + 3;
         for (String option : options) {
            float segmentWidth = font.width(pretty(option)) + 24;
            Rect segment = new Rect(segmentX, bar.top + 3, segmentX + segmentWidth, bar.bottom - 3);
            boolean isSelected = option.equals(selected);
            boolean hovered = this.kit.hovered(segment);
            if (isSelected) {
               ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0xFF373941);
            } else if (hovered) {
               ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0x0FFFFFFF);
            }
            (isSelected ? this.kit.bold(12) : font).drawCentered(pretty(option), segment.centerX(), segment.centerY(),
               isSelected || hovered ? ModernUi.TEXT : ModernUi.MUTED);
            this.kit.click(segment, (button, mouseX, mouseY) -> select(value, option));
            segmentX += segmentWidth;
         }
         this.label(label, value.getDescription(), x + PAD, centerY, bar.left - 20 - (x + PAD), value, ModernUi.TEXT);
         return height;
      }

      float dropWidth = Math.max(120, Math.min(240, longest + 50));
      Rect drop = new Rect(right - dropWidth, centerY - 15, right, centerY + 15);
      boolean hovered = this.kit.hovered(drop);
      ModernUi.outlined(drop.left, drop.top, drop.right, drop.bottom, 9, open ? 0xFF1D1E24 : hovered ? ModernUi.HOVER : ModernUi.CONTROL,
         open ? ModernUi.withAlpha(ModernUi.ACCENT, 0.7F) : ModernUi.BORDER);
      font.drawMiddle(font.fit(pretty(selected), drop.width() - 40), drop.left + 12, drop.centerY(), ModernUi.TEXT);
      float turn = this.kit.animate(new Key(value, "open"), open ? 1 : 0, 18);
      ModernGuiKit.chevron(drop.right - 16, drop.centerY(), 10, turn, 1.5F, hovered || open ? ModernUi.TEXT : ModernUi.MUTED);
      if (hovered) {
         this.kit.tooltip(drop, "Right-click for the next option");
      }
      this.kit.click(drop, (button, mouseX, mouseY) -> {
         if (button == 1 && options.length > 0) {
            int index = Arrays.asList(options).indexOf(value.getSelectedValue());
            select(value, options[(index + 1) % options.length]);
         } else if (button == 0) {
            this.toggleExpanded(value);
         }
      });
      this.label(label, value.getDescription(), x + PAD, centerY, drop.left - 20 - (x + PAD), value, ModernUi.TEXT);
      if (open) {
         boolean[] states = new boolean[options.length];
         for (int i = 0; i < options.length; i++) {
            states[i] = options[i].equals(selected);
         }
         this.chips(x + PAD, y + ROW - 2, x + width - PAD, labels(options), states, false, index -> {
            select(value, options[index]);
            this.expanded.remove(value);
         }, true);
      }
      return height;
   }

   private float multiRow(MultiOptionSetting setting, float x, float y, float width) {
      List<SelectableOption> options = new ArrayList<>();
      for (SelectableOption option : setting.getOptions()) {
         if (option.isVisible() && !option.getName().isEmpty()) {
            options.add(option);
         }
      }
      String[] names = new String[options.size()];
      boolean[] states = new boolean[options.size()];
      int count = 0;
      for (int i = 0; i < names.length; i++) {
         names[i] = pretty(options.get(i).getName());
         states[i] = options.get(i).isSelected();
         count += states[i] ? 1 : 0;
      }
      float chipsHeight = this.chips(x + PAD, 0, x + width - PAD, names, states, true, null, false);
      float height = 40 + chipsHeight + 14;
      if (!this.beginRow(x, y, width, height)) {
         return height;
      }
      ModernFont small = this.kit.regular(11);
      String summary = count + " of " + names.length + " selected";
      small.drawRight(summary, x + width - PAD, y + 23, ModernUi.FAINT);
      this.label(name(setting), setting.getDescription(), x + PAD, y + 23, width - 2 * PAD - small.width(summary) - 16, setting, ModernUi.TEXT);
      this.chips(x + PAD, y + 40, x + width - PAD, names, states, true, index -> {
         SelectableOption option = options.get(index);
         option.setSelected(!option.isSelected());
         setting.notifyValueChanged();
         setting.notifyUserChanged();
      }, true);
      return height;
   }

   /** Wrapping row of chips; returns its height. {@code check} reserves room for a check mark. */
   private float chips(float left, float top, float right, String[] labels, boolean[] selected, boolean check, IntConsumer click, boolean draw) {
      ModernFont font = this.kit.regular(12);
      float x = left;
      float y = top;
      for (int i = 0; i < labels.length; i++) {
         float chipWidth = Math.min(right - left, font.width(labels[i]) + 28 + (check ? 16 : 0));
         if (x > left && x + chipWidth > right) {
            x = left;
            y += CHIP_HEIGHT + CHIP_GAP;
         }
         if (draw) {
            Rect chip = new Rect(x, y, x + chipWidth, y + CHIP_HEIGHT);
            boolean on = selected != null && selected[i];
            boolean hovered = this.kit.hovered(chip);
            int fill = on ? ModernUi.withAlpha(ModernUi.ACCENT, hovered ? 0.28F : 0.2F) : hovered ? ModernUi.HOVER : ModernUi.CONTROL;
            ModernUi.outlined(chip.left, chip.top, chip.right, chip.bottom, 8, fill, on ? ModernUi.withAlpha(ModernUi.ACCENT, 0.75F) : ModernUi.BORDER);
            float textLeft = chip.left + 14;
            if (check) {
               if (on) {
                  ModernIcon.CHECK.draw(chip.left + 18, chip.centerY(), 12, 1.8F, ModernUi.ACCENT);
               } else {
                  ModernUi.outlined(chip.left + 12, chip.centerY() - 6, chip.left + 24, chip.centerY() + 6, 3, 0x00000000, 0x40FFFFFF);
               }
               textLeft += 16;
            }
            font.drawMiddle(font.fit(labels[i], chip.right - 14 - textLeft), textLeft, chip.centerY(), on || hovered ? ModernUi.TEXT : ModernUi.MUTED);
            if (click != null) {
               int index = i;
               this.kit.click(chip, (button, mouseX, mouseY) -> {
                  if (button == 0 || button == 1) {
                     click.accept(index);
                  }
               });
            }
         }
         x += chipWidth + CHIP_GAP;
      }
      return labels.length == 0 ? 0 : y - top + CHIP_HEIGHT;
   }

   private float keybindRow(KeybindSetting setting, float x, float y, float width) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      float centerY = y + ROW / 2.0F;
      boolean listening = this.bindingSetting == setting;
      String text = listening ? "Press a key…" : keyName(setting.getKeyCode());
      float buttonWidth = Math.max(96, this.kit.regular(12).width(text) + 46);
      Rect button = new Rect(x + width - PAD - buttonWidth, centerY - 15, x + width - PAD, centerY + 15);
      this.label(name(setting), setting.getDescription(), x + PAD, centerY, button.left - 20 - (x + PAD), setting, ModernUi.TEXT);
      this.bindButton(button, text, listening, "Esc removes the bind; a mouse button can be bound too.", (mouseButton, mouseX, mouseY) -> {
         this.finishEdit(true);
         this.bindingModule = false;
         this.bindingSetting = setting;
      });
      if (listening) {
         this.bindArea = button;
      }
      return ROW;
   }

   private float actionRow(ActionSetting action, float x, float y, float width) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      float centerY = y + ROW / 2.0F;
      boolean done = System.currentTimeMillis() - this.actionFlash.getOrDefault(action, 0L) < 700L;
      Rect button = new Rect(x + width - PAD - 84, centerY - 15, x + width - PAD, centerY + 15);
      boolean hovered = this.kit.hovered(button);
      int fill = done ? ModernUi.withAlpha(ModernUi.ENABLED, 0.24F) : hovered ? ModernUi.HOVER : ModernUi.CONTROL;
      ModernUi.outlined(button.left, button.top, button.right, button.bottom, 9, fill,
         done ? ModernUi.withAlpha(ModernUi.ENABLED, 0.6F) : ModernUi.BORDER);
      (done ? ModernIcon.CHECK : ModernIcon.PLAY).draw(button.left + 20, button.centerY(), 13, 1.6F, done ? 0xFF6FE3A0 : ModernUi.TEXT);
      this.kit.bold(12).drawMiddle(done ? "Done" : "Run", button.left + 36, button.centerY(), ModernUi.TEXT);
      this.label(name(action), action.getDescription(), x + PAD, centerY, button.left - 20 - (x + PAD), action, ModernUi.TEXT);
      this.kit.click(button, (mouseButton, mouseX, mouseY) -> {
         if (mouseButton == 0 && action.runAction()) {
            this.actionFlash.put(action, System.currentTimeMillis());
         }
      });
      return ROW;
   }

   private float textRow(TextLabelSetting setting, float x, float y, float width) {
      String text = setting.getText() == null ? name(setting) : setting.getText().replaceAll("§.", "");
      ModernFont font = this.kit.regular(12);
      List<String> lines = this.kit.wrap(font, text, width - 2 * PAD);
      float height = 24 + lines.size() * 16;
      if (!this.beginRow(x, y, width, height)) {
         return height;
      }
      for (int i = 0; i < lines.size(); i++) {
         font.drawMiddle(lines.get(i), x + PAD, y + 20 + i * 16, ModernUi.MUTED);
      }
      return height;
   }

   private float inputRow(TextInputSetting setting, float x, float y, float width) {
      if (!this.beginRow(x, y, width, ROW)) {
         return ROW;
      }
      float centerY = y + ROW / 2.0F;
      float fieldWidth = Math.max(150, Math.min(320, width * 0.42F));
      Rect field = new Rect(x + width - PAD - fieldWidth, centerY - 15, x + width - PAD, centerY + 15);
      this.label(name(setting), setting.getDescription(), x + PAD, centerY, field.left - 20 - (x + PAD), setting, ModernUi.TEXT);
      Key key = new Key(setting, "input");
      boolean editing = key.equals(this.editKey);
      boolean hovered = this.kit.hovered(field);
      ModernUi.outlined(field.left, field.top, field.right, field.bottom, 9, editing ? 0xFF1D1E24 : hovered ? ModernUi.HOVER : ModernUi.CONTROL,
         editing ? ModernUi.withAlpha(ModernUi.ACCENT, 0.85F) : ModernUi.BORDER);
      ModernFont font = this.kit.regular(12);
      if (editing) {
         this.editArea = field;
         String text = this.editText.toString();
         this.drawEditText(font, setting.isHidden() ? mask(text) : text, field, false);
      } else {
         String value = setting.getValue() == null ? "" : setting.getValue();
         if (value.isEmpty()) {
            font.drawMiddle("Empty", field.left + 10, field.centerY(), ModernUi.FAINT);
         } else {
            font.drawMiddle(font.fit(setting.isHidden() ? mask(value) : value, field.width() - 20), field.left + 10, field.centerY(), ModernUi.TEXT);
         }
      }
      this.kit.click(field, (button, mouseX, mouseY) -> {
         if (button == 0 && !key.equals(this.editKey)) {
            this.beginEdit(key, setting.getValue(), false, true, setting::setValue);
         }
      });
      return ROW;
   }

   /** Draws a setting type without a native row through its Legacy renderer, in window pixels. */
   private float legacyRow(Setting setting, float x, float y, float width) {
      float scale = this.kit.scale;
      int pixelWidth = Math.round((width - 2 * PAD) * scale);
      int pixelHeight = setting.getHeight();
      if (pixelHeight <= 0) {
         // Some Legacy settings only learn their height while rendering.
         this.measureLegacy(setting, pixelWidth);
         pixelHeight = setting.getHeight();
         if (pixelHeight <= 0) {
            return 0;
         }
      }
      float height = pixelHeight / scale + 16;
      if (!this.beginRow(x, y, width, height)) {
         return height;
      }
      float originX = x + PAD;
      float originY = y + 10;
      this.legacyOrigins.put(setting, new float[] {originX, originY});
      boolean pointer = !this.kit.blocked && this.kit.drag == null;
      int mouseX = pointer ? Math.round((this.kit.mouseX - originX) * scale) : -100000;
      int mouseY = pointer ? Math.round((this.kit.mouseY - originY) * scale) : -100000;
      GlStateManager.pushMatrix();
      try {
         GlStateManager.translate(originX, originY, 0);
         GlStateManager.scale(1.0F / scale, 1.0F / scale, 1.0F);
         setting.render(mouseX, mouseY, 0, 0, pixelWidth, 100000, FontManager.consolas30, true);
      } finally {
         GlStateManager.popMatrix();
         GlStateManager.enableBlend();
         GlStateManager.color(1, 1, 1, 1);
         this.kit.restoreClip();
      }
      return height;
   }

   /** Renders a Legacy setting with colour writes off so it computes its height. */
   private void measureLegacy(Setting setting, int pixelWidth) {
      GlStateManager.pushMatrix();
      GlStateManager.colorMask(false, false, false, false);
      try {
         setting.render(-100000, -100000, 0, 0, pixelWidth, 100000, FontManager.consolas30, true);
      } finally {
         GlStateManager.colorMask(true, true, true, true);
         GlStateManager.popMatrix();
         GlStateManager.enableBlend();
         GlStateManager.color(1, 1, 1, 1);
         this.kit.restoreClip();
      }
   }

   // ------------------------------------------------------------------ colours

   private float colorRow(ColorSetting color, float x, float y, float width) {
      boolean custom = color.getParentModule() instanceof CustomClientColor;
      if (custom && color.isClientColorEnabled()) {
         color.setClientColorEnabled(false);
      }
      boolean open = this.expanded.contains(color);
      ColorMode mode = colorMode(color);
      List<NumberSpec> params = this.colorParams(color, mode);
      float editorHeight = open ? this.colorEditor(color, mode, params, x + PAD, y + ROW, width - 2 * PAD, false) : 0;
      float height = ROW + editorHeight;
      if (!this.beginRow(x, y, width, height)) {
         return height;
      }
      float centerY = y + ROW / 2.0F;
      float right = x + width - PAD;
      Rect header = new Rect(x, y, x + width, y + ROW);
      boolean hovered = this.kit.hovered(header);
      Rect swatch = new Rect(right - 44, centerY - 12, right, centerY + 12);
      ModernUi.control(swatch.left, swatch.top, swatch.right, swatch.bottom, 7, 0xFF2E3037);
      ModernUi.outlined(swatch.left, swatch.top, swatch.right, swatch.bottom, 7, color.getColorInt(0), 0x33FFFFFF);
      float turn = this.kit.animate(new Key(color, "open"), open ? 1 : 0, 18);
      ModernGuiKit.chevron(swatch.left - 14, centerY, 10, turn, 1.5F, hovered ? ModernUi.TEXT : ModernUi.MUTED);
      ModernFont small = this.kit.regular(11.5F);
      String detail = mode == ColorMode.STATIC ? hex(color.getPrimaryHsb(), color.getPrimaryAlpha()) : mode.label;
      small.drawRight(detail, swatch.left - 28, centerY, ModernUi.MUTED);
      this.label(name(color), color.getDescription(), x + PAD, centerY, swatch.left - 44 - small.width(detail) - (x + PAD), color, ModernUi.TEXT);
      this.kit.click(header, (button, mouseX, mouseY) -> this.toggleExpanded(color));
      if (open) {
         this.colorEditor(color, mode, params, x + PAD, y + ROW, width - 2 * PAD, true);
      }
      return height;
   }

   /** Picker, effect switch and effect options of an open colour row; returns the height. */
   private float colorEditor(ColorSetting color, ColorMode mode, List<NumberSpec> params, float left, float top, float width, boolean draw) {
      float y = top + 2;
      if (draw) {
         this.picker(primaryTarget(color), new Key(color, "primary"), left, y, width);
      }
      y += PICKER_HEIGHT + 16;

      if (draw) {
         ModernFont font = this.kit.regular(12);
         List<ColorMode> modes = new ArrayList<>(Arrays.asList(ColorMode.values()));
         if (color.getParentModule() instanceof CustomClientColor) {
            modes.remove(ColorMode.CLIENT);
         }
         float barWidth = 6;
         for (ColorMode option : modes) {
            barWidth += font.width(option.label) + 24;
         }
         Rect bar = new Rect(left, y, left + Math.min(width, barWidth), y + 32);
         ModernUi.control(bar.left, bar.top, bar.right, bar.bottom, 10, ModernUi.CONTROL);
         float segmentX = bar.left + 3;
         for (ColorMode option : modes) {
            float segmentWidth = font.width(option.label) + 24;
            Rect segment = new Rect(segmentX, bar.top + 3, segmentX + segmentWidth, bar.bottom - 3);
            boolean selected = option == mode;
            boolean hovered = this.kit.hovered(segment);
            if (selected) {
               ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0xFF373941);
            } else if (hovered) {
               ModernUi.control(segment.left, segment.top, segment.right, segment.bottom, 8, 0x0FFFFFFF);
            }
            (selected ? this.kit.bold(12) : font).drawCentered(option.label, segment.centerX(), segment.centerY(),
               selected || hovered ? ModernUi.TEXT : ModernUi.MUTED);
            this.kit.click(segment, (button, mouseX, mouseY) -> setColorMode(color, option));
            segmentX += segmentWidth;
         }
      }
      y += 32 + 8;

      for (NumberSpec param : params) {
         if (draw) {
            if (this.kit.hovered(left, y, left + width, y + 38)) {
               this.hoveredNumber = param;
            }
            this.numberLine(param, null, left, left + width, y + 19, 12, ModernUi.MUTED);
         }
         y += 38;
      }

      if (mode == ColorMode.FADE) {
         y += 6;
         if (draw) {
            this.kit.bold(10).drawMiddle("FADE COLOR", left, y + 7, ModernUi.FAINT);
         }
         y += 20;
         if (draw) {
            this.picker(fadeTarget(color), new Key(color, "fade"), left, y, width);
         }
         y += PICKER_HEIGHT;
      }
      return y - top + 16;
   }

   private void picker(ColorTarget target, Key key, float left, float top, float width) {
      float[] hsb = target.hsb();
      int alpha = target.alpha();
      float svWidth = Math.max(120, Math.min(220, width - 220));
      Rect sv = new Rect(left, top, left + svWidth, top + PICKER_HEIGHT);
      Rect hue = new Rect(sv.right + 12, top, sv.right + 26, sv.bottom);
      Rect fade = new Rect(hue.right + 10, top, hue.right + 24, sv.bottom);
      Key svKey = new Key(key, "sv");
      Key hueKey = new Key(key, "hue");
      Key alphaKey = new Key(key, "alpha");
      this.areas.put(svKey, sv);
      this.areas.put(hueKey, hue);
      this.areas.put(alphaKey, fade);

      int pure = 0xFF000000 | Color.HSBtoRGB(hsb[0], 1, 1);
      ModernUi.gradient(sv.left, sv.top, sv.right, sv.bottom, 0xFFFFFFFF, pure, pure, 0xFFFFFFFF);
      ModernUi.gradient(sv.left, sv.top, sv.right, sv.bottom, 0x00000000, 0x00000000, 0xFF000000, 0xFF000000);
      ModernUi.outlined(sv.left, sv.top, sv.right, sv.bottom, 3, 0x00000000, 0x26FFFFFF);
      float knobX = sv.left + hsb[1] * sv.width();
      float knobY = sv.top + (1 - hsb[2]) * sv.height();
      ModernUi.ring(knobX, knobY, 6.5F, 2.6F, 0x73000000);
      ModernUi.ring(knobX, knobY, 6, 1.7F, 0xFFFFFFFF);

      for (int i = 0; i < 6; i++) {
         float from = hue.top + hue.height() * i / 6.0F;
         float to = hue.top + hue.height() * (i + 1) / 6.0F;
         int start = 0xFF000000 | Color.HSBtoRGB(i / 6.0F, 1, 1);
         int end = 0xFF000000 | Color.HSBtoRGB((i + 1) / 6.0F, 1, 1);
         ModernUi.gradient(hue.left, from, hue.right, to, start, start, end, end);
      }
      ModernUi.outlined(hue.left, hue.top, hue.right, hue.bottom, 3, 0x00000000, 0x26FFFFFF);
      this.marker(hue, hsb[0], pure);

      int opaque = 0xFF000000 | Color.HSBtoRGB(hsb[0], hsb[1], hsb[2]);
      for (float cellY = fade.top; cellY < fade.bottom; cellY += 7) {
         for (float cellX = fade.left; cellX < fade.right; cellX += 7) {
            boolean dark = ((int)((cellX - fade.left) / 7) + (int)((cellY - fade.top) / 7)) % 2 == 0;
            int cell = dark ? 0xFF2E3037 : 0xFF4A4C55;
            ModernUi.gradient(cellX, cellY, Math.min(cellX + 7, fade.right), Math.min(cellY + 7, fade.bottom), cell, cell, cell, cell);
         }
      }
      ModernUi.gradient(fade.left, fade.top, fade.right, fade.bottom, opaque, opaque, opaque & 0xFFFFFF, opaque & 0xFFFFFF);
      ModernUi.outlined(fade.left, fade.top, fade.right, fade.bottom, 3, 0x00000000, 0x26FFFFFF);
      this.marker(fade, 1 - alpha / 255.0F, opaque);

      float infoLeft = fade.right + 22;
      if (left + width - infoLeft >= 110) {
         ModernUi.control(infoLeft, top, infoLeft + 56, top + 56, 12, 0xFF2E3037);
         ModernUi.outlined(infoLeft, top, infoLeft + 56, top + 56, 12, ModernUi.withAlpha(opaque, alpha / 255.0F), 0x33FFFFFF);
         this.kit.bold(13).drawMiddle(hex(hsb, 255), infoLeft, top + 76, ModernUi.TEXT);
         ModernFont small = this.kit.regular(11.5F);
         small.drawMiddle("RGB " + (opaque >> 16 & 255) + ", " + (opaque >> 8 & 255) + ", " + (opaque & 255), infoLeft, top + 96, ModernUi.MUTED);
         small.drawMiddle("Opacity " + Math.round(alpha / 2.55F) + "%", infoLeft, top + 114, ModernUi.MUTED);
      }

      this.kit.click(sv.inset(-4, -4), (button, mouseX, mouseY) -> {
         if (button == 0) {
            this.startDrag(svKey, (dragX, dragY) -> {
               Rect area = this.areas.getOrDefault(svKey, sv);
               float[] current = target.hsb();
               target.apply(current[0], fraction(dragX, area.left, area.right), 1 - fraction(dragY, area.top, area.bottom), target.alpha());
            }, mouseX, mouseY);
         }
      });
      this.kit.click(hue.inset(-3, -4), (button, mouseX, mouseY) -> {
         if (button == 0) {
            this.startDrag(hueKey, (dragX, dragY) -> {
               Rect area = this.areas.getOrDefault(hueKey, hue);
               float[] current = target.hsb();
               target.apply(Math.min(0.999F, fraction(dragY, area.top, area.bottom)), current[1], current[2], target.alpha());
            }, mouseX, mouseY);
         }
      });
      this.kit.click(fade.inset(-3, -4), (button, mouseX, mouseY) -> {
         if (button == 0) {
            this.startDrag(alphaKey, (dragX, dragY) -> {
               Rect area = this.areas.getOrDefault(alphaKey, fade);
               float[] current = target.hsb();
               target.apply(current[0], current[1], current[2], Math.round(255 * (1 - fraction(dragY, area.top, area.bottom))));
            }, mouseX, mouseY);
         }
      });
   }

   private void marker(Rect bar, float fraction, int color) {
      float y = bar.top + bar.height() * Math.max(0, Math.min(1, fraction));
      ModernUi.shadow(bar.left - 3, y - 4, bar.right + 3, y + 4, 3, 3, 0x66000000);
      ModernUi.control(bar.left - 3, y - 3.5F, bar.right + 3, y + 3.5F, 3, 0xFFFFFFFF);
      ModernUi.control(bar.left - 1.5F, y - 2, bar.right + 1.5F, y + 2, 2, color);
   }

   private static ColorMode colorMode(ColorSetting color) {
      if (color.isRainbowEnabled()) {
         return ColorMode.RAINBOW;
      } else if (color.isFadeEnabled()) {
         return ColorMode.FADE;
      } else if (color.isAstolfoEnabled()) {
         return ColorMode.ASTOLFO;
      }
      return color.isClientColorEnabled() ? ColorMode.CLIENT : ColorMode.STATIC;
   }

   private static void setColorMode(ColorSetting color, ColorMode mode) {
      color.setRainbowEnabled(mode == ColorMode.RAINBOW);
      color.setFadeEnabled(mode == ColorMode.FADE);
      color.setAstolfoEnabled(mode == ColorMode.ASTOLFO);
      color.setClientColorEnabled(mode == ColorMode.CLIENT && !(color.getParentModule() instanceof CustomClientColor));
      color.notifyValueChanged();
      color.notifyUserChanged();
   }

   private List<NumberSpec> colorParams(ColorSetting color, ColorMode mode) {
      List<NumberSpec> params = new ArrayList<>();
      switch (mode) {
         case RAINBOW:
            params.add(colorParam(color, "rainbow-speed", "Speed", 1, 200, color::getRainbowSpeed, color::setRainbowSpeed));
            params.add(colorParam(color, "rainbow-distance", "Distance", 0, 200, color::getRainbowDistance, color::setRainbowDistance));
            break;
         case FADE:
            params.add(colorParam(color, "fade-speed", "Speed", 1, 200, color::getFadeSpeed, color::setFadeSpeed));
            params.add(colorParam(color, "fade-distance", "Distance", 0, 200, color::getFadeDistance, color::setFadeDistance));
            break;
         case ASTOLFO:
            params.add(colorParam(color, "astolfo-speed", "Speed", 1, 200, color::getAstolfoSpeed, color::setAstolfoSpeed));
            params.add(colorParam(color, "astolfo-distance", "Distance", 0, 200, color::getAstolfoDistance, color::setAstolfoDistance));
            break;
         case CLIENT:
            params.add(colorParam(color, "client-alpha", "Opacity", 1, 255, color::getClientColorAlphaValue,
               value -> color.setClientColorAlpha(Math.max(1, Math.min(255, (int)Math.round(value))))));
            break;
         default:
            break;
      }
      return params;
   }

   private interface DoubleGetter {
      double get();
   }

   private interface DoubleSetter {
      void set(double value);
   }

   private static NumberSpec colorParam(ColorSetting color, String part, String label, double min, double max, DoubleGetter getter, DoubleSetter setter) {
      return new NumberSpec(new Key(color, part), label, min, max, 0, new NumberAccess() {
         @Override
         public double get() {
            return getter.get();
         }

         @Override
         public void set(double value) {
            if (value != getter.get()) {
               setter.set(value);
               color.notifyValueChanged();
               color.notifyUserChanged();
            }
         }
      });
   }

   private static ColorTarget primaryTarget(ColorSetting color) {
      return new ColorTarget() {
         @Override
         public float[] hsb() {
            return color.getPrimaryHsb();
         }

         @Override
         public int alpha() {
            return color.getPrimaryAlpha();
         }

         @Override
         public void apply(float hue, float saturation, float brightness, int alpha) {
            float[] next = {hue, saturation, brightness};
            int clamped = Math.max(0, Math.min(255, alpha));
            if (Arrays.equals(next, color.getPrimaryHsb()) && clamped == color.getPrimaryAlpha()) {
               return;
            }
            Color rgb = new Color(Color.HSBtoRGB(hue, saturation, brightness));
            color.setPrimaryColor(new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), clamped));
            // Converting back to HSB loses the hue at zero saturation or brightness; keep what the user picked.
            System.arraycopy(next, 0, color.getPrimaryHsb(), 0, 3);
            color.notifyValueChanged();
            color.notifyUserChanged();
         }
      };
   }

   private static ColorTarget fadeTarget(ColorSetting color) {
      return new ColorTarget() {
         @Override
         public float[] hsb() {
            return color.getFadeHsb();
         }

         @Override
         public int alpha() {
            return color.getFadeAlpha();
         }

         @Override
         public void apply(float hue, float saturation, float brightness, int alpha) {
            float[] next = {hue, saturation, brightness};
            int clamped = Math.max(0, Math.min(255, alpha));
            if (Arrays.equals(next, color.getFadeHsb()) && clamped == color.getFadeAlpha()) {
               return;
            }
            Color rgb = new Color(Color.HSBtoRGB(hue, saturation, brightness));
            color.setFadeColor(new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), clamped));
            System.arraycopy(next, 0, color.getFadeHsb(), 0, 3);
            color.notifyValueChanged();
            color.notifyUserChanged();
         }
      };
   }

   // ------------------------------------------------------------------ value changes

   private NumberSpec doubleSpec(DoubleValue value) {
      return new NumberSpec(value, name(value), value.getMinValue(), value.getMaxValue(), value.getDecimalPlaces(), new NumberAccess() {
         @Override
         public double get() {
            return value.getValue();
         }

         @Override
         public void set(double next) {
            if (next != value.getValue()) {
               value.notifyValueChanged();
               value.notifyUserChanged();
            }
            value.setValue(next);
         }
      });
   }

   /** Mirrors the Legacy range slider: moving one end past the other drags it along. */
   private static void setRangeMin(RangeSetting range, double value) {
      double rounded = round(value, range.getDecimalPlaces());
      if (rounded != range.min.getValue()) {
         range.min.notifyValueChanged();
         range.min.notifyUserChanged();
      }
      range.setMinValue(rounded);
      if (range.getMinValue() > range.getMaxValue()) {
         range.setMaxValue(rounded);
      }
   }

   private static void setRangeMax(RangeSetting range, double value) {
      double rounded = round(value, range.getDecimalPlaces());
      if (rounded != range.max.getValue()) {
         range.max.notifyValueChanged();
         range.max.notifyUserChanged();
      }
      range.setMaxValue(rounded);
      if (range.getMinValue() > range.getMaxValue()) {
         range.setMinValue(rounded);
      }
   }

   private static void select(StringValue value, String option) {
      if (!option.equals(value.getSelectedValue())) {
         value.notifyUserChanged();
         value.setSelectedValue(option);
      }
   }

   private void applyTyped(NumberSpec spec, String text) {
      Double value = parse(text);
      if (value != null) {
         spec.access.set(round(value, spec.decimals));
      }
   }

   private void step(NumberSpec spec, int direction) {
      double amount = direction / Math.pow(10.0, Math.min(spec.decimals, 3));
      double next = round(spec.access.get() + amount, spec.decimals);
      if (next >= spec.min && next <= spec.max) {
         spec.access.set(next);
      }
   }

   @SuppressWarnings("unchecked")
   private void resetAll() {
      for (Setting setting : (Iterable<Setting>)Augustus.getInstance().getSettingManager().getSettings()) {
         if (setting.getParentModule() == this.module) {
            setting.resetToDefault();
         }
      }
   }

   private void toggleExpanded(Object owner) {
      if (!this.expanded.remove(owner)) {
         this.expanded.add(owner);
      }
   }

   private void startDrag(Object key, ModernGuiKit.Drag drag, float mouseX, float mouseY) {
      this.finishEdit(true);
      this.dragKey = key;
      drag.update(mouseX, mouseY);
      this.kit.drag = drag;
   }

   private void notice(String text) {
      this.notice = text;
      this.noticeUntil = System.currentTimeMillis() + 2200L;
   }

   // ------------------------------------------------------------------ visibility

   /** Same rule as the Legacy settings panel: hidden options and config-managed options stay hidden. */
   private boolean shown(Setting setting) {
      setting.setCachedVisible(setting.isVisible());
      if (!setting.isVisible()) {
         return false;
      }
      if (!setting.isVisualOnly() && this.module.isLoadFromConfig() && !Augustus.getInstance().isConfigEditingEnabled()) {
         return false;
      }
      return !(setting instanceof SettingGroup) || !this.visible(((SettingGroup)setting).getChildren()).isEmpty();
   }

   private List<Setting> visible(List<?> settings) {
      List<Setting> result = new ArrayList<>();
      for (Object entry : settings) {
         Setting setting = (Setting)entry;
         if (this.shown(setting)) {
            result.add(setting);
         }
      }
      return result;
   }

   private boolean hasConfigManaged(List<?> settings) {
      for (Object entry : settings) {
         Setting setting = (Setting)entry;
         if (!setting.isVisible()) {
            continue;
         }
         if (setting instanceof SettingGroup ? this.hasConfigManaged(((SettingGroup)setting).getChildren()) : !setting.isVisualOnly()) {
            return true;
         }
      }
      return false;
   }

   private boolean legacyFocused() {
      return anyFocused(this.legacyOrigins.keySet());
   }

   /** Mirrors Legacy's focus check, which also looks inside groups and lists. */
   private static boolean anyFocused(Iterable<?> settings) {
      for (Object entry : settings) {
         Setting setting = (Setting)entry;
         if (!setting.isVisible()) {
            continue;
         }
         if (setting.isFocused()) {
            return true;
         }
         if (setting instanceof SettingGroup && anyFocused(((SettingGroup)setting).getChildren())
            || setting instanceof DynamicSettingList && anyFocused(((DynamicSettingList)setting).getEntries())) {
            return true;
         }
      }
      return false;
   }

   // ------------------------------------------------------------------ input

   /** Handles clicks that must win over the normal widgets. Returns true when the click was used. */
   boolean interceptClick(float mouseX, float mouseY, int button) throws IOException {
      if (this.module == null) {
         return false;
      }
      if (this.bindingModule || this.bindingSetting != null) {
         // Like the Legacy binder: another click on the bind button or any extra mouse button binds that button.
         boolean bind = button > 1 || this.bindArea != null && this.bindArea.contains(mouseX, mouseY);
         if (bind && this.bindingModule) {
            this.module.setKeyCode(10000 + button);
         } else if (bind) {
            this.bindingSetting.setKeyCode(10000 + button);
         }
         this.bindingModule = false;
         this.bindingSetting = null;
         return true;
      }
      if (this.editKey != null && (this.editArea == null || !this.editArea.contains(mouseX, mouseY))) {
         this.finishEdit(true);
      }
      boolean inside = this.body != null && this.body.contains(mouseX, mouseY);
      for (Map.Entry<Setting, float[]> entry : new ArrayList<>(this.legacyOrigins.entrySet())) {
         int x = inside ? Math.round((mouseX - entry.getValue()[0]) * this.kit.scale) : -100000;
         int y = inside ? Math.round((mouseY - entry.getValue()[1]) * this.kit.scale) : -100000;
         if (entry.getKey().mouseClicked(x, y, button)) {
            return true;
         }
      }
      return false;
   }

   void mouseReleased(float mouseX, float mouseY, int button) {
      this.dragKey = null;
      for (Map.Entry<Setting, float[]> entry : new ArrayList<>(this.legacyOrigins.entrySet())) {
         entry.getKey().mouseReleased(Math.round((mouseX - entry.getValue()[0]) * this.kit.scale),
            Math.round((mouseY - entry.getValue()[1]) * this.kit.scale), button);
      }
   }

   void mouseClickMove(float mouseX, float mouseY, int button, long elapsed) {
      for (Map.Entry<Setting, float[]> entry : new ArrayList<>(this.legacyOrigins.entrySet())) {
         entry.getKey().mouseClickMove(Math.round((mouseX - entry.getValue()[0]) * this.kit.scale),
            Math.round((mouseY - entry.getValue()[1]) * this.kit.scale), button, elapsed);
      }
   }

   void scrollBy(float amount) {
      if (GuiScreen.isCtrlKeyDown() && this.hoveredNumber != null) {
         this.step(this.hoveredNumber, amount < 0 ? 1 : -1);
         return;
      }
      this.scroll.scrollBy(amount);
   }

   /** Returns true when the key was used by this page. */
   boolean keyTyped(char character, int key) throws IOException {
      if (this.module == null) {
         return false;
      }
      if (this.bindingModule || this.bindingSetting != null) {
         if (key == 0) {
            return true;
         }
         if (this.bindingModule) {
            this.module.setKeyCode(key == Keyboard.KEY_ESCAPE ? 0 : key);
         } else {
            this.bindingSetting.setKeyCode(key == Keyboard.KEY_ESCAPE ? -1 : key);
         }
         this.bindingModule = false;
         this.bindingSetting = null;
         return true;
      }
      if (this.editKey != null) {
         this.editKeyTyped(character, key);
         return true;
      }

      boolean legacyFocused = this.legacyFocused();
      for (Setting setting : new ArrayList<>(this.legacyOrigins.keySet())) {
         setting.keyTyped(character, key);
      }
      if (legacyFocused) {
         return true;
      }
      if (key == Keyboard.KEY_ESCAPE && !this.expanded.isEmpty()) {
         // Close open dropdowns and colour editors before leaving the page.
         this.expanded.clear();
         return true;
      }

      if (GuiScreen.isCtrlKeyDown() && (key == Keyboard.KEY_C || key == Keyboard.KEY_X || key == Keyboard.KEY_V) && Display.isActive()
         && !TextFieldComponent.anyFieldFocused) {
         this.clipboard(key == Keyboard.KEY_V);
         return true;
      }
      if (this.hoveredNumber != null && (key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT)) {
         this.step(this.hoveredNumber, key == Keyboard.KEY_LEFT ? -1 : 1);
         return true;
      }
      return false;
   }

   private void clipboard(boolean paste) {
      if (!Augustus.getInstance().isConfigEditingEnabled()) {
         this.notice("Turn on config editing to copy or paste options");
         return;
      }
      boolean success = paste ? ClipboardConfigCodec.importModule(this.module) : ClipboardConfigCodec.exportModule(this.module);
      if (success) {
         this.notice(paste ? "Options pasted from the clipboard" : "Options copied to the clipboard");
      } else {
         ClientSounds.playSound(ClientSounds.AUGUSTUS_TEXTURE6);
         ChatUtil.sendChat("Failed to " + (paste ? "import " : "export ") + this.module.getName() + " to clipboard");
      }
   }

   private void beginEdit(Object key, String initial, boolean numeric, boolean live, Consumer<String> commit) {
      this.finishEdit(true);
      this.bindingModule = false;
      this.bindingSetting = null;
      this.editKey = key;
      this.editNumeric = numeric;
      this.editLive = live;
      this.editCommit = commit;
      this.editText.setLength(0);
      this.editText.append(initial == null ? "" : initial);
      this.editFresh = numeric;
   }

   private void finishEdit(boolean commit) {
      if (this.editKey == null) {
         return;
      }
      Consumer<String> target = this.editCommit;
      String text = this.editText.toString();
      this.editKey = null;
      this.editCommit = null;
      this.editArea = null;
      if (commit && target != null) {
         target.accept(text);
      }
   }

   private void editKeyTyped(char character, int key) {
      switch (key) {
         case Keyboard.KEY_ESCAPE:
            // Numbers are only applied on confirm; text inputs are already live.
            this.finishEdit(!this.editNumeric);
            return;
         case Keyboard.KEY_RETURN:
         case Keyboard.KEY_NUMPADENTER:
         case Keyboard.KEY_TAB:
            this.finishEdit(true);
            return;
         case Keyboard.KEY_BACK:
            if (this.editFresh) {
               this.editText.setLength(0);
            } else if (this.editText.length() > 0) {
               if (GuiScreen.isCtrlKeyDown()) {
                  String text = this.editText.toString().replaceAll("\\s+$", "");
                  this.editText.setLength(Math.max(0, text.lastIndexOf(' ') + 1));
               } else {
                  this.editText.setLength(this.editText.length() - 1);
               }
            }
            this.editFresh = false;
            this.editChanged();
            return;
         default:
            break;
      }
      if (GuiScreen.isKeyComboCtrlV(key)) {
         this.insert(GuiScreen.getClipboardString());
      } else if (GuiScreen.isKeyComboCtrlC(key)) {
         if (!(this.editKey instanceof Key && ((Key)this.editKey).owner instanceof TextInputSetting
            && ((TextInputSetting)((Key)this.editKey).owner).isHidden())) {
            GuiScreen.setClipboardString(this.editText.toString());
         }
      } else if (GuiScreen.isKeyComboCtrlA(key)) {
         this.editFresh = true;
      } else {
         this.insert(String.valueOf(character));
      }
   }

   private void insert(String text) {
      if (text == null) {
         return;
      }
      StringBuilder accepted = new StringBuilder();
      for (char character : text.toCharArray()) {
         boolean allowed = this.editNumeric ? "0123456789.-eE".indexOf(character) >= 0 : ChatAllowedCharacters.isAllowedCharacter(character);
         if (allowed) {
            accepted.append(character);
         }
      }
      if (accepted.length() == 0) {
         return;
      }
      if (this.editFresh) {
         this.editText.setLength(0);
         this.editFresh = false;
      }
      this.editText.append(accepted);
      int limit = this.editNumeric ? 24 : 256;
      if (this.editText.length() > limit) {
         this.editText.setLength(limit);
      }
      this.editChanged();
   }

   private void editChanged() {
      if (this.editLive && this.editCommit != null) {
         this.editCommit.accept(this.editText.toString());
      }
   }

   // ------------------------------------------------------------------ formatting

   static String name(Setting setting) {
      return pretty(setting.getDisplayName());
   }

   /** Turns config names such as "MinCPS" or "Text_1" into readable labels; names with spaces stay as they are. */
   static String pretty(String raw) {
      if (raw == null) {
         return "";
      }
      String text = raw.replace('_', ' ').trim();
      if (text.isEmpty()) {
         return text;
      }
      if (text.indexOf(' ') < 0) {
         StringBuilder out = new StringBuilder(text.length() + 8);
         for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (i > 0 && Character.isUpperCase(character)) {
               char previous = text.charAt(i - 1);
               boolean nextLower = i + 1 < text.length() && Character.isLowerCase(text.charAt(i + 1));
               if (Character.isLowerCase(previous) || Character.isUpperCase(previous) && nextLower) {
                  out.append(' ');
               }
            }
            out.append(character);
         }
         text = out.toString();
      }
      return Character.toUpperCase(text.charAt(0)) + text.substring(1);
   }

   private static String[] labels(String[] options) {
      String[] labels = new String[options.length];
      for (int i = 0; i < options.length; i++) {
         labels[i] = pretty(options[i]);
      }
      return labels;
   }

   private static String keyName(int code) {
      return code <= 0 ? "None" : KeyboardInputUtil.getKeyDisplayName(code);
   }

   private static String mask(String text) {
      StringBuilder out = new StringBuilder(text.length());
      for (int i = 0; i < text.length(); i++) {
         out.append('•');
      }
      return out.toString();
   }

   private static String hex(float[] hsb, int alpha) {
      String hex = String.format(Locale.ROOT, "#%06X", Color.HSBtoRGB(hsb[0], hsb[1], hsb[2]) & 0xFFFFFF);
      return alpha < 255 ? hex + "  " + Math.round(alpha / 2.55F) + "%" : hex;
   }

   static String format(double value, int decimals) {
      if (Double.isNaN(value) || Double.isInfinite(value) || Math.abs(value) >= 1.0E12) {
         return String.valueOf(value);
      }
      if (decimals <= 0) {
         return String.valueOf(Math.round(value));
      }
      return String.format(Locale.ROOT, "%." + Math.min(decimals, 8) + "f", value);
   }

   static double round(double value, int decimals) {
      if (decimals <= 0) {
         // Same as Legacy (DoubleValue / SliderComponent): whole numbers are truncated.
         return (int)value;
      }
      double factor = Math.pow(10.0, decimals);
      return Math.round(value * factor) / factor;
   }

   private static Double parse(String text) {
      try {
         double value = Double.parseDouble(text.trim());
         return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
      } catch (NumberFormatException e) {
         return null;
      }
   }

   private static float fraction(double value, double min, double max) {
      if (max <= min) {
         return 0;
      }
      return (float)Math.max(0, Math.min(1, (value - min) / (max - min)));
   }

   private static float fraction(float position, float start, float end) {
      return end <= start ? 0 : Math.max(0, Math.min(1, (position - start) / (end - start)));
   }
}
