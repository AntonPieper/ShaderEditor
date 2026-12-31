package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The song that is the sound of what runs: its file, how many microseconds
 * it lasts, 0 where that is not known, or not yet, and where in it it is.
 */
public record SongPlace(@NonNull ProjectPath file, double micros, double at) {
}
