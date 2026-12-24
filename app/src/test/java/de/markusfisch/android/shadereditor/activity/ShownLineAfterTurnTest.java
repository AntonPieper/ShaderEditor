package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.PassesSheet;

// The line that names the pass shown, over a turn while Find stands in the
// toolbar's place: the toolbar of the screen made again is never laid out.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-420dpi")
public class ShownLineAfterTurnTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Test
	public void theLineStandsUnderFindAfterATurn() throws Exception {
		RuntimeEnvironment.setFontScale(1.3f);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		KeysStepAsideTest.shownCode(screen.get());
		idle();
		PassesSheet passes = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"passes");
		passes.show(ProjectPath.of("a_long_name_of_a_pass.frag"));
		idle();
		assertEquals(View.VISIBLE, visibility(R.id.shown_line));
		screen.get().dispatchKeyShortcutEvent(new KeyEvent(0, 0,
				KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F, 0,
				KeyEvent.META_CTRL_ON));
		idle();
		assertEquals(View.VISIBLE, visibility(R.id.shown_line));

		turn();

		assertEquals(View.VISIBLE, visibility(R.id.find_bar));
		assertEquals(View.GONE, visibility(R.id.statusbar));
		assertEquals(View.VISIBLE, visibility(R.id.shown_line));
		assertEquals("a_long_name_of_a_pass.frag",
				passes().shownPass().toString());
	}

	private PassesSheet passes() {
		return ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen.get(), "screen"),
				"passes");
	}

	// The file is open again, and Find with it, before the first layout,
	// as a read that ends while the screen is still made does.
	private void turn() {
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		screen = screens.build(MainActivity.class).create(state)
				.start().restoreInstanceState(state).postCreate(state);
		Screens.awaitFirstFile(screen);
		idle();
		assertEquals(View.GONE, visibility(R.id.statusbar));
		assertEquals(0, screen.get().findViewById(R.id.statusbar).getWidth());
		screen.resume().visible();
		screen.windowFocusChanged(true);
		idle();
	}

	private int visibility(int id) {
		View view = screen.get().findViewById(id);
		return view == null ? -1 : view.getVisibility();
	}

	private static void idle() {
		for (int i = 0; i < 6; ++i) {
			ShadowLooper.idleMainLooper();
		}
	}
}
