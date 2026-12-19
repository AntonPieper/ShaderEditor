package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Level;

/**
 * The path to the level shown, one part per level, on one row that
 * scrolls sideways and starts at its end. A tap on a part goes to its
 * level; the last part is the level shown, a heading and no button.
 * A long name is cut in its middle ({@link FileNameView}): the level
 * shown leaves a quarter of the row to the way up, a level above it
 * takes half of it.
 */
public class Breadcrumbs extends HorizontalScrollView {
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

	private final LinearLayout row;
	private List<Crumb> shown = List.of();
	private boolean toEnd;

	public Breadcrumbs(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		row = new LinearLayout(context);
		row.setGravity(Gravity.CENTER_VERTICAL);
		addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT,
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
		for (int i = 0; i < count; ++i) {
			Crumb crumb = crumbs.get(i);
			boolean last = i == count - 1;
			if (i > 0) {
				inflater.inflate(R.layout.navigation_crumb_separator, row);
			}
			FileNameView part = (FileNameView) inflater.inflate(last
					? R.layout.navigation_crumb_shown
					: R.layout.navigation_crumb, row, false);
			part.setName(crumb.name());
			part.setWholeOnLongPress(true);
			part.setContentDescription(getContext().getString(
					R.string.nav_path_part, crumb.name(), i + 1, count));
			if (last) {
				ViewCompat.setAccessibilityHeading(part, true);
			} else {
				part.setOnClickListener(v -> listener.onGo(crumb.level()));
				ViewCompat.setAccessibilityDelegate(part, BUTTON);
			}
			row.addView(part);
		}
		toEnd = true;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
			int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() -
					getPaddingRight();
			int last = row.getChildCount() - 1;
			for (int i = 0; i <= last; ++i) {
				if (row.getChildAt(i) instanceof FileNameView part) {
					int most = i < last ? room / 2
							: last > 0 ? room * 3 / 4 : room;
					if (part.getMaxWidth() != most) {
						part.setMaxWidth(most);
					}
				}
			}
		}
		super.onMeasure(widthSpec, heightSpec);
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
			// The end is on the left where text runs from the right;
			// scrollTo keeps within the row.
			scrollTo(getLayoutDirection() == LAYOUT_DIRECTION_RTL
					? 0
					: row.getWidth(), 0);
		}
	}
}
