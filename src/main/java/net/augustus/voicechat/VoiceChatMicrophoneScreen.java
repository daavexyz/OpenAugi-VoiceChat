package net.augustus.voicechat;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

final class VoiceChatMicrophoneScreen extends GuiScreen {
    private static final int PREVIOUS = -1;
    private static final int NEXT = -2;
    private static final int BACK = -3;
    private final String selected;
    private final Consumer<VoiceChatDevices.Device> onSelect;
    private List<VoiceChatDevices.Device> devices = VoiceChatDevices.javaSoundDevices(true);
    private CompletableFuture<List<VoiceChatDevices.Device>> scan;
    private int refreshTicks;
    private int page;
    private boolean rebuild;
    private int rows;
    private int top;

    VoiceChatMicrophoneScreen(VoiceChatScreen parent, String selected, Consumer<VoiceChatDevices.Device> onSelect) {
        super(parent);
        this.selected = selected;
        this.onSelect = onSelect;
    }

    @Override
    public void initGui() {
        rows = Math.max(2, Math.min(7, (height - 72) / 22));
        top = Math.max(7, (height - rows * 22 - 60) / 2);
        updateButtons();
        if (scan == null) {
            startScan();
        }
    }

    @Override
    public void updateScreen() {
        if (scan != null && scan.isDone()) {
            List<VoiceChatDevices.Device> updated = scan.getNow(devices);
            scan = null;
            if (!sameSources(updated)) {
                devices = updated;
                updateButtons();
            }
        }
        if (--refreshTicks <= 0 && scan == null) {
            startScan();
        }
    }

    private boolean sameSources(List<VoiceChatDevices.Device> updated) {
        if (updated.size() != devices.size()) {
            return false;
        }
        for (int i = 0; i < devices.size(); i++) {
            VoiceChatDevices.Device current = devices.get(i);
            VoiceChatDevices.Device fresh = updated.get(i);
            if (!current.id.equals(fresh.id) || !current.label.equals(fresh.label)) {
                return false;
            }
        }
        return true;
    }

    private void startScan() {
        refreshTicks = 40;
        scan = CompletableFuture.supplyAsync(() -> VoiceChatDevices.list(true)).exceptionally(error -> VoiceChatDevices.javaSoundDevices(true));
    }

    private void updateButtons() {
        buttonList.clear();
        int panelWidth = Math.min(320, width - 18);
        int left = (width - panelWidth) / 2;
        page = Math.max(0, Math.min(page, (devices.size() - 1) / rows));
        int start = page * rows;
        for (int i = start; i < Math.min(devices.size(), start + rows); i++) {
            VoiceChatDevices.Device device = devices.get(i);
            VoiceChatScreen.Control source = new VoiceChatScreen.Control(i, left, top + 26 + (i - start) * 22, panelWidth, device.label);
            source.selected = device.id.equals(selected);
            buttonList.add(source);
        }
        int bottom = top + 33 + rows * 22;
        GuiButton previous = new VoiceChatScreen.Control(PREVIOUS, left, bottom, 32, "<");
        GuiButton next = new VoiceChatScreen.Control(NEXT, left + panelWidth - 32, bottom, 32, ">");
        previous.enabled = page > 0;
        next.enabled = start + rows < devices.size();
        buttonList.add(previous);
        buttonList.add(new VoiceChatScreen.Control(BACK, (width - 100) / 2, bottom, 100, "Back"));
        buttonList.add(next);
    }

    @Override
    public void actionPerformed(GuiButton button) {
        if (button.id == PREVIOUS || button.id == NEXT) {
            page += button.id == PREVIOUS ? -1 : 1;
            rebuild = true;
        } else {
            if (button.id >= 0) {
                onSelect.accept(devices.get(button.id));
            }
            mc.displayGuiScreen(parentScreen);
        }
    }

    @Override
    public void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parentScreen);
        } else {
            super.keyTyped(character, key);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (rebuild) {
            rebuild = false;
            updateButtons();
        }
        drawDefaultBackground();
        int panelWidth = Math.min(320, width - 18) + 10;
        VoiceChatScreen.drawPanel(mc, (width - panelWidth) / 2, top, panelWidth, rows * 22 + 56);
        drawCenteredString(fontRendererObj, "Select a microphone", width / 2, top + 9, VoiceChatScreen.TEXT);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
