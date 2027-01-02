package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceMap;

// What a host adds to the log of a fragment shader that did not compile,
// on the GL thread, by compiling a changed text. Once a build has done so,
// its other passes are not asked about.
public interface CompileHint {
	interface Trial {
		// The line of the first error of text, Integer.MAX_VALUE when it
		// compiles, 0 when its log names no line.
		int firstErrorLine(@NonNull String text);
	}

	// A diagnostic shown after the driver's first error, or null. source
	// is what was compiled, and firstErrorLine is a line of it.
	@Nullable
	ProjectDiagnostic explain(@NonNull String source,
			@NonNull SourceMap sourceMap, int firstErrorLine,
			@NonNull Trial trial);
}
