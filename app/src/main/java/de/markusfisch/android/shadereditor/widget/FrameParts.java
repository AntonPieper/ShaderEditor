package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * A frame as one bar: a part for each pass that takes a good share of it,
 * in drawing order, then one for all smaller ones. The bar, 0 to 1, is
 * the time there is for a frame, or all the passes take when that is
 * more.
 *
 * @param slots  by pass its colour, {@link #SMALL} for one of the last
 *               part and {@link #NONE} for one that took no known time
 * @param parts  from left to right without room between them
 * @param budget where the time for a frame ends; 1 unless the passes
 *               take more
 */
public record FrameParts(
		@NonNull int[] slots,
		@NonNull List<Part> parts,
		float budget) {
	/** How many passes have a colour of their own at most. */
	public static final int COLORS = 6;
	public static final int SMALL = -1;
	public static final int NONE = -2;
	private static final double OWN = .04;
	// A pass that has a colour keeps it until its share is this small, so
	// that a time that wavers does not blink.
	private static final double KEPT = .02;

	/** @param pass the row it is of, -1 for the last part */
	public record Part(int pass, int slot, float start, float end) {
	}

	/** Which pass has which colour: it stays while others come and go. */
	public static final class Colors {
		// The colour each pass had last, also one that is small now.
		private final Map<ProjectPath, Integer> slots = new HashMap<>();
		// Those that had one when times were known last.
		private final Set<ProjectPath> colored = new HashSet<>();

		public void clear() {
			slots.clear();
			colored.clear();
		}

		// The colours of files by their shares of the bar.
		@NonNull
		private int[] of(@NonNull List<ProjectPath> files,
				@NonNull double[] shares) {
			var result = new int[shares.length];
			boolean known = false;
			for (int i = 0; i < shares.length; ++i) {
				result[i] = shares[i] > 0 ? SMALL : NONE;
				known |= shares[i] > 0;
			}
			if (!known) {
				// A build tells no times for a moment.
				return result;
			}
			boolean[] own = choose(files, shares);
			colored.clear();
			for (int i = 0; i < shares.length; ++i) {
				Integer slot = slots.get(files.get(i));
				if (own[i]) {
					colored.add(files.get(i));
					result[i] = slot != null ? slot : SMALL;
				}
			}
			// The new ones get theirs from top to bottom.
			for (int i = 0; i < shares.length; ++i) {
				if (own[i] && result[i] == SMALL) {
					result[i] = free(result);
					slots.put(files.get(i), result[i]);
				}
			}
			return result;
		}

		// Which passes have a colour: those that had one and are not too
		// small for it, then the longest others. With all given away, one
		// that is clearly longer takes that of the shortest.
		@NonNull
		private boolean[] choose(@NonNull List<ProjectPath> files,
				@NonNull double[] shares) {
			var own = new boolean[shares.length];
			int count = 0;
			for (int i = 0; i < shares.length; ++i) {
				own[i] = shares[i] >= KEPT && colored.contains(files.get(i));
				count += own[i] ? 1 : 0;
			}
			while (true) {
				int longest = -1;
				int shortest = -1;
				for (int i = 0; i < shares.length; ++i) {
					if (own[i]) {
						if (shortest < 0 || shares[i] < shares[shortest]) {
							shortest = i;
						}
					} else if (shares[i] >= OWN &&
							(longest < 0 || shares[i] > shares[longest])) {
						longest = i;
					}
				}
				if (longest < 0) {
					return own;
				}
				if (count < COLORS) {
					++count;
				} else if (shares[longest] > shares[shortest] + OWN - KEPT) {
					own[shortest] = false;
				} else {
					return own;
				}
				own[longest] = true;
			}
		}

		// A colour no pass had, else one of a pass that has none now.
		private int free(@NonNull int[] used) {
			for (int slot = 0; slot < COLORS; ++slot) {
				if (!slots.containsValue(slot)) {
					return slot;
				}
			}
			int slot = 0;
			while (contains(used, slot)) {
				++slot;
			}
			slots.values().remove(slot);
			return slot;
		}

		private static boolean contains(@NonNull int[] slots, int slot) {
			for (int other : slots) {
				if (other == slot) {
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * @param costs  of the passes files in drawing order, in nanoseconds;
	 *               0 and below for none
	 * @param budget the time there is for a frame, in nanoseconds
	 */
	@NonNull
	public static FrameParts of(@NonNull List<ProjectPath> files,
			@NonNull long[] costs, long budget, @NonNull Colors colors) {
		long sum = 0;
		for (long cost : costs) {
			sum += Math.max(0, cost);
		}
		double scale = Math.max(1, Math.max(budget, sum));
		var shares = new double[costs.length];
		for (int i = 0; i < costs.length; ++i) {
			shares[i] = Math.max(0, costs[i]) / scale;
		}
		int[] slots = colors.of(files, shares);
		var parts = new ArrayList<Part>();
		double end = 0;
		for (int i = 0; i < slots.length; ++i) {
			if (slots[i] >= 0) {
				parts.add(new Part(i, slots[i], (float) end,
						(float) (end += shares[i])));
			}
		}
		if (end * scale < sum - .5) {
			parts.add(new Part(-1, SMALL, (float) end, (float) (sum / scale)));
		}
		return new FrameParts(slots, parts, (float) (budget / scale));
	}

	/** The part of pass, or null for one that has none. */
	@Nullable
	public Part part(int pass) {
		if (pass < 0 || pass >= slots.length || slots[pass] == NONE) {
			return null;
		}
		for (var part : parts) {
			if (part.pass == pass || part.slot == SMALL &&
					slots[pass] == SMALL) {
				return part;
			}
		}
		return null;
	}

	/** The pass at x, or the nearest within reach; -1 for none. */
	public int passAt(float x, float reach) {
		int nearest = -1;
		float least = reach;
		for (var part : parts) {
			float away = Math.max(0, Math.max(part.start - x, x - part.end));
			if (away == 0) {
				return part.pass;
			} else if (away <= least && part.pass >= 0) {
				nearest = part.pass;
				least = away;
			}
		}
		return nearest;
	}
}
