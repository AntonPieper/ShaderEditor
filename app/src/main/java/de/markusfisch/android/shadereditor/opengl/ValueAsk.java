package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The name behind before in line of a file, from 0. before is as the
 * compiler reads it (CompiledSource.removeNonAscii): a shader whose line
 * begins otherwise is not of this text, as while the next one is built.
 */
public record ValueAsk(@NonNull ProjectPath file, int line,
		@NonNull String before, @NonNull String name) {
}
