package de.markusfisch.android.shadereditor.activity.managers;

import android.os.SystemClock;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * The line under the name, one thing at a time: a message, that what is
 * typed cannot be saved, that the newest build is still being made, what
 * keeps the shader from running, the rate, and only without any of these
 * what is said of the file itself. While another file runs than the one in
 * the editor, that is named instead, with what is tried with it, or else the
 * rate where both fit.
 */
final class BarLine {
	private final ShaderSheet sheet;
	private final View view;
	private final Runnable show = this::show;
	@Nullable
	private CharSequence own;
	@Nullable
	private String rate;
	@Nullable
	private String tried;
	@Nullable
	private String runsElsewhere;
	@Nullable
	private CharSequence notice;
	private long noticeUntil;
	private boolean unseen;
	private boolean stuck;
	// Whether the bar names a shader tapped, not the one this is said of.
	private boolean tapped;
	private boolean fails;
	private boolean paused;
	private boolean building;

	/** view tells the time and the colours. */
	BarLine(@NonNull ShaderSheet sheet, @NonNull View view) {
		this.sheet = sheet;
		this.view = view;
	}

	/** Take what is said of the file, and whether it cannot be saved. */
	void setOwn(@Nullable CharSequence own, boolean stuck) {
		this.own = own;
		this.stuck = stuck;
	}

	/** Take the file that runs while another is in the editor, or null. */
	void setRunsElsewhere(@Nullable String file) {
		runsElsewhere = file;
	}

	/** What is said of the file is not said beside another's name. */
	void setTapped(boolean tapped) {
		this.tapped = tapped;
	}

	void setRate(@Nullable String rate) {
		this.rate = rate;
		show();
	}

	/** Take the words for what is tried with it, null for nothing. */
	void setTried(@Nullable String tried) {
		this.tried = tried;
		show();
	}

	/** The picture is hidden and rests, so no rate is claimed. */
	void setUnseen(boolean unseen) {
		this.unseen = unseen;
		show();
	}

	boolean isUnseen() {
		return unseen;
	}

	/** Whether a picture runs. */
	boolean hasRate() {
		return rate != null;
	}

	void setState(boolean fails, boolean paused) {
		this.fails = fails;
		this.paused = paused;
		show();
	}

	void setBuilding(boolean building) {
		this.building = building;
		show();
	}

	void say(@NonNull CharSequence text, long millis) {
		notice = text;
		noticeUntil = SystemClock.uptimeMillis() + millis;
		view.removeCallbacks(show);
		view.postDelayed(show, millis);
		show();
	}

	private void show() {
		boolean says = SystemClock.uptimeMillis() < noticeUntil;
		// Of a picture nobody sees, nothing is claimed.
		boolean builds = building && !unseen && !says && !stuck;
		CharSequence line = says ? notice
				: stuck ? view.getContext().getText(R.string.unsaved_changes)
				: builds ? view.getContext().getText(R.string.tuning_building)
				: fails ? view.getContext().getText(R.string.bar_fails)
				: paused ? view.getContext().getText(R.string.passes_paused)
				: rate != null && !unseen &&
						(runsElsewhere == null || tapped) ? rate : own;
		boolean named = runsElsewhere != null && !tapped && line == own;
		String after = named && !unseen ? rate : null;
		boolean ofFile = !says && !builds && (stuck || line == own);
		boolean ofPicture = line != null && !says && !stuck && !builds &&
				!fails && !unseen && (paused || named || line == rate);
		sheet.setLine(line, tapped && ofFile ? null : line,
				named ? view.getContext().getString(R.string.a11y_bar_running,
						runsElsewhere) : null, after, ofPicture ? tried : null,
				(fails || stuck) && !says && !builds
				? ContextCompat.getColor(view.getContext(), R.color.se_warning)
				: MaterialColors.getColor(view, com.google.android.material
						.R.attr.colorOnSurfaceVariant),
				line == rate || after != null || builds);
	}
}
