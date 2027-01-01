package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// What a picture one saw was drawn with: its frame's numbers, and what each
// program was given by the sources and as lists. Drawn with these again from
// the same past it is the same picture, whatever a sensor's thread or the
// battery said in between.
final class LivePicture {
	// One that is drawn again, or with part below 1 one that nobody saw, that
	// far on the way to next from before. That is next too, but earlier.
	record Again(@NonNull LivePicture before, @NonNull LivePicture next,
			float part) {
		long nanos() {
			return before.nanos + Math.round(
					(next.nanos - before.nanos) * (double) part);
		}

		boolean isBetween() {
			return part < 1;
		}
	}

	final long nanos;
	// From when on it was wanted, for a picture that rested before it.
	long since;
	final FrameInputs in = new FrameInputs();
	// Its controls: the list of the one before, unless applied anew.
	@NonNull
	List<Tuning> tuned = List.of();
	// How many samples it had, by MicInputListener.key().
	final Map<Object, Long> heard = new HashMap<>();
	// By program and the uniform's name, as Rest.Values has it.
	private final Map<List<Object>, int[]> values = new HashMap<>();

	LivePicture(@NonNull FrameInputs frame, long nanos) {
		this.nanos = nanos;
		in.scale(frame, (int) frame.width, (int) frame.height);
	}

	@Nullable
	int[] value(int program, @NonNull UniformDef uniform) {
		return values.get(List.of(program, uniform.getName()));
	}

	void say(int program, @NonNull UniformDef uniform, @NonNull int[] value) {
		values.put(List.of(program, uniform.getName()), value);
	}
}
