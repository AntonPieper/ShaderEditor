package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;

/**
 * The passes of a frame as steps on one scale, each beginning where the
 * one before it ends. The scale, 0 to 1, is the time there is for a
 * frame, or all the passes take when that is more.
 */
public final class FrameSteps {
	// ends[i] is where pass i ends and pass i + 1 begins, in nanoseconds.
	private final long[] ends;
	private final long budget;
	private final long scale;

	/**
	 * @param costs  of the passes in drawing order, in nanoseconds; none
	 *               for 0 and below
	 * @param budget the time there is for a frame, in nanoseconds
	 */
	public FrameSteps(@NonNull long[] costs, long budget) {
		ends = new long[costs.length];
		long end = 0;
		for (int i = 0; i < costs.length; ++i) {
			end += Math.max(0, costs[i]);
			ends[i] = end;
		}
		this.budget = budget;
		scale = Math.max(1, Math.max(budget, end));
	}

	/** Whether pass has a step: it took time, and how much is known. */
	public boolean has(int pass) {
		return pass < ends.length && ends[pass] > before(pass);
	}

	public float start(int pass) {
		return (float) before(pass) / scale;
	}

	public float end(int pass) {
		return (float) ends[pass] / scale;
	}

	/** Where the last step ends. */
	public float total() {
		return (float) before(ends.length) / scale;
	}

	/** Where the time for a frame ends; 1 unless the passes take more. */
	public float budget() {
		return (float) budget / scale;
	}

	private long before(int pass) {
		return pass > 0 ? ends[pass - 1] : 0;
	}
}
