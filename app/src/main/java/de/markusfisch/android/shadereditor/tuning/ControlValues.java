package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.Builtins;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What somebody chose for the controls of a shader (SPEC 3.3), made into
 * what a build takes, the way a tuned number is (ENGINE 2.6): ranges of
 * the text replaced for one build only, and the {@link Tuning}s the
 * engine writes without building again. The host owns the values and
 * hands them in; nothing here keeps one, and nothing handed in is trusted.
 */
public final class ControlValues {
	/** What the uniform of an adjusted control is called; a number follows. */
	private static final String PREFIX = "se_control";
	// Of the shader that runs.
	static final String NOT_CHOSEN = "runs with the values of its text: " +
			"with the chosen ones it is too large for this device";

	/**
	 * replacements go into the text, the tunings of uniforms to the
	 * engine.
	 */
	public record Build(
			@NonNull List<TunedPreparation.Replacement> replacements,
			@NonNull Map<Control.Key, Uniform> uniforms) {
		@NonNull
		public List<Tuning> tunings() {
			List<Tuning> tunings = new ArrayList<>();
			for (Uniform uniform : uniforms.values()) {
				tunings.add(uniform.tuning());
			}
			return tunings;
		}

		/**
		 * Write the value of a control that is a uniform of this build,
		 * as {@link Control#safe} makes it; false for any other.
		 */
		public boolean set(@NonNull Control.Key key,
				@Nullable double[] value) {
			Uniform uniform = uniforms.get(key);
			if (uniform != null) {
				uniform.set(value);
			}
			return uniform != null;
		}
	}

	/** An adjusted control and what the engine writes for it. */
	public record Uniform(@NonNull Control control, @NonNull Tuning tuning) {
		private void set(@Nullable double[] value) {
			double[] safe = control.safe(value);
			if (control.kind() == Control.Kind.COLOUR) {
				tuning.setColour(safe[0], safe[1], safe[2]);
			} else {
				tuning.set(safe[0]);
			}
		}
	}

	private ControlValues() {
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
		String text = BigDecimal.valueOf(value).toPlainString();
		return text.indexOf('.') < 0 ? text + ".0" : text;
	}

	/**
	 * Return the build of the values given for the controls of the plan
	 * that runs: each stands in the text where the author's value was,
	 * or is the uniform that names has for it, which the constant's name
	 * stands for from its declaration on. Controls without a value, or with
	 * the author's, change nothing where they are no uniforms; so does one
	 * whose place the text no longer has, and the speed, which is no text
	 * (ENGINE 2.7).
	 */
	@NonNull
	public static Build build(@NonNull TunedPreparation.Texts project,
			@NonNull List<Control> controls,
			@NonNull Map<Control.Key, double[]> values,
			@NonNull Map<Control.Key, String> names) {
		List<TunedPreparation.Replacement> parts = new ArrayList<>();
		Map<Control.Key, Uniform> uniforms = new HashMap<>();
		for (Control control : controls) {
			double[] value = control.safe(values.get(control.key()));
			String name = names.get(control.key());
			if (control.kind() == Control.Kind.SPEED ||
					name == null && same(control, value)) {
				continue;
			}
			Text text = project.text(control.file());
			TunedPreparation.Replacement part = text != null
					? part(control, text, name, literal(control, value))
					: null;
			if (part == null) {
				continue;
			}
			parts.add(part);
			if (name != null) {
				Uniform uniform = new Uniform(control, new Tuning(name,
						switch (control.kind()) {
							case COLOUR -> Tuning.Type.VEC3;
							case FLOAT -> Tuning.Type.FLOAT;
							default -> Tuning.Type.INT;
						}, 0));
				uniform.set(value);
				uniforms.put(control.key(), uniform);
			}
		}
		return new Build(parts, uniforms);
	}

	/** A build made from the bytes a preparation read, see prepare. */
	public record Made(@NonNull Preparation preparation, @NonNull Build build) {
	}

	/**
	 * Return preparation, the author's build of entry, with values in its
	 * text, made of the very bytes it read; what it tells of the files
	 * stays. It is preparation itself when they change nothing. Off the
	 * main thread.
	 */
	@NonNull
	public static Preparation prepare(@NonNull Preparation preparation,
			@NonNull ProjectPath entry,
			@NonNull Map<Control.Key, double[]> values,
			@NonNull Builtins builtins) {
		return prepare(preparation, entry, values, false, builtins)
				.preparation();
	}

	/**
	 * Return tuned, a build of a tuning session, with the values chosen
	 * for the controls author. A number tuned at the place of one keeps
	 * it, as one typed there does.
	 */
	@NonNull
	public static Preparation prepareTuned(@NonNull Preparation tuned,
			@NonNull ProjectPath entry, @NonNull List<Control> author,
			@NonNull Map<Control.Key, double[]> values,
			@NonNull Builtins builtins) {
		Map<Control.Key, double[]> left = new HashMap<>();
		List<Control> controls = tuned.plan() != null
				? tuned.plan().controls()
				: List.of();
		for (Control now : controls) {
			for (Control was : author) {
				double[] value = values.get(was.key());
				if (value != null && was.key().equals(now.key())) {
					left.put(now.key(), now.from(was, value));
				}
			}
		}
		return prepare(tuned, entry, left, builtins);
	}

	/**
	 * Return the same with every control a uniform where adjusting, but
	 * those that can be none, which stand in the text, see uniforms.
	 */
	@NonNull
	public static Made prepare(@NonNull Preparation preparation,
			@NonNull ProjectPath entry,
			@NonNull Map<Control.Key, double[]> values, boolean adjusting,
			@NonNull Builtins builtins) {
		Build none = new Build(List.of(), Map.of());
		Made made = Room.orElse(() -> made(preparation, entry, values,
				adjusting, builtins, new Made(preparation, none)), null);
		if (made != null) {
			return made;
		}
		// The author's build stands, and says so.
		List<ProjectDiagnostic> told = new ArrayList<>(
				preparation.diagnostics());
		told.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				NOT_CHOSEN, entry, 0));
		return new Made(new Preparation(preparation.plan(), told,
				preparation.uses(), preparation.files(), preparation.author(),
				preparation.roles(), preparation.temporary()), none);
	}

	// Null where there is no room for its build.
	private static Made made(Preparation preparation, ProjectPath entry,
			Map<Control.Key, double[]> values, boolean adjusting,
			Builtins builtins, Made as) {
		RenderPlan plan = preparation.plan();
		if (plan == null || values.isEmpty() && !adjusting) {
			return as;
		}
		Map<ProjectPath, ProjectFiles.Content> read = preparation.files();
		Map<ProjectPath, Text> texts = new HashMap<>();
		for (Control control : plan.controls()) {
			if (!texts.containsKey(control.file())) {
				ProjectFiles.Content content = read.get(control.file());
				texts.put(control.file(), content.text() != null
						? content.text()
						: Text.of(SourceText.decode(content.bytes())));
			}
		}
		Build build = build(texts::get, plan.controls(), values, adjusting
				? uniforms(plan)
				: Map.of());
		if (build.replacements().isEmpty()) {
			return as;
		}
		Map<ProjectPath, ProjectFiles.Content> files = new HashMap<>(read);
		for (Map.Entry<ProjectPath, Text> text : TunedPreparation.texts(
				texts::get, build.replacements()).entrySet()) {
			files.put(text.getKey(), ProjectFiles.content(text.getValue()));
		}
		Preparation built = Preparation.prepare(files::get, entry,
				ProjectLimits.DEFAULT, builtins);
		if (built.isNoMemory()) {
			return null;
		}
		return built.plan() == null
				? as
				: new Made(new Preparation(built.plan(),
				preparation.diagnostics(), preparation.uses(),
				built.files(), preparation.author(),
				preparation.roles(), true), build);
	}

	/**
	 * The controls of plan, the author's, that can be uniforms, each with
	 * the name of its own, which no program has. A name of the author's
	 * could be a constant of another pass, or what the engine calls a
	 * value of its own.
	 */
	@NonNull
	public static Map<Control.Key, String> uniforms(@NonNull RenderPlan plan) {
		// The stages of the programs, each with the files it reads.
		List<ShaderTree> trees = new ArrayList<>();
		List<SourceMap> stages = new ArrayList<>();
		for (RenderPlan.Program program : plan.allPrograms()) {
			trees.addAll(TunedPreparation.trees(program));
			stages.add(program.sourceMap());
			if (program.vertex() != null) {
				stages.add(program.vertex().sourceMap());
			}
		}
		Map<Control.Key, String> names = new HashMap<>();
		int n = 0;
		for (Control control : plan.controls()) {
			boolean can = control.kind() != Control.Kind.SPEED;
			for (int i = 0; can && i < trees.size(); ++i) {
				can = !TunedPreparation.reads(stages.get(i), control.file()) ||
						isOneVariable(trees.get(i), control.constant());
			}
			if (can) {
				while (isWritten(trees, PREFIX + n)) {
					++n;
				}
				names.put(control.key(), PREFIX + n++);
			}
		}
		return names;
	}

	// Whether every name that is compiled in tree means one declaration, for
	// sure, and none stands where GLSL needs a constant: only then can the
	// text have another name for each, which is what a #define does. The tree
	// of a text too large for one knows nothing.
	private static boolean isOneVariable(ShaderTree tree, String name) {
		if (tree.large()) {
			return false;
		}
		ShaderTree.Meaning one = null;
		for (ShaderTree.Reference reference : tree.references(name)) {
			ShaderTree.Meaning meaning = reference.meaning();
			if (meaning == null || !meaning.guess() && meaning.kind() ==
					ShaderTree.Meaning.Kind.NOT_COMPILED) {
				continue;
			}
			if (meaning.kind() != ShaderTree.Meaning.Kind.DECLARED ||
					meaning.guess() || meaning.orLanguage() ||
					one != null && one.start() != meaning.start()) {
				return false;
			}
			one = meaning;
		}
		return TunedPreparation.place(List.of(tree), name) !=
				ShaderTree.Place.CONSTANT;
	}

	private static boolean isWritten(List<ShaderTree> trees, String name) {
		for (ShaderTree tree : trees) {
			if (!tree.references(name).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	// The value, or for the name of a uniform the pragma and the
	// declaration, as the text has them, or null when the text has
	// something else there now. The pragma goes with the declaration it
	// annotates, and every line stays where it was.
	@Nullable
	private static TunedPreparation.Replacement part(Control control,
			Text text, @Nullable String uniform, String literal) {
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
				uniform != null && !text.line(pragma).matches(
						"\\s*#\\s*pragma\\s+se\\s+control\\b.*")) {
			return null;
		}
		int start = text.lineStart(n);
		return uniform != null
				? new TunedPreparation.Replacement(control.file(),
				text.lineStart(pragma), start + statement.end(),
				"\n".repeat(n - pragma) + "#define " + control.constant() +
						" " + uniform)
				: new TunedPreparation.Replacement(control.file(),
				start + control.value().start(), start + control.value().end(),
				literal);
	}

	private static boolean same(Control control, double[] value) {
		for (int i = 0; i < value.length; ++i) {
			if (value[i] != control.author().get(i)) {
				return false;
			}
		}
		return true;
	}
}
