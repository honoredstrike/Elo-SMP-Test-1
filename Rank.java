package com.rankedsmp.data;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Locale;

/** The ore rank ladder. Minimum Elo values are loaded from config. */
public enum Rank {
    UNRANKED("Unranked", Integer.MIN_VALUE, NamedTextColor.WHITE),
    COAL("Coal", 750, NamedTextColor.DARK_GRAY),
    COPPER("Copper", 850, TextColor.color(0xD9733F)),
    IRON("Iron", 950, NamedTextColor.GRAY),
    GOLD("Gold", 1050, NamedTextColor.YELLOW),
    REDSTONE("Redstone", 1150, NamedTextColor.RED),
    EMERALD("Emerald", 1250, NamedTextColor.GREEN),
    DIAMOND("Diamond", 1350, NamedTextColor.AQUA),
    NETHERITE("Netherite", 1500, NamedTextColor.DARK_PURPLE);

    private final String display;
    private final TextColor color;
    private int minElo;

    Rank(String display, int minElo, TextColor color) {
        this.display = display;
        this.minElo = minElo;
        this.color = color;
    }

    public String display() { return display; }
    public TextColor color() { return color; }
    public int minElo() { return minElo; }

    public static void load(ConfigurationSection section) {
        if (section == null) return;
        for (Rank r : values()) {
            if (r == UNRANKED) continue;
            r.minElo = section.getInt(r.name().toLowerCase(Locale.ROOT), r.minElo);
        }
    }

    public static Rank of(int elo) {
        Rank result = UNRANKED;
        for (Rank r : values()) {
            if (r != UNRANKED && elo >= r.minElo) result = r;
        }
        return result;
    }

    public static Rank byName(String name) {
        for (Rank r : values()) {
            if (r.name().equalsIgnoreCase(name)) return r;
        }
        return null;
    }
}
