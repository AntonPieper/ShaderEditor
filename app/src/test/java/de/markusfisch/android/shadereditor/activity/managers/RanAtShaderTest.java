package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Ran;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;

// The sheet of a shader that is or was the wallpaper says how it ran.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, shadows = WallpaperBehindTest.Shown.class)
public class RanAtShaderTest {
	@Rule
	public final StateWorld world = new StateWorld();

	private Projects projects;

	@Before
	public void start() {
		world.start("Pond/main.frag");
		projects = StateWorld.field(StateWorld.field(world.library(),
				"looks"), "projects");
	}

	@After
	public void end() {
		WallpaperBehindTest.Shown.ours = true;
	}

	@Test
	public void onlyAtTheShaderThatRan() {
		assertEquals(View.GONE, lines().getVisibility());
		set();
		assertEquals(View.GONE, lines().getVisibility());
		ran(5);
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
		world.open("Sea/main.frag");
		assertEquals(View.GONE, lines().getVisibility());
		world.open("Pond/main.frag");
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
		// Another app's picture since.
		world.leave();
		WallpaperBehindTest.Shown.ours = false;
		world.comeBack();
		world.work();
		assertSays("Last time as wallpaper\n60 fps \u00b7 5 min in sight");
	}

	@Test
	public void plainTextReadAsOneSentence() {
		set();
		ran(5);
		assertFalse(lines().isClickable());
		assertFalse(lines().isFocusable());
		assertTrue(ViewCompat.isScreenReaderFocusable(lines()));
		assertEquals("As wallpaper, 60 fps, 5 min in sight",
				lines().getContentDescription().toString()
						.replace('\u00a0', ' '));
	}

	@Test
	public void anOpenSheetDoesNotJump() {
		set();
		sheet(true);
		ran(5);
		assertEquals(View.GONE, lines().getVisibility());
		sheet(false);
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
		// What is there already follows at once.
		sheet(true);
		ran(2);
		assertSays("As wallpaper\n60 fps \u00b7 7 min in sight");
		// A new copy has not run yet.
		set();
		assertEquals(View.VISIBLE, lines().getVisibility());
		sheet(false);
		assertEquals(View.GONE, lines().getVisibility());
	}

	@Test
	public void aTurnKeepsTheLinesOfAnOpenSheet() {
		set();
		ran(5);
		sheet(true);
		world.turn();
		world.work();
		ShaderSheet sheet = StateWorld.field(StateWorld.field(
				world.activity(), "frame"), "sheet");
		assertTrue(sheet.isOpen());
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
	}

	// Android 6 tells nothing of the lock screen, so what was chosen counts.
	@Test
	@Config(sdk = 23)
	public void anOpenSheetDoesNotJumpToTwoPairs() {
		set();
		ran(5);
		world.library().useOnLockScreen();
		world.until(() -> projects.lockScreen().current() != null);
		world.work();
		sheet(true);
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
		ran(projects.lockScreen(), 5, 10);
		assertSays("As wallpaper\n60 fps \u00b7 5 min in sight");
		sheet(false);
		assertSays("Home screen\n60 fps \u00b7 5 min in sight\n" +
				"Lock screen\n10 fps \u00b7 5 min in sight");
	}

	private void sheet(boolean open) {
		ShaderSheet sheet = StateWorld.field(StateWorld.field(
				world.activity(), "frame"), "sheet");
		if (open) {
			world.activity().findViewById(R.id.bar_names).performClick();
		} else {
			sheet.close();
		}
		for (int i = 0; i < 3; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofSeconds(1));
			world.work();
		}
		assertEquals(open, sheet.isOpen());
	}

	private TextView lines() {
		return world.activity().findViewById(R.id.sheet_ran);
	}

	private void assertSays(String words) {
		assertEquals(View.VISIBLE, lines().getVisibility());
		assertEquals(words, lines().getText().toString()
				.replace('\u00a0', ' '));
	}

	private void ran(int minutes) {
		ran(projects.wallpaper(), minutes, 60);
	}

	// As the service keeps it once the wallpaper is out of sight.
	private void ran(WallpaperSnapshots screen, int minutes, int fps) {
		long[] counts = new long[Ran.COUNTS];
		counts[Ran.SEEN] = counts[Ran.MOVING] = minutes * 60_000_000_000L;
		counts[Ran.PICTURES] = counts[Ran.MOVED] = minutes * 60L * fps;
		var of = screen.current();
		screen.saveRuntime(of, minutes, counts);
		LiveWallpaper.RAN.setValue(of);
		world.work();
	}

	private void set() {
		var before = projects.wallpaper().current();
		world.library().updateWallpaper();
		world.until(() -> {
			var now = projects.wallpaper().current();
			return now != null && (before == null ||
					!now.setAs().equals(before.setAs()));
		});
		world.work();
	}
}
