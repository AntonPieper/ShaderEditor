package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;

import de.markusfisch.android.shadereditor.view.Motion;

/**
 * The rows of one list of the {@link SheetPage}: the open shader, the list's
 * own, and an empty one that lets a short list be scrolled to its beginning.
 * It stands at the shader or in the list, never between: from within the
 * list a pull or a throw ends where the list begins, and only the next one
 * goes on to the shader.
 */
public final class PageRows extends KeptFocusLayout {
	// So much of the way between the shader and the list goes on.
	private static final float GOES_ON = .15f;
	private static final String PER_LINE = "per_line";

	final RecyclerView list;
	final Slot head;
	final Slot end;
	private final SheetPage page;
	// What scrolls now does not leave the list.
	private boolean within;
	// When that held it last.
	private long heldAt;
	// It stands where the list begins, wherever that is.
	private boolean begins;
	// How high Last opened was as a row was told to stay in a list that
	// stood at its beginning, else -1.
	private int followed = -1;
	// How far that was from the shader when it was measured last.
	private int rest;
	// A finger or a throw moves it.
	private boolean moves;
	// The row it was put at last, by its id: rows can come before it.
	private long put = RecyclerView.NO_ID;
	// Told to be somewhere else with the next layout.
	private boolean pending;

	public PageRows(@NonNull RecyclerView list, @NonNull SheetPage page) {
		super(list, SheetPage.HEADS);
		this.list = list;
		this.page = page;
		head = new Slot(list.getContext());
		end = new Slot(list.getContext());
		end.setImportantForAccessibility(
				View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		list.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@NonNull RecyclerView view, int dx,
					int dy) {
				if (page.is(PageRows.this)) {
					page.scrolledTo();
					page.scrolledBy(dy);
				}
			}

			@Override
			public void onScrollStateChanged(@NonNull RecyclerView view,
					int state) {
				if (page.is(PageRows.this)) {
					changed(state);
				}
			}
		});
		list.setOnFlingListener(new RecyclerView.OnFlingListener() {
			@Override
			public boolean onFling(int x, int y) {
				return throwTo(y);
			}
		});
	}

	/** Take how high the first row is, and the one after the last. */
	void setTall(int first, int last) {
		head.setTall(first);
		end.setTall(last);
		int now = page.rest();
		if (now != rest) {
			// A row that is scrolled away tells no list, nor does one that
			// is as high as before with more of it for Last opened.
			rest = now;
			list.requestLayout();
		}
	}

	/** Take how many tiles are side by side; a list of rows has one. */
	void setPerLine(int perLine) {
		if (getSpanCount() > 1) {
			setSpanCount(perLine);
		}
	}

	boolean isPending() {
		return pending || getChildCount() == 0;
	}

	// By the row seen first: the page's own, which can be recycled where
	// the list begins, or the list's first.
	int scrolled() {
		View row = list.getChildCount() > 0 ? list.getChildAt(0) : null;
		int at = row != null ? getPosition(row) : 0;
		return row == null ? 0
				: at == 0 ? -row.getTop()
				: at == 1 ? head.tall - getDecoratedTop(row)
				: Integer.MAX_VALUE;
	}

	private void changed(int state) {
		boolean stands = state == RecyclerView.SCROLL_STATE_IDLE;
		if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
			// Thrown again and again it stops at the beginning as well.
			within = page.keepsList() ||
					SystemClock.uptimeMillis() - heldAt <
							ViewConfiguration.getDoubleTapTimeout();
		}
		moves = !stands;
		int at = scrolled();
		int rest = page.rest();
		if (stands && page.isRaised() && at > 0 && at < rest) {
			// Let go on the way: on, unless it was hardly pulled.
			boolean on = page.isAtList()
					? rest - at < rest * GOES_ON
					: at > rest * GOES_ON;
			within = false;
			go(on ? rest - at : -at);
			return;
		}
		if (stands) {
			within = false;
			begins = at == rest;
			if (page.isRaised()) {
				page.standsAt(at >= rest);
			}
		}
		page.scrolling(!stands);
	}

	private void go(int by) {
		if (Motion.animates(list)) {
			list.smoothScrollBy(0, by);
		} else {
			list.scrollBy(0, by);
			changed(RecyclerView.SCROLL_STATE_IDLE);
		}
	}

	// Between the shader and the list it ends at one of them.
	private boolean throwTo(int speed) {
		int at = scrolled();
		int rest = page.rest();
		if (!page.isRaised() || at > rest || at == rest && speed > 0 ||
				at == 0 && speed < 0) {
			return false;
		}
		if (speed > 0) {
			go(rest - at);
		} else if (within) {
			// Else it would count as pulled until somebody scrolls it.
			list.stopScroll();
		} else {
			go(-at);
		}
		return true;
	}

	void scrollToShader() {
		within = false;
		if (scrolled() > page.rest()) {
			// Not through all of it.
			scrollToPositionWithOffset(0, -page.rest());
			list.post(() -> go(-Math.min(page.rest(), scrolled())));
		} else {
			go(-scrolled());
		}
	}

	void scrollToBeginning() {
		within = false;
		if (scrolled() > page.rest()) {
			begin();
			page.scrolledTo();
		} else {
			go(page.rest() - scrolled());
		}
	}

	/** Put it where a level begins: the list, or the shader. */
	void begin() {
		scrollToPositionWithOffset(0, page.isAtList() ? -page.rest() : 0);
		begins = true;
	}

	/** Put it at a place of the list. */
	void put(int at, int top) {
		put = at < getItemCount()
				? list.getAdapter().getItemId(at) : RecyclerView.NO_ID;
		if (at == SheetPage.HEADS && top == 0) {
			begin();
		} else if (rows() > 0 && at > rows()) {
			// The list got shorter: its end.
			scrollToPositionWithOffset(rows(), 0);
		} else {
			scrollToPositionWithOffset(at, top);
		}
	}

	/** The place, for put(): a row, and where it begins. */
	int placeAt() {
		View first = list.getChildAt(0);
		// Another width has other tiles in a line: the one put there stays
		// the first, else each turn would lead a little further up.
		RecyclerView.ViewHolder asked = put == RecyclerView.NO_ID
				? null : list.findViewHolderForItemId(put);
		return begins ? SheetPage.HEADS : getPosition(asked != null &&
				asked.itemView.getParent() == list &&
				getDecoratedTop(asked.itemView) == getDecoratedTop(first)
				? asked.itemView : first);
	}

	int placeTop() {
		return begins ? 0 : getDecoratedTop(list.getChildAt(0));
	}

	@Override
	public void scrollToPositionWithOffset(int position, int offset) {
		begins = false;
		followed = -1;
		pending = true;
		super.scrollToPositionWithOffset(position, offset);
	}

	// At the shader nothing of the list is gone to: its row would leave.
	@Override
	public void scrollToPosition(int position) {
		if (!page.takesRows()) {
			return;
		}
		begins = false;
		followed = -1;
		pending = true;
		super.scrollToPosition(position);
	}

	@Override
	public void follow(@NonNull View row) {
		if (page.takesRows()) {
			int above = begins ? seen() : followed;
			super.follow(row);
			// Where no row changed it was told nothing, and still begins.
			followed = begins ? -1 : above;
		}
	}

	// Where the list begins, and at the shader, or on the way there.
	@Override
	public boolean keepsPlace() {
		return begins || !page.takesRows();
	}

	// How high Last opened is over a list that stands at its beginning.
	private int seen() {
		return head.tall - page.rest();
	}

	@Override
	public void goTo(long id) {
		begins = false;
		super.goTo(id);
	}

	// The place of the list, wherever the page stands.
	@NonNull
	@Override
	public Parcelable onSaveInstanceState() {
		Bundle state = (Bundle) super.onSaveInstanceState();
		int at = page.leftAt();
		int top = page.leftTop();
		// Its beginning is that of any other list.
		boolean begins = at == SheetPage.HEADS && top == 0;
		state.putInt(FIRST, at - SheetPage.HEADS);
		state.putInt(TOP, top);
		state.putInt(PER_LINE, getSpanCount());
		if (!page.isAtList()) {
			// What is in sight is not that place.
			state.putInt(LAST, at - SheetPage.HEADS);
		}
		state.putLong(FIRST_ID, begins || at >= getItemCount()
				? RecyclerView.NO_ID
				: list.getAdapter().getItemId(at));
		return state;
	}

	@Override
	public void onRestoreInstanceState(Parcelable state) {
		if (page.takesRows()) {
			super.onRestoreInstanceState(state);
		} else if (state instanceof Bundle place) {
			putBack(place);
		}
	}

	@Override
	void putBack(@NonNull Bundle place) {
		int first = firstOf(place);
		int at = Math.max(0, first) + SheetPage.HEADS;
		// With other tiles in a line they are of another height, too: then
		// the line begins in sight, else each turn would lead further on. A
		// heading is as high as it was.
		boolean same = place.getInt(PER_LINE) == getSpanCount() ||
				getSpanSizeLookup().getSpanSize(at) == getSpanCount();
		page.restore(at, first < 0 || !same ? 0 : place.getInt(TOP));
	}

	// What stands over its lower end counts as if it were not there.
	@Override
	public int getPaddingBottom() {
		return page == null || !page.isRaised() ? 0 : page.covered();
	}

	@Override
	public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		begins = false;
		int by = super.scrollVerticallyBy(dy, recycler, state);
		int over = over(dy);
		return over == 0 ? by : by + putBack(over, recycler, state);
	}

	// Where few rows are the way back can be longer than that to where the
	// list begins, which is known only once that is in sight.
	private int putBack(int over, RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		int by = super.scrollVerticallyBy(over, recycler, state);
		int left = page.rest() - scrolled();
		return over < 0 && left > 0
				? by + super.scrollVerticallyBy(left, recycler, state)
				: by;
	}

	// A list that stands is where it stood, whatever changed its height.
	@Override
	public void onLayoutChildren(RecyclerView.Recycler recycler,
			RecyclerView.State state) {
		boolean stood = begins;
		if (stood && !moves && page.isRaised() && page.isAtList() &&
				!state.isPreLayout()) {
			// Where that is now: else other rows are bound for nothing.
			super.scrollToPositionWithOffset(0, -page.rest());
		}
		super.onLayoutChildren(recycler, state);
		// Closed it is at the shader, whoever went to a row meanwhile: where
		// it is scrolled says that the bar gives way to the list.
		boolean free = page.isRaised() ? moves : page.isAtList();
		if (free || getChildCount() == 0 || state.isPreLayout()) {
			return;
		}
		if (followed >= 0 && page.isAtList() && followed != seen()) {
			// The row stays under Last opened, which came or went.
			super.scrollVerticallyBy(followed - seen(), recycler, state);
		}
		int at = scrolled();
		boolean far = at == Integer.MAX_VALUE;
		int by = far ? page.isAtList() ? over(1) : 0
				: !page.isAtList() ? -at
				: stood || at < page.rest() ? page.rest() - at
				: over(1);
		if (by != 0 && !page.isAtList()) {
			super.scrollVerticallyBy(by, recycler, state);
		} else if (by != 0) {
			putBack(by, recycler, state);
		}
	}

	@Override
	public void onLayoutCompleted(RecyclerView.State state) {
		super.onLayoutCompleted(state);
		followed = -1;
		if (pending) {
			pending = false;
			if (page.isRaised() && page.isAtList() && !moves) {
				// Told to go to a row, or to keep one, it can be there too.
				begins = scrolled() == page.rest();
			}
			if (page.is(this)) {
				page.scrolledTo();
			}
		}
		if (page.is(this)) {
			page.laidOut();
		}
	}

	// Nothing below the last of the list's rows is there to scroll to: also
	// what a screen reader is told.
	@Override
	public int computeVerticalScrollRange(
			@NonNull RecyclerView.State state) {
		return page.isRaised() && end.getParent() == list &&
				getDecoratedTop(end) <= getHeight() - getPaddingBottom() &&
				scrolled() >= page.rest()
				? computeVerticalScrollOffset(state) +
						computeVerticalScrollExtent(state)
				: super.computeVerticalScrollRange(state);
	}

	// A screen reader stays in the list as a pull does, and the shader is
	// reached by its name in the bar.
	@Override
	public void onInitializeAccessibilityNodeInfo(
			@NonNull RecyclerView.Recycler recycler,
			@NonNull RecyclerView.State state,
			@NonNull AccessibilityNodeInfoCompat info) {
		super.onInitializeAccessibilityNodeInfo(recycler, state, info);
		if (isAtBeginning()) {
			info.removeAction(AccessibilityNodeInfoCompat
					.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
			info.setScrollable(list.canScrollVertically(1));
		}
	}

	@Override
	public boolean performAccessibilityAction(
			@NonNull RecyclerView.Recycler recycler,
			@NonNull RecyclerView.State state, int action,
			@Nullable Bundle args) {
		if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD &&
				page.isRaised() && page.isAtList()) {
			if (isAtBeginning()) {
				return false;
			}
			within = true;
		}
		return super.performAccessibilityAction(recycler, state, action,
				args);
	}

	// What is asked for in the first row, by the focus or a screen reader,
	// leads to the list's beginning at most. Android 16.1 asks for a focused
	// view a second time, by what is seen of it: while that is scrolled away
	// it is some place over it, and the page went to the shader.
	@Override
	public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent,
			@NonNull View child, @NonNull Rect rect, boolean immediate,
			boolean focusedChildVisible) {
		if (child == head && page.isRaised() && page.isAtList()) {
			int rest = page.rest();
			rect.set(rect.left, Math.max(rest, rect.top), rect.right,
					Math.max(rest, rect.bottom));
		}
		return super.requestChildRectangleOnScreen(parent, child, rect,
				immediate, focusedChildVisible);
	}

	// Up from the first row nothing is to be scrolled to.
	@Nullable
	@Override
	public View onFocusSearchFailed(@NonNull View focused, int direction,
			@NonNull RecyclerView.Recycler recycler,
			@NonNull RecyclerView.State state) {
		View next = super.onFocusSearchFailed(focused, direction, recycler,
				state);
		return next == head && !head.hasFocusable() ? null : next;
	}

	private boolean isAtBeginning() {
		return page.isRaised() && page.isAtList() &&
				scrolled() <= page.rest();
	}

	// How far it is past an end it has besides those of its rows.
	private int over(int dy) {
		if (!page.isRaised()) {
			return 0;
		}
		int past = scrolled() - page.rest();
		if (dy < 0) {
			if (within && past <= 0) {
				if (list.getScrollState() ==
						RecyclerView.SCROLL_STATE_SETTLING) {
					heldAt = SystemClock.uptimeMillis();
				}
				return -past;
			}
			return 0;
		}
		if (end.getParent() != list || past <= 0) {
			return 0;
		}
		int empty = getHeight() - getPaddingBottom() - getDecoratedTop(end);
		return empty <= 0 ? 0 : -Math.min(empty, past);
	}

	/** A row as high as it is told, what it holds at its lower end. */
	static final class Slot extends FrameLayout {
		private int tall;

		Slot(@NonNull Context context) {
			super(context);
			setClipChildren(false);
			setLayoutParams(new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
		}

		int getTall() {
			return tall;
		}

		void setTall(int tall) {
			if (this.tall != tall) {
				this.tall = tall;
				requestLayout();
			}
		}

		void take(@NonNull View view) {
			if (view.getParent() != this) {
				if (view.getParent() != null) {
					((ViewGroup) view.getParent()).removeView(view);
				}
				addView(view, new LayoutParams(LayoutParams.MATCH_PARENT,
						LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
			}
		}

		@Override
		protected void onMeasure(int widthSpec, int heightSpec) {
			super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0,
					MeasureSpec.UNSPECIFIED));
			setMeasuredDimension(MeasureSpec.getSize(widthSpec), tall);
		}
	}

	/** One row that is always the same view. */
	static final class Fixed
			extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private final View view;
		private final int id;

		Fixed(@NonNull View view, int id) {
			this.view = view;
			this.id = id;
			setHasStableIds(true);
		}

		@Override
		public int getItemCount() {
			return 1;
		}

		// No row of the list has an id that small.
		@Override
		public long getItemId(int position) {
			return Long.MIN_VALUE + id;
		}

		// Nor a type that large.
		@Override
		public int getItemViewType(int position) {
			return Integer.MAX_VALUE - id;
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int type) {
			return new RecyclerView.ViewHolder(view) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
				int position) {
		}
	}
}
