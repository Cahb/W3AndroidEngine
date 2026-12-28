package com.etheller.warsmash.viewer5.handlers.w3x.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.etheller.warsmash.viewer5.handlers.w3x.simulation.combat.CTargetType;

/** Replenish (life and mana) on autocast, as the trolls of Jungle Trolls rest. */
class ReplenishTest {
	private static AutocastRig.Unit rested(final float life, final float mana) {
		final AutocastRig rig = new AutocastRig();
		final AutocastRig.Unit troll = rig.unit(0, 0, 0, AutocastRig.type(0, 0, 0));
		troll.setMaximumMana(200);
		troll.setLife(rig.game, life);
		troll.setMana(mana);
		rig.give(troll, "undeadUnitActives", "Arpb", 1, 1, EnumSet.noneOf(CTargetType.class), "0", "6.5", "0", "0", "0", "1");
		rig.step(130);
		return troll;
	}

	@Test
	void lackingOneOfTheTwoIsEnough() {
		assertTrue(rested(100, 60).casts().size() > 0, "full life, little mana");
		assertTrue(rested(50, 200).casts().size() > 0, "hurt, full mana");
		assertTrue(rested(50, 60).casts().size() > 0, "lacks both");
		assertEquals(List.of(), rested(100, 200).casts(), "lacks nothing");
	}
}
