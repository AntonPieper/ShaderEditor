package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.Builtins;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The running shader prepared with numbers of one file replaced, each by
 * the name of a {@link Tuning} or by another text. Only the numbers'
 * characters change, so errors stay on the user's lines.
 */
public final class TunedPreparation {
	/** What the uniforms' names start with; a number follows. */
	static final String PREFIX = "se_tune";

	private static final Pattern SPLICE = Pattern.compile(
			"\\\\(?:\r\n|\n|\r)");
	private static final Pattern NAMES = Pattern.compile(
			"(?<![A-Za-z0-9_])" + PREFIX + "(\\d+)(?![A-Za-z0-9_])");

	/**
	 * One range of one document's text with other text in its place,
	 * for a build only: from start to end of the text of path, as the
	 * document has it when the build is asked for. The document, the
	 * journal and the stored file never see it. The ranges of one build
	 * do not overlap.
	 */
	public record Replacement(ProjectPath path, int start, int end,
			String text) {
	}

	/** The texts a build is made of. */
	public interface Texts {
		/** Return the text of path, or null. */
		@Nullable
		Text text(@NonNull ProjectPath path);
	}

	/** The project as the editor has it, see {@link #of}. */
	public interface Project extends Texts {
		/**
		 * As {@link OpenProject#prepare(Builtins, Map, boolean, Callback)}
		 * does with {@link #texts}; done never hears of a text that
		 * changed meanwhile.
		 */
		void prepare(@NonNull List<Replacement> replacements,
				@NonNull Callback<Preparation> done);
	}

	/** What became of a build. */
	public interface Result {
	}

	/**
	 * constants are those of asked that GLSL needs as constants, and
	 * notCompiled those that no program compiles.
	 */
	public record Ready(@NonNull Preparation preparation,
			@NonNull List<Integer> constants,
			@NonNull List<Integer> notCompiled) implements Result {
	}

	/** It cannot be built: errors say why. */
	public record Failed(@NonNull List<ProjectDiagnostic> errors)
			implements Result {
	}

	/** A file has a name of ours; names are all the prefix's it has. */
	public record Taken(@NonNull Set<String> names) implements Result {
	}

	private TunedPreparation() {
	}

	/** The name of uniform n. */
	@NonNull
	public static String name(long n) {
		return PREFIX + n;
	}

	/**
	 * Return the texts of the paths of replacements as project has them,
	 * with replacements in place, or null when a path has no text.
	 */
	@Nullable
	public static Map<ProjectPath, Text> texts(@NonNull Texts project,
			@NonNull List<Replacement> replacements) {
		// From the end, so that each range is where the document has it.
		List<Replacement> backwards = new ArrayList<>(replacements);
		Collections.sort(backwards, (a, b) -> b.start() - a.start());
		Map<ProjectPath, Text> texts = new HashMap<>();
		for (Replacement replacement : backwards) {
			Text text = texts.get(replacement.path());
			if (text == null) {
				text = project.text(replacement.path());
			}
			if (text == null) {
				return null;
			}
			texts.put(replacement.path(), text.replace(replacement.start(),
					replacement.end(), Text.of(replacement.text())));
		}
		return texts;
	}

	/**
	 * parts replace numbers of path, each by a {@link #name} in
	 * parentheses or a text; asked are the literals' offsets of the
	 * uniforms in the build. worker reads the whole text; done runs on main.
	 */
	public static void prepare(@NonNull Project project,
			@NonNull ProjectPath path,
			@NonNull List<Replacement> parts,
			@NonNull List<Integer> asked, @NonNull Executor worker,
			@NonNull Executor main, @NonNull Callback<Result> done) {
		project.prepare(parts, preparation -> {
			Text text = project.text(path);
			worker.execute(() -> {
				Result result = Room.orElse(() -> result(preparation, path,
						text, parts, asked), failed(path, null, 0,
						Preparation.NO_MEMORY));
				main.execute(() -> done.done(result));
			});
		});
	}

	@NonNull
	private static Result result(@Nullable Preparation preparation,
			@NonNull ProjectPath path, @Nullable Text file,
			@NonNull List<Replacement> parts,
			@NonNull List<Integer> asked) {
		String text = file != null ? file.toString() : null;
		int at = parts.isEmpty() ? 0 : parts.get(0).start();
		if (preparation == null) {
			return failed(path, text, at, "nothing runs");
		}
		RenderPlan plan = preparation.plan();
		if (plan == null) {
			return new Failed(errors(preparation));
		}
		boolean read = false;
		for (RenderPlan.Program program : plan.allPrograms()) {
			read |= reads(program, path);
		}
		if (!read || text == null) {
			return failed(path, text, at, "not part of what runs");
		}
		Set<String> ours = new HashSet<>();
		for (Replacement part : parts) {
			Matcher name = NAMES.matcher(part.text());
			if (name.find()) {
				ours.add(name.group());
			}
		}
		Set<String> taken = taken(preparation, ours);
		if (taken != null) {
			return new Taken(taken);
		}
		// The programs that read the file, as the engine compiles them.
		List<ShaderTree> trees = new ArrayList<>();
		for (RenderPlan.Program program : plan.allPrograms()) {
			if (!asked.isEmpty() && reads(program, path)) {
				trees.addAll(trees(program));
			}
		}
		List<Integer> constants = new ArrayList<>();
		List<Integer> notCompiled = new ArrayList<>();
		for (int offset : asked) {
			ShaderTree.Place place = ShaderTree.Place.NOT_COMPILED;
			for (Replacement part : parts) {
				Matcher name = NAMES.matcher(part.text());
				if (part.start() <= offset && offset < part.end() &&
						name.find()) {
					ShaderTree.Place its = place(trees, name.group());
					place = its.compareTo(place) > 0 ? its : place;
				}
			}
			if (place == ShaderTree.Place.CONSTANT) {
				constants.add(offset);
			} else if (place == ShaderTree.Place.NOT_COMPILED) {
				notCompiled.add(offset);
			}
		}
		return new Ready(preparation, constants, notCompiled);
	}

	/** The program as the engine compiles it, each stage of it. */
	@NonNull
	public static List<ShaderTree> trees(
			@NonNull RenderPlan.Program program) {
		List<ShaderTree> trees = new ArrayList<>();
		trees.add(ShaderTree.read(CompiledSource.of(program.lines(),
				program.head(), program.sourceMap()).text()));
		RenderPlan.Vertex vertex = program.vertex();
		if (vertex != null) {
			trees.add(ShaderTree.read(CompiledSource.of(vertex.lines(),
					vertex.head(), vertex.sourceMap()).text()));
		}
		return trees;
	}

	/** What GLSL allows where name is compiled in trees, the strictest. */
	@NonNull
	public static ShaderTree.Place place(@NonNull List<ShaderTree> trees,
			@NonNull String name) {
		ShaderTree.Place place = ShaderTree.Place.NOT_COMPILED;
		for (ShaderTree tree : trees) {
			ShaderTree.Place its = tree.placeOf(name, Tuning.HOST_MACROS);
			place = its.compareTo(place) > 0 ? its : place;
		}
		return place;
	}

	// Null when the files of preparation have each of ours once, as the
	// parts put them there; else every name of the prefix they have.
	@Nullable
	private static Set<String> taken(@NonNull Preparation preparation,
			@NonNull Set<String> ours) {
		Map<String, Integer> found = new HashMap<>();
		for (Map.Entry<ProjectPath, ProjectFiles.Content> file :
				preparation.files().entrySet()) {
			byte[] bytes = file.getValue().bytes();
			if (FileKind.picture(bytes) != null) {
				continue;
			}
			// Spliced, as GLSL reads names (GLSL ES 3.00, 3.3); GLSL ES
			// has no token pasting.
			Matcher matcher = NAMES.matcher(SPLICE.matcher(
					new String(bytes, StandardCharsets.UTF_8)).replaceAll(""));
			while (matcher.find()) {
				Integer count = found.get(matcher.group());
				found.put(matcher.group(), count == null ? 1 : count + 1);
			}
		}
		for (String name : ours) {
			Integer count = found.get(name);
			if (count == null || count != 1) {
				return found.keySet();
			}
		}
		return null;
	}

	/** Whether a stage of program reads path. */
	public static boolean reads(@NonNull RenderPlan.Program program,
			@NonNull ProjectPath path) {
		RenderPlan.Vertex vertex = program.vertex();
		return reads(program.sourceMap(), path) ||
				(vertex != null && reads(vertex.sourceMap(), path));
	}

	static boolean reads(@NonNull SourceMap map,
			@NonNull ProjectPath path) {
		for (SourceLocation location : map.lines()) {
			if (location != null && path.equals(location.file())) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	private static List<ProjectDiagnostic> errors(
			@NonNull Preparation preparation) {
		List<ProjectDiagnostic> errors = new ArrayList<>();
		for (ProjectDiagnostic diagnostic : preparation.diagnostics()) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				errors.add(diagnostic);
			}
		}
		return errors;
	}

	@NonNull
	private static Failed failed(@NonNull ProjectPath path,
			@Nullable String text, int start, @NonNull String message) {
		int line = 1;
		if (text != null) {
			for (int i = 0; i < Math.min(start, text.length()); ++i) {
				line += text.charAt(i) == '\n' ? 1 : 0;
			}
		}
		return new Failed(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, message, path, line)));
	}
}
