package net.augustus.commands.impl;

import net.augustus.commands.Command;
import net.augustus.irc.IrcClient;
import net.augustus.utils.ChatUtil;
import net.minecraft.client.gui.GuiScreen;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public final class IrcCommand extends Command {
    private final IrcClient client = new IrcClient(line -> ChatUtil.sendPrefixedChat("IRC", line));

    public IrcCommand() {
        super("irc");
    }

    @Override
    public void helpMessage() {
        sendChat(getCommand() + " <message> | --device | --disconnect");
    }

    @Override
    public void commandAction(String[] args, String rawMessage) {
        String message = rawMessage.substring(args[0].length()).trim();
        if ("--disconnect".equalsIgnoreCase(message)) {
            client.disconnect();
        } else if ("--device".equalsIgnoreCase(message)) {
            Path gameDirectory = mc.mcDataDir.toPath();
            CompletableFuture.runAsync(() -> {
                try {
                    String code = IrcClient.deviceCode(gameDirectory);
                    mc.addScheduledTask(() -> {
                        GuiScreen.setClipboardString(code);
                        ChatUtil.sendPrefixedChat("IRC", "Device code: " + code);
                        ChatUtil.sendPrefixedChat("IRC", "Give this code to an IRC admin, then reconnect after your rank is assigned.");
                    });
                } catch (IOException | IllegalArgumentException ex) {
                    ChatUtil.sendPrefixedChat("IRC", "Could not read or create the IRC device key.");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
        } else if (mc.getSession() != null) {
            client.send(mc.getSession().getUsername(), message, mc.mcDataDir.toPath());
        }
    }

    public void close() {
        client.disconnect();
    }
}
