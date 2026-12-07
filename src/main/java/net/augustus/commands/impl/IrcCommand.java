package net.augustus.commands.impl;

import net.augustus.commands.Command;
import net.augustus.irc.IrcClient;
import net.augustus.utils.ChatUtil;

public final class IrcCommand extends Command {
    private final IrcClient client = new IrcClient(line -> ChatUtil.sendPrefixedChat("IRC", line));

    public IrcCommand() {
        super("irc");
    }

    @Override
    public void helpMessage() {
        sendChat(getCommand() + " <message> | " + getCommand() + " --disconnect");
    }

    @Override
    public void commandAction(String[] args, String rawMessage) {
        String message = rawMessage.substring(args[0].length()).trim();
        if ("--disconnect".equalsIgnoreCase(message)) {
            client.disconnect();
        } else if (mc.getSession() != null) {
            client.send(mc.getSession().getUsername(), message);
        }
    }

    public void close() {
        client.disconnect();
    }
}
