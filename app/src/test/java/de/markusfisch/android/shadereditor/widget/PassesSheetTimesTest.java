package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.PassFacts;
import de.markusfisch.android.shadereditor.opengl.PassMemory;
import de.markusfisch.android.shadereditor.opengl.PassTimes;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What the passes cost, in the sheet: a time in each row, a sum above
// them, and a word where this phone cannot tell.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		sdk = {23, 35})
public class PassesSheetTimesTest {
	private static final long MS = 1_000_000;

	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private ShaderEngine.PassWatcher watcher;
	private RunningPasses passes;
	private int limit;
	private List<OpenProject.Used> reads = List.of();
	private final List<PassFacts> facts = new ArrayList<>();
	private boolean writable = true;
	private boolean adds;
	// A first frame nothing reads is not drawn and has no tap.
	private String undrawn = "";

	@Test
	public void eachRowHasItsTimeAndTheLineTheSum() {
		open("seed.frag", "sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9_430_000L,
				path("main.frag"), 40_000L), 9_470_000));
		assertEquals("9.4 ms", time(1).getText().toString());
		assertEquals("< 0.1 ms", time(2).getText().toString());
		// Nothing is said of a first frame.
		assertEquals(View.GONE, time(0).getVisibility());
		assertEquals("9.5 of 16.7 ms", sum().getText().toString());
		assertTrue(row(1).getContentDescription().toString().startsWith(
				"sim.frag, 9.4 milliseconds a frame"));
		assertEquals("GPU time, 9.5 of 16.7 milliseconds", ((View) sum()
				.getParent()).getContentDescription().toString());
	}

	@Test
	public void aPassThatDidNotRunSaysZeroInThePalerColour() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 0L,
				path("main.frag"), 5 * MS), 5 * MS));
		assertEquals("0 ms", time(0).getText().toString());
		assertNotEquals(time(0).getTextColors().getDefaultColor(),
				((TextView) row(0).findViewById(R.id.pass_name))
						.getTextColors().getDefaultColor());
		assertTrue(row(0).getContentDescription().toString().contains(
				"not drawn now"));
	}

	@Test
	public void theMemoryIsUnderTheGpuTimeAndBesideEachTime() {
		open("seed.frag", "sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 400_000L,
				path("main.frag"), 5 * MS), 5_400_000));
		tell(new PassMemory(Map.of(path("seed.frag"), 2_600_000L,
				path("sim.frag"), 10_800_000L, path("main.frag"), 99_999L),
				182_400_000));
		assertEquals("about 182 MB", memory().getText().toString());
		assertEquals("Memory, about 182 MB", ((View) memory().getParent())
				.getContentDescription().toString());
		assertEquals("first frame \u00b7 2.6\u00a0MB", line(0));
		assertEquals(View.GONE, time(0).getVisibility());
		assertEquals("0.4 ms", time(1).getText().toString());
		assertEquals("11\u00a0MB", line(1));
		assertEquals("5.0 ms", time(2).getText().toString());
		assertTrue(row(1).getContentDescription().toString().startsWith(
				"sim.frag, 0.4 milliseconds a frame, 11\u00a0MB"));
		tell(PassTimes.UNAVAILABLE);
		assertEquals("11\u00a0MB", line(1));
		assertEquals(View.GONE, time(1).getVisibility());
		assertEquals("", line(2));
		tell(new PassMemory(Map.of(path("sim.frag"), 5_400_000L),
				91_000_000));
		assertEquals("about 91 MB", memory().getText().toString());
		assertEquals("5.4\u00a0MB", line(1));
	}

	@Test
	@Config(qualifiers = "de-w808dp-h360dp-land", sdk = 35)
	public void noRowJumpsAsTheNumbersCome() {
		assertNoRowJumps();
	}

	// "5.2 MB" fitted beside the name there and "1.3 ms \u00b7 5.2 MB" did not.
	@Test
	@Config(qualifiers = "de-w808dp-h360dp-land", fontScale = 2f, sdk = 35)
	public void noRowJumpsInTheLargestTextSideways() {
		assertNoRowJumps();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", sdk = 35)
	public void noRowJumpsUpright() {
		assertNoRowJumps();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", fontScale = 2f, sdk = 35)
	public void noRowJumpsInTheLargestTextUpright() {
		assertNoRowJumps();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", sdk = {23, 35})
	public void noActionOfARowIsCut() {
		assertNoActionIsCut();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", fontScale = 1.3f, sdk = 35)
	public void noActionOfARowIsCutInLargerText() {
		assertNoActionIsCut();
	}

	@Test
	@Config(qualifiers = "ar-ldrtl-w360dp-h808dp", fontScale = 1.3f, sdk = 35)
	public void noActionOfARowIsCutFromRightToLeft() {
		assertNoActionIsCut();
	}

	// Fit stands first in a line there, and its outline is its left edge.
	private void assertNoActionIsCut() {
		adds = true;
		open("seed.frag", "ink.frag", "main.frag");
		facts.set(1, new PassFacts(path("ink.frag"), true, List.of(), 64, 64,
				HostDirective.Format.RGBA16F, 32, null, new float[4],
				new float[]{3.97f, 1, 1, 1}, false, 0));
		tell(PassMemory.NONE);
		row(1).performClick();
		ShadowLooper.idleMainLooper();
		layout();
		ViewGroup actions = row(1).findViewById(R.id.pass_actions);
		for (int id : new int[]{R.id.pass_open, R.id.pass_add_input,
				R.id.pass_fit}) {
			View action = actions.findViewById(id);
			assertTrue(action.isShown());
			int left = 0;
			for (View v = action; v != row(1); v = (View) v.getParent()) {
				left += v.getLeft();
				ViewGroup in = (ViewGroup) v.getParent();
				int start = in.getClipToPadding() ? in.getPaddingLeft() : 0;
				int end = in.getWidth() - (in.getClipToPadding()
						? in.getPaddingRight() : 0);
				assertTrue(action + " in " + in, left >= start &&
						left + action.getWidth() <= end);
			}
		}
		// The words still stand under the name.
		TextView open = actions.findViewById(R.id.pass_open);
		TextView name = row(1).findViewById(R.id.pass_name);
		int[] a = new int[2];
		int[] b = new int[2];
		open.getLocationInWindow(a);
		name.getLocationInWindow(b);
		boolean mirrored = open.getLayoutDirection() ==
				View.LAYOUT_DIRECTION_RTL;
		assertEquals(mirrored ? b[0] + name.getWidth()
						: b[0], mirrored
						? a[0] + open.getWidth() - open.getPaddingRight()
						: a[0] + open.getPaddingLeft(), 1);
	}

	private void assertNoRowJumps() {
		open("seed.frag", "ink.frag", "main.frag");
		layout();
		var heights = heights();
		tell(new PassMemory(Map.of(path("seed.frag"), 10_471_680L,
				path("ink.frag"), 5_235_840L, path("main.frag"), 10_471_680L),
				26_000_000));
		layout();
		assertEquals(heights, heights());
		assertEquals("erster Frame \u00b7 10\u00a0MB", line(0));
		for (long nanos : new long[]{1_300_000, 13_100_000, 0}) {
			tell(new PassTimes(true, Map.of(path("ink.frag"), nanos,
					path("main.frag"), nanos), 2 * nanos));
			layout();
			assertEquals(heights, heights());
		}
	}

	// Names that fit beside the size or a short time, and not beside what
	// comes later. Few sheets, as each stays in memory until the test ends.
	@Test
	@Config(sdk = 35)
	public void noRowJumpsWhateverItsName() {
		var jumps = new StringBuilder();
		for (int[] lengths : new int[][]{{7, 8}, {9, 10}, {11, 12}, {26, 29}}) {
			String one = "s".repeat(lengths[0]) + ".frag";
			String two = "s".repeat(lengths[1]) + ".frag";
			open(one, two, "main.frag");
			layout();
			var heights = heights();
			// All memories before the first time, then each with each time.
			for (long nanos : new long[]{0, 400_000, 40_000, 9_900_000,
					10_100_000}) {
				if (nanos > 0) {
					tell(new PassTimes(true, Map.of(path(one), nanos,
							path(two), nanos), 2 * nanos));
				}
				for (long bytes : new long[]{0, 262_144, 10_800_000,
						182_400_000}) {
					tell(new PassMemory(Map.of(path(one), bytes, path(two),
							bytes), 400_000_000));
					layout();
					if (!heights.equals(heights())) {
						jumps.append(one).append(' ').append(bytes).append(' ')
								.append(nanos).append("; ");
					}
				}
			}
		}
		assertEquals("", jumps.toString());
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp", fontScale = 2f, sdk = 35)
	public void noCostIsCutInTheLargestText() {
		assertCosts(List.of("a-long-name.frag", "main.frag"), true);
		assertCosts(List.of("a.frag", "b.frag", "c.frag", "d.frag",
				"e.frag"), true);
	}

	// Both in one line do not fit beside the lanes there.
	@Test
	@Config(qualifiers = "ru-w320dp-h640dp", fontScale = 2f, sdk = 35)
	public void onASmallScreenTheMemoryStaysUnderTheName() {
		assertCosts(List.of("a.frag", "b.frag", "c.frag", "d.frag"), false);
	}

	// No row is higher than with its size and time alone, as the memory is
	// in the height the name has anyway.
	@Test
	@Config(sdk = 35)
	public void theMemoryMakesNoRowHigher() {
		assertCosts(List.of("buffer-a.frag", "main.frag"), false);
		assertEquals(58, row(0).getHeight());
		assertEquals(row(1).getHeight(), row(0).getHeight());
	}

	// The values are told anew as the shader runs. Where no room is left
	// after them, the facts of the pass have the memory once it is opened.
	@Test
	@Config(qualifiers = "en-w360dp-h808dp", sdk = 35)
	public void theValuesOfAPassAndItsMemoryTakeOneLine() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 400_000L), 400_000));
		for (boolean opened : new boolean[]{false, true}) {
			if (opened) {
				row(0).performClick();
				ShadowLooper.idleMainLooper();
			}
			int height = 0;
			for (float high : new float[]{2, 1.5f, 12.5f, 2}) {
				values(0, high, 1080);
				tell(new PassMemory(Map.of(path("sim.frag"), 20_900_000L),
						60_000_000));
				layout();
				height = height == 0 ? row(0).getHeight() : height;
				assertEquals(height, row(0).getHeight());
				assertEquals(high == 2 ? "values 0 to 2 \u00b7 21\u00a0MB"
						: high == 1.5f ? "values 0 to 1.50"
						: "values 0 to 12.5", line(0));
				TextView told = row(0).findViewById(R.id.pass_facts);
				assertEquals(!opened ? "" : high == 2 ? "rgba16f"
						: "rgba16f \u00b7 21\u00a0MB", told.getText().toString());
				assertTrue(row(0).getContentDescription().toString()
						.contains("21\u00a0MB"));
			}
			assertTrue(opened || height == 58);
		}
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", sdk = 35)
	public void theKeptPlaceTakesNoLineOfItsOwn() {
		open("sim.frag", "main.frag");
		values(-1.25f, 3.4f, 64);
		tell(new PassTimes(true, Map.of(path("sim.frag"), 400_000L), 400_000));
		tell(new PassMemory(Map.of(path("sim.frag"), 32_768L), 60_000_000));
		layout();
		assertEquals(58, row(0).getHeight());
	}

	@Test
	public void theKeptPlaceIsNotSpoken() {
		undrawn = "seed.frag";
		open("seed.frag", "sim.frag", "main.frag");
		assertTrue(line(0).contains("00"));
		assertFalse(row(0).findViewById(R.id.pass_line)
				.isImportantForAccessibility());
	}

	// No size stands there in a project that cannot be changed.
	@Test
	@Config(qualifiers = "de-w360dp-h808dp", sdk = 35)
	public void noRowJumpsWhereNothingCanBeChanged() {
		assertNoReadOnlyRowJumps();
	}

	@Test
	@Config(qualifiers = "de-w360dp-h808dp", fontScale = 2f, sdk = 35)
	public void noRowJumpsWhereNothingCanBeChangedInTheLargestText() {
		assertNoReadOnlyRowJumps();
	}

	private void assertNoReadOnlyRowJumps() {
		writable = false;
		var names = new ArrayList<String>();
		for (int length : new int[]{9, 11, 13}) {
			names.add("s".repeat(length) + ".frag");
		}
		assertSteady(names);
		names.clear();
		for (int length : new int[]{15, 17, 19}) {
			names.add("s".repeat(length) + ".frag");
		}
		assertSteady(names);
	}

	private void assertSteady(List<String> files) {
		open(files.toArray(new String[0]));
		var bytes = new HashMap<ProjectPath, Long>();
		for (String file : files) {
			bytes.put(path(file), 20_900_000L);
		}
		tell(new PassMemory(bytes, 60_000_000));
		layout();
		var heights = heights();
		for (long nanos : new long[]{400_000, 13_100_000, 40_000}) {
			var costs = new HashMap<ProjectPath, Long>();
			for (String file : files) {
				costs.put(path(file), nanos);
			}
			tell(new PassTimes(true, costs, 3 * nanos));
			layout();
			assertEquals(heights, heights());
		}
	}

	// A size that got shorter stands where it would in a sheet opened anew.
	@Test
	@Config(qualifiers = "de-w360dp-h808dp", fontScale = 1.3f, sdk = 35)
	public void aRowStandsAsInASheetOpenedAnew() {
		String name = "s".repeat(7) + ".frag";
		var heights = new ArrayList<Integer>();
		for (boolean wasLarge : new boolean[]{true, false}) {
			open(name, "main.frag");
			if (wasLarge) {
				tell(new PassMemory(Map.of(path(name), 20_900_000L),
						60_000_000));
				tell(new PassTimes(true, Map.of(path(name), 1_300_000L),
						1_300_000));
				layout();
			}
			facts.set(0, new PassFacts(path(name), true, List.of(), 135, 303,
					HostDirective.Format.RGBA8, 96, null, null, null, false,
					0));
			tell(new PassMemory(Map.of(path(name), 330_000L), 2_000_000));
			tell(new PassTimes(true, Map.of(path(name), 1_300_000L),
					1_300_000));
			layout();
			heights.add(row(0).getHeight());
		}
		assertEquals(heights.get(1), heights.get(0));
	}

	// "sim.frag" holds values from low to high.
	private void values(float low, float high, int width) {
		facts.set(0, new PassFacts(path("sim.frag"), true, List.of(), width,
				width, HostDirective.Format.RGBA16F, 32, null,
				new float[]{low, low, low, 1}, new float[]{high, high, high, 1},
				false, 0));
	}

	private void assertCosts(List<String> files, boolean joined) {
		open(files.toArray(new String[0]));
		var bytes = new HashMap<ProjectPath, Long>();
		var costs = new HashMap<ProjectPath, Long>();
		for (String file : files) {
			bytes.put(path(file), 182_400_000L);
			costs.put(path(file), 40_000L);
		}
		layout();
		tell(new PassMemory(bytes, 1_999_000_000));
		tell(new PassTimes(true, costs, 14 * MS));
		layout();
		for (int i = 0; i < files.size(); ++i) {
			TextView line = row(i).findViewById(R.id.pass_line);
			String time = time(i).getText().toString();
			assertEquals(joined, time.endsWith("\u00b7 182\u00a0МБ"));
			assertEquals(joined ? View.GONE : View.VISIBLE,
					line.getVisibility());
			for (TextView text : new TextView[]{joined ? time(i) : line,
					time(i)}) {
				assertTrue(text.getPaint().measureText(
						text.getText().toString()) +
						text.getCompoundPaddingLeft() <= text.getWidth() + 1);
				assertEquals(1, text.getLineCount());
				assertTrue(text.getRight() <=
						((View) text.getParent()).getWidth());
			}
		}
		assertTrue(memory().getRight() <=
				((View) memory().getParent()).getWidth());
	}

	private String line(int row) {
		TextView line = row(row).findViewById(R.id.pass_line);
		return line.getText().toString();
	}

	private List<Integer> heights() {
		var heights = new ArrayList<Integer>();
		for (int i = 0; i < rows().getChildCount(); ++i) {
			heights.add(row(i).getHeight());
		}
		return heights;
	}

	@Test
	@Config(qualifiers = "de-w360dp-h640dp")
	public void anImageSaysItsMemoryBesideWhatItIs() {
		reads = List.of(new OpenProject.Used(path("photo.jpg"), true,
				new FileRole(FileRole.Kind.TEXTURE, List.of(
						path("main.frag")))));
		open("sim.frag", "main.frag");
		ViewGroup also = activity.findViewById(R.id.passes_also);
		TextView line = also.getChildAt(1).findViewById(
				R.id.navigation_detail);
		String role = line.getText().toString();
		tell(new PassMemory(Map.of(path("photo.jpg"), 1_500_000L), 9_000_000));
		// The same row: a finger or a screen reader may be on it.
		assertSame(line, also.getChildAt(1).findViewById(
				R.id.navigation_detail));
		assertEquals(role + " \u00b7 1,5\u00a0MB", line.getText().toString());
		assertEquals("photo.jpg, Bild, " + role + ", 1,5\u00a0MB",
				also.getChildAt(1).getContentDescription().toString());
		assertEquals("etwa 9,0 MB", memory().getText().toString());
	}

	// It ran, and the GPU does not tell how long.
	@Test
	public void aPassWithoutANumberHasADash() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), PassTimes.UNKNOWN,
				path("main.frag"), 5 * MS), 5 * MS));
		assertEquals("\u2013", time(0).getText().toString());
		assertEquals(View.VISIBLE, time(0).getVisibility());
		var spoken = row(0).getContentDescription().toString();
		assertTrue(spoken, spoken.startsWith("sim.frag, time not known"));
		assertEquals("5.0 of 16.7 ms", sum().getText().toString());
	}

	// Nothing moves when the first times come, nor as they change.
	@Test
	public void thePlaceOfATimeIsKept() {
		open("sim.frag", "main.frag");
		layout();
		int height = row(0).getHeight();
		int top = row(0).getTop();
		assertEquals(View.INVISIBLE, time(0).getVisibility());
		assertEquals(View.INVISIBLE, sum().getVisibility());
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9 * MS,
				path("main.frag"), 5 * MS), 14 * MS));
		layout();
		assertEquals(View.VISIBLE, time(0).getVisibility());
		assertEquals(height, row(0).getHeight());
		assertEquals(top, row(0).getTop());
	}

	@Test
	public void aPhoneThatCannotTellSaysSoOnce() {
		open("sim.frag", "main.frag");
		tell(PassTimes.UNAVAILABLE);
		assertEquals(View.GONE, time(0).getVisibility());
		assertEquals("not available on this phone",
				sum().getText().toString());
		assertEquals(View.VISIBLE, sum().getVisibility());
	}

	@Test
	public void aLimitGivesAFrameMoreTime() {
		limit = 30;
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), MS,
				path("main.frag"), MS), 2 * MS));
		assertEquals("2.0 of 33.3 ms", sum().getText().toString());
	}

	@Test
	public void onePassHasTheSumOnly() {
		open("main.frag");
		tell(new PassTimes(true, Map.of(path("main.frag"), 5 * MS), 5 * MS));
		assertEquals(0, rows().getChildCount());
		assertEquals("5.0 of 16.7 ms", sum().getText().toString());
	}

	// The time ends with the digits of the size, right under them. Text has
	// its real size in the tests of Android 15 only, as below.
	@Test
	@Config(sdk = 35)
	public void theTimeIsUnderTheSize() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9 * MS,
				path("main.frag"), 5 * MS), 14 * MS));
		layout();
		TextView size = row(0).findViewById(R.id.pass_size);
		assertEquals(size.getRight() - size.getCompoundPaddingEnd(),
				time(0).getRight());
		assertEquals(size.getPaddingTop() + size.getLayout().getHeight(),
				time(0).getTop(), 2);
		assertTrue(time(0).getBottom() <= size.getBottom());
		assertTrue(size.getHeight() >= 48 * density());
		assertEquals(58 * density(), row(0).getHeight(), density());
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp", fontScale = 2f, sdk = 35)
	public void inTheLargestTextBothGoBelowTheName() {
		open("a-long-name.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("a-long-name.frag"), 9 * MS,
				path("main.frag"), 5 * MS), 14 * MS));
		layout();
		View end = row(0).findViewById(R.id.pass_end);
		TextView size = row(0).findViewById(R.id.pass_size);
		assertEquals(row(0).<View>findViewById(R.id.pass_column),
				end.getParent());
		assertEquals(size.getLeft(), time(0).getLeft());
		assertEquals(size.getPaddingTop() + size.getLayout().getHeight(),
				time(0).getTop(), 2);
		assertEquals("9,0 мс", time(0).getText().toString());
		assertEquals(1, time(0).getLineCount());
		assertEquals("14,0 из 16,7 мс", sum().getText().toString());
		assertTrue(sum().getRight() <= ((View) sum().getParent()).getWidth());
	}

	// With too many lanes all rows but the shown one are pale, and their
	// times are not.
	@Test
	public void theTimesOfPaleRowsStayStrong() {
		var files = new String[20];
		for (int i = 0; i < files.length; ++i) {
			files[i] = "p" + i + ".frag";
		}
		open(files);
		int pale = 0;
		for (int i = 0; i < files.length; ++i) {
			View name = row(i).findViewById(R.id.pass_name);
			pale += name.getAlpha() < 1 ? 1 : 0;
			assertEquals(1f, row(i).getAlpha(), 0f);
			assertEquals(1f, ((View) time(i).getParent()).getAlpha(), 0f);
			assertEquals(1f, time(i).getAlpha(), 0f);
		}
		assertTrue(pale > 0);
	}

	// 4, 0 and 8 of 16.7 ms: two parts from the left, in the colours of the
	// marks, as wide as the line of the quality; 12 dp in the place of the
	// line that was there.
	@Test
	@Config(sdk = 35)
	public void theBarHasAPartForEachPass() {
		open("a.frag", "b.frag", "c.frag");
		tell(new PassTimes(true, Map.of(path("a.frag"), 4 * MS,
				path("b.frag"), 0L, path("c.frag"), 8 * MS), 12 * MS));
		layout();
		assertNull(mark(1));
		assertNotEquals(mark(0), mark(2));
		assertEquals(mark(0).intValue(), pixel(2 / 16.667f));
		assertEquals(mark(2).intValue(), pixel(5 / 16.667f));
		assertEquals(mark(2).intValue(), pixel(11.8f / 16.667f));
		int free = pixel(12.2f / 16.667f);
		assertNotEquals(mark(2).intValue(), free);
		assertEquals(free, pixel(.99f));
		View line = activity.findViewById(R.id.passes_memory);
		assertEquals(line.getPaddingLeft(), bar().bar().left, 0);
		assertEquals(line.getWidth() - line.getPaddingRight(),
				bar().bar().right, 0);
		assertEquals(line.getBottom() + 17 * density(), bar().getBottom(), 1);
	}

	@Test
	public void aPhoneThatCannotTellHasNoMarks() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9 * MS,
				path("main.frag"), PassTimes.UNKNOWN), 9 * MS));
		assertNotNull(time(0).getCompoundDrawablesRelative()[0]);
		assertNull(time(1).getCompoundDrawablesRelative()[0]);
		tell(PassTimes.UNAVAILABLE);
		assertNull(time(0).getCompoundDrawablesRelative()[0]);
	}

	// Also on the text above it, 12 dp are too few for a finger. A drag
	// is not a tap.
	@Test
	public void aTapOnAPartChoosesItsRow() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9 * MS,
				path("main.frag"), 5 * MS), 14 * MS));
		layout();
		assertTrue(row(1).isActivated());
		var text = (View) sum().getParent();
		float x = bar().bar().left + 20 * density();
		touch(text, MotionEvent.ACTION_DOWN, x);
		touch(text, MotionEvent.ACTION_UP, x + 60 * density());
		assertTrue(row(1).isActivated());
		touch(text, MotionEvent.ACTION_DOWN, x);
		touch(text, MotionEvent.ACTION_UP, x);
		assertTrue(row(0).isActivated());
		x = bar().bar().left + .7f * bar().bar().width();
		touch(bar(), MotionEvent.ACTION_DOWN, x);
		touch(bar(), MotionEvent.ACTION_UP, x);
		assertTrue(row(1).isActivated());
	}

	// Also a second time, after the list was scrolled away from it.
	@Test
	public void aTapOnAPartBringsItsRowIntoView() {
		// It is there at once then.
		Settings.Global.putFloat(RuntimeEnvironment.getApplication()
						.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 0);
		var files = new String[20];
		for (int i = 0; i < files.length; ++i) {
			files[i] = "p" + i + ".frag";
		}
		open(files);
		tell(new PassTimes(true, Map.of(path("p0.frag"), 9 * MS), 9 * MS));
		layout();
		// Pulled up; low, the sheet does not have the bar.
		View scroll = activity.findViewById(R.id.passes_scroll);
		BottomSheetBehavior.from((View) scroll.getParent()).setState(
				BottomSheetBehavior.STATE_EXPANDED);
		ShadowLooper.idleMainLooper();
		layout();
		for (int tap = 0; tap < 2; ++tap) {
			scroll.scrollTo(0, rows().getTop() + row(15).getTop());
			assertTrue(scroll.getScrollY() > rows().getTop() +
					row(0).getBottom());
			float x = bar().bar().left + 20 * density();
			touch(bar(), MotionEvent.ACTION_DOWN, x);
			touch(bar(), MotionEvent.ACTION_UP, x);
			layout();
			rows().getViewTreeObserver().dispatchOnPreDraw();
			ShadowLooper.idleMainLooper();
			assertTrue(row(0).isActivated());
			// Of a row taller than the list, its end with the actions.
			assertTrue("tap " + tap, scroll.getScrollY() < rows().getTop() +
					row(0).getBottom());
		}
	}

	// Another share of the same tenth moves the bar, and lays nothing out.
	@Test
	public void newTimesOnlyDrawAgain() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9_410_000L,
				path("main.frag"), 5_010_000L), 14_420_000));
		layout();
		int[] layouts = {0};
		rows().getViewTreeObserver().addOnGlobalLayoutListener(
				() -> ++layouts[0]);
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9_430_000L,
				path("main.frag"), 5_000_000L), 14_430_000));
		assertEquals(0, layouts[0]);
		tell(new PassTimes(true, Map.of(path("sim.frag"), 12 * MS,
				path("main.frag"), 5 * MS), 17 * MS));
		assertNotEquals(0, layouts[0]);
	}

	private FrameBar bar() {
		return activity.findViewById(R.id.passes_bar);
	}

	// The colour of the mark of a row, null for none.
	private Integer mark(int row) {
		var mark = (GradientDrawable) time(row)
				.getCompoundDrawablesRelative()[0];
		return mark != null ? mark.getColor().getDefaultColor() : null;
	}

	// The colour of the bar at a share of its width.
	private int pixel(float share) {
		var picture = Bitmap.createBitmap(bar().getWidth(),
				bar().getHeight(), Bitmap.Config.ARGB_8888);
		bar().draw(new Canvas(picture));
		return picture.getPixel(Math.round(bar().bar().left +
				share * bar().bar().width()), (int) bar().bar().centerY());
	}

	private static void touch(View view, int action, float x) {
		var event = MotionEvent.obtain(0, 0, action, x, 5, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
		ShadowLooper.idleMainLooper();
	}

	private static ProjectPath path(String file) {
		return ProjectPath.of(file);
	}

	private float density() {
		return activity.getResources().getDisplayMetrics().density;
	}

	private ViewGroup rows() {
		return activity.findViewById(R.id.passes_list);
	}

	private View row(int row) {
		return rows().getChildAt(row);
	}

	private TextView time(int row) {
		return row(row).findViewById(R.id.pass_time);
	}

	private TextView sum() {
		return activity.findViewById(R.id.passes_gpu_time);
	}

	private TextView memory() {
		return activity.findViewById(R.id.passes_memory_sum);
	}

	private void tell(PassMemory memory) {
		watcher.onFacts(facts, memory);
		ShadowLooper.idleMainLooper();
	}

	private void tell(PassTimes times) {
		watcher.onTimes(times);
		ShadowLooper.idleMainLooper();
	}

	private void layout() {
		var root = activity.getWindow().getDecorView();
		var metrics = activity.getResources().getDisplayMetrics();
		root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				metrics.heightPixels, View.MeasureSpec.EXACTLY));
		root.layout(0, 0, metrics.widthPixels, metrics.heightPixels);
	}

	// "seed.frag" is a first frame; each of many passes reads all
	// before it.
	private RunningPasses passes(String... files) {
		var rows = new ArrayList<RunningPasses.Row>();
		for (int i = 0; i < files.length; ++i) {
			var reads = new ArrayList<RunningPasses.Read>();
			for (int other = 0; files.length > 3 && other < i; ++other) {
				reads.add(new RunningPasses.Read(other,
						RunningPasses.ReadKind.THIS_FRAME));
			}
			var file = path(files[i]);
			rows.add(new RunningPasses.Row(file, files[i].equals("seed.frag")
					? RunningPasses.Kind.FIRST_FRAME : RunningPasses.Kind.PASS,
					i == files.length - 1, !files[i].equals(undrawn), reads, List.of(), null,
					List.of(), new RunningPasses.SizeLine(file, 1, false, 1, 0,
					0), 0, 1));
		}
		return new RunningPasses(rows);
	}

	private Object answer(String method, Class<?> result, Object[] args) {
		return switch (method) {
			case "passes" -> passes;
			case "watchPasses" -> {
				watcher = (ShaderEngine.PassWatcher) args[0];
				yield null;
			}
			case "getFrameRateLimit" -> limit;
			case "reads" -> reads;
			case "canResize" -> writable;
			case "canAddInput", "canAddPass" -> adds;
			default -> result == boolean.class ? (Object) false
					: result == int.class ? (Object) 0
					: result == float.class ? (Object) 1f : null;
		};
	}

	private <T> T fake(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) ->
						answer(method.getName(), method.getReturnType(), args)));
	}

	private void open(String... files) {
		passes = passes(files);
		var controller = screens.build(AppCompatActivity.class);
		activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create();
		var root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.activity_main, root);
		activity.setContentView(root);
		controller.start().resume().visible();
		new PassesSheet(activity, fake(PassesSheet.Engine.class),
				fake(PassesSheet.Code.class), fake(PassesSheet.Line.class),
				fake(PassesSheet.Host.class)).toggle();
		ShadowLooper.idleMainLooper();
		facts.clear();
		for (String file : files) {
			facts.add(new PassFacts(path(file), true, List.of(), 1080, 2424,
					HostDirective.Format.RGBA8, 96, null, null, null, false,
					0));
		}
		watcher.onFacts(facts, PassMemory.NONE);
		ShadowLooper.idleMainLooper();
	}
}
