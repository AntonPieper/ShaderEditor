package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

import de.markusfisch.android.shadereditor.navigation.NameCut;
import de.markusfisch.android.shadereditor.navigation.PathText;

/**
 * A part of the path. Where it is the first or the last line, the
 * {@link FlowLayout} makes it taller into the room of the header's
 * padding, so that this room belongs to its tap target; its text stays
 * where it is, as the extra height is padding. Where a maximum width is
 * set, it cuts the name itself: Android 6's ellipsis lost the slash.
 */
public class PathPart extends AppCompatTextView implements FlowLayout.Edged {
	private int above;
	private int below;
	private String name = "";
	private boolean more;
	private int dim;

	public PathPart(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Show name, with a slash in dim behind it when more follows. */
	void setName(@NonNull String name, boolean more, int dim) {
		this.name = name;
		this.more = more;
		this.dim = dim;
		setText(text(name));
	}

	/** How wide the part is with its whole name. */
	int wholeWidth() {
		return widthOf(text(name));
	}

	/** How wide it is with as little of the name as can be shown. */
	int leastWidth() {
		return widthOf(text(NameCut.cut(name, shown -> false)));
	}

	@NonNull
	private CharSequence text(@NonNull String shown) {
		SpannableString text = new SpannableString(
				PathText.part(shown, more));
		if (more) {
			text.setSpan(new ForegroundColorSpan(dim),
					PathText.separatorAt(shown.length()), text.length() - 1,
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		return text;
	}

	private int widthOf(@NonNull CharSequence text) {
		return (int) Math.ceil(Layout.getDesiredWidth(text, getPaint())) +
				getCompoundPaddingLeft() + getCompoundPaddingRight();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int max = getMaxWidth();
		CharSequence shown = text(max == Integer.MAX_VALUE ? name
				: NameCut.cut(name, cut -> widthOf(text(cut)) <= max));
		if (!TextUtils.equals(shown, getText())) {
			setText(shown);
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	@Override
	public void setEdges(int above, int below) {
		this.above = above;
		this.below = below;
		// A part as tall as before is not drawn anew by itself, and its text
		// would stand where the edges were.
		invalidate();
	}

	@Override
	public int getCompoundPaddingTop() {
		return super.getCompoundPaddingTop() + above;
	}

	@Override
	public int getCompoundPaddingBottom() {
		return super.getCompoundPaddingBottom() + below;
	}
}
