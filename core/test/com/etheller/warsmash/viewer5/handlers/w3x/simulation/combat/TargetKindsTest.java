package com.etheller.warsmash.viewer5.handlers.w3x.simulation.combat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;

import org.junit.jupiter.api.Test;

class TargetKindsTest {
	@Test
	void whatAUnitIsBesideItsKindRefusesNothing() {
		final EnumSet<CTargetType> board = EnumSet.of(CTargetType.GROUND, CTargetType.MECHANICAL, CTargetType.NOTSELF,
				CTargetType.ORGANIC, CTargetType.STRUCTURE);
		assertTrue(CTargetType.namesAKind(board,
				EnumSet.of(CTargetType.ANCIENT, CTargetType.GROUND, CTargetType.HERO, CTargetType.MECHANICAL)));
		assertTrue(CTargetType.namesAKind(board, EnumSet.of(CTargetType.STRUCTURE)));
		assertFalse(CTargetType.namesAKind(board, EnumSet.of(CTargetType.AIR, CTargetType.HERO)));
	}

	/** Measured on 1.29: spells for one, two and three kinds on units targeted as one or two. */
	@Test
	void oneKindInCommonIsEnough() {
		final EnumSet<CTargetType> rabbit = EnumSet.of(CTargetType.GROUND, CTargetType.WARD);
		assertTrue(CTargetType.namesAKind(EnumSet.of(CTargetType.GROUND, CTargetType.NONHERO), rabbit));
		assertTrue(CTargetType.namesAKind(EnumSet.of(CTargetType.WARD), rabbit));
		assertTrue(CTargetType.namesAKind(EnumSet.of(CTargetType.GROUND, CTargetType.STRUCTURE), rabbit));
		assertFalse(CTargetType.namesAKind(EnumSet.of(CTargetType.AIR), rabbit));
		assertFalse(CTargetType.namesAKind(EnumSet.of(CTargetType.STRUCTURE), rabbit));
		assertFalse(CTargetType.namesAKind(EnumSet.of(CTargetType.GROUND), EnumSet.of(CTargetType.WARD)));
		assertFalse(CTargetType.namesAKind(EnumSet.of(CTargetType.WARD), EnumSet.of(CTargetType.GROUND)));
	}
}
