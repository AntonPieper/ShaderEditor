package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Resources;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.color.MaterialColors;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.PathText;

/**
 * The path to the level shown, whole, from the top: one part per level,
 * in a {@link FlowLayout}, as many lines as it needs. A line breaks
 * after a separator, a name longer than a line breaks inside itself;
 * nothing is cut. Up to half of the height there is it grows, only
 * beyond that it scrolls, with its end in sight. A tap on a part goes to
 * its level; the last part is the level shown, a heading and no button.
 * Over a page it is {@link #setOneLine one line} instead, where a parent
 * that the edge would cut is shortened in its middle.
 */
public class Breadcrumbs extends ScrollView {
	/** Goes to the level of a part. */
	public interface Listener {
		void onGo(@NonNull Level level);
	}

	// Says a view of another kind is a button, as a button is said.
	static final AccessibilityDelegateCompat BUTTON =
			new AccessibilityDelegateCompat() {
				@Override
				public void onInitializeAccessibilityNodeInfo(
						@NonNull View host,
						@NonNull AccessibilityNodeInfoCompat info) {
					super.onInitializeAccessibilityNodeInfo(host, info);
					info.setClassName(Button.class.getName());
				}
			};

	private final FlowLayout row;
	private List<Crumb> shown = List.of();
	private boolean toEnd;
	// Scrolls the one line, null where there can be more.
	@Nullable
	private HorizontalScrollView line;

	public Breadcrumbs(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setVerticalScrollBarEnabled(false);
		setOverScrollMode(OVER_SCROLL_NEVER);
		row = new FlowLayout(context, null);
		// The first and the last line reach into the header's padding up
		// to a tap target; the lines between stand one line apart.
		Resources resources = getResources();
		row.setEdge((resources.getDimensionPixelSize(R.dimen.se_tap_target) -
				resources.getDimensionPixelSize(R.dimen.navigation_path_line)) /
				2);
		addView(row, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
	}

	/** The path is one line from now on, scrolled sideways to its end. */
	void setOneLine() {
		line = new HorizontalScrollView(getContext());
		line.setHorizontalScrollBarEnabled(false);
		line.setOverScrollMode(OVER_SCROLL_NEVER);
		// There is more where it fades.
		line.setHorizontalFadingEdgeEnabled(true);
		line.setFadingEdgeLength(getResources().getDimensionPixelSize(
				R.dimen.navigation_path_fade));
		// Keys go from part to part.
		line.setFocusable(false);
		setFocusable(false);
		removeView(row);
		line.addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT));
		addView(line, new LayoutParams(LayoutParams.MATCH_PARENT,
				LayoutParams.WRAP_CONTENT));
	}

	/** Shows crumbs, scrolled to the end when they changed. */
	public void show(@NonNull List<Crumb> crumbs,
			@NonNull Listener listener) {
		if (crumbs.equals(shown)) {
			return;
		}
		shown = crumbs;
		row.removeAllViews();
		LayoutInflater inflater = LayoutInflater.from(getContext());
		int count = crumbs.size();
		int dim = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOnSurfaceVariant);
		for (int i = 0; i < count; ++i) {
			Crumb crumb = crumbs.get(i);
			boolean last = i == count - 1;
			TextView part = (TextView) inflater.inflate(last
					? R.layout.navigation_crumb_shown
					: R.layout.navigation_crumb, row, false);
			if (last) {
				part.setText(PathText.part(crumb.name(), false));
			} else {
				SpannableString text = new SpannableString(
						PathText.part(crumb.name(), true));
				text.setSpan(new ForegroundColorSpan(dim),
						PathText.separatorAt(crumb.name().length()),
						text.length() - 1,
						Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				part.setText(text);
			}
			part.setContentDescription(getContext().getString(
					R.string.nav_path_part, crumb.name(), i + 1, count));
			if (last) {
				ViewCompat.setAccessibilityHeading(part, true);
			} else {
				part.setOnClickListener(v -> listener.onGo(crumb.level()));
				ViewCompat.setAccessibilityDelegate(part, BUTTON);
			}
			if (line != null) {
				part.setSingleLine(true);
				part.setEllipsize(TextUtils.TruncateAt.MIDDLE);
			}
			row.addView(part);
		}
		toEnd = true;
	}

	/**
	 * How wide the path has to be for the level shown to be seen whole, and
	 * of a path of two the one above it too, where a line of width whole
	 * keeps at least half of that one.
	 */
	int needed(int whole) {
		int count = row.getChildCount();
		int last = count > 0 ? wholeWidth(count - 1) : 0;
		int parent = count == 2 ? wholeWidth(0) : 0;
		return last + parent / 2 <= whole ? last + parent : last;
	}

	private int wholeWidth(int i) {
		TextView part = (TextView) row.getChildAt(i);
		return (int) Math.ceil(Layout.getDesiredWidth(part.getText(),
				part.getPaint())) + part.getCompoundPaddingLeft() +
				part.getCompoundPaddingRight();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
			Resources resources = getResources();
			heightSpec = MeasureSpec.makeMeasureSpec(
					Math.min(MeasureSpec.getSize(heightSpec),
							PathLayout.maxHeight(MeasureSpec.getSize(heightSpec),
									resources.getDimensionPixelSize(
											R.dimen.navigation_path_reserve),
									resources.getDimensionPixelSize(
											R.dimen.navigation_path_line))),
					MeasureSpec.AT_MOST);
		}
		if (line != null) {
			for (int i = 0; i < row.getChildCount(); ++i) {
				TextView part = (TextView) row.getChildAt(i);
				if (part.getMaxWidth() != Integer.MAX_VALUE) {
					part.setMaxWidth(Integer.MAX_VALUE);
				}
			}
		}
		super.onMeasure(widthSpec, heightSpec);
		if (line != null && shortenCut()) {
			super.onMeasure(widthSpec, heightSpec);
		}
	}

	// Where the one line, at its end, would cut the parent of the level
	// shown in two, that is shortened in its middle instead, so that it
	// starts at the edge. Those further up scroll and fade as they are.
	private boolean shortenCut() {
		int over = row.getMeasuredWidth() - getMeasuredWidth();
		int parent = row.getChildCount() - 2;
		if (over <= 0 || parent < 0) {
			return false;
		}
		int start = 0;
		for (int i = 0; i < parent; ++i) {
			start += row.getChildAt(i).getMeasuredWidth();
		}
		TextView part = (TextView) row.getChildAt(parent);
		int end = start + part.getMeasuredWidth();
		if (start >= over || end <= over) {
			return false;
		}
		part.setMaxWidth(end - over);
		return true;
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		toEnd = true;
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		if (toEnd) {
			toEnd = false;
			if (line != null) {
				lineToEnd();
			} else {
				scrollTo(0, Math.max(0, row.getHeight() - getHeight()));
			}
		}
	}

	// A name wider than the line is read from its beginning.
	private void lineToEnd() {
		View last = row.getChildAt(row.getChildCount() - 1);
		if (last != null) {
			line.scrollTo(Math.min(last.getLeft(),
					Math.max(0, row.getWidth() - line.getWidth())), 0);
		}
	}
}
