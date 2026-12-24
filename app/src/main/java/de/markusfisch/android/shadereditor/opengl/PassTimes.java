package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What the passes cost the GPU, in nanoseconds a frame on average.
 *
 * @param available whether this device's timer can be believed
 * @param costs     by the file of a pass drawn in the frames, 0 for one
 *                  that did not run and {@link #UNKNOWN} for one that
 *                  ran and whose work the GPU counted elsewhere, maybe in
 *                  another pass; empty while they are not known
 * @param sum       of all that are known; {@link #UNKNOWN} while none is
 */
public record PassTimes(
		boolean available,
		@NonNull Map<ProjectPath, Long> costs,
		long sum) {
	public static final long UNKNOWN = -1;
	/** Before anything was measured. */
	public static final PassTimes NONE = new PassTimes(true, Map.of(),
			UNKNOWN);
	public static final PassTimes UNAVAILABLE = new PassTimes(false,
			Map.of(), UNKNOWN);

	public PassTimes {
		costs = Map.copyOf(costs);
	}
}
