package de.markusfisch.android.shadereditor.widget;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A grid that never loses the focus of keys while its rows change. With
 * stable ids a row that is still there keeps it by itself, and a list that
 * has the focus gives it to its first row. But the row that goes gives it
 * to the window: here the list takes it before, for the nearest row.
 */
public class KeptFocusLayout extends GridLayoutManager {
	private final RecyclerView list;
	// Where the row was that went with the focus, until the rows stand.
	private int gone = RecyclerView.NO_POSITION;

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

	@Override
	public void onLayoutChildren(RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		View row = getFocusedChild();
		int at = row != null ? getPosition(row) : RecyclerView.NO_POSITION;
		super.onLayoutChildren(recycler, state);
		// Not laid out again, or without what had the focus in it.
		if (row != null && (row.getParent() == null || !row.hasFocus())) {
			gone = at;
			hold();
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

	@Override
	public void onLayoutCompleted(RecyclerView.State state) {
		super.onLayoutCompleted(state);
		if (gone == RecyclerView.NO_POSITION) {
			return;
		}
		View next = null;
		for (int i = 0; i < getChildCount() &&
				(next == null || getPosition(next) < gone); ++i) {
			View row = getChildAt(i);
			next = row.hasFocusable() ? row : next;
		}
		gone = RecyclerView.NO_POSITION;
		if (next != null) {
			next.requestFocus();
		}
	}
}
