package com.etheller.warsmash.viewer5.handlers.w3x.simulation;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.etheller.warsmash.testing.TestObjects;
import com.etheller.warsmash.viewer5.handlers.w3x.simulation.abilitybuilder.core.ABCallback;
import com.etheller.warsmash.viewer5.handlers.w3x.simulation.abilitybuilder.parser.AbilityBuilderConfiguration;

/** What a loaded save takes from the rules of the game that loads it. */
class SavedSpellConditionsTest {
	@Test
	void aLoadedSpellTakesTheConditionsOfTodayAndKeepsWhatItDoes() {
		final AbilityBuilderConfiguration today = (AbilityBuilderConfiguration) AutocastRig.config("undeadUnitActives", "Arpb")[0];
		final AbilityBuilderConfiguration saved = TestObjects.allocate(AbilityBuilderConfiguration.class);
		final Map<String, ABCallback> callbacks = new HashMap<>();
		callbacks.put("checkValidTarget", null);
		callbacks.put("gone", null);
		final List<com.etheller.warsmash.viewer5.handlers.w3x.simulation.abilitybuilder.core.ABAction> does = new ArrayList<>();
		saved.setReuseCallbacks(callbacks);
		saved.setOnEndCasting(does);
		saved.renewConditions(today);
		assertSame(today.getExtraAutoNoTargetConditions(), saved.getExtraAutoNoTargetConditions());
		assertSame(today.getReuseCallbacks().get("checkValidTarget"), saved.getReuseCallbacks().get("checkValidTarget"));
		assertTrue(saved.getReuseCallbacks().containsKey("gone"));
		assertSame(does, saved.getOnEndCasting());
		assertNotSame(today.getReuseCallbacks(), saved.getReuseCallbacks());
	}
}
