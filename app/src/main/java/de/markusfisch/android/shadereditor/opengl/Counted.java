package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// A source of pictures or samples, which says how many there were, so that
// each file can tell how many are new to it (SPEC 3.2.1).
interface Counted extends UniformSource {
	// How many came since it started, as far as this frame shows them.
	long total();

	// Whether what is asked, by the count's name, is not there or may not
	// be had.
	boolean lacks(@NonNull String name);
}
