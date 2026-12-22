package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What somebody chose for the controls of a shader (SPEC 3.3), made into
 * what a build takes, the way a tuned number is (ENGINE 2.6): ranges of
 * the text replaced for one build only, and the {@link Tuning}s the
 * engine writes without building again. The host owns the values and
 * hands them in; nothing here keeps one, and nothing handed in is trusted.
 *
 * <pre>
 * Build build = ControlValues.build(project, controls, values, adjusting,
 *         tuneParts);                       // values: Key to double[]
 * project.prepare(build.replacements(), prepared -&gt; engine.continuePlan(
 *         prepared, quality, picture, build.tunings(), heard));
 * build.set(key, value); engine.applyTuning();   // while a finger moves
 * </pre>
 */
public final class ControlValues {
	/**
	 * replacements go to {@link TunedPreparation.Project#prepare}, tunings
	 * to the engine; dropped are the controls whose value a number of the
	 * text tuned at the same place took over (the host forgets theirs).
	 */
	public record Build(
			@NonNull List<TunedPreparation.Replacement> replacements,
			@NonNull List<Tuning> tunings,
			@NonNull Map<Control.Key, Control> uniforms,
			@NonNull List<Control.Key> dropped) {
		/**
		 * Write the value of a control that is a uniform of this build,
		 * as {@link ControlValues#safe} makes it; false for any other.
		 */
		public boolean set(@NonNull Control.Key key,
				@Nullable double[] value) {
			Control control = uniforms.get(key);
			if (control == null) {
				return false;
			}
			for (Tuning tuning : tunings) {
				if (tuning.name().equals(control.constant())) {
					write(tuning, control, safe(control, value));
				}
			}
			return true;
		}
	}

	private ControlValues() {
	}

	/**
	 * Return value as the control can take it: the author's where it is
	 * null, of the wrong length or not a number, else every part in the
	 * range (a whole number for an int or a choice).
	 */
	@NonNull
	public static double[] safe(@NonNull Control control,
			@Nullable double[] value) {
		double[] author = new double[control.author().size()];
		for (int i = 0; i < author.length; ++i) {
			author[i] = control.author().get(i);
		}
		if (value == null || value.length != author.length) {
			return author;
		}
		double[] safe = new double[author.length];
		boolean whole = control.kind() == Control.Kind.INT ||
				control.kind() == Control.Kind.CHOICE;
		for (int i = 0; i < safe.length; ++i) {
			if (Double.isNaN(value[i])) {
				return author;
			}
			double part = whole ? Math.rint(value[i]) : value[i];
			safe[i] = Math.max(control.min(), Math.min(control.max(), part));
		}
		return safe;
	}

	/**
	 * The text of a value as GLSL of both versions reads it at the place
	 * of the author's: a float with a point and every digit it has, never
	 * rounded to 0.0 nor written with a comma, an int whole.
	 */
	@NonNull
	public static String literal(@NonNull Control control,
			@NonNull double[] value) {
		switch (control.kind()) {
			case COLOUR:
				return "vec3(" + real(value[0]) + ", " + real(value[1]) +
						", " + real(value[2]) + ")";
			case INT:
			case CHOICE:
				return Long.toString((long) value[0]);
			default:
				return real(value[0]);
		}
	}

	private static String real(double value) {
		String text = new BigDecimal(Float.toString((float) value))
				.toPlainString();
		return text.indexOf('.') < 0 ? text + ".0" : text;
	}

	/**
	 * Return the build of the values given for the controls of the plan
	 * that runs: each stands in the text where the author's value was,
	 * or, where its key is in adjusting, is a uniform of the constant's
	 * name that takes the place of the declaration. Controls without a
	 * value, or with the author's, change nothing; so does one whose
	 * place the text no longer has, and the speed, which is no text
	 * (ENGINE 2.7). A number tuned at the same place keeps it: others
	 * are the replacements of the tuning, and the control's value there
	 * is dropped.
	 */
	@NonNull
	public static Build build(@NonNull TunedPreparation.Project project,
			@NonNull List<Control> controls,
			@NonNull Map<Control.Key, double[]> values,
			@NonNull Set<Control.Key> adjusting,
			@NonNull List<TunedPreparation.Replacement> others) {
		List<TunedPreparation.Replacement> parts = new ArrayList<>(others);
		List<Tuning> tunings = new ArrayList<>();
		Map<Control.Key, Control> uniforms = new HashMap<>();
		List<Control.Key> dropped = new ArrayList<>();
		Set<String> names = new HashSet<>();
		for (Control control : controls) {
			Control.Key key = control.key();
			if (control.kind() == Control.Kind.SPEED ||
					!values.containsKey(key)) {
				continue;
			}
			double[] value = safe(control, values.get(key));
			// One uniform to a name: another control of the constant's name,
			// in another file, stands in the text.
			boolean uniform = adjusting.contains(key) &&
					!names.contains(control.constant());
			Text text = project.text(control.file());
			TunedPreparation.Replacement part = text != null
					? part(control, text, uniform, literal(control, value))
					: null;
			if (part == null || (!uniform && same(control, value))) {
				continue;
			} else if (overlaps(others, part)) {
				dropped.add(key);
				continue;
			}
			parts.add(part);
			if (uniform) {
				tunings.add(tuning(control, value));
				uniforms.put(key, control);
				names.add(control.constant());
			}
		}
		return new Build(parts, tunings, uniforms, dropped);
	}

	/**
	 * The adjusted controls that GLSL needs as constants somewhere, which
	 * can only stand in the text: ask again with them out of adjusting.
	 */
	@NonNull
	public static List<Control.Key> constants(
			@NonNull Preparation preparation, @NonNull Build build) {
		List<Control.Key> constants = new ArrayList<>();
		RenderPlan plan = preparation.plan();
		if (plan == null || build.uniforms().isEmpty()) {
			return constants;
		}
		List<ShaderTree> trees = new ArrayList<>();
		for (RenderPlan.Program program : plan.programs()) {
			trees.addAll(TunedPreparation.trees(program));
		}
		for (Control control : build.uniforms().values()) {
			if (TunedPreparation.place(trees, control.constant()) ==
					ShaderTree.Place.CONSTANT) {
				constants.add(control.key());
			}
		}
		return constants;
	}

	// The value, or for a uniform the pragma and the declaration, as the
	// text has them, or null when the text has something else there now.
	// A uniform leaves the lines blank: the pragma has to go with the
	// declaration it annotates, and every line stays where it was.
	@Nullable
	private static TunedPreparation.Replacement part(Control control,
			Text text, boolean uniform, String literal) {
		int n = control.line() - 1;
		int pragma = control.pragma() - 1;
		Control.Span statement = control.statement();
		if (pragma < 0 || pragma > n || n >= text.lineCount()) {
			return null;
		}
		String line = text.line(n);
		if (statement == null || statement.end() > line.length()) {
			return null;
		}
		String declaration = line.substring(statement.start(),
				statement.end());
		if (!declaration.startsWith("const") || !declaration.endsWith(";") ||
				!declaration.matches("(?s).*\\b" + control.constant() +
						"\\b.*") ||
				uniform && !text.line(pragma).matches(
						"\\s*#\\s*pragma\\s+se\\s+control\\b.*")) {
			return null;
		}
		int start = text.lineStart(n);
		return uniform
				? new TunedPreparation.Replacement(control.file(),
				text.lineStart(pragma), start + statement.end(),
				"\n".repeat(n - pragma))
				: new TunedPreparation.Replacement(control.file(),
				start + control.value().start(), start + control.value().end(),
				literal);
	}

	private static boolean overlaps(
			List<TunedPreparation.Replacement> others,
			TunedPreparation.Replacement part) {
		for (TunedPreparation.Replacement other : others) {
			if (other.path().equals(part.path()) &&
					other.start() < part.end() && part.start() < other.end()) {
				return true;
			}
		}
		return false;
	}

	private static boolean same(Control control, double[] value) {
		for (int i = 0; i < value.length; ++i) {
			if (value[i] != control.author().get(i)) {
				return false;
			}
		}
		return true;
	}

	private static Tuning tuning(Control control, double[] value) {
		Tuning tuning = control.kind() == Control.Kind.COLOUR
				? Tuning.colour(control.constant(), 0, 0, 0)
				: new Tuning(control.constant(), control.kind() ==
				Control.Kind.FLOAT ? Tuning.Type.FLOAT : Tuning.Type.INT, 0);
		write(tuning, control, value);
		return tuning;
	}

	private static void write(Tuning tuning, Control control, double[] value) {
		if (control.kind() == Control.Kind.COLOUR) {
			tuning.setColour(value[0], value[1], value[2]);
		} else {
			tuning.set(value[0]);
		}
	}
}
