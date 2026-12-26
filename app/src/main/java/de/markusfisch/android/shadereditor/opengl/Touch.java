package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;

// What the surface reports of the pointers on it: for each its x and y
// from the top left, in pixels, and its size. lifted: the same of one
// that left the others just now and is not among them, or null. places:
// what each finger did since the report before, the oldest first, for the
// shaders that read the touches as a list (SPEC 3.2.1).
public record Touch(int action, @NonNull float[] pointers, int count,
		@Nullable float[] lifted, @NonNull List<Touch.Place> places) {
	public static final int MAX_POINTERS = FrameInputs.MAX_POINTERS;

	// The actions that mean something here, numbered as MotionEvent has
	// them; any other moves the pointers.
	public static final int DOWN = 0;
	public static final int UP = 1;
	public static final int CANCEL = 3;

	// What a finger does there, as a row says it.
	public static final int GONE = Readings.GONE;
	public static final int COMES = Readings.COMES;
	public static final int THERE = Readings.THERE;
	public static final int GOES = Readings.GOES;

	// What axes= can name, by Android's own names; the values of a place
	// are in this order, x and y from the top left of the surface in
	// pixels.
	public static final List<String> AXES = HostDirective.AXES;

	// finger: 0 to 9, its number for as long as it is down. nanos: when.
	public record Place(int finger, int what, long nanos,
			@NonNull float[] values) {
	}

	public Touch(int action, @NonNull float[] pointers, int count) {
		this(action, pointers, count, null, List.of());
	}

	public Touch(int action, @NonNull float[] pointers, int count,
			@Nullable float[] lifted) {
		this(action, pointers, count, lifted, List.of());
	}
}
