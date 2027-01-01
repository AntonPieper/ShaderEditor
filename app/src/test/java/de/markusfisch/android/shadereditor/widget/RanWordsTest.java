package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.Layout;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Ran;

// What the sheet says of how a shader ran, which no emulator can: none has
// a GPU timer.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h800dp-xhdpi")
public class RanWordsTest {
	private static final ProjectPath CORAL = ProjectPath.of("Coral.frag");
	private static final ProjectPath MOON = ProjectPath.of("Moon.frag");
	private static final Shown BOTH = new Shown(CORAL, CORAL, false);
	private static final Shown OTHER = new Shown(MOON, MOON, false);

	// gpu: -1 where not known, fps: -1 where drawn on change.
	private static Ran ran(int minutes, double fps, double gpu, int limit,
			long at) {
		long[] counts = new long[Ran.COUNTS];
		long seen = minutes * 60_000_000_000L;
		counts[Ran.SEEN] = seen;
		counts[Ran.PICTURES] = 1;
		counts[Ran.MOVING] = fps < 0 ? 0 : seen;
		counts[Ran.MOVED] = Math.round(fps * minutes * 60);
		counts[Ran.LIMIT] = limit;
		counts[Ran.TIMED] = gpu < 0 ? 0 : seen;
		counts[Ran.GPU] = Math.round(gpu * seen);
		return new Ran(CORAL, "Coral.frag", at, counts);
	}

	private static Ran ran(int minutes, double fps, double gpu) {
		return ran(minutes, fps, gpu, 0, 0);
	}

	private static Context context() {
		return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
				R.style.Theme_ShaderEditor);
	}

	private static String words(Shown shown, boolean own, Ran home,
			Ran lock) {
		CharSequence words = RanWords.of(context(), CORAL, shown, own,
				home != null ? List.of(home) : List.of(),
				lock != null ? List.of(lock) : List.of());
		return words != null ? words.toString().replace('\u00a0', ' ') : null;
	}

	private static String atHome(Ran ran) {
		return words(BOTH, false, ran, null);
	}

	@Test
	public void whatItIsAndWhatItWas() {
		Ran ran = ran(102, 58, .26);
		assertEquals("As wallpaper\n58 fps \u00b7 GPU 26% \u00b7 " +
				"1 h 42 min in sight", atHome(ran));
		assertEquals("Last time as wallpaper\n58 fps \u00b7 GPU 26% \u00b7 " +
				"1 h 42 min in sight", words(OTHER, false, ran, null));
	}

	@Test
	public void whatIsNotKnownIsLeftOut() {
		assertEquals("As wallpaper\n58 fps \u00b7 5 min in sight",
				atHome(ran(5, 58, -1)));
		assertEquals("As wallpaper\nGPU 2% \u00b7 2 h in sight",
				atHome(ran(120, -1, .02)));
		assertEquals("As wallpaper\n1 min in sight", atHome(ran(1, -1, -1)));
	}

	@Test
	public void aLittleIsNotNothingAndALimitIsSaid() {
		assertEquals("As wallpaper\n<1 fps \u00b7 GPU <1% \u00b7 5 min in sight",
				atHome(ran(5, .5, .004)));
		assertEquals("As wallpaper\n30 fps (at most 30) \u00b7 5 min in sight",
				atHome(ran(5, 30, -1, 30, 0)));
	}

	@Test
	public void nothingUnderAMinuteAndOfAnotherShader() {
		assertNull(atHome(null));
		assertNull(words(OTHER, false, null, null));
		Ran short_ = ran(1, 58, .26);
		--short_.counts()[Ran.SEEN];
		assertNull(atHome(short_));
		assertNull(words(OTHER, true, short_, short_));
		assertNull(RanWords.of(context(), MOON, OTHER, false,
				List.of(ran(5, 58, .26)), List.of()));
	}

	@Test
	public void twoCopiesAlikeAreOneAndElseTwo() {
		assertEquals("As wallpaper\n58 fps \u00b7 GPU 25% \u00b7 " +
						"1 h 30 min in sight",
				words(BOTH, true, ran(60, 58, .24), ran(30, 58, .27)));
		assertEquals("Home screen\n58 fps \u00b7 GPU 24% \u00b7 1 h in sight\n" +
						"Lock screen\n30 fps (at most 30) \u00b7 GPU 12% " +
						"\u00b7 30 min in sight",
				words(BOTH, true, ran(60, 58, .24), ran(30, 30, .12, 30, 0)));
		assertEquals("As wallpaper\n58 fps \u00b7 5 min in sight",
				words(BOTH, true, null, ran(5, 58, -1)));
	}

	// Of one limit, and the same known of both.
	@Test
	public void alikeEndsAtFiveFpsAndTenPointsOfTheGpu() {
		Ran home = ran(60, 58, .24);
		assertEquals(2, words(BOTH, true, home, ran(60, 54, .24))
				.split("\n").length);
		assertEquals(4, words(BOTH, true, home, ran(60, 52, .24))
				.split("\n").length);
		assertEquals(2, words(BOTH, true, home, ran(60, 58, .33))
				.split("\n").length);
		assertEquals(4, words(BOTH, true, home, ran(60, 58, .35))
				.split("\n").length);
	}

	@Test
	public void aLastTimeUnderAMinuteIsNotTheOneBefore() {
		Ran last = ran(1, 58, .26, 0, 2);
		--last.counts()[Ran.SEEN];
		assertNull(words(OTHER, true, last, ran(60, 58, .26, 0, 1)));
		assertNull(words(OTHER, true, ran(60, 58, .26, 0, 1), last));
	}

	// A sum would tell of both what is known of one.
	@Test
	public void whatIsKnownOfOneCopyAloneIsNotToldOfBoth() {
		assertEquals("Home screen\n58 fps \u00b7 GPU 5% \u00b7 1 h in sight\n" +
						"Lock screen\n58 fps \u00b7 30 min in sight",
				words(BOTH, true, ran(60, 58, .05), ran(30, 58, -1)));
		assertEquals("Home screen\n1 fps \u00b7 1 h in sight\n" +
						"Lock screen\n30 min in sight",
				words(BOTH, true, ran(60, 1, -1), ran(30, -1, -1)));
	}

	@Test
	public void theScreenItRunsOnCounts() {
		Ran home = ran(60, 58, -1, 0, 1);
		Ran lock = ran(30, 20, -1, 0, 2);
		assertEquals("As wallpaper\n58 fps \u00b7 1 h in sight",
				words(new Shown(CORAL, MOON, true), true, home, lock));
		assertEquals("Lock screen\n20 fps \u00b7 30 min in sight",
				words(new Shown(MOON, CORAL, true), true, home, lock));
		// The home screen's copy, where that shows another app's picture.
		assertEquals("Lock screen\n58 fps \u00b7 1 h in sight",
				words(new Shown(null, CORAL, false), false, home, lock));
		// Neither: the one that was it last.
		assertEquals("Last time as wallpaper\n20 fps \u00b7 30 min in sight",
				words(OTHER, false, home, lock));
		assertEquals("Last time as wallpaper\n58 fps \u00b7 1 h in sight",
				words(OTHER, false, ran(60, 58, -1, 0, 3), lock));
	}

	// No word is broken, at the longest and the largest.
	@Test
	@Config(sdk = 35)
	public void itFits() throws Exception {
		Locale before = Locale.getDefault();
		for (String look : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW", "de-w840dp-h400dp-land"}) {
			RuntimeEnvironment.setQualifiers("w360dp-h800dp-port-xhdpi");
			RuntimeEnvironment.setQualifiers("+" + look);
			Locale.setDefault(RuntimeEnvironment.getApplication()
					.getResources().getConfiguration().getLocales().get(0));
			for (float font : new float[]{1, 2}) {
				Ran home = ran(102, 58, .26);
				draw(look + "-" + font, font, RanWords.of(context(), CORAL,
						BOTH, false, List.of(home), List.of()));
				draw(look + "-two-" + font, font, RanWords.of(context(),
						CORAL, BOTH, true, List.of(ran(1602, 58, .26)),
						List.of(ran(642, 30, .12, 30, 0))));
			}
		}
		Locale.setDefault(before);
	}

	// As Android 6 does it, every text by as much.
	private static void grow(View view, float font) {
		if (view instanceof TextView text) {
			text.setTextSize(TypedValue.COMPLEX_UNIT_PX,
					text.getTextSize() * font);
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				grow(group.getChildAt(i), font);
			}
		}
	}

	// The picture is for the report, only where asked for.
	private static void draw(String name, float font, CharSequence words)
			throws Exception {
		View sheet = LayoutInflater.from(context()).inflate(
				R.layout.sheet_rest, null);
		sheet.<FileNameView>findViewById(R.id.sheet_name).setName("Coral");
		sheet.<RateText>findViewById(R.id.sheet_line).say("60 fps", false);
		sheet.<MaterialButton>findViewById(R.id.sheet_wallpaper)
				.setText(R.string.update_wallpaper);
		var fit = Class.forName("de.markusfisch.android.shadereditor" +
				".activity.managers.SheetPath").getDeclaredMethod("fitLarge",
				FittingLinearLayout.class);
		fit.setAccessible(true);
		sheet.<FittingLinearLayout>findViewById(R.id.sheet_large).setFits(
				row -> {
			try {
				return (Boolean) fit.invoke(null, row);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
		TextView lines = sheet.findViewById(R.id.sheet_ran);
		lines.setText(words);
		lines.setVisibility(View.VISIBLE);
		grow(sheet, font);
		sheet.measure(View.MeasureSpec.makeMeasureSpec(sheet.getResources()
						.getDisplayMetrics().widthPixels,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		sheet.layout(0, 0, sheet.getMeasuredWidth(),
				sheet.getMeasuredHeight());
		Layout layout = lines.getLayout();
		String text = layout.getText().toString();
		for (int i = 1; i < layout.getLineCount(); ++i) {
			char last = text.charAt(layout.getLineStart(i) - 1);
			assertTrue(name + ": " + text + " " + i, last == ' ' ||
					last == '\n' || name.startsWith("zh"));
		}
		String folder = System.getenv("RAN_PICTURES");
		if (folder == null) {
			return;
		}
		Bitmap bitmap = Bitmap.createBitmap(sheet.getWidth(),
				sheet.getHeight(), Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.drawColor(MaterialColors.getColor(sheet,
				com.google.android.material.R.attr.colorSurface));
		sheet.draw(canvas);
		try (FileOutputStream out = new FileOutputStream(
				new File(folder, name + ".png"))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}
}
