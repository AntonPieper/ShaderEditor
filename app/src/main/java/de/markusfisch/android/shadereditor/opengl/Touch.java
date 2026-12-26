package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// What the surface reports of the pointers on it: for each its x and y
// from the top left, in pixels, and its size. lifted: the same of one
// that left the others just now and is not among them, or null.
public record Touch(int action, @NonNull float[] pointers, int count,
		@Nullable float[] lifted) {
	public static final int MAX_POINTERS = FrameInputs.MAX_POINTERS;

	// The actions that mean something here, numbered as MotionEvent has
	// them; any other moves the pointers.
	public static final int DOWN = 0;
	public static final int UP = 1;
	public static final int CANCEL = 3;

	public Touch(int action, @NonNull float[] pointers, int count) {
		this(action, pointers, count, null);
	}
}
