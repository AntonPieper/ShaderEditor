package de.markusfisch.android.shadereditor.activity.managers;

import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * The line under the name, one thing at a time: a message, that what is
 * typed cannot be saved, what keeps the shader from running, the rate, and only without
 * any of these what is said of the file itself. While another shader is
 * fetched, that is said before all but a message.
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
	private CharSequence notice;
	private long noticeUntil;
	@Nullable
	private CharSequence loading;
	private boolean unseen;
	private boolean stuck;
	private boolean fails;
	private boolean paused;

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

	void setRate(@Nullable String rate) {
		this.rate = rate;
		show();
	}

	/** The picture is hidden and rests, so no rate is claimed. */
	void setUnseen(boolean unseen) {
		this.unseen = unseen;
		show();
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

	void say(@NonNull CharSequence text, long millis) {
		notice = text;
		noticeUntil = SystemClock.uptimeMillis() + millis;
		view.removeCallbacks(show);
		view.postDelayed(show, millis);
		show();
	}

	/** Take what says that another shader is on its way, null for none. */
	void setLoading(@Nullable CharSequence text) {
		if (!TextUtils.equals(text, loading)) {
			loading = text;
			show();
		}
	}

	private void show() {
		boolean says = SystemClock.uptimeMillis() < noticeUntil;
		CharSequence line = says ? notice
				: loading != null ? loading
				: stuck ? view.getContext().getText(R.string.unsaved_changes)
				: fails ? view.getContext().getText(R.string.bar_fails)
				: paused ? view.getContext().getText(R.string.passes_paused)
				: rate != null && !unseen ? rate : own;
		sheet.setLine(line, (fails || stuck) && !says && loading == null
				? ContextCompat.getColor(view.getContext(), R.color.se_warning)
				: MaterialColors.getColor(view, com.google.android.material
						.R.attr.colorOnSurfaceVariant));
	}
}
