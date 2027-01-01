package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Locale;

import de.markusfisch.android.shadereditor.opengl.PassFacts;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/**
 * What the passes sheet says of a pass, as facts, never as verdicts: a
 * second line, its size unless something else is worth more, and for
 * the pass grown a line of what else is worth knowing about it. A pass
 * that is black on purpose reads like any other.
 */
final class PassFactLine {
	/** The words, in the language of the screen. */
	interface Words {
		String error(int line);

		String warning(int line);

		String everyPixel(String values);

		String values(String low, String high);

		String nonFinite();

		String size(int width, int height);

		String unchanged(long seconds);

		String runs(int steps);

		// The same where they are at most so many.
		String runsUpTo(int steps);

		String points(int count);

		String lines(int count);

		String triangles(int count);

		String copies(String drawn, int copies);

		// size: the widest point of the device, in pixels.
		String pointSize(String drawn, int size);
	}

	// A pass that stays the same this long is said to be unchanged.
	static final long UNCHANGED_NANOS = 3_000_000_000L;
	private static final String MINUS = "−";

	private PassFactLine() {
	}

	// What a pass does that a pass usually does not, or null: what its
	// vertex shader draws and how many times it runs.
	@Nullable
	static String does(@Nullable HostDirective.Draw draw, int pointSize,
			int steps, boolean counted, @NonNull Words words) {
		String drawn = draw != null ? drawn(draw, pointSize, words) : null;
		String runs = runs(steps, counted, words);
		return drawn != null && runs != null ? drawn + " \u00b7 " + runs
				: drawn != null ? drawn : runs;
	}

	/**
	 * The second line of a pass without a problem, null when there is
	 * none: what second() says, after how often the pass runs, else what
	 * it does.
	 */
	@Nullable
	static String worth(@Nullable PassFacts facts,
			@Nullable HostDirective.Draw draw, int pointSize, int steps,
			boolean counted, @NonNull Words words) {
		String second = facts != null ? second(facts, words) : null;
		if (second == null) {
			return does(draw, pointSize, steps, counted, words);
		}
		String runs = runs(steps, counted, words);
		return runs != null ? runs + " \u00b7 " + second : second;
	}

	@Nullable
	private static String runs(int steps, boolean counted,
			@NonNull Words words) {
		return counted ? words.runsUpTo(steps)
				: steps > 1 ? words.runs(steps) : null;
	}

	// What GL makes of the vertices, copies times; points with the size
	// they may have.
	@NonNull
	static String drawn(@NonNull HostDirective.Draw draw, int pointSize,
			@NonNull Words words) {
		int count = draw.mode().primitives(draw.vertices());
		String drawn = switch (draw.mode().corners) {
			case 1 -> words.points(count);
			case 2 -> words.lines(count);
			default -> words.triangles(count);
		};
		if (draw.copies() > 1) {
			drawn = words.copies(drawn, draw.copies());
		}
		return draw.mode() == HostDirective.Mode.POINTS
				? words.pointSize(drawn, pointSize)
				: drawn;
	}

	/**
	 * What is worth more than the size on the second line of a row,
	 * null when nothing: the build's error, else its warning, else NaN,
	 * else values outside 0..1, else one value everywhere.
	 */
	@Nullable
	static String second(@NonNull PassFacts facts, @NonNull Words words) {
		var problem = problem(facts);
		if (problem != null) {
			return problem.severity() == ProjectDiagnostic.Severity.ERROR
					? words.error(problem.line())
					: words.warning(problem.line());
		} else if (facts.nonFinite()) {
			return words.nonFinite();
		} else if (outside(facts)) {
			return words.values(number(low(facts)), number(high(facts)));
		} else if (facts.same() != null) {
			var same = facts.same();
			var values = new StringBuilder();
			// Not a list by commas where they are in the numbers.
			String between = DecimalFormatSymbols.getInstance()
					.getDecimalSeparator() == ',' ? "; " : ", ";
			for (int i = 0; i < same.length; ++i) {
				values.append(i > 0 ? between : "").append(number(same[i]));
			}
			return words.everyPixel(values.toString());
		}
		return null;
	}

	/** The shares of the render size a pass's menu offers. */
	static final double[] SCALES = {1, .5, .25, .125, .0625, .03125};

	/**
	 * Whether a row has the size chip: not where the project cannot be
	 * changed or the pass has an error, nor on a first frame, whose size
	 * does not shape the running picture.
	 */
	static boolean hasSizeChip(boolean canResize, boolean error,
			boolean firstFrame) {
		return canResize && !error && !firstFrame;
	}

	/**
	 * Whether the size of a pass goes below its name: the name, as wide as
	 * it is, does not fit beside the size but fits the row without it, or
	 * the size would leave it under half of the row. A name too long for
	 * the row is cut in its middle, beside the size where that leaves
	 * it half.
	 */
	static boolean sizeBelow(float name, float beside, float whole) {
		return name > beside && (name <= whole || 2 * beside < whole);
	}

	// Add to shader: the row grown of several passes, or once at the end for
	// one; in a project that can be changed.
	static boolean hasAddInput(int passes, boolean grown, boolean writable) {
		return writable && passes > 1 && grown;
	}

	static boolean hasAddInputAtEnd(int passes, boolean writable) {
		return writable && passes == 1;
	}

	// In a row grown: after one in the middle it would run without the rest.
	static boolean hasAddPass(int passes, boolean output, boolean creates) {
		return creates && passes > 1 && output;
	}

	static boolean offers(@NonNull RenderPlan.Scale scale) {
		for (double offered : SCALES) {
			if (scale.x() == offered && scale.y() == offered) {
				return true;
			}
		}
		return false;
	}

	/** A scale as it is read: 1/4 for one the menu offers, else as written. */
	@NonNull
	static String scale(@NonNull RenderPlan.Scale scale) {
		return offers(scale) ? "1/" + Math.round(1 / scale.x())
				: scale.written();
	}

	/** The same of the pass whose size it is a share of, null for the screen. */
	@NonNull
	static String scale(@NonNull RenderPlan.Scale scale,
			@Nullable RenderPlan.Target of) {
		if (of == null) {
			return scale(scale);
		}
		String name = of.file().getFileName();
		return scale.equals(new RenderPlan.Scale(1)) ? name
				: scale(scale) + " × " + name;
	}

	/** The pixels of the pass's picture, null before it is known. */
	@Nullable
	static String size(@NonNull PassFacts facts, @NonNull Words words) {
		return facts.width() > 0
				? words.size(facts.width(), facts.height())
				: null;
	}

	/**
	 * The facts line of the pass grown: its format when it is not the
	 * usual one, and how
	 * long it has not changed while the picture runs; null when there
	 * is none.
	 */
	@Nullable
	static String shown(@NonNull PassFacts facts, boolean paused,
			@NonNull Words words) {
		// rgba8 is the normal case and says nothing.
		String format = facts.format() != null &&
				facts.format() != HostDirective.Format.RGBA8
				? facts.format().name().toLowerCase(Locale.ROOT)
				: null;
		String unchanged = !paused && facts.unchanged() >= UNCHANGED_NANOS
				? words.unchanged(facts.unchanged() / 1_000_000_000L)
				: null;
		var parts = new ArrayList<String>();
		for (String part : new String[]{format, unchanged}) {
			if (part != null) {
				parts.add(part);
			}
		}
		return parts.isEmpty() ? null : String.join(" · ", parts);
	}

	/**
	 * Nanoseconds as milliseconds, with one decimal; less than one of them
	 * is said to be so, as 0 is only what did not run.
	 */
	@NonNull
	static String millis(long nanos) {
		if (nanos == 0) {
			return "0";
		}
		return (nanos < 100_000 ? "< " : "") + String.format(
				Locale.getDefault(), "%.1f", Math.max(0.1, nanos / 1e6));
	}

	/** The time for a frame at the lower of the limit, 0 for none, and rate. */
	static long frameNanos(int limit, float rate) {
		return Math.round(1e9 / (limit > 0 ? Math.min(limit, rate) : rate));
	}

	/** The build's first error in the pass's file, else its first warning. */
	@Nullable
	static ProjectDiagnostic problem(@NonNull PassFacts facts) {
		ProjectDiagnostic warning = null;
		for (var problem : facts.problems()) {
			if (problem.severity() == ProjectDiagnostic.Severity.ERROR) {
				return problem;
			} else if (warning == null) {
				warning = problem;
			}
		}
		return warning;
	}

	/** Whether red, green or blue leave 0..1, which the screen cuts. */
	static boolean outside(@NonNull PassFacts facts) {
		return facts.low() != null && facts.high() != null &&
				(low(facts) < 0 || high(facts) > 1);
	}

	/** The lowest value of red, green and blue. */
	static float low(@NonNull PassFacts facts) {
		var low = facts.low();
		return Math.min(low[0], Math.min(low[1], low[2]));
	}

	/** The highest value of red, green and blue. */
	static float high(@NonNull PassFacts facts) {
		var high = facts.high();
		return Math.max(high[0], Math.max(high[1], high[2]));
	}

	/**
	 * A value as it is read: whole numbers whole, else two decimals
	 * under 10, one under 100 and none above; a real minus sign. With the
	 * phone's decimal sign, as the times and the memory beside it.
	 */
	@NonNull
	static String number(float value) {
		String text;
		float size = Math.abs(value);
		boolean zero = false;
		if (value == Math.rint(value) && size < 1e6f) {
			text = String.format(Locale.getDefault(), "%d", (long) size);
			zero = size == 0;
		} else {
			String form = size < 10 ? "%.2f" : size < 100 ? "%.1f" : "%.0f";
			text = String.format(Locale.getDefault(), form, size);
			zero = size < 1 && String.format(Locale.ROOT, form, size)
					.equals("0.00");
		}
		return value < 0 && !zero ? MINUS + text : text;
	}
}
