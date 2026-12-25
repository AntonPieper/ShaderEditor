package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.content.res.Resources;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowResources;

import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.widget.CodeView;

// A keyboard that floats changes no inset, yet the toolbar of the release
// steps aside for it where it leaves the code too little room. Before Android 11 nothing tells of one.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h230dp-land-420dpi",
		shadows = {NoViewKeepsAskingTest.Keyboard.class,
				FloatingKeyboardTest.Release.class})
public class FloatingKeyboardTest {
	// The tests run the debug app, where the shaders are files.
	@Implements(Resources.class)
	public static class Release extends ShadowResources {
		@RealObject
		private Resources real;

		@Implementation
		protected boolean getBoolean(int id) {
			return id != R.bool.project_mode &&
					Shadow.<Boolean>directlyOn(real,
							"android.content.res.Resources", "getBoolean",
							from(int.class, id));
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@After
	public void end() {
		NoViewKeepsAskingTest.Keyboard.open = false;
	}

	@Test
	public void theToolbarGoesAndComesBackWithoutExtraKeys() {
		check(false);
	}

	@Test
	public void theToolbarGoesAndComesBackWithExtraKeys() {
		check(true);
	}

	private void check(boolean extraKeys) {
		screen = screens.build(MainActivity.class).setup();
		if (ShaderEditorApp.preferences.showExtraKeys() != extraKeys) {
			ShaderEditorApp.preferences.toggleShowExtraKeys();
		}
		screen.pause().resume();
		CodeView code = screen.get().findViewById(R.id.code_view);
		code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 60);
		idle();
		assertTrue(screen.get().findViewById(R.id.toolbar).isShown());
		for (int i = 0; i < 2; ++i) {
			keyboard(true);
			assertEquals(View.GONE, topBars());
			keyboard(false);
			assertEquals(View.VISIBLE, topBars());
		}
	}

	private int topBars() {
		return screen.get().findViewById(R.id.top_bars).getVisibility();
	}

	private void keyboard(boolean open) {
		NoViewKeepsAskingTest.Keyboard.open = open;
		screen.get().getWindow().getDecorView().requestApplyInsets();
		idle();
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
	}
}
