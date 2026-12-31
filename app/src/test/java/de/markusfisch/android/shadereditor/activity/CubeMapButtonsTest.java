package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertFalse;

import android.graphics.RectF;
import android.os.Looper;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.CubeMapView;

// Both buttons stand over the composing page; no face may lie under one.
@RunWith(RobolectricTestRunner.class)
public class CubeMapButtonsTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	@Config(sdk = {23, 35}, qualifiers = "w360dp-h640dp-xxhdpi")
	public void noFaceUnderAButton() {
		check();
	}

	@Test
	@Config(sdk = 35, qualifiers = "w640dp-h360dp-land-xxhdpi")
	public void noFaceUnderAButtonInLandscape() {
		check();
	}

	private void check() {
		CubeMapActivity screen = screens.build(CubeMapActivity.class)
				.setup().get();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		CubeMapView map = screen.findViewById(R.id.cube_map_view);
		for (int id : new int[]{R.id.add_texture, R.id.crop}) {
			View button = screen.findViewById(id);
			int[] at = new int[2];
			button.getLocationInWindow(at);
			RectF taken = new RectF(at[0], at[1],
					at[0] + button.getWidth(), at[1] + button.getHeight());
			assertFalse("the button is laid out", taken.isEmpty());
			int[] of = new int[2];
			map.getLocationInWindow(of);
			taken.offset(-of[0], -of[1]);
			for (CubeMapView.Face face : map.getFaces()) {
				RectF bounds = ReflectionHelpers.getField(face, "bounds");
				assertFalse(bounds + " under " + taken,
						RectF.intersects(bounds, taken));
			}
		}
	}
}
