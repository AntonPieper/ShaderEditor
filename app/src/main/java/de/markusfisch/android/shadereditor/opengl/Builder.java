package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

// Where the programs of a build are compiled. A host without threads, as a
// page, has it done between its frames, or in place when it shows none.
interface Builder {
	Builder IN_PLACE = (link, glesVersion, told) -> link.run(false);
	Builder BETWEEN_FRAMES = (link, glesVersion, told) ->
			link.runWhereItIsDrawn();

	// GL thread, whose context, of this OpenGL ES major version, is
	// current. Has link run, here or on another thread, or rehearsed on
	// another, or leaves it to link.next(), which is called on return and
	// before each frame. told is run on another thread after.
	void build(@NonNull PlanLink link, int glesVersion,
			@NonNull Runnable told);
}
