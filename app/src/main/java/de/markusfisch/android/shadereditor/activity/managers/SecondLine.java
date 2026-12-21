package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.navigation.NameCut;

import java.util.ArrayList;
import java.util.List;

/**
 * What the toolbar's second line shows: a notice until its time is up,
 * otherwise the line of what is open, otherwise the frame rate. When
 * what is open has a line of its own, the frame rate stands beside the
 * quality instead. While the chip names the passes the frame rate leads
 * the line; the folder is cut to the last one while the chip names the
 * passes or a pass is shown, and is alone when the chip is short for
 * lack of room. A line that says what is left of it where there is no
 * room for all, as of a shader of Explore, is shown as long as it fits;
 * the frame rate never gives way to it.
 */
final class SecondLine {
	/**
	 * Where the line names the pass shown: the layers sign, as on its
	 * chip and in the menu, is drawn in this character's place.
	 */
	static final char SHOWN_SIGN = '\ufffc';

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
	private boolean longChip = true;
	private boolean chipAway;
	@Nullable
	private String shownBare;
	@Nullable
	private CharSequence paused;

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

	/**
	 * Take whether the chip names the passes, and whether its long form
	 * fits; it decides, with the pass shown, where the frame rate stands.
	 */
	void setPassesNamed(boolean named, boolean longFits) {
		passesNamed = named;
		longChip = longFits;
	}

	/** The chip gave way to the name, so the frame rate leads the line. */
	void setChipAway(boolean away) {
		chipAway = away;
	}

	/** The pass shown, where its chip has no room for its name. */
	void setShownBare(@Nullable String pass) {
		shownBare = pass;
	}

	/** Whether the frame rate leads the line. */
	boolean rateLeads() {
		return rateFirst || chipAway || passesNamed && longChip;
	}

	/** Say paused where the frame rate stands; null while it runs. */
	void setPaused(@Nullable CharSequence paused) {
		this.paused = paused;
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
		if (shownBare != null) {
			// The pass's name as it fits, down to "blu….frag"; without
			// even that the rate stands alone, the chip saying the rest.
			String lead = (rate != null ? rate + " \u00b7 " : "") +
					SHOWN_SIGN + " ";
			return room.fits(lead + NameCut.least(shownBare))
					? lead + NameCut.cut(shownBare,
							text -> room.fits(lead + text))
					: rate;
		}
		if (own != null && !shorter.isEmpty()) {
			return longest(rateLeads() && rate != null
					? rate + " \u00b7 "
					: "", room);
		}
		if (own != null && (rateFirst || chipAway || passesNamed)) {
			// "Shaders / Bloom" is "Bloom"; "▶ file" stays whole.
			int slash = own.toString().lastIndexOf(" / ");
			CharSequence tail = slash < 0 || own.charAt(0) == '\u25b6'
					? own
					: own.subSequence(slash + 3, own.length());
			return rateLeads() && rate != null ? rate + " \u00b7 " + tail : tail;
		}
		return own != null ? own : rate;
	}

	// The longest that fits behind lead; the last one stands whether it
	// fits or not, as it is all that is left.
	@NonNull
	private CharSequence longest(@NonNull String lead, @NonNull Room room) {
		List<CharSequence> lines = new ArrayList<>(shorter);
		lines.add(0, own);
		CharSequence last = lines.remove(lines.size() - 1);
		for (CharSequence line : lines) {
			if (room.fits(lead + line)) {
				return lead + line;
			}
		}
		return lead + last;
	}

	@Nullable
	CharSequence besideQuality() {
		return own != null && !rateLeads() && !passesNamed ? rate() : null;
	}

	// No rate without a picture that runs.
	@Nullable
	CharSequence rate() {
		return frameRate != null && paused != null ? paused : frameRate;
	}
}
