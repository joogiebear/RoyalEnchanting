package com.mystipixel.royalenchanting.logic;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Keeps a fast or doubled click on a level from buying twice. A double-click reaches the server as two
 * clicks on the same slot; after the first applies a level, the second would find that level on the item
 * and remove it again, charging for both. So:
 * <ul>
 *   <li>a level click within {@code cooldownMs} of the last one this player made is ignored;</li>
 *   <li>a removal (which costs the level's price) only arms on the first click and goes through on a
 *       second click on the same level, after the cooldown and within {@code confirmMs}.</li>
 * </ul>
 * One state per player; main-thread only.
 */
public final class ClickGuard {

    private static final class State {
        long lastClick = Long.MIN_VALUE;
        String pending;
        long armedAt;
    }

    private final LongSupplier clock;
    private final Map<UUID, State> states = new HashMap<>();

    public ClickGuard(LongSupplier clock) {
        this.clock = clock;
    }

    public ClickGuard() {
        this(System::currentTimeMillis);
    }

    /**
     * Whether a level click should be handled at all. A click inside the cooldown of the last handled one
     * is ignored and does not restart the cooldown.
     */
    public boolean accept(UUID player, long cooldownMs) {
        State state = states.computeIfAbsent(player, id -> new State());
        long now = clock.getAsLong();
        if (cooldownMs > 0 && state.lastClick != Long.MIN_VALUE && now - state.lastClick < cooldownMs) {
            return false;
        }
        state.lastClick = now;
        return true;
    }

    /**
     * For an accepted click that would remove {@code target} (an enchant and level): true when this click
     * confirms an earlier one on the same target within {@code confirmMs}, so the removal goes ahead; false
     * when it only arms the removal. {@code confirmMs <= 0} turns confirmation off.
     */
    public boolean confirmRemoval(UUID player, String target, long confirmMs) {
        if (confirmMs <= 0) {
            return true;
        }
        State state = states.computeIfAbsent(player, id -> new State());
        long now = clock.getAsLong();
        if (target.equals(state.pending) && now - state.armedAt <= confirmMs) {
            state.pending = null;
            return true;
        }
        state.pending = target;
        state.armedAt = now;
        return false;
    }

    /** Whether a removal of {@code target} is armed and still waiting for its confirming click. */
    public boolean isArmed(UUID player, String target, long confirmMs) {
        State state = states.get(player);
        return state != null && confirmMs > 0 && target.equals(state.pending)
                && clock.getAsLong() - state.armedAt <= confirmMs;
    }

    /** Drops an armed removal: after an apply, or when the item or the view changes. */
    public void disarm(UUID player) {
        State state = states.get(player);
        if (state != null) {
            state.pending = null;
        }
    }

    /** Forgets the player entirely (menu closed, quit). */
    public void forget(UUID player) {
        states.remove(player);
    }

    /** The key for one level of one enchant, as passed to {@link #confirmRemoval}. */
    public static String target(String entryId, int level) {
        return entryId + "#" + level;
    }
}
