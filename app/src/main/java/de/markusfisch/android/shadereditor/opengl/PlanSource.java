package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

// What a program of a plan compiles to: its text with the lines the
// engine generates after #version, and the declaration of a tuned
// number's uniform where the text uses it, a vertex shader of the same
// version, and the origin of every line of the fragment shader. code is
// the fragment with its comments blanked, which the GL thread reads.
// warnings say where it builds otherwise than the text asks.
record PlanSource(
		@NonNull String fragment,
		@NonNull String code,
		@NonNull String vertex,
		@NonNull SourceMap sourceMap,
		float fTimeMax,
		@NonNull List<ProjectDiagnostic> warnings) {
	private static final float DEFAULT_FTIME_MAX = 3f;
	// The macro whose number is the period of ftime.
	static final String FTIME_PERIOD = "FTIME_PERIOD";
	private static final Pattern FTIME = Pattern.compile(
			FTIME_PERIOD + "[ \\t]+([0-9.]+)");

	// Returns null and adds why when this context cannot compile it.
	@Nullable
	static PlanSource of(
			@NonNull RenderPlan.Program program,
			int glesVersion,
			@NonNull List<ProjectDiagnostic> errors) {
		return of(program, glesVersion, List.of(), errors);
	}

	// With the declaration of each of tunings the code uses.
	@Nullable
	static PlanSource of(
			@NonNull RenderPlan.Program program,
			int glesVersion,
			@NonNull List<Tuning> tunings,
			@NonNull List<ProjectDiagnostic> errors) {
		// What the compiler reads: comments mean nothing.
		var scan = PreprocessorScan.scan(program.lines(), null);
		int version = CompiledSource.version(scan);
		if (!CompiledSource.compiles(version, glesVersion)) {
			// The first line of the #version, which head is the last of.
			int line = program.head();
			for (var directive : scan.directives()) {
				if (directive.kind() == PreprocessorScan.Kind.VERSION) {
					line = directive.line();
					break;
				}
			}
			SourceLocation at = program.sourceMap().locate(line);
			errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"#version " + version + " es needs OpenGL ES 3.0, but " +
							"this device only has OpenGL ES 2.0",
					at != null ? at.file() : program.file(),
					at != null ? at.line() : 0));
			return null;
		}
		// The first #define of the period whose value is digits and dots.
		float fTimeMax = DEFAULT_FTIME_MAX;
		List<ProjectDiagnostic> warnings = List.of();
		for (var directive : scan.directives()) {
			Matcher period = FTIME.matcher(directive.argument());
			if (directive.name().equals("define") && period.matches()) {
				fTimeMax = fTimeMax(period.group(1));
				if (Float.isNaN(fTimeMax)) {
					// Upstream builds it with the default period.
					warnings = List.of(fTimeWarning(program, directive.line(),
							period.group(1)));
					fTimeMax = DEFAULT_FTIME_MAX;
				}
				break;
			}
		}
		// The text itself is made where everybody who has to know what
		// the compiler reads can make it too.
		int after = 0;
		List<String> declaration = new ArrayList<>();
		for (Tuning tuning : tunings) {
			if (uses(scan, tuning.name)) {
				declaration.addAll(tuning.declaration());
			}
		}
		if (!declaration.isEmpty()) {
			// After every #extension, which no declaration may precede.
			after = declarationLine(scan, program.head());
		}
		List<String> lines = new ArrayList<>();
		CompiledSource compiled = CompiledSource.of(program.lines(), scan,
				program.head(), program.sourceMap(), after, declaration, lines);
		return new PlanSource(
				compiled.text(),
				String.join("\n", PreprocessorScan.scan(lines, null).code()),
				version >= 300
						? "#version " + version + " es\n" +
						FullScreenQuad.VERTEX_SHADER_3
						: FullScreenQuad.VERTEX_SHADER,
				compiled.sourceMap(),
				fTimeMax,
				warnings);
	}

	// Whether the code, not a comment, names the uniform.
	private static boolean uses(@NonNull PreprocessorScan scan,
			@NonNull String name) {
		var token = Pattern.compile("\\b" + Pattern.quote(name) + "\\b");
		for (String line : scan.code()) {
			if (token.matcher(line).find()) {
				return true;
			}
		}
		return false;
	}

	// The 1-based line after which a declaration goes: after head and
	// after the last #extension, or after the #endif that closes the
	// outermost conditional around it, so that it is never left out;
	// and at the end of that directive, past a comment or a backslash
	// continuation that goes on from it, so that it is not swallowed.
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

	// At line of the program, where the period is defined.
	@NonNull
	private static ProjectDiagnostic fTimeWarning(
			@NonNull RenderPlan.Program program, int line,
			@NonNull String period) {
		SourceLocation at = program.sourceMap().locate(line);
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				"FTIME_PERIOD " + period + " is not a number; the period " +
						"is 3 seconds",
				at != null ? at.file() : program.file(),
				at != null ? at.line() : 0);
	}
}
