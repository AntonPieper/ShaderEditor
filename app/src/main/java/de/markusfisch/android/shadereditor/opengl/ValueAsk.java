package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The name at column of line of a file, both from 0, the column in code
 * points.
 */
public record ValueAsk(@NonNull ProjectPath file, int line, int column) {
}
