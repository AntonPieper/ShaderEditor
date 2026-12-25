package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// Where the programs of a build are compiled. A host without threads, as a
// page, has it done in place.
interface Builder {
	Builder IN_PLACE = (link, glesVersion, told) -> link.run(false);

	// GL thread, whose context, of this OpenGL ES major version, is
	// current. Has link run, here or on another thread, or rehearsed on
	// another; told is run there after, not when it is done on return.
	void build(@NonNull PlanLink link, int glesVersion,
			@NonNull Runnable told);
}
