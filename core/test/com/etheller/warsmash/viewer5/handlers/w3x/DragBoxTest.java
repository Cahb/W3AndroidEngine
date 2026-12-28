package com.etheller.warsmash.viewer5.handlers.w3x;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.etheller.warsmash.viewer5.Camera;

/** A drag box takes the units it touches where they are drawn. */
class DragBoxTest {
	/** Looks down at a slant, a pixel being a map unit: what is higher is drawn further up. The camera may be turned. */
	private static final class SlantCamera extends Camera {
		private final double turn;

		private SlantCamera(final double turn) {
			this.turn = turn;
		}

		private double across(final Vector3 v) {
			return (v.x * Math.cos(this.turn)) - (v.y * Math.sin(this.turn));
		}

		private double along(final Vector3 v) {
			return (v.x * Math.sin(this.turn)) + (v.y * Math.cos(this.turn));
		}

		@Override
		public Vector2 worldToScreen(final Vector2 out, final Vector3 v) {
			return out.set((float) across(v), (float) -((along(v) * 0.8) + (v.z * 0.6)));
		}

		@Override
		public Vector3 worldToCamera(final Vector3 out, final Vector3 v) {
			return out.set((float) across(v), 0, v.z - 2000);
		}
	}

	private static Rectangle around(final float x, final float y) {
		return new Rectangle(x - 10, y - 10, 20, 20);
	}

	private static final float SIZE = 72;

	@Test
	void aFlyingUnitIsBoxedWhereItIsDrawnAndNotOnTheGroundBelow() {
		final Camera camera = new SlantCamera(0);
		assertTrue(MapViewerSelection.isBodyInScreenRect(camera, 0, 0, 230, SIZE, false, around(0, -138)));
		assertFalse(MapViewerSelection.isBodyInScreenRect(camera, 0, 0, 230, SIZE, false, around(0, 0)));
	}

	@Test
	void aTurnedCameraBoxesWhatLiesUnderTheBox() {
		final Camera camera = new SlantCamera(Math.PI / 2);
		final Vector2 seen = camera.worldToScreen(new Vector2(), new Vector3(500, 100, 0));
		assertTrue(MapViewerSelection.isBodyInScreenRect(camera, 500, 100, 0, SIZE, false, around(seen.x, seen.y)));
		assertFalse(MapViewerSelection.isBodyInScreenRect(camera, 500, 100, 0, SIZE, false, around(500, -80)));
	}

	@Test
	void aBoxInsideABigFootprintOrAroundTheWholeUnitTakesIt() {
		final Camera camera = new SlantCamera(0);
		assertTrue(MapViewerSelection.isBodyInScreenRect(camera, 0, 0, 0, 250, true, new Rectangle(-2, -2, 4, 4)));
		assertTrue(MapViewerSelection.isBodyInScreenRect(camera, 0, 0, 0, SIZE, false, new Rectangle(-500, -500, 1000, 1000)));
	}

	@Test
	void theRealCameraSeesNearThingsAtTheLargerDepthAndBoxesOnlyWhatIsInFront() {
		final Camera camera = new Camera();
		camera.viewport(new Rectangle(0, 0, 800, 600));
		camera.perspective(1.2f, 4 / 3f, 16, 5000);
		camera.moveToAndFace(new Vector3(0, -900, 1300), new Vector3(0, 0, 0), new Vector3(0, 0, 1));
		camera.update();
		final float near = camera.worldToCamera(new Vector3(), new Vector3(0, -300, 400)).z;
		final float far = camera.worldToCamera(new Vector3(), new Vector3(0, 300, 0)).z;
		assertTrue(MapViewerSelection.isNearer(near, far));
		assertFalse(MapViewerSelection.isNearer(far, near));
		assertTrue(near < 0);
		assertTrue(camera.worldToCamera(new Vector3(), new Vector3(0, -1500, 2200)).z > 0, "behind the eye");
	}
}
