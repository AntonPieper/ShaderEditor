package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.PassFacts;
import de.markusfisch.android.shadereditor.opengl.PassTimes;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.HostDirective;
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
		assertEquals("9.0 мс", time(0).getText().toString());
		assertEquals(1, time(0).getLineCount());
		assertEquals("14.0 из 16.7 мс", sum().getText().toString());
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

	// 4, 0 and 8 of 16.7 ms: each step begins where the one before
	// it ends, under the names, and the line above ends with the last.
	@Test
	@Config(sdk = 35)
	public void theRowsAreStepsThroughTheFrame() {
		open("a.frag", "b.frag", "c.frag");
		tell(new PassTimes(true, Map.of(path("a.frag"), 4 * MS,
				path("b.frag"), 0L, path("c.frag"), 8 * MS), 12 * MS));
		layout();
		var picture = picture();
		float left = left(row(0).findViewById(R.id.pass_column));
		float width = picture.getWidth() - 16 * density() - left;
		assertStep(left, left + width * 4 / 16.667f, step(picture, 0));
		assertNull(step(picture, 1));
		assertStep(left + width * 4 / 16.667f, left + width * 12 / 16.667f,
				step(picture, 2));
		View divider = activity.findViewById(R.id.passes_divider);
		assertStep(left, left + width * 12 / 16.667f, line(picture,
				top(divider) + divider.getHeight() / 2, 0));
	}

	@Test
	@Config(sdk = 35)
	public void noStepWhereNoTimeIsKnown() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), PassTimes.UNKNOWN,
				path("main.frag"), 5 * MS), 5 * MS));
		layout();
		assertNull(step(picture(), 0));
		assertNotNull(step(picture(), 1));
		tell(PassTimes.UNAVAILABLE);
		layout();
		assertNull(step(picture(), 1));
	}

	// A new share of the same tenth is a new line, and no new layout.
	@Test
	public void newTimesOnlyDrawAgain() {
		open("sim.frag", "main.frag");
		tell(new PassTimes(true, Map.of(path("sim.frag"), 9_410_000L,
				path("main.frag"), 5_010_000L), 14_420_000));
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

	private static void assertStep(float left, float right, float[] step) {
		assertNotNull(step);
		assertEquals(left, step[0], 2);
		assertEquals(right, step[1], 2);
	}

	private Bitmap picture() {
		var root = activity.getWindow().getDecorView();
		var picture = Bitmap.createBitmap(root.getWidth(), root.getHeight(),
				Bitmap.Config.ARGB_8888);
		root.draw(new Canvas(picture));
		return picture;
	}

	private static int left(View view) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return at[0];
	}

	private static int top(View view) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return at[1];
	}

	// Where the step under a row is, null for none.
	private float[] step(Bitmap picture, int row) {
		View header = row(row).findViewById(R.id.pass_header);
		return line(picture, Math.round(top(header) + header.getHeight() +
				2.5f * density()), row);
	}

	// The first and last pixel of the names' colour at y, from the names on.
	private float[] line(Bitmap picture, int y, int row) {
		int color = ((TextView) row(row).findViewById(R.id.pass_name))
				.getCurrentTextColor();
		float[] line = null;
		for (int x = left(row(0).findViewById(R.id.pass_column));
				x < picture.getWidth(); ++x) {
			if (picture.getPixel(x, y) == color) {
				line = new float[]{line != null ? line[0] : x, x + 1};
			}
		}
		return line;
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
	private static RunningPasses passes(String... files) {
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
					i == files.length - 1, true, reads, List.of(), null,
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
			case "reads" -> List.of();
			case "canResize" -> true;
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
		var facts = new ArrayList<PassFacts>();
		for (String file : files) {
			facts.add(new PassFacts(path(file), true, List.of(), 1080, 2424,
					HostDirective.Format.RGBA8, 96, null, null, null, false,
					0));
		}
		watcher.onFacts(facts);
		ShadowLooper.idleMainLooper();
	}
}
