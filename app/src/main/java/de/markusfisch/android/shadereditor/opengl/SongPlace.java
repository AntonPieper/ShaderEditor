package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The song that is the sound of what runs: its file, how many microseconds
 * it lasts, 0 where that is not known, or not yet, where in it it is, and
 * whether a film has it: not where the microphone or what other apps play
 * could be heard in it.
 */
public record SongPlace(@NonNull ProjectPath file, double micros, double at,
		boolean filmed) {
}
