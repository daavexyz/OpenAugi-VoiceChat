package net.augustus.commands.impl;

import net.augustus.commands.Command;
import net.augustus.irc.IrcClient;
import net.augustus.utils.ChatUtil;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.Session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public final class IrcCommand extends Command {
    private final IrcClient client = new IrcClient(line -> ChatUtil.sendPrefixedChat("IRC", line));

    public IrcCommand() {
        super("irc");
    }

    public void tick() {
        Session session = mc.getSession();
        if (session != null) {
            client.tick(session.getUsername(), mc.mcDataDir.toPath());
        }
    }

    @Override
    public void helpMessage() {
        sendChat(getCommand() + " <message> | --device | " + IrcClient.RANK_USAGE + " | --disconnect");
        sendChat(getCommand() + " " + IrcClient.MODERATION_USAGE);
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
                        ChatUtil.sendPrefixedChat("IRC", "Reconnect to register your device. An IRC Owner can assign your rank by your IRC name or this code.");
                    });
                } catch (IOException | IllegalArgumentException ex) {
                    ChatUtil.sendPrefixedChat("IRC", "Could not read or create the IRC device key.");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
        } else if ("--ranks".equalsIgnoreCase(message)) {
            if (mc.getSession() != null) {
                client.listRanks(mc.getSession().getUsername(), mc.mcDataDir.toPath());
            }
        } else if (message.equalsIgnoreCase("--rank") || message.toLowerCase().startsWith("--rank ")) {
            if (mc.getSession() == null) {
                return;
            }
            String[] tokens = message.split("\\s+");
            if (tokens.length == 2 && "list".equalsIgnoreCase(tokens[1])) {
                client.listRanks(mc.getSession().getUsername(), mc.mcDataDir.toPath());
            } else if (tokens.length == 3) {
                client.setRank(mc.getSession().getUsername(), tokens[1], tokens[2], mc.mcDataDir.toPath());
            } else {
                ChatUtil.sendPrefixedChat("IRC", "Usage: " + getCommand() + " " + IrcClient.RANK_USAGE);
            }
        } else if (mc.getSession() != null) {
            String username = mc.getSession().getUsername();
            Path gameDirectory = mc.mcDataDir.toPath();
            if (!client.sendModerationCommand(username, message, gameDirectory)) {
                client.send(username, message, gameDirectory);
            }
        }
    }

    public void close() {
        client.disconnect();
    }
}
