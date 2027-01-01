package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// What the open sheet shows at the shader: its next stop is the list, where
// all of this is scrolled away.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SheetFoldTest {
	private static final int[] PARTS = {R.id.sheet_name, R.id.sheet_line,
			R.id.sheet_about, R.id.sheet_share, R.id.sheet_wallpaper,
			R.id.sheet_ran};

	@Rule
	public final StateWorld world = new StateWorld();

	@Before
	public void open() {
		world.start("Pond/main.frag");
		world.activity().findViewById(R.id.bar_names).performClick();
		pass();
		// As of a shader that is the wallpaper, whatever this one offers.
		text(R.id.sheet_name, "Erste Schritte.frag");
		text(R.id.sheet_about, "Dieser Code malt das Bild dahinter, " +
				"Punkt f\u00fcr Punkt.");
		text(R.id.sheet_ran, "Als Hintergrundbild\n46 fps \u00b7 7 Min. " +
				"zu sehen");
		text(R.id.sheet_wallpaper, "Hintergrund \u00e4ndern");
		pass();
	}

	private void pass() {
		for (int i = 0; i < 3; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofSeconds(1));
			world.work();
		}
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 2f)
	public void inTheLargestLettersAllOfItIsSeen() {
		assertAllSeen();
	}

	// Android 6 lays the window out under its bar of buttons, and counts
	// its height without it.
	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 2f)
	public void whereAndroidCountsTheWindowWithoutItsBarToo() {
		Insets bars = Insets.of(0, 48, 0, 96);
		world.activity().getResources().getDisplayMetrics().heightPixels -=
				bars.bottom;
		ViewCompat.dispatchApplyWindowInsets(page(),
				new WindowInsetsCompat.Builder()
						.setInsets(WindowInsetsCompat.Type.systemBars(), bars)
						.setInsetsIgnoringVisibility(
								WindowInsetsCompat.Type.systemBars(), bars)
						.build());
		pass();
		assertAllSeen();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h780dp-xhdpi", fontScale = 2f)
	public void inTheLargestLettersOfAHigherWindowToo() {
		assertAllSeen();
	}

	@Test
	@Config(qualifiers = "de-w320dp-h480dp-xhdpi", fontScale = 2f)
	public void whereItHasNoRoomNothingIsCut() {
		assertTrue(bottom(R.id.sheet_ran) > fold());
		assertNothingCut();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 1f)
	public void inUsualLettersItIsAsHighAsBefore() {
		assertAllSeen();
		assertHeightAsBefore();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp-xhdpi", fontScale = 1.3f)
	public void inLargeLettersItIsAsHighAsBefore() {
		assertAllSeen();
		assertHeightAsBefore();
	}

	// With a sound and two screens' lines the sheet ends within the heading.
	@Test
	@Config(qualifiers = "de-w360dp-h780dp-xhdpi", fontScale = 1.3f)
	public void theHeadingOfWhatFollowsIsSeenInWhole() {
		world.activity().findViewById(R.id.sheet_sound)
				.setVisibility(View.VISIBLE);
		text(R.id.sheet_wallpaper_of, "Pond/main.frag wird Hintergrund");
		text(R.id.sheet_ran, "Startbildschirm\n46 fps, 7 Min.\n" +
				"Sperrbildschirm\n30 fps, 2 Min.");
		for (int id : new int[]{R.id.sheet_seen_head,
				R.id.sheet_seen_scroll}) {
			world.activity().findViewById(id).setVisibility(View.VISIBLE);
		}
		pass();
		assertAllSeen();
		assertTrue(bottom(R.id.sheet_seen_title) <= fold());
		assertTrue(bottom(R.id.sheet_all) <= fold());
	}

	// Seven tenths of the window, or all it has with a glimpse of the list.
	private void assertHeightAsBefore() {
		View column = (View) world.activity().findViewById(
				R.id.sheet_rest).getParent();
		int window = world.activity().getResources().getDisplayMetrics()
				.heightPixels;
		assertEquals(Math.min(Math.round(window * .7f), column.getHeight() +
				world.activity().getResources().getDimensionPixelSize(
						R.dimen.sheet_page_peek)),
				page().getHeight() - page().getRoom());
	}

	private void assertAllSeen() {
		for (int id : PARTS) {
			assertTrue(name(id) + bottom(id) + " > " + fold(),
					bottom(id) <= fold());
		}
		assertNothingCut();
	}

	private void assertNothingCut() {
		for (int id : PARTS) {
			TextView part = world.activity().findViewById(id);
			int top = bottom(id) - part.getHeight();
			if (id == R.id.sheet_share || id == R.id.sheet_wallpaper) {
				assertUncut(id, top, bottom(id));
				continue;
			}
			Layout lines = part.getLayout();
			top += part.getTotalPaddingTop();
			for (int i = 0; i < lines.getLineCount(); ++i) {
				assertUncut(id, top + lines.getLineTop(i),
						top + lines.getLineBottom(i));
			}
		}
	}

	private void assertUncut(int id, int top, int bottom) {
		assertTrue(name(id) + top + " to " + bottom + " at " + fold(),
				bottom <= fold() || top >= fold());
	}

	private String name(int id) {
		return world.activity().getResources().getResourceEntryName(id) + " ";
	}

	// In the page, which has the window.
	private int bottom(int id) {
		View part = world.activity().findViewById(id);
		assertTrue(name(id), part.getHeight() > 0);
		Rect in = new Rect(0, 0, part.getWidth(), part.getHeight());
		((ViewGroup) page()).offsetDescendantRectToMyCoords(part, in);
		return in.bottom;
	}

	// Under it is Android's bar.
	private int fold() {
		return page().getHeight() -
				page().findViewById(R.id.page_strip).getHeight();
	}

	private SheetPage page() {
		View view = world.activity().findViewById(R.id.sheet_rest);
		while (!(view instanceof SheetPage)) {
			view = (View) view.getParent();
		}
		return (SheetPage) view;
	}

	private void text(int id, String text) {
		TextView view = world.activity().findViewById(id);
		view.setText(text);
		view.setVisibility(View.VISIBLE);
	}
}
