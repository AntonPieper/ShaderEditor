package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.slider.Slider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Seconds;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GoBackSheetTest {
	@Rule
	public final Screens screens = new Screens();

	// What the sheet asked to see, and the done of each.
	private final List<Map<String, byte[]>> asked = new ArrayList<>();
	private final List<Runnable> done = new ArrayList<>();
	private final List<String> went = new ArrayList<>();
	private boolean ended;

	@Test
	public void theKnobShowsOneAtATimeAndAllOfThemAreSaid() {
		var sheet = show(way(120, List.of(earlier(1, 3 * 60_000, 0, false),
				earlier(2, 9 * 60_000, 3_600_000, false))));
		Slider knob = sheet.findViewById(R.id.go_back_knob);
		assertEquals(120, (int) knob.getValueTo());
		View confirm = sheet.findViewById(R.id.go_back_confirm);
		assertFalse(confirm.isEnabled());
		done.remove(0).run();

		// A fast finger: the ones between are left out.
		knob.setValue(100);
		knob.setValue(40);
		knob.setValue(3);
		ShadowLooper.idleMainLooper();
		assertEquals(2, asked.size());
		assertEquals(100, asked.get(1).get("a")[0]);
		done.remove(0).run();
		ShadowLooper.idleMainLooper();
		assertEquals(3, asked.size());
		assertEquals(3, asked.get(2).get("a")[0]);
		done.remove(0).run();
		ShadowLooper.idleMainLooper();
		assertEquals(3, asked.size());
		TextView when = sheet.findViewById(R.id.go_back_shown);
		assertEquals(when.getText(), ViewCompat.getStateDescription(knob));
		assertTrue(when.getText().toString(),
				when.getText().toString().contains("min"));
		assertTrue(confirm.isEnabled());

		ViewGroup row = sheet.findViewById(R.id.go_back_pictures);
		assertTrue(row.getChildAt(1).getContentDescription().toString()
				.contains("stood 1 h"));
		confirm.performClick();
		assertEquals(List.of("seconds 3"), went);
		assertFalse(sheet.isShowing());
		assertFalse(ended);
	}

	// Before Android 11 a state description is not read, so the thumb says
	// name and time otherwise.
	@Test
	@Config(sdk = {23, 35})
	public void theKnobSaysItsNameAndTime() {
		var sheet = show(way(120, List.of(earlier(1, 60_000, 0, false))));
		Slider knob = sheet.findViewById(R.id.go_back_knob);
		String name = sheet.getContext().getString(R.string.go_back_knob);
		knob.setValue(40);
		String said = said(knob);
		assertTrue(said, said.contains("min"));
		// From Android 11 on the state is the time alone, as before.
		assertEquals(said, Build.VERSION.SDK_INT < Build.VERSION_CODES.R,
				said.contains(name));
		ViewGroup row = sheet.findViewById(R.id.go_back_pictures);
		row.getChildAt(0).performClick();
		said = said(knob);
		assertTrue(said, said.contains("not chosen"));
	}

	private static String said(Slider slider) {
		var node = slider.getAccessibilityNodeProvider()
				.createAccessibilityNodeInfo(0);
		return String.valueOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
				? AccessibilityNodeInfoCompat.wrap(node).getStateDescription()
				: node.getContentDescription());
	}

	// Seconds and neighbours are told apart up to ten minutes, and the header
	// says of a chosen picture what its tile does.
	@Test
	public void eachPlaceSaysItsOwnTime() {
		var sheet = show(way(600, List.of(
				earlier(1, 4 * 60_000 + 10_000, 0, false),
				earlier(2, 30_000, 0, false),
				earlier(3, 12 * 60_000, 0, false))));
		Slider knob = sheet.findViewById(R.id.go_back_knob);
		TextView said = sheet.findViewById(R.id.go_back_shown);
		ViewGroup row = sheet.findViewById(R.id.go_back_pictures);
		String[] times = {"4\u00a0min 10\u00a0s ago", "30 s ago",
				"12\u00a0min ago"};
		for (int i = 0; i < times.length; ++i) {
			TextView when = row.getChildAt(i).findViewById(R.id.earlier_when);
			assertEquals(times[i], when.getText().toString());
			row.getChildAt(i).performClick();
			assertEquals(times[i], said.getText().toString());
		}
		// A place a second for 3 seconds of the clock each, 250 of them back.
		knob.setValue(350);
		assertTrue(said.getText().toString(), said.getText().toString()
				.matches("12\u00a0min ago"));
		knob.setValue(500);
		assertTrue(said.getText().toString(), said.getText().toString()
				.matches("5\u00a0min \\d+\u00a0s ago"));
	}

	@Test
	public void cancelEndsWhatItShowedAndAskedForNothing() {
		var sheet = show(way(5, List.of(earlier(7, 60_000, 0, true))));
		assertTrue(sheet.findViewById(R.id.go_back_pictures) != null);
		sheet.findViewById(R.id.go_back_cancel).performClick();
		ShadowLooper.idleMainLooper();
		assertTrue(ended);
		assertTrue(went.isEmpty());
	}

	// One choice at a time, for the eye and for a screen reader, and "now"
	// can be chosen again.
	@Test
	public void aChosenPictureTakesTheChoiceFromTheKnob() {
		var sheet = show(way(5, List.of(earlier(7, 60_000, 0, false))));
		done.remove(0).run();
		Slider knob = sheet.findViewById(R.id.go_back_knob);
		var accent = knob.getThumbTintList();
		ViewGroup row = sheet.findViewById(R.id.go_back_pictures);
		knob.setValue(2);
		row.getChildAt(0).performClick();
		assertTrue(row.getChildAt(0).isSelected());
		assertEquals(5, (int) knob.getValue());
		assertNotEquals(accent, knob.getThumbTintList());
		assertEquals("not chosen", ViewCompat.getStateDescription(knob));
		knob.setValue(4);
		assertFalse(row.getChildAt(0).isSelected());
		assertEquals(accent, knob.getThumbTintList());
		knob.setValue(5);
		ShadowLooper.idleMainLooper();
		while (!done.isEmpty()) {
			done.remove(0).run();
			ShadowLooper.idleMainLooper();
		}
		// What runs is shown again, not only said.
		assertTrue(asked.get(asked.size() - 1).isEmpty());
		assertFalse(sheet.findViewById(R.id.go_back_confirm).isEnabled());
	}

	@Test
	@Config(qualifiers = "de")
	public void whatWasLeftOnAnotherDaySaysTheDay() {
		var sheet = show(way(0, List.of(earlier(7, 24 * 3_600_000L, 0, true))));
		ViewGroup row = sheet.findViewById(R.id.go_back_pictures);
		row.getChildAt(0).performClick();
		TextView said = sheet.findViewById(R.id.go_back_shown);
		assertTrue(said.getText().toString()
				.startsWith("verlassen gestern "));
	}

	@Test
	public void withoutSecondsOrPicturesItSaysThereIsNothingYet() {
		var sheet = show(way(0, List.of()));
		assertEquals(View.GONE,
				sheet.findViewById(R.id.go_back_seconds).getVisibility());
		assertEquals(View.GONE,
				sheet.findViewById(R.id.go_back_confirm).getVisibility());
		assertEquals(View.VISIBLE,
				sheet.findViewById(R.id.go_back_none).getVisibility());
	}

	// A low window with the largest text: all but the buttons scrolls.
	@Test
	@Config(qualifiers = "de-w640dp-h320dp-land-xhdpi", fontScale = 2f)
	public void inALowWindowTheButtonsAreInSightAtOnce() {
		var sheet = show(way(5, List.of(earlier(1, 60_000, 0, false))));
		ShadowLooper.idleMainLooper();
		View confirm = sheet.findViewById(R.id.go_back_confirm);
		int[] at = new int[2];
		confirm.getLocationInWindow(at);
		assertTrue(at[1] + confirm.getHeight() <=
				sheet.getWindow().getDecorView().getHeight());
		assertTrue(confirm.getHeight() > 0 && at[1] >= 0);
	}

	// After midnight what was before it is yesterday's, in the zone of the
	// phone.
	@Test
	public void theDayIsThatOfThePhone() {
		var screen = screens.build(MainActivity.class).setup();
		var zone = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
			long noon = 1_800_000_000_000L;
			long day = 24 * 3_600_000L;
			assertFalse(GoBackSheet.at(screen.get(), noon, noon)
					.contains("yesterday"));
			assertTrue(GoBackSheet.at(screen.get(), noon - day, noon)
					.startsWith("yesterday"));
		} finally {
			TimeZone.setDefault(zone);
		}
	}

	private static Keep.Earlier earlier(int id, long ago, long stood,
			boolean left) {
		return new Keep.Earlier(id, System.currentTimeMillis() - ago, stood,
				left, null);
	}

	// A way with places places, each a second apart, holding its number.
	private static Keep.Way way(int places,
			List<Keep.Earlier> earlier) {
		var seconds = new Seconds();
		long now = System.currentTimeMillis();
		for (int i = 0; i <= places; ++i) {
			seconds.add(Map.of("a", new byte[]{(byte) i}),
					now - (places - i + 1) * 3000L);
		}
		return new Keep.Way(Map.of("a", new byte[]{(byte) places}),
				places > 0 ? seconds.walk() : null, earlier, 0);
	}

	@NonNull
	private BottomSheetDialog show(Keep.Way way) {
		var screen = screens.build(MainActivity.class).setup();
		var sheet = GoBackSheet.show(screen.get(), new Keep(new Nothing()),
				way, new GoBackSheet.Picture() {
					@Override
					public void show(@Nullable Map<String, byte[]> picture,
							@NonNull Runnable then, @NonNull Runnable gone) {
						// A copy: the sheet's own goes on changing.
						asked.add(picture == null ? Map.of()
								: Map.of("a", picture.get("a").clone()));
						done.add(then);
					}

					@Override
					public void end() {
						ended = true;
					}
				}, new GoBackSheet.Choice() {
					@Override
					public void earlier(int id, @NonNull String said) {
						went.add("earlier " + id);
					}

					@Override
					public void seconds(int place, @NonNull String said) {
						went.add("seconds " + place);
					}
				}, () -> {
				}, Runnable::run);
		ShadowLooper.idleMainLooper();
		return sheet;
	}

	private static final class Nothing implements Keep.Storage {
		@NonNull
		@Override
		public KeptStore.Kept read() throws IOException {
			throw new IOException("none");
		}

		@Override
		public byte[] bytes(@NonNull KeptStore.Value value) {
			return null;
		}

		@Override
		public Map<String, KeptStore.Value> write(
				@NonNull Map<String, KeptStore.Value> values,
				@NonNull KeptStore.Bytes bytes,
				@NonNull KeptStore.Since since) {
			return null;
		}

		@Override
		public void leave(boolean again) {
		}

		@Override
		public void undo() {
		}
	}
}
