package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.Nullable;

/**
 * What the toolbar's second line shows: a notice until its time is up,
 * otherwise the line of what is open, otherwise the frame rate. When
 * what is open has a line of its own, the frame rate stands beside the
 * quality instead. While the chip names the passes the frame rate leads
 * the line; the folder is cut to the last one while the chip names the
 * passes or a pass is shown, and is alone when the chip is short for
 * lack of room.
 */
final class SecondLine {
	@Nullable
	private CharSequence own;
	@Nullable
	private CharSequence frameRate;
	@Nullable
	private CharSequence notice;
	private long noticeUntil;
	private boolean rateFirst;
	private boolean passesNamed;
	private boolean longChip = true;
	@Nullable
	private CharSequence paused;

	void setOwn(@Nullable CharSequence own) {
		this.own = own;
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

	/** Whether the frame rate leads the line. */
	boolean rateLeads() {
		return rateFirst || passesNamed && longChip;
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
	CharSequence shown(long now) {
		if (now < noticeUntil) {
			return notice;
		}
		CharSequence rate = rate();
		if (own != null && (rateFirst || passesNamed)) {
			// "Shaders / Bloom" is "Bloom"; "▶ file" stays whole.
			int slash = own.toString().lastIndexOf(" / ");
			CharSequence tail = slash < 0 || own.charAt(0) == '\u25b6'
					? own
					: own.subSequence(slash + 3, own.length());
			return rateLeads() && rate != null ? rate + " \u00b7 " + tail : tail;
		}
		return own != null ? own : rate;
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
