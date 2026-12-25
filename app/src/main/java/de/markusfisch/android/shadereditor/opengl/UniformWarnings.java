package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// What a linked program reads that the engine does not set: an active
// uniform that nothing provides, and a builtin declared with a type that
// does not fit. Both are warnings; the shader runs and reads zero there.
public final class UniformWarnings {
	// The fix for a sampler without a provider in a project file.
	static final String ADD_INPUT =
			"attach an image to it with #pragma se input \"path\"";
	// In an included file, which may hold no directive (SPEC 3.1).
	private static final String AND_ADD_INPUT =
			" and attach an image there with #pragma se input \"path\"";
	private static final String PROVIDES = "Nothing provides ";
	private static final String BLACK = ", so it reads black";

	// An active uniform by the name it is declared with; builtin is the
	// table entry its type does not fit, or null when nothing provides it.
	record Finding(
			@NonNull String name,
			@NonNull GlUniform uniform,
			@Nullable UniformDef builtin) {
	}

	private UniformWarnings() {
	}

	// GL thread, once per build. Each warning is at its declaration in
	// code: the compiled source, comments blanked (PlanSource.code).
	@NonNull
	static List<ProjectDiagnostic> check(
			@NonNull Collection<GlUniform> reflected,
			@NonNull Set<String> provided,
			@NonNull String textureFix,
			@NonNull String code,
			@Nullable SourceMap sourceMap) {
		var warnings = new ArrayList<ProjectDiagnostic>();
		for (var finding : find(reflected, UniformTable.BUILTINS, provided)) {
			int line = declarationLine(code, finding.name());
			warnings.add(locate(
					message(finding, UniformTable.BUILTINS,
							textureFix.equals(ADD_INPUT)
									? inputFix(line, sourceMap)
									: textureFix.replace("%s", finding.name())),
					line,
					sourceMap));
		}
		return warnings;
	}

	// With %1$s for the name of a global and %2$s for its zero; asked only
	// when there is one to tell of.
	interface Sentence {
		@NonNull
		String format();
	}

	// Warnings for unset, the globals of code that nothing gives a value
	// (ShaderTree.unsetGlobals), at their declarations. No map: the engine's
	// own vertex shader, which has none.
	@NonNull
	static List<ProjectDiagnostic> unset(
			@NonNull Sentence sentence,
			@NonNull List<ShaderTree.Unset> unset,
			@NonNull String code,
			@Nullable SourceMap sourceMap) {
		var warnings = new ArrayList<ProjectDiagnostic>();
		if (sourceMap == null) {
			return warnings;
		}
		for (var global : unset) {
			int line = 1;
			for (int i = global.at(); i-- > 0; ) {
				if (code.charAt(i) == '\n') {
					++line;
				}
			}
			warnings.add(locate(String.format(Locale.ROOT, sentence.format(),
					global.name(), global.zero()), line, sourceMap));
		}
		return warnings;
	}

	@NonNull
	private static String inputFix(int line, @Nullable SourceMap sourceMap) {
		var at = sourceMap != null ? sourceMap.locate(line) : null;
		if (at == null || at.includedFrom() == null) {
			return ADD_INPUT;
		}
		while (at.includedFrom() != null) {
			at = at.includedFrom();
		}
		return "move its declaration to " + at.file().getFileName() +
				AND_ADD_INPUT;
	}

	// The active uniforms, once per declared name and in name order, that
	// neither a provided name nor a builtin of a fitting type feeds.
	@NonNull
	static List<Finding> find(
			@NonNull Collection<GlUniform> reflected,
			@NonNull List<UniformDef> table,
			@NonNull Set<String> provided) {
		var findings = new TreeMap<String, Finding>();
		for (var uniform : reflected) {
			String name = declaredName(uniform.name());
			// Members of uniform blocks have no location, and drivers
			// may list the uniforms of GLSL itself.
			if (uniform.location() < 0 ||
					name.startsWith("gl_") ||
					provided.contains(name) ||
					findings.containsKey(name)) {
				continue;
			}
			var builtin = builtin(table, name);
			if (builtin == null) {
				findings.put(name, new Finding(name, uniform, null));
			} else if (!builtin.fits(uniform) || !(name.equals(uniform.name()) ||
					uniform.name().equals(name + "[0]"))) {
				findings.put(name, new Finding(name, uniform, builtin));
			}
		}
		return new ArrayList<>(findings.values());
	}

	// The builtin of a type that fits uniform with the name nearest to
	// name, for a likely typo, or null: at most one edit for every three
	// characters of name, and never more than two.
	@Nullable
	static UniformDef nearestBuiltin(
			@NonNull String name,
			@NonNull GlUniform uniform,
			@NonNull List<UniformDef> table) {
		if (name.equals("u_mouse") && // in pixels, as touch is
				uniform.type() == GLES20.GL_FLOAT_VEC2) {
			return builtin(table, "touch");
		}
		int limit = Math.min(2, name.length() / 3);
		UniformDef nearest = null;
		int nearestDistance = limit + 1;
		for (var builtin : table) {
			if (!builtin.getType().accepts(uniform.type())) {
				continue;
			}
			int distance = distance(name, builtin.getName());
			if (distance > 0 && distance < nearestDistance) {
				nearest = builtin;
				nearestDistance = distance;
			}
		}
		return nearest;
	}

	// Edits from a to b: insertions, deletions, substitutions and swaps
	// of neighbours, ignoring case, but names that differ in case only
	// are one edit apart.
	static int distance(@NonNull String a, @NonNull String b) {
		if (a.equals(b)) {
			return 0;
		}
		String x = a.toLowerCase(Locale.ROOT);
		String y = b.toLowerCase(Locale.ROOT);
		if (x.equals(y)) {
			return 1;
		}
		int[][] d = new int[x.length() + 1][y.length() + 1];
		for (int i = 0; i <= x.length(); ++i) {
			d[i][0] = i;
		}
		for (int j = 0; j <= y.length(); ++j) {
			d[0][j] = j;
		}
		for (int i = 1; i <= x.length(); ++i) {
			for (int j = 1; j <= y.length(); ++j) {
				int cost = x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1;
				d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1),
						d[i - 1][j - 1] + cost);
				if (i > 1 && j > 1 &&
						x.charAt(i - 1) == y.charAt(j - 2) &&
						x.charAt(i - 2) == y.charAt(j - 1)) {
					d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
				}
			}
		}
		return d[x.length()][y.length()];
	}

	// The first one, 1-based, or 0. code has no comments; preprocessor
	// conditions are not evaluated.
	static int declarationLine(@NonNull String code, @NonNull String name) {
		return declarationLine(code, name, new BitSet());
	}

	// The first one in the code that is compiled: lines of off, which
	// count from 0, are read as empty.
	static int declarationLine(@NonNull String code, @NonNull String name,
			@NonNull BitSet off) {
		if (!off.isEmpty()) {
			var compiled = new StringBuilder(code);
			for (int i = 0, line = 0; i < compiled.length(); ++i) {
				if (compiled.charAt(i) == '\n') {
					++line;
				} else if (off.get(line)) {
					compiled.setCharAt(i, ' ');
				}
			}
			code = compiled.toString();
		}
		int[] declaration = declaration(code, name);
		if (declaration == null) {
			return 0;
		}
		int line = 1;
		for (int i = declaration[1]; i-- > 0; ) {
			if (code.charAt(i) == '\n') {
				++line;
			}
		}
		return line;
	}

	// Where the first declaration of name as a uniform starts and where
	// it says the name, or null.
	@Nullable
	private static int[] declaration(@NonNull String code,
			@NonNull String name) {
		for (int at = 0; (at = Word.find(code, "uniform", at)) >= 0; ) {
			int end = Word.end(code, at);
			int said = Word.find(code, name, end);
			if (said < 0) {
				return null;
			}
			int ends = end;
			while (ends < said && ";{}".indexOf(code.charAt(ends)) < 0) {
				++ends;
			}
			if (ends == said) {
				return new int[]{at, said};
			}
			at = end;
		}
		return null;
	}

	// Whether the uniform name is declared in code without highp, by its
	// own precision or by a default one for int before it; false for one
	// not declared.
	static boolean lacksHighp(@NonNull String code, @NonNull String name) {
		int[] declaration = declaration(code, name);
		if (declaration == null || Word.find(code.substring(declaration[0],
				declaration[1]), "highp", 0) >= 0) {
			return false;
		}
		// "precision highp int;" before it, with any white space.
		for (int at = 0; (at = Word.find(code, "precision", at)) >= 0 &&
				at < declaration[0]; ) {
			int end = code.indexOf(';', at);
			if (end < 0) {
				break;
			}
			var words = new StringTokenizer(code.substring(
					Word.end(code, at), end));
			if (words.countTokens() == 2 && words.nextToken().equals("highp") &&
					words.nextToken().equals("int")) {
				return false;
			}
			at = end;
		}
		return true;
	}

	// textureFix is for this sampler.
	@NonNull
	static String message(
			@NonNull Finding finding,
			@NonNull List<UniformDef> table,
			@NonNull String textureFix) {
		String name = finding.name();
		var builtin = finding.builtin();
		if (builtin != null) {
			return name + " is not set because its type does not fit; " +
					"the builtin is " + builtin.getType().getKeyword() + " " +
					builtin.getDeclarator();
		}
		var uniform = finding.uniform();
		var nearest = nearestBuiltin(name, uniform, table);
		if (nearest != null) {
			return "Nothing provides " + name + ", so it reads " +
					(uniform.isSampler() ? "black" : "zero") +
					"; did you mean " + nearest.getName() + "?";
		}
		if (!uniform.isSampler()) {
			return "Nothing provides " + name + ", so it reads zero";
		}
		int target = uniform.textureTarget();
		return PROVIDES + name + BLACK +
				(target == GLES20.GL_TEXTURE_2D ||
						target == GLES20.GL_TEXTURE_CUBE_MAP
						? "; " + textureFix
						: "");
	}

	// The sampler a message of a project file says reads black with
	// the fix of ADD_INPUT, or null: the list of errors offers Add to shader
	// for such a message, and shows withoutFix.
	@Nullable
	public static String unattached(@NonNull String message) {
		String tail = BLACK + "; " + ADD_INPUT;
		if (!message.startsWith(PROVIDES) || !message.endsWith(tail)) {
			return null;
		}
		String name = message.substring(PROVIDES.length(),
				message.length() - tail.length());
		return name.matches("[A-Za-z_]\\w*") ? name : null;
	}

	@Nullable
	public static String[] misnamed(@NonNull String message) {
		Matcher m = Pattern.compile("Nothing provides (\\w+), so it reads " +
				"zero; did you mean (\\w+)\\?").matcher(message);
		return m.matches() ? new String[]{m.group(1), m.group(2)} : null;
	}

	// A message of unattached or misnamed without what its button says.
	@NonNull
	public static String withoutFix(@NonNull String message) {
		return message.replaceFirst("; (did you mean \\w+\\?|" +
				Pattern.quote(ADD_INPUT) + ")$", "");
	}

	// Without the index of an array or the member of a struct.
	@NonNull
	private static String declaredName(@NonNull String name) {
		int end = name.length();
		int bracket = name.indexOf('[');
		int dot = name.indexOf('.');
		if (bracket > -1) {
			end = bracket;
		}
		if (dot > -1 && dot < end) {
			end = dot;
		}
		return name.substring(0, end);
	}

	@Nullable
	private static UniformDef builtin(
			@NonNull List<UniformDef> table,
			@NonNull String name) {
		for (var builtin : table) {
			if (builtin.getName().equals(name)) {
				return builtin;
			}
		}
		return null;
	}

	@NonNull
	static ProjectDiagnostic locate(
			@NonNull String message,
			int preparedLine,
			@Nullable SourceMap sourceMap) {
		if (sourceMap == null || preparedLine < 1) {
			return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
					message, null, Math.max(preparedLine, 0));
		}
		var at = sourceMap.locate(preparedLine);
		return at == null || at.isGenerated()
				? new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				message, null, 0)
				: new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				message, at.file(), at.line());
	}
}
