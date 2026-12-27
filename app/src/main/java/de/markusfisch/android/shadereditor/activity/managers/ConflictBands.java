package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.util.Supplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.widget.CodeView;

/**
 * The conflicts of the text shown: the lines of each side on its colour,
 * and Git's marks as bands that say whose they are. The bands stay where
 * they are while the code scrolls sideways.
 */
final class ConflictBands implements CodeView.Bands {
	/** The changed words of a line of a side, or null. */
	interface Changed {
		@Nullable
		int[] words(int line);
	}

	private final Context context;
	// None while the view shows another text.
	private final Supplier<Conflicts> conflicts;
	private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final Paint fill = new Paint();
	private final Typeface bold = Typeface.create("sans-serif-medium",
			Typeface.NORMAL);
	private final Changed changed;
	private final float underline;
	private FileMerge.Side yours;
	private FileMerge.Side theirs;
	private Drawable yoursIcon;
	private Drawable theirsIcon;

	ConflictBands(Context context, Supplier<Conflicts> conflicts,
			Changed changed) {
		this.context = context;
		this.conflicts = conflicts;
		this.changed = changed;
		underline = 2 * context.getResources().getDisplayMetrics().density;
	}

	private Drawable icon(int id, int color) {
		Drawable icon = ContextCompat.getDrawable(context, id).mutate();
		icon.setTint(context.getColor(color));
		return icon;
	}

	/** Whose lines they are; before it is drawn first. */
	void sides(FileMerge.Side yours, FileMerge.Side theirs) {
		this.yours = yours;
		this.theirs = theirs;
		yoursIcon = icon(yours.icon(), R.color.merge_on_yours_band);
		theirsIcon = icon(theirs.icon(), R.color.merge_on_theirs_band);
	}

	@Override
	public boolean covers(int line) {
		return switch (conflicts.get().role(line)) {
			case OURS_MARK, BASE_MARK, THEIRS_MARK, END_MARK -> true;
			default -> false;
		};
	}

	@Override
	public int next(int line) {
		Conflicts now = conflicts.get();
		int next = now.next(line);
		return next == now.count() ? -1
				: Math.max(line, now.get(next).start());
	}

	@Override
	public void draw(@NonNull Canvas canvas, int line, boolean band,
			float left, float top, float right, float height) {
		Conflicts.Role role = conflicts.get().role(line);
		int ground = switch (role) {
			case OURS_MARK -> R.color.merge_yours_band;
			case OURS -> R.color.merge_yours_lines;
			case THEIRS_MARK -> R.color.merge_theirs_band;
			case THEIRS -> R.color.merge_theirs_lines;
			case BASE_MARK -> R.color.se_surface_3;
			case BASE, END_MARK -> R.color.se_level_bar;
			case NONE -> 0;
		};
		if (ground == 0) {
			return;
		}
		fill.setColor(context.getColor(ground));
		canvas.drawRect(left, top, right, top + height, fill);
		if (role == Conflicts.Role.END_MARK) {
			fill.setColor(context.getColor(R.color.merge_theirs_end));
			canvas.drawRect(left, top, right, top + height / 12, fill);
		}
		if (!band) {
			return;
		}
		switch (role) {
			case OURS_MARK -> name(canvas, yours.name(), yours.more(),
					yoursIcon, R.color.merge_on_yours_band, left, top, right,
					height);
			case THEIRS_MARK -> name(canvas, theirs.name(), theirs.more(),
					theirsIcon, R.color.merge_on_theirs_band, left, top,
					right, height);
			case BASE_MARK -> name(canvas, context.getString(
					R.string.merge_band_before), "", null,
					R.color.se_on_surface, left, top, right, height);
			default -> name(canvas, "", context.getString(
					R.string.merge_end_of_conflict), null,
					R.color.se_on_surface, left, top, right, height);
		}
	}

	@Nullable
	@Override
	public int[] words(int line) {
		return changed.words(line);
	}

	@Override
	public void drawWord(@NonNull Canvas canvas, int line, float left,
			float right, float height) {
		fill.setColor(context.getColor(R.color.merge_word));
		canvas.drawRect(left, 0, right, height, fill);
		fill.setColor(context.getColor(
				conflicts.get().role(line) == Conflicts.Role.OURS
						? R.color.merge_yours_word
						: R.color.merge_theirs_end));
		canvas.drawRect(left, height - underline, right, height, fill);
	}

	// who in bold, and more behind it.
	private void name(Canvas canvas, String who, String more,
			@Nullable Drawable icon, int color, float left, float top,
			float right, float height) {
		float gap = height / 4;
		float x = left + gap;
		if (icon != null) {
			int size = Math.round(height * .75f);
			int y = Math.round(top + (height - size) / 2);
			icon.setBounds(Math.round(x), y, Math.round(x) + size, y + size);
			icon.draw(canvas);
			x += size + gap;
		}
		// As tall as the lines of code are, whatever their size.
		text.setTextSize(height * .68f);
		text.setColor(context.getColor(color));
		float baseline = top + (height - text.descent() - text.ascent()) / 2;
		text.setTypeface(bold);
		x += write(canvas, who, x, baseline, right);
		text.setTypeface(Typeface.DEFAULT);
		write(canvas, more, who.isEmpty() ? x : x + gap, baseline, right);
	}

	private float write(Canvas canvas, String words, float x, float y,
			float right) {
		CharSequence fits = TextUtils.ellipsize(words, text,
				Math.max(0, right - x), TextUtils.TruncateAt.END);
		canvas.drawText(fits, 0, fits.length(), x, y, text);
		return text.measureText(fits, 0, fits.length());
	}

	@Nullable
	@Override
	public String describe(int line) {
		Conflicts now = conflicts.get();
		String part = switch (now.role(line)) {
			case NONE -> null;
			case OURS_MARK, OURS -> yours.name();
			case THEIRS_MARK, THEIRS -> theirs.name();
			case BASE_MARK, BASE -> context.getString(
					R.string.merge_band_before);
			case END_MARK -> context.getString(R.string.merge_end_of_conflict);
		};
		return part == null ? null : context.getString(
				R.string.merge_conflict_of, now.at(line) + 1, now.count()) +
				", " + part;
	}
}
