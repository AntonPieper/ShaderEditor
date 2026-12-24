package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What the toolbar's second line shows: a notice until its time is up,
 * otherwise the line of what is open, otherwise the frame rate. When
 * what is open has a line of its own, the frame rate stands beside the
 * quality instead. While the chip names the passes the frame rate leads
 * the line as long as half of the name stands behind it, and the rest is
 * cut at its end; the folder is cut to the last one while the chip names
 * the passes or a pass is shown. A line that says what is left of it where there is no
 * room for all, as of a shader of Explore, is shown as long as it fits;
 * the frame rate never gives way to it.
 */
final class SecondLine {
	/** Whether a line has the room to be shown whole. */
	interface Room {
		boolean fits(CharSequence line);
	}

	@Nullable
	private CharSequence own;
	private List<? extends CharSequence> shorter = List.of();
	@Nullable
	private CharSequence frameRate;
	@Nullable
	private CharSequence notice;
	private long noticeUntil;
	private boolean rateFirst;
	private boolean passesNamed;
	private boolean chipAway;
	@Nullable
	private CharSequence paused;
	private boolean unseen;

	void setOwn(@Nullable CharSequence own) {
		setOwn(own, List.of());
	}

	/** Take own with what is left of it without room, longest first. */
	void setOwn(@Nullable CharSequence own,
			@NonNull List<? extends CharSequence> shorter) {
		this.own = own;
		this.shorter = shorter;
	}

	void setFrameRate(@Nullable CharSequence frameRate) {
		this.frameRate = frameRate;
	}

	/** The chip names a pass shown, so the frame rate leads the line. */
	void setRateFirst(boolean rateFirst) {
		this.rateFirst = rateFirst;
	}

	/** The chip names the passes, so it has no place for the rate. */
	void setPassesNamed(boolean named) {
		passesNamed = named;
	}

	/** The chip gave way to the name, so the frame rate leads the line. */
	void setChipAway(boolean away) {
		chipAway = away;
	}

	/** Say paused where the frame rate stands; null while it runs. */
	void setPaused(@Nullable CharSequence paused) {
		this.paused = paused;
	}

	/** The picture is hidden and rests, so no rate is claimed. */
	void setUnseen(boolean unseen) {
		this.unseen = unseen;
	}

	void showNotice(@Nullable CharSequence notice, long until) {
		this.notice = notice;
		noticeUntil = until;
	}

	@Nullable
	CharSequence shown(long now, @NonNull Room room) {
		if (now < noticeUntil) {
			return notice;
		}
		CharSequence rate = rate();
		if (own == null) {
			return rate;
		}
		// With the passes named the rate leads while half the name fits.
		boolean leads = rateFirst || chipAway || passesNamed;
		List<CharSequence> lines = new ArrayList<>(shorter);
		lines.add(0, shorter.isEmpty() && leads ? lastFolder(own) : own);
		if (leads && rate != null) {
			String lead = rate + " \u00b7 ";
			CharSequence line = longest(lead, lines, room);
			// Without the chip there is no other place for the rate.
			if (rateFirst || chipAway || room.fits(lead + line) ||
					room.fits(lead + line.subSequence(0,
							(line.length() + 1) / 2) + "\u2026")) {
				return lead + line;
			}
		}
		return longest("", lines, room);
	}

	// "Shaders / Bloom" is "Bloom"; "\u25b6 file" stays whole.
	@NonNull
	private static CharSequence lastFolder(@NonNull CharSequence line) {
		int slash = line.toString().lastIndexOf(" / ");
		return slash < 0 || line.charAt(0) == '\u25b6'
				? line
				: line.subSequence(slash + 3, line.length());
	}

	// The longest that fits behind lead; the last one stands whether it
	// fits or not, as it is all that is left.
	@NonNull
	private static CharSequence longest(@NonNull String lead,
			@NonNull List<CharSequence> lines, @NonNull Room room) {
		for (CharSequence line : lines.subList(0, lines.size() - 1)) {
			if (room.fits(lead + line)) {
				return line;
			}
		}
		return lines.get(lines.size() - 1);
	}

	@Nullable
	CharSequence besideQuality() {
		return own != null && !rateFirst && !chipAway && !passesNamed
				? rate()
				: null;
	}

	// No rate without a picture that runs.
	@Nullable
	CharSequence rate() {
		if (unseen) {
			return null;
		}
		return frameRate != null && paused != null ? paused : frameRate;
	}
}
