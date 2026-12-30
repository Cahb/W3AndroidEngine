package com.etheller.warsmash.viewer5.handlers.mdx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.hiveworkshop.rms.parsers.mdlx.MdlxBone;
import com.hiveworkshop.rms.parsers.mdlx.MdlxGeoset;
import com.hiveworkshop.rms.parsers.mdlx.MdlxHelper;
import com.hiveworkshop.rms.parsers.mdlx.MdlxModel;

/** The bone axe, the clubs and the bronze shield of Jungle Trolls have a mesh and no bone to carry it. */
class ShapeWithoutBonesTest {
	@Test
	void aMeshWithoutBonesHangsOnOneThatRests() {
		final MdlxModel model = new MdlxModel();
		model.getGeosets().add(new MdlxGeoset());
		MdxModel.giveShapeABone(model);
		assertEquals(1, model.getBones().size());
		final MdlxBone bone = model.getBones().get(0);
		assertEquals(0, bone.getObjectId());
		assertEquals(-1, bone.getParentId());
		assertEquals(-1, bone.geosetAnimationId);
		assertTrue(bone.getTimelines().isEmpty());
	}

	@Test
	void theBoneTakesAnIdNoOtherNodeHas() {
		final MdlxModel model = new MdlxModel();
		model.getGeosets().add(new MdlxGeoset());
		final MdlxHelper helper = new MdlxHelper();
		helper.setObjectId(4);
		model.getHelpers().add(helper);
		MdxModel.giveShapeABone(model);
		assertEquals(5, model.getBones().get(0).getObjectId());
	}

	@Test
	void modelsWithBonesOrWithoutAMeshStayAsTheyAre() {
		final MdlxModel effect = new MdlxModel();
		MdxModel.giveShapeABone(effect);
		assertEquals(0, effect.getBones().size());
		final MdlxModel unit = new MdlxModel();
		unit.getGeosets().add(new MdlxGeoset());
		final MdlxBone own = new MdlxBone();
		unit.getBones().add(own);
		MdxModel.giveShapeABone(unit);
		assertEquals(1, unit.getBones().size());
	}
}
