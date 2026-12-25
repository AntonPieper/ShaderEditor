package de.markusfisch.android.shadereditor.widget;

import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A grid that never loses the focus of keys while its rows change. With
 * stable ids a row that is still there keeps it by itself, and a list that
 * has the focus gives it to its first row. But the row that goes gives it
 * to the window: here the list takes it before, for the nearest row. The
 * place that is saved holds the row with the focus too. Whatever row gets
 * the focus here is wholly in sight. A place put back among fewer rows than
 * it was saved among is the end of the list.
 */
public class KeptFocusLayout extends GridLayoutManager {
	private static final String PLACE = "place";
	private static final String FOCUSED = "focused";
	private static final String FOCUSED_AT = "focused_at";
	private static final String LAST = "last";

	private final RecyclerView list;
	// Where the row was that went with the focus, until the rows stand.
	private int gone = RecyclerView.NO_POSITION;
	// The row that had the focus in the place put back, until the list has
	// it: a place can come late, when the keys are elsewhere.
	private long wanted = RecyclerView.NO_ID;
	// Whether a place was put back that is not laid out yet.
	private boolean restoring;
	// The last row that was in sight in that place.
	private int last = RecyclerView.NO_POSITION;

	public KeptFocusLayout(@NonNull RecyclerView list) {
		super(list.getContext(), 1);
		this.list = list;
	}

	/** The list takes the focus, whatever rows it has until its layout. */
	public void hold() {
		list.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
		list.requestFocus();
		list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
	}

	/**
	 * Row, which had the focus before the rows changed, stays where it is
	 * on the screen, wherever it stands among them now. A place put back
	 * goes before it.
	 */
	public void follow(@NonNull View row) {
		if (!list.hasPendingAdapterUpdates()) {
			// Nothing was told: it stands where it did.
			return;
		}
		int at = positionOf(list.getChildItemId(row));
		if (at != RecyclerView.NO_POSITION && !restoring) {
			scrollToPositionWithOffset(at,
					getDecoratedTop(row) - getPaddingTop());
		}
	}

	/**
	 * The row with id comes into sight, and keys that are in the list
	 * stand on it.
	 */
	public void goTo(long id) {
		wanted = id;
		gone = RecyclerView.NO_POSITION;
		restoring = true;
		requestLayout();
	}

	@NonNull
	@Override
	public Parcelable onSaveInstanceState() {
		View row = getFocusedChild();
		Bundle state = new Bundle();
		state.putParcelable(PLACE, super.onSaveInstanceState());
		boolean has = wanted == RecyclerView.NO_ID && row != null;
		state.putLong(FOCUSED, has ? list.getChildItemId(row) : wanted);
		state.putInt(FOCUSED_AT, has ? getPosition(row) : gone);
		state.putInt(LAST, restoring ? last : findLastVisibleItemPosition());
		return state;
	}

	@Override
	public void onRestoreInstanceState(Parcelable state) {
		if (!(state instanceof Bundle saved)) {
			// Kept by the system from the app before an update.
			return;
		}
		saved.setClassLoader(RecyclerView.class.getClassLoader());
		wanted = saved.getLong(FOCUSED);
		gone = saved.getInt(FOCUSED_AT);
		last = saved.getInt(LAST, RecyclerView.NO_POSITION);
		restoring = true;
		super.onRestoreInstanceState(BundleCompat.getParcelable(saved, PLACE,
				Parcelable.class));
	}

	@Override
	public void onLayoutChildren(RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		View row = getFocusedChild();
		int at = row != null ? getPosition(row) : RecyclerView.NO_POSITION;
		// Else a place beyond the rows is the top.
		if (restoring && getItemCount() > 0 && last >= getItemCount()) {
			scrollToPosition(getItemCount() - 1);
		}
		super.onLayoutChildren(recycler, state);
		// Not laid out again, or without what had the focus in it.
		if (row != null && (row.getParent() == null || !row.hasFocus())) {
			// A place put back knows where its row was.
			gone = gone == RecyclerView.NO_POSITION ? at : gone;
			hold();
		}
		int back = restoring
				? positionOf(wanted)
				: RecyclerView.NO_POSITION;
		if (back != RecyclerView.NO_POSITION &&
				findViewByPosition(back) == null) {
			// The window is shorter than where the place was saved.
			scrollToPosition(back);
			super.onLayoutChildren(recycler, state);
		}
		View next = restoring || gone != RecyclerView.NO_POSITION
				? next()
				: null;
		if (next != null) {
			// Within a layout the list scrolls to no row that gets the focus.
			int above = getDecoratedTop(next) - getPaddingTop();
			int below = getDecoratedBottom(next) -
					(getHeight() - getPaddingBottom());
			super.scrollVerticallyBy(above < 0
					? above
					: Math.max(0, Math.min(above, below)), recycler, state);
		}
	}

	// A wheel scrolls a row out without a layout.
	@Override
	public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		View row = getFocusedChild();
		int by = super.scrollVerticallyBy(dy, recycler, state);
		if (row != null && row.getParent() == null) {
			hold();
		}
		return by;
	}

	// Who goes on from row to row is no longer on their way to that place.
	@Override
	public View onInterceptFocusSearch(@NonNull View focused,
			int direction) {
		wanted = RecyclerView.NO_ID;
		gone = RecyclerView.NO_POSITION;
		return super.onInterceptFocusSearch(focused, direction);
	}

	@Override
	public void onLayoutCompleted(RecyclerView.State state) {
		super.onLayoutCompleted(state);
		View next = next();
		restoring = false;
		last = RecyclerView.NO_POSITION;
		if (next != null && list.hasFocus()) {
			next.requestFocus();
		}
		if (wanted == RecyclerView.NO_ID || list.hasFocus() ||
				list.isInTouchMode()) {
			wanted = RecyclerView.NO_ID;
			gone = RecyclerView.NO_POSITION;
		}
	}

	// The row that is to get the focus: the one of the place put back, else
	// the nearest to the one that went. Where that place was scrolled away
	// from, it is one wholly in sight: the list stays where it is.
	@Nullable
	private View next() {
		int back = positionOf(wanted);
		View next = back != RecyclerView.NO_POSITION
				? findViewByPosition(back)
				: null;
		if (next != null || gone == RecyclerView.NO_POSITION) {
			return next;
		}
		boolean there = findViewByPosition(gone) != null;
		for (int i = 0; i < getChildCount() &&
				(next == null || getPosition(next) < gone); ++i) {
			View row = getChildAt(i);
			next = row.hasFocusable() &&
					(there || isViewPartiallyVisible(row, true, true))
					? row
					: next;
		}
		return next;
	}

	private int positionOf(long id) {
		RecyclerView.Adapter<?> rows = list.getAdapter();
		for (int i = 0; id != RecyclerView.NO_ID && rows != null &&
				i < rows.getItemCount(); ++i) {
			if (rows.getItemId(i) == id) {
				return i;
			}
		}
		return RecyclerView.NO_POSITION;
	}
}
