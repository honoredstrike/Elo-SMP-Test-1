package com.rankedsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Small helpers for MiniMessage text. */
public final class Msg {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static String prefix = "";

    private Msg() {}

    public static void setPrefix(String p) {
        prefix = p == null ? "" : p;
    }

    public static Component mm(String text, TagResolver... resolvers) {
        return MM.deserialize(text, resolvers);
    }

    public static TagResolver p(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    public static TagResolver c(String key, Component value) {
        return Placeholder.component(key, value);
    }

    public static void send(CommandSender to, String text, TagResolver... resolvers) {
        to.sendMessage(MM.deserialize(prefix + text, resolvers));
    }

    public static void actionBar(Player to, String text, TagResolver... resolvers) {
        to.sendActionBar(MM.deserialize(text, resolvers));
    }

    public static void broadcast(String text, TagResolver... resolvers) {
        Bukkit.getServer().sendMessage(MM.deserialize(prefix + text, resolvers));
    }
}
