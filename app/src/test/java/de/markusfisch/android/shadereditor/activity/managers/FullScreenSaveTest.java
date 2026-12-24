package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;

// Save in Full screen's bar, and its answer with Rename in its place.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class FullScreenSaveTest {
	@Rule
	public final Screens screens = new Screens();

	private final Fake saving = new Fake();
	private ActivityController<MainActivity> screen;
	private FullScreen fullScreen;

	private static final class Fake implements FullScreen.Saving {
		boolean remembers = true;
		int saved;
		int acted;
		boolean found;
		int chosen;
		int looked;
		int touched;

		@Override
		public boolean canSave() {
			return remembers;
		}

		@Override
		public void save() {
			++saved;
		}

		@Override
		public boolean canOpen() {
			return found;
		}

		@Override
		public void open() {
			++chosen;
		}

		@Override
		public void look() {
			++looked;
		}

		@Override
		public void touched() {
			++touched;
		}

		@NonNull
		@Override
		public String answer() {
			return "Tinderbox 3 saved";
		}

		@Override
		public int action() {
			return R.string.nav_rename;
		}

		@Override
		public void act() {
			++acted;
		}
	}

	@Before
	public void smallAndLarge() {
		RuntimeEnvironment.setQualifiers("w360dp-h640dp-port");
	}

	@Test
	public void saveStandsOnlyWhereSomethingIsRemembered() {
		start();
		assertEquals(View.VISIBLE, action().getVisibility());
		assertEquals("Save", action().getText().toString());
		saving.remembers = false;
		fullScreen.refresh();
		assertEquals(View.GONE, action().getVisibility());
	}

	@Test
	public void openStandsBesideSaveOnceThereIsOne() {
		start();
		assertEquals(1, saving.looked);
		TextView open = screen.get().findViewById(R.id.full_screen_open);
		assertEquals(View.GONE, open.getVisibility());
		saving.found = true;
		fullScreen.refresh();
		assertEquals(View.VISIBLE, open.getVisibility());
		assertEquals("Save", action().getText().toString());
		open.performClick();
		assertEquals(1, saving.chosen);
		// The answer has the bar to itself.
		fullScreen.answer();
		assertEquals(View.GONE, open.getVisibility());
	}

	@Test
	public void theSecondTapOnSaveIsNotOneOnRename() {
		start();
		action().performClick();
		fullScreen.answer();
		assertEquals("Tinderbox 3 saved", status());
		assertEquals("Rename", action().getText().toString());
		action().performClick();
		assertEquals(1, saving.saved);
		assertEquals(0, saving.acted);

		ShadowLooper.idleMainLooper(
				ViewConfiguration.getDoubleTapTimeout() + 1,
				TimeUnit.MILLISECONDS);
		action().performClick();
		assertEquals(1, saving.saved);
		assertEquals(1, saving.acted);
	}

	@Test
	public void theAnswerGoesWithATouchAndStaysOverATurn() {
		start();
		fullScreen.answer();
		screen.recreate();
		idle();
		take();
		assertEquals("Tinderbox 3 saved", status());

		touchPicture();
		assertEquals(View.GONE, bar().getVisibility());
		fullScreen.back(false);
		idle();
		assertEquals("Save", action().getText().toString());
	}

	@Test
	public void withTheLargestTextNothingIsCut() {
		assertWholeIn("en");
	}

	@Test
	public void withTheLargestTextNothingIsCutInRussian() {
		assertWholeIn("ru");
	}

	@Test
	public void withTheLargestTextNothingIsCutInUkrainian() {
		assertWholeIn("uk");
	}

	private void assertWholeIn(String language) {
		RuntimeEnvironment.setFontScale(2f);
		RuntimeEnvironment.setQualifiers("+" + language);
		saving.found = true;
		start();
		assertWhole(language);
		assertWhole(language, screen.get().findViewById(
				R.id.full_screen_open));
		fullScreen.answer();
		idle();
		assertWhole(language);
	}

	private void assertWhole(String language) {
		assertWhole(language, action());
	}

	private static void assertWhole(String language, TextView action) {
		Rect seen = new Rect();
		assertTrue(language, action.getGlobalVisibleRect(seen));
		assertEquals(language, action.getWidth(), seen.width());
		assertEquals(language, action.getHeight(), seen.height());
		for (int line = 0; line < action.getLineCount(); ++line) {
			assertEquals(language, 0,
					action.getLayout().getEllipsisCount(line));
		}
	}

	private void start() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		idle();
		take();
		fullScreen.start();
		idle();
	}

	// The screen's own, which a turn makes anew, with the shader's state
	// as this test says it.
	private void take() {
		UIManager ui = ReflectionHelpers.getField(screen.get(), "uiManager");
		fullScreen = ui.fullScreen();
		fullScreen.setSaving(saving);
		fullScreen.refresh();
		idle();
	}

	// The tap that takes the answer away is for the bar, or looking through
	// saved states would put each of them aside.
	@Test
	public void aTapThatTakesTheBarAwayDoesNotCountAsATouch() {
		start();
		fullScreen.answer();
		idle();
		touchPicture();
		assertEquals(0, saving.touched);
		touchPicture();
		assertTrue(saving.touched > 0);
		fullScreen.answer();
		idle();
		saving.touched = 0;
		// A stroke that goes on is meant for the shader.
		touch(MotionEvent.ACTION_DOWN, 0);
		assertEquals(0, saving.touched);
		touch(MotionEvent.ACTION_MOVE, 1000);
		assertTrue(saving.touched > 0);
	}

	private void touchPicture() {
		touch(MotionEvent.ACTION_DOWN, 0);
		touch(MotionEvent.ACTION_UP, 0);
		idle();
	}

	private void touch(int action, long time) {
		View picture = screen.get().findViewById(R.id.preview);
		var event = MotionEvent.obtain(0, time, action,
				picture.getWidth() / 2f, picture.getHeight() / 2f, 0);
		picture.dispatchTouchEvent(event);
		event.recycle();
	}

	private ViewGroup bar() {
		return screen.get().findViewById(R.id.full_screen_bar);
	}

	private TextView action() {
		return screen.get().findViewById(R.id.full_screen_action);
	}

	private String status() {
		return screen.get().<TextView>findViewById(R.id.full_screen_status)
				.getText().toString();
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}
}
