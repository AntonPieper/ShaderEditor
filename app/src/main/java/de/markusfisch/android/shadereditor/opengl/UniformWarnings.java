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
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;

// What a linked program reads that the engine does not set: an active
// uniform that nothing provides, and a builtin declared with a type that
// does not fit. Both are warnings; the shader runs and reads zero there.
public final class UniformWarnings {
	// What textureFix is for a shader of a project file, whose inputs are
	// attached where they are declared.
	static final String ADD_INPUT =
			"attach an image to it with #pragma se input \"path\"";
	private static final String PROVIDES = "Nothing provides ";
	private static final String BLACK = ", so it reads black";
	private static final List<String> PRECISIONS =
			List.of("highp", "mediump", "lowp");
	// The declaration of a whole number that no macro is in.
	private static final Pattern PLAIN = Pattern.compile("uniform\\s+" +
			"((lowp|mediump|highp)\\s+)?(int|ivec2)\\b");
	// Shadertoy's channels, which its shaders declare and nothing here
	// fills until somebody says what they read.
	private static final Pattern CHANNEL = Pattern.compile("iChannel[0-3]");
	private static final Pattern UNWIRED = Pattern.compile(
			"(" + CHANNEL + ") is not connected");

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
			@NonNull List<UniformDef> table,
			@NonNull Set<String> provided,
			@NonNull String textureFix,
			@NonNull String code,
			@Nullable SourceMap sourceMap) {
		var warnings = new ArrayList<ProjectDiagnostic>();
		for (var finding : find(reflected, table, provided)) {
			int line = declarationLine(code, finding.name());
			Said said = said(finding, table,
					!textureFix.equals(ADD_INPUT));
			if (said.kind() == Said.Kind.ATTACH_INPUT) {
				said = inputFix(said, line, sourceMap);
			}
			if (said.kind() == Said.Kind.ATTACH_INPUT &&
					channel(finding.name())) {
				said = Said.of(Said.Kind.CHANNEL_UNWIRED, finding.name());
			}
			warnings.add(locate(said, line, sourceMap));
		}
		return warnings;
	}

	@NonNull
	private static Said inputFix(@NonNull Said said, int line,
			@Nullable SourceMap sourceMap) {
		var at = sourceMap != null ? sourceMap.locate(line) : null;
		if (at == null || at.includedFrom() == null) {
			return said;
		}
		while (at.includedFrom() != null) {
			at = at.includedFrom();
		}
		return Said.of(Said.Kind.MOVE_INPUT, said.values().get(0),
				at.file().getFileName());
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
		code = compiled(code, off);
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

	// code with the lines of off, which count from 0, empty.
	@NonNull
	static String compiled(@NonNull String code, @NonNull BitSet off) {
		if (off.isEmpty()) {
			return code;
		}
		var compiled = new StringBuilder(code);
		for (int i = 0, line = 0; i < compiled.length(); ++i) {
			if (compiled.charAt(i) == '\n') {
				++line;
			} else if (off.get(line)) {
				compiled.setCharAt(i, ' ');
			}
		}
		return compiled.toString();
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
	// own precision or by a default one for int before it, and read behind
	// that.
	static boolean lacksHighp(@NonNull String code, @NonNull String name) {
		int[] declaration = declaration(code, name);
		if (declaration == null || Word.find(code, name,
				Word.end(code, declaration[1])) < 0 ||
				// Another word there is a macro, which may say anything.
				!PLAIN.matcher(code.substring(declaration[0], declaration[1]))
						.lookingAt()) {
			return false;
		}
		String own = precision(code, declaration);
		return own != null ? !own.equals("highp")
				: !defaults(code, declaration[0]).contains("highp");
	}

	// Of a uniform that lacks highp: whether the text says mediump or lowp,
	// so that a line at its top does not change it.
	static boolean isNarrowByHand(@NonNull String code, @NonNull String name) {
		int[] declaration = declaration(code, name);
		return declaration != null && (precision(code, declaration) != null ||
				!defaults(code, declaration[0]).isEmpty());
	}

	// The precision a declaration says itself, or null.
	@Nullable
	private static String precision(@NonNull String code,
			@NonNull int[] declaration) {
		// GLSL ES 3.10 lets it stand before the word uniform too.
		int start = declaration[0];
		while (start > 0 && ";{}\n".indexOf(code.charAt(start - 1)) < 0) {
			--start;
		}
		String words = code.substring(start, declaration[1]);
		for (String precision : PRECISIONS) {
			if (Word.find(words, precision, 0) >= 0) {
				return precision;
			}
		}
		return null;
	}

	// The precisions code gives int before end, as "precision highp int;"
	// does, with any white space.
	@NonNull
	private static List<String> defaults(@NonNull String code, int end) {
		var defaults = new ArrayList<String>();
		for (int at = 0; (at = Word.find(code, "precision", at)) >= 0 &&
				at < end; ) {
			int semicolon = code.indexOf(';', at);
			if (semicolon < 0) {
				break;
			}
			var words = new StringTokenizer(code.substring(
					Word.end(code, at), semicolon));
			if (words.countTokens() == 2) {
				String precision = words.nextToken();
				if (words.nextToken().equals("int")) {
					defaults.add(precision);
				}
			}
			at = semicolon;
		}
		return defaults;
	}

	// named: the shader's textures are found by their names, as a database
	// shader's are, rather than attached by a directive.
	@NonNull
	static Said said(
			@NonNull Finding finding,
			@NonNull List<UniformDef> table,
			boolean named) {
		String name = finding.name();
		var builtin = finding.builtin();
		if (builtin != null) {
			return Said.of(Said.Kind.UNSET_TYPE, name,
					builtin.getType().getKeyword() + " " +
							builtin.getDeclarator());
		}
		var uniform = finding.uniform();
		boolean sampler = uniform.isSampler();
		var nearest = nearestBuiltin(name, uniform, table);
		if (nearest != null) {
			return Said.of(sampler
							? Said.Kind.MEANT_BLACK
							: Said.Kind.MEANT_ZERO,
					name, nearest.getName());
		}
		if (!sampler) {
			return Said.of(Said.Kind.READS_ZERO, name);
		}
		int target = uniform.textureTarget();
		return Said.of(target != GLES20.GL_TEXTURE_2D &&
				target != GLES20.GL_TEXTURE_CUBE_MAP
				? Said.Kind.READS_BLACK
				: named ? Said.Kind.ADD_TEXTURE : Said.Kind.ATTACH_INPUT, name);
	}

	/** Whether name is one of Shadertoy's four channels. */
	public static boolean channel(@NonNull String name) {
		return CHANNEL.matcher(name).matches();
	}

	// The sampler a message of a project file says reads black with
	// the fix of ADD_INPUT, or null: the list of errors offers Add to shader
	// for such a message, and shows withoutFix.
	@Nullable
	public static String unattached(@NonNull String message) {
		Matcher unwired = UNWIRED.matcher(message);
		if (unwired.matches()) {
			return unwired.group(1);
		}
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
			@NonNull Said said,
			int preparedLine,
			@Nullable SourceMap sourceMap) {
		var placed = locate(said.english(), preparedLine, sourceMap);
		return new ProjectDiagnostic(placed.severity(), said, placed.file(),
				placed.line());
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
