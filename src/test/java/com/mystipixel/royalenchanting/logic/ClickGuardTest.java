package com.mystipixel.royalenchanting.logic;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickGuardTest {

    private static final long COOLDOWN = 400;
    private static final long CONFIRM = 5000;
    private static final UUID PLAYER = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final String SHARP_V = ClickGuard.target("sharpness", 5);

    private long now = 1_000_000;
    private final ClickGuard guard = new ClickGuard(() -> now);

    @Test
    void secondClickInsideTheCooldownIsIgnored() {
        assertTrue(guard.accept(PLAYER, COOLDOWN));
        now += 150;
        assertFalse(guard.accept(PLAYER, COOLDOWN));
        now += 399; // 549 after the first; ignored clicks don't restart the cooldown
        assertTrue(guard.accept(PLAYER, COOLDOWN));
    }

    @Test
    void cooldownIsPerPlayer() {
        assertTrue(guard.accept(PLAYER, COOLDOWN));
        assertTrue(guard.accept(OTHER, COOLDOWN));
    }

    @Test
    void zeroCooldownAcceptsEverything() {
        assertTrue(guard.accept(PLAYER, 0));
        assertTrue(guard.accept(PLAYER, 0));
    }

    @Test
    void removalNeedsASecondClickOnTheSameLevel() {
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
        assertTrue(guard.isArmed(PLAYER, SHARP_V, CONFIRM));
        now += 1000;
        assertTrue(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
        assertFalse(guard.isArmed(PLAYER, SHARP_V, CONFIRM));
        // the confirm is used up: a third click arms again
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
    }

    @Test
    void confirmExpires() {
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
        now += CONFIRM + 1;
        assertFalse(guard.isArmed(PLAYER, SHARP_V, CONFIRM));
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM)); // re-arms rather than removing
        now += 100;
        assertTrue(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
    }

    @Test
    void aDifferentTargetReArms() {
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
        assertFalse(guard.confirmRemoval(PLAYER, ClickGuard.target("efficiency", 5), CONFIRM));
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
    }

    @Test
    void disarmAndForgetDropTheArmedRemoval() {
        guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM);
        guard.disarm(PLAYER);
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
        guard.forget(PLAYER);
        assertFalse(guard.isArmed(PLAYER, SHARP_V, CONFIRM));
        assertFalse(guard.confirmRemoval(PLAYER, SHARP_V, CONFIRM));
    }

    @Test
    void zeroConfirmRemovesOnTheFirstClick() {
        assertTrue(guard.confirmRemoval(PLAYER, SHARP_V, 0));
        assertFalse(guard.isArmed(PLAYER, SHARP_V, 0));
    }

    // --- the reported bug, replayed: the menu's click flow on top of LevelCheck's costs ---

    private static final CostTable COSTS = new CostTable(List.of(5, 10, 15, 20, 30), List.of(0, 0, 0, 0, 0));
    private static final LevelCheck.Requirement FREE = new LevelCheck.Requirement(0, 0);

    private int xp;
    private int itemLevel;

    // what MenuService.enchant does with one click on a level, minus Bukkit
    private void clickLevel(int level) {
        if (!guard.accept(PLAYER, COOLDOWN)) {
            return;
        }
        LevelCheck.Result result = LevelCheck.evaluate(level, itemLevel, 5, COSTS, FREE,
                new LevelCheck.State(50, 20, xp, 0));
        if (!result.allowed()) {
            return;
        }
        if (result.action() == LevelCheck.Action.APPLY) {
            guard.disarm(PLAYER);
        } else if (!guard.confirmRemoval(PLAYER, ClickGuard.target("sharpness", level), CONFIRM)) {
            return;
        }
        xp -= result.xpCost();
        itemLevel = result.action() == LevelCheck.Action.APPLY ? level : 0;
    }

    @Test
    void doubleClickOnALevelChargesOnceAndKeepsTheEnchant() {
        xp = 100;
        clickLevel(5);
        now += 120; // the second click of a double-click
        clickLevel(5);
        assertEquals(5, itemLevel);
        assertEquals(70, xp);
    }

    @Test
    void slowRepeatClickOnlyArmsTheRemoval() {
        xp = 100;
        clickLevel(5);
        now += 600; // past the cooldown, but a single click
        clickLevel(5);
        assertEquals(5, itemLevel);
        assertEquals(70, xp);
        now += 120; // a double-click to confirm is still swallowed by the cooldown
        clickLevel(5);
        assertEquals(5, itemLevel);
        now += 600; // a deliberate confirming click removes, at the level's price
        clickLevel(5);
        assertEquals(0, itemLevel);
        assertEquals(40, xp);
    }

    @Test
    void doubleClickOnAnAppliedLevelNeverRemovesIt() {
        xp = 100;
        itemLevel = 3;
        clickLevel(3);
        now += 100;
        clickLevel(3);
        assertEquals(3, itemLevel);
        assertEquals(100, xp);
    }
}
