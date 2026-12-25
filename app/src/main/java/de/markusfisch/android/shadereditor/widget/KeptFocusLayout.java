package de.markusfisch.android.shadereditor.widget;

import android.graphics.Rect;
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
	/** The first row in sight, of the list's own, and where it begins. */
	static final String FIRST = "first";
	static final String TOP = "top";
	static final String FIRST_ID = "first_id";
	private static final String HEADS = "heads";
	private static final String PLACE = "place";
	private static final String FOCUSED = "focused";
	private static final String FOCUSED_AT = "focused_at";
	static final String LAST = "last";

	private final RecyclerView list;
	// Rows that stand before the list's own, and as many after them.
	private final int heads;
	// Where the row was that went with the focus, until the rows stand.
	private int gone = RecyclerView.NO_POSITION;
	// The row that had the focus in the place put back, until the list has
	// it: a place can come late, when the keys are elsewhere.
	private long wanted = RecyclerView.NO_ID;
	// Whether a place was put back that is not laid out yet.
	private boolean restoring;
	// The last row that was in sight in that place, of the list's own.
	private int last = RecyclerView.NO_POSITION;
	private boolean stays;

	public KeptFocusLayout(@NonNull RecyclerView list) {
		this(list, 0);
	}

	KeptFocusLayout(@NonNull RecyclerView list, int heads) {
		super(list.getContext(), 1);
		this.list = list;
		this.heads = heads;
	}

	/** How many rows stand before the list's own, and after them. */
	public int heads() {
		return heads;
	}

	/** Whether it stays where it is by itself as rows come and go. */
	public boolean keepsPlace() {
		return false;
	}

	/**
	 * Run shows, which opens a menu at a row. Android scrolls the row for
	 * it and never back; the menu finds its room without that.
	 */
	public void stay(@NonNull Runnable shows) {
		stays = true;
		shows.run();
		stays = false;
	}

	@Override
	public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent,
			@NonNull View child, @NonNull Rect rect, boolean immediate,
			boolean focusedChildVisible) {
		return !stays && super.requestChildRectangleOnScreen(parent, child,
				rect, immediate, focusedChildVisible);
	}

	/** The list takes the focus, whatever rows it has until its layout. */
	public void hold() {
		list.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
		list.requestFocus();
		list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
	}

	/** The keys come to the first row in sight, once the rows are there. */
	public void enter() {
		hold();
		gone = heads;
		requestLayout();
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
		View first = getChildAt(0);
		state.putInt(HEADS, heads);
		state.putInt(FIRST, first != null ? getPosition(first) - heads : 0);
		state.putLong(FIRST_ID, first != null
				? list.getChildItemId(first)
				: RecyclerView.NO_ID);
		state.putInt(TOP, first != null
				? getDecoratedTop(first) - getPaddingTop()
				: 0);
		state.putInt(LAST, restoring ? last : Math.min(
				findLastVisibleItemPosition() - heads, rows() - 1));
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
		if (heads > 0 || saved.getInt(HEADS) != heads) {
			// From where other rows stand before them, as after a turn.
			putBack(saved);
			return;
		}
		super.onRestoreInstanceState(BundleCompat.getParcelable(saved, PLACE,
				Parcelable.class));
	}

	void putBack(@NonNull Bundle place) {
		int first = firstOf(place);
		scrollToPositionWithOffset(Math.max(0, first),
				first < 0 ? 0 : place.getInt(TOP));
	}

	/**
	 * Return where the row of place is among the list's own, which can be
	 * others than where that was left: by its id, else -1 for none.
	 */
	int firstOf(@NonNull Bundle place) {
		int at = positionOf(place.getLong(FIRST_ID, RecyclerView.NO_ID));
		return at != RecyclerView.NO_POSITION ? at - heads
				: place.getInt(HEADS) == heads ? place.getInt(FIRST)
				: -1;
	}

	@Override
	public void onLayoutChildren(RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		View row = getFocusedChild();
		int at = row != null ? getPosition(row) : RecyclerView.NO_POSITION;
		// Else a place beyond the rows is the top.
		if (restoring && rows() > 0 && last >= rows()) {
			scrollToPosition(heads + rows() - 1);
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
		if (next != null && getPosition(next) >= heads) {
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
			next = row.hasFocusable() && getPosition(row) >= heads &&
					(there || isViewPartiallyVisible(row, true, true))
					? row
					: next;
		}
		return next;
	}

	// The list's own.
	int rows() {
		return getItemCount() - 2 * heads;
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
