package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;

// What a program of a plan compiles to. The vertex shader is the pass's
// own, else the engine's with the fragment's version; code is the
// fragment and the pass's vertex shader with their comments blanked,
// which the GL thread reads. warnings say where it builds otherwise
// than the text asks, as a period of ftime that is not a number.
record PlanSource(
		@NonNull String fragment,
		@NonNull String code,
		@NonNull String vertex,
		@NonNull SourceMap sourceMap,
		float fTimeMax,
		@NonNull List<ProjectDiagnostic> warnings,
		@Nullable SourceMap vertexSourceMap,
		@NonNull String vertexCode) {
	private static final float DEFAULT_FTIME_MAX = 3f;
	// The macro whose number is the period of ftime.
	static final String FTIME_PERIOD = "FTIME_PERIOD";
	// Words GLSL ES 3.10 keeps for what the app binds nothing to.
	private static final Pattern UNOFFERED = Pattern.compile(
			"\\b([iu]?image(2D|3D|Cube|2DArray)|atomic_uint|buffer|" +
					"local_size_[xyz])\\b");
	private static final Pattern MULTISAMPLE = Pattern.compile(
			"\\b[iu]?sampler2DMS(Array)?\\b");

	// Returns null and adds why when this context cannot compile it.
	@Nullable
	static PlanSource of(
			@NonNull RenderPlan.Program program,
			int language,
			@NonNull List<ProjectDiagnostic> errors) {
		return of(program, language, List.of(), null, errors);
	}

	@Nullable
	static PlanSource of(
			@NonNull RenderPlan.Program program,
			int language,
			@NonNull List<Tuning> tunings,
			@NonNull List<ProjectDiagnostic> errors) {
		return of(program, language, tunings, null, errors);
	}

	// With the declaration of each of tunings the code uses. tiles is the
	// input that says which of them are drawn, null for a pass without.
	@Nullable
	static PlanSource of(
			@NonNull RenderPlan.Program program,
			int language,
			@NonNull List<Tuning> tunings,
			@Nullable RenderPlan.Input tiles,
			@NonNull List<ProjectDiagnostic> errors) {
		// What the compiler reads: comments mean nothing.
		var scan = PreprocessorScan.scan(program.lines(), null);
		int version = CompiledSource.version(scan);
		var vertex = program.vertex();
		var vertexScan = vertex != null
				? PreprocessorScan.scan(vertex.lines(), null)
				: null;
		int vertexVersion = vertexScan != null
				? CompiledSource.version(vertexScan) : version;
		if (!CompiledSource.compiles(version, language)) {
			errors.add(atVersion(scan, program.head(), program.sourceMap(),
					program.file(), needs(version, language)));
			return null;
		} else if (!CompiledSource.compiles(vertexVersion, language)) {
			errors.add(atVersion(vertexScan, vertex.head(), vertex.sourceMap(),
					vertex.file(), needs(vertexVersion, language)));
			return null;
		}
		if (tiles != null && version < 300) {
			errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"where= needs #version 300 es in the first line of this " +
							"file", tiles.file(), tiles.line()));
			return null;
		}
		// GL links only shaders of one version, and the engine's vertex
		// shader of 3.00 and later takes the fragment's.
		int shared = Math.max(Math.max(version, vertexVersion), 300);
		if (vertex != null && (version != shared || vertexVersion != shared)) {
			boolean fragment = version != shared;
			errors.add(atVersion(fragment ? scan : vertexScan, fragment
					? program.head() : vertex.head(), fragment
					? program.sourceMap() : vertex.sourceMap(), fragment
					? program.file() : vertex.file(), "#version " + shared +
					" es is needed here, as in both files of a pass with a " +
					"vertex shader"));
			return null;
		}
		ProjectDiagnostic unoffered = unoffered(scan, version,
				program.sourceMap(), program.file());
		if (unoffered == null && vertex != null) {
			unoffered = unoffered(vertexScan, vertexVersion,
					vertex.sourceMap(), vertex.file());
		}
		if (unoffered != null) {
			errors.add(unoffered);
			return null;
		}
		// The first #define of the period whose value is digits and dots,
		// of the vertex shader where the fragment shader has none.
		float fTimeMax = DEFAULT_FTIME_MAX;
		List<ProjectDiagnostic> warnings = List.of();
		search:
		for (var stage : vertexScan != null ? List.of(scan, vertexScan)
				: List.of(scan)) {
			for (var directive : stage.directives()) {
				String period = directive.name().equals("define")
						? fTimePeriod(directive.argument())
						: null;
				if (period != null) {
					fTimeMax = fTimeMax(period);
					if (Float.isNaN(fTimeMax)) {
						// Upstream builds it with the default period.
						warnings = List.of(fTimeWarning(stage == scan
								? program.sourceMap() : vertex.sourceMap(),
								stage == scan ? program.file() : vertex.file(),
								directive.line(), period));
						fTimeMax = DEFAULT_FTIME_MAX;
					}
					break search;
				}
			}
		}
		// The text itself is made where everybody who has to know what
		// the compiler reads can make it too.
		List<String> lines = new ArrayList<>();
		CompiledSource compiled = compile(program.lines(), scan,
				program.head(), program.sourceMap(), tunings, lines);
		String vertexText = version >= 300
				? "#version " + version + " es\n" +
				(tiles != null ? Tiles.vertex(tiles.texture())
						: FullScreenQuad.VERTEX_SHADER_3)
				: FullScreenQuad.VERTEX_SHADER;
		SourceMap vertexMap = null;
		String vertexCode = "";
		if (vertex != null) {
			List<String> vertexLines = new ArrayList<>();
			CompiledSource made = compile(vertex.lines(), vertexScan,
					vertex.head(), vertex.sourceMap(), tunings, vertexLines);
			vertexText = made.text();
			vertexMap = made.sourceMap();
			vertexCode = String.join("\n",
					PreprocessorScan.scan(vertexLines, null).code());
		}
		return new PlanSource(
				compiled.text(),
				CompiledSource.join(PreprocessorScan.scan(lines, null).code(), false),
				vertexText,
				compiled.sourceMap(),
				fTimeMax,
				warnings,
				vertexMap,
				vertexCode);
	}

	// With the declaration of each of tunings the code uses; what the
	// compiler gets goes to lines.
	@NonNull
	private static CompiledSource compile(@NonNull List<String> source,
			@NonNull PreprocessorScan scan, int head,
			@NonNull SourceMap sourceMap, @NonNull List<Tuning> tunings,
			@NonNull List<String> lines) {
		int after = 0;
		List<String> declaration = new ArrayList<>();
		for (Tuning tuning : tunings) {
			if (uses(scan, tuning.name)) {
				declaration.addAll(tuning.declaration());
			}
		}
		if (!declaration.isEmpty()) {
			// After every #extension, which no declaration may precede.
			after = declarationLine(scan, head);
		}
		return CompiledSource.of(source, scan, head, sourceMap, after,
				declaration, lines);
	}

	@NonNull
	private static String needs(int version, int language) {
		return "#version " + version + " es needs OpenGL ES " +
				(version == 310 || version == 320
						? CompiledSource.openGlEs(version) : "3.0") + ", but this device only " +
				"has OpenGL ES " + (language < 300 ? "2.0"
				: CompiledSource.openGlEs(language));
	}

	// GLSL ES 3.10 also has compute shaders, images, storage buffers and
	// multisample textures, which the app has none of: the first line of
	// code that asks for one, or null. Not inside a conditional block, which may be left out.
	@Nullable
	private static ProjectDiagnostic unoffered(@NonNull PreprocessorScan scan,
			int version, @NonNull SourceMap sourceMap,
			@NonNull ProjectPath file) {
		if (version < 310) {
			return null;
		}
		var directives = scan.directives();
		var code = scan.code();
		int next = 0;
		int depth = 0;
		// The last line of the directive read last, which a backslash or a
		// comment may carry on.
		int directive = 0;
		for (int i = 0; i < code.size(); ++i) {
			while (next < directives.size() &&
					directives.get(next).line() <= i + 1) {
				var at = directives.get(next++);
				switch (at.kind()) {
					case IF, IFDEF, IFNDEF -> ++depth;
					case ENDIF -> --depth;
					default -> {
					}
				}
				directive = at.end();
			}
			if (depth > 0 || i < directive) {
				continue;
			}
			String message = UNOFFERED.matcher(code.get(i)).find()
					? "The app has no compute shaders, images or storage " +
					"buffers"
					: MULTISAMPLE.matcher(code.get(i)).find()
					? "The app has no multisample textures"
					: null;
			if (message != null) {
				SourceLocation at = sourceMap.locate(i + 1);
				return new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, message,
						at != null ? at.file() : file,
						at != null ? at.line() : 0);
			}
		}
		return null;
	}

	// An error at the first line of the #version, which head is the last
	// of.
	@NonNull
	private static ProjectDiagnostic atVersion(@NonNull PreprocessorScan scan,
			int head, @NonNull SourceMap sourceMap, @NonNull ProjectPath file,
			@NonNull String message) {
		int line = head;
		for (var directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.VERSION) {
				line = directive.line();
				break;
			}
		}
		SourceLocation at = sourceMap.locate(line);
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, at != null ? at.file() : file,
				at != null ? at.line() : 0);
	}

	// Whether the code, not a comment, names the uniform.
	private static boolean uses(@NonNull PreprocessorScan scan,
			@NonNull String name) {
		for (String line : scan.code()) {
			if (Word.find(line, name, 0) >= 0) {
				return true;
			}
		}
		return false;
	}

	// The 1-based line after head and the last #extension, or after the
	// #endif that closes the outermost conditional around it, so the
	// declaration is never left out; at the end of that directive, past a
	// comment or a backslash continuation from it, so it is not swallowed.
	static int declarationLine(@NonNull PreprocessorScan scan, int head) {
		int after = head;
		var directives = scan.directives();
		for (int i = 0; i < directives.size(); ++i) {
			var directive = directives.get(i);
			if (directive.kind() != PreprocessorScan.Kind.EXTENSION) {
				continue;
			}
			int line = directive.end();
			if (directive.depth() > 0) {
				for (int j = i + 1; j < directives.size(); ++j) {
					var closing = directives.get(j);
					if (closing.kind() == PreprocessorScan.Kind.ENDIF &&
							closing.depth() == 0) {
						line = closing.end();
						break;
					}
				}
			}
			after = Math.max(after, line);
		}
		return after;
	}

	// The digits and dots a #define gives the period, or null.
	@Nullable
	private static String fTimePeriod(@NonNull String define) {
		int end = FTIME_PERIOD.length();
		if (!define.startsWith(FTIME_PERIOD) || end == define.length() ||
				" \t".indexOf(define.charAt(end)) < 0) {
			return null;
		}
		String period = define.substring(end).strip();
		for (int i = 0; i < period.length(); ++i) {
			if ("0123456789.".indexOf(period.charAt(i)) < 0) {
				return null;
			}
		}
		return period.isEmpty() ? null : period;
	}

	// NaN when the period is not a number, the default for one that is
	// zero or too large, which would make ftime NaN.
	private static float fTimeMax(@NonNull String period) {
		float value;
		try {
			value = Float.parseFloat(period);
		} catch (NumberFormatException e) {
			return Float.NaN;
		}
		return value > 0f && value < Float.POSITIVE_INFINITY
				? value
				: DEFAULT_FTIME_MAX;
	}

	@NonNull
	private static ProjectDiagnostic fTimeWarning(@NonNull SourceMap map,
			@NonNull ProjectPath file, int line, @NonNull String period) {
		SourceLocation at = map.locate(line);
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				"FTIME_PERIOD " + period + " is not a number; the period " +
						"is 3 seconds",
				at != null ? at.file() : file,
				at != null ? at.line() : 0);
	}
}
