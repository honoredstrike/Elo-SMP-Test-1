package com.rankedsmp.combat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Remembers recent PvP damage so Elo can be split between attackers. */
public final class DamageTracker {
    private record Hit(UUID attacker, long time, double damage) {}

    private final Map<UUID, Deque<Hit>> hits = new HashMap<>();

    public void record(UUID victim, UUID attacker, double damage) {
        if (damage <= 0) return;
        Deque<Hit> d = hits.computeIfAbsent(victim, k -> new ArrayDeque<>());
        d.addLast(new Hit(attacker, System.currentTimeMillis(), damage));
        while (d.size() > 200) d.pollFirst();
    }

    /** Each attacker's share (0..1) of the damage dealt to the victim within the window. */
    public Map<UUID, Double> shares(UUID victim, long windowMs) {
        Map<UUID, Double> totals = new LinkedHashMap<>();
        Deque<Hit> d = hits.get(victim);
        if (d == null) return totals;
        long cutoff = System.currentTimeMillis() - windowMs;
        double sum = 0;
        for (Hit h : d) {
            if (h.time < cutoff) continue;
            totals.merge(h.attacker, h.damage, Double::sum);
            sum += h.damage;
        }
        if (sum <= 0) return new LinkedHashMap<>();
        final double total = sum;
        totals.replaceAll((k, v) -> v / total);
        return totals;
    }

    public void clear(UUID victim) {
        hits.remove(victim);
    }
}
