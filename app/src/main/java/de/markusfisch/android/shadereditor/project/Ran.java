package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * How a copy ran as the wallpaper, in all the time it was in sight since it
 * was set (Snapshot.setAs). name: of a copy whose origin is null; at: when it
 * went out of sight, in milliseconds; counts: by the indices below.
 * Shares of the GPU compare shaders on one phone only, which whoever shows
 * them must know: a Mali was seen to tell twice the time, which is believed
 * where that is still plausible.
 */
public record Ran(ProjectPath origin, String name, long at, long[] counts) {
	// Nanoseconds in sight, without what "Save battery" slowed down.
	public static final int SEEN = 0;
	public static final int PICTURES = 1;
	// From picture to picture while the shader moved, not while it was drawn
	// only when something changed.
	public static final int MOVING = 2;
	public static final int MOVED = 3;
	// Pictures a second it was held to at last, 0 for none.
	public static final int LIMIT = 4;
	// Nanoseconds the GPU worked, and those in sight this is known of: none
	// where the passes sheet would not believe its timer either.
	public static final int GPU = 5;
	public static final int TIMED = 6;
	public static final int COUNTS = 7;
	public static final String FILE = "wallpaper.ran";
	private static final String VERSION = "1";

	/** While it moved; -1 where it is drawn only when something changes. */
	public float perSecond() {
		return counts[MOVING] < 1_000_000_000L ? -1
				: counts[MOVED] * 1e9f / counts[MOVING];
	}

	/** The GPU's share of the time; -1 where not known for most of it. */
	public float gpuShare() {
		return counts[TIMED] * 2 <= counts[SEEN] ? -1
				: Math.min(1, (float) counts[GPU] / counts[TIMED]);
	}

	/**
	 * Whether nobody could tell by these numbers which of two it is: a GPU
	 * clocks down when it has little to do, so a few hundredths say nothing.
	 */
	public boolean isLike(Ran other) {
		return counts[LIMIT] == other.counts[LIMIT] &&
				perSecond() < 0 == other.perSecond() < 0 &&
				Math.abs(perSecond() - other.perSecond()) < 5 &&
				Math.abs(gpuShare() - other.gpuShare()) < .1f;
	}

	/** Both together, of two that are alike. */
	public Ran plus(Ran other) {
		long[] sum = counts.clone();
		for (int i = 0; i < COUNTS; ++i) {
			sum[i] += i != LIMIT ? other.counts[i] : 0;
		}
		return new Ran(origin, name, Math.max(at, other.at), sum);
	}

	// For the log.
	@Override
	public String toString() {
		return String.format(Locale.US,
				"%s: %.1f s in sight, %d pictures, %.1f a second of %d, GPU %.3f",
				origin != null ? origin : name, counts[SEEN] / 1e9,
				counts[PICTURES], perSecond(), counts[LIMIT], gpuShare());
	}

	// Null for none, one cut short or of another version, or of another copy
	// where copy is not null. A count it does not have is 0.
	static Ran read(File place, ProjectPath origin, String copy) {
		File file = new File(place, FILE);
		String[] lines = WallpaperSnapshots.linesOrNone(file);
		if (lines.length != 5 || !lines[0].equals(VERSION) ||
				copy != null && !lines[1].equals(copy)) {
			return null;
		}
		String[] numbers = lines[3].split(" ");
		long[] counts = new long[COUNTS];
		try {
			for (int i = 0; i < Math.min(COUNTS, numbers.length); ++i) {
				counts[i] = Long.parseLong(numbers[i]);
			}
		} catch (NumberFormatException e) {
			return null;
		}
		return new Ran(origin, lines[2], file.lastModified(), counts);
	}

	static void add(File place, String copy, String name, long[] counts) {
		Ran before = read(place, null, copy);
		var text = new StringBuilder(VERSION + "\n" + copy + "\n" +
				name.replace('\n', ' ') + "\n");
		for (int i = 0; i < COUNTS; ++i) {
			text.append(i > 0 ? " " : "").append(counts[i] +
					(before != null && i != LIMIT ? before.counts[i] : 0));
		}
		StateFile.replace(new File(place, FILE),
				text.append('\n').toString().getBytes(StandardCharsets.UTF_8));
	}
}
