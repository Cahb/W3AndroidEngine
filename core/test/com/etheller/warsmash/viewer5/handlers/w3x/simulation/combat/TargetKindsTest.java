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
		assertTrue(CTargetType.namesAllKinds(board,
				EnumSet.of(CTargetType.ANCIENT, CTargetType.GROUND, CTargetType.HERO, CTargetType.MECHANICAL)));
		assertTrue(CTargetType.namesAllKinds(board, EnumSet.of(CTargetType.STRUCTURE)));
		assertFalse(CTargetType.namesAllKinds(board, EnumSet.of(CTargetType.AIR, CTargetType.HERO)));
		assertFalse(CTargetType.namesAllKinds(board, EnumSet.of(CTargetType.GROUND, CTargetType.WARD)));
	}
}
