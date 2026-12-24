package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;

/**
 * SPIKE. What the open sheet shows, as one page: a recycled grid whose first
 * rows are the open shader's name and buttons, then Last opened, and then
 * the list of the shaders. Scrolled so far that the first row is gone, it
 * is at rest once ({@link Rests}). Two lists take turns, as folders slide;
 * the first rows go with the one shown.
 */
public class SheetPage extends FrameLayout {
	/** The rows that stand before those of the list. */
	public static final int HEADS = 2;

	public interface Listener {
		/** It was scrolled: only move and fade. */
		void onScrolled();

		/** No finger is on it any more. */
		void onLetGo();

		/** It is scrolled from now on, or stands. */
		void onScrolling(boolean scrolling);
	}

	private final Rect clip = new Rect();
	private final List<Side> sides = new ArrayList<>();
	private View plain;
	private View tone;
	private View lists;
	private View scroll;
	private View topRow;
	private View foot;
	private View shader;
	private LinearLayout seen;
	// The first row: the shader, and Last opened with it in a folder.
	private LinearLayout column;
	private Side side;
	private Listener listener;
	private Runnable opener;
	private Runnable closer;
	private Runnable onOpen;
	private BooleanSupplier up;
	private boolean withSeen = true;
	private boolean acts;
	private boolean grown;
	private boolean held;
	private boolean clipped;
	private int top;
	private int most = Integer.MAX_VALUE;
	private int below;
	private int footHeight;
	private int room;
	private int first;
	// Where the list was left: a row and where it begins.
	private int leftAt = 1;
	private int leftTop;

	public SheetPage(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		plain = findViewById(R.id.page_plain);
		tone = findViewById(R.id.page_tone);
		lists = findViewById(R.id.navigation_lists);
		scroll = findViewById(R.id.sheet_scroll);
		topRow = findViewById(R.id.page_top);
		foot = findViewById(R.id.page_foot);
		shader = findViewById(R.id.sheet_rest);
		removeView(shader);
		column = new LinearLayout(getContext());
		column.setOrientation(LinearLayout.VERTICAL);
		column.setClipChildren(false);
		column.addView(shader);
		// Last opened is a row of its own: the list rests above it.
		seen = new LinearLayout(getContext());
		seen.setOrientation(LinearLayout.VERTICAL);
		for (int id : new int[]{R.id.sheet_seen_head,
				R.id.sheet_seen_scroll}) {
			View part = shader.findViewById(id);
			((ViewGroup) shader).removeView(part);
			seen.addView(part);
		}
	}

	/** The view with id, also of a first row that is scrolled away. */
	@Nullable
	public <T extends View> T find(int id) {
		T found = shader.findViewById(id);
		found = found != null ? found : seen.findViewById(id);
		return found != null ? found : findViewById(id);
	}

	@NonNull
	public ViewGroup shader() {
		return (ViewGroup) shader;
	}

	@NonNull
	public View topRow() {
		return topRow;
	}

	@NonNull
	public View foot() {
		return foot;
	}

	public void setListener(@NonNull Listener listener) {
		this.listener = listener;
	}

	/** Take how the sheet opens at the list, and how it closes. */
	public void setSheet(@NonNull Runnable opener, @NonNull Runnable closer) {
		this.opener = opener;
		this.closer = closer;
	}

	/** Take what reads the list again as it is opened, and goes up. */
	public void setBrowser(@NonNull Runnable onOpen,
			@NonNull BooleanSupplier up) {
		this.onOpen = onOpen;
		this.up = up;
	}

	public void open() {
		opener.run();
	}

	public void close() {
		closer.run();
	}

	public void opens() {
		if (onOpen != null) {
			onOpen.run();
		}
	}

	/** Go one folder up; whether there was one. */
	public boolean goUp() {
		return up != null && up.getAsBoolean();
	}

	// The list and what stands around its rows.

	/** The adapter of list: its rows with the page's own around them. */
	@NonNull
	public RecyclerView.Adapter<?> around(@NonNull RecyclerView list,
			@NonNull RecyclerView.Adapter<?> rows) {
		Side made = new Side(list);
		sides.add(made);
		if (side == null) {
			side = made;
		}
		list.setClipChildren(false);
		list.setPadding(0, 0, 0, 0);
		list.setVerticalScrollBarEnabled(false);
		return new ConcatAdapter(new ConcatAdapter.Config.Builder()
				.setStableIdMode(ConcatAdapter.Config.StableIdMode
						.SHARED_STABLE_IDS)
				.build(), new Fixed(made.first, made.second), rows,
				new Fixed(made.last));
	}

	@NonNull
	public KeptFocusLayout layout(@NonNull RecyclerView list) {
		return new Rests(list);
	}

	/**
	 * List shows a level from now on, the top or a folder. The sheet asks
	 * for the one that scrolls as it is laid out: only this one may.
	 */
	public void show(@NonNull RecyclerView list, boolean isTop,
			boolean slides) {
		for (Side one : sides) {
			one.list.setNestedScrollingEnabled(one.list == list);
			if (one.list == list) {
				side = one;
			}
		}
		withSeen = isTop;
		side.first.take(column);
		if (isTop) {
			side.second.take(seen);
		} else if (!slides) {
			stands();
		}
		leftAt = 1;
		leftTop = 0;
		requestLayout();
	}

	/** Nothing slides: Last opened is not seen where it was any more. */
	public void stands() {
		if (!withSeen && seen.getParent() != column) {
			if (seen.getParent() != null) {
				((ViewGroup) seen.getParent()).removeView(seen);
			}
			column.addView(seen);
		}
	}

	/** Put list where a level begins: at the rest, or as the shader has it. */
	public void begin(@NonNull RecyclerView list) {
		manager(list).scrollToPositionWithOffset(
				grown && isPastFirst ? 1 : 0, 0);
	}

	// Whether the list, not the shader, is what one looks at. Kept, as what
	// is laid out next cannot be asked.
	private boolean isPastFirst;

	public boolean isAtList() {
		return isPastFirst;
	}

	// Where it is scrolled to.

	/** How far it is on its way from the shader to the list, 0 to 1. */
	public float share() {
		int rest = side != null ? side.first.height : 0;
		return rest <= 0 ? 0 : Math.min(1, scrolled() / (float) rest);
	}

	/** How far it is scrolled; once the first row is gone, very far. */
	public int scrolled() {
		return side != null ? side.scrolled() : 0;
	}

	/** Room above the first screen, where the shader is seen. */
	public int getRoom() {
		return room;
	}

	public int getRoomLeft() {
		return Math.max(0, room - Math.min(room, scrolled()));
	}

	public void toShader(boolean smooth) {
		if (side == null) {
			return;
		}
		side.list.stopScroll();
		if (smooth && grown) {
			if (scrolled() > side.first.height) {
				manager(side.list).scrollToPositionWithOffset(1, 0);
				side.list.post(() -> side.list.smoothScrollBy(0,
						-side.first.height));
			} else {
				side.list.smoothScrollBy(0, -scrolled());
			}
			return;
		}
		isPastFirst = false;
		manager(side.list).scrollToPositionWithOffset(0, 0);
	}

	/** To the list, where it was left; smooth: to its beginning. */
	public void toList(boolean smooth) {
		if (smooth && scrolled() < side.first.height) {
			side.list.smoothScrollBy(0, side.first.height - scrolled());
			return;
		}
		isPastFirst = true;
		manager(side.list).scrollToPositionWithOffset(smooth ? 1 : leftAt,
				smooth ? 0 : leftTop);
	}

	/** Keep where the list is, to open there again. */
	public void note() {
		View row = side.list.getChildAt(0);
		if (row != null && scrolled() >= side.first.height) {
			leftAt = manager(side.list).getPosition(row);
			leftTop = row.getTop();
		}
	}

	@NonNull
	private static LinearLayoutManager manager(@NonNull RecyclerView list) {
		return (LinearLayoutManager) list.getLayoutManager();
	}

	// Its box.

	/** Take whether the list of what else can be done is shown instead. */
	public void setActs(boolean acts) {
		this.acts = acts;
		scroll.setVisibility(acts ? VISIBLE : GONE);
		lists.setVisibility(acts ? GONE : VISIBLE);
		requestLayout();
	}

	/**
	 * Grown it takes the whole window, with a first screen of at most most
	 * and what stands at its upper end top high.
	 */
	public void setGrown(boolean grown, int top, int most) {
		if (this.grown != grown || this.top != top || this.most != most) {
			this.grown = grown;
			this.top = top;
			this.most = most;
			topRow.setMinimumHeight(top);
			requestLayout();
		}
	}

	/** Take what Android has below, and the bar with that. */
	public void setFoot(int below, int height) {
		if (this.below != below || footHeight != height) {
			this.below = below;
			footHeight = height;
			foot.getLayoutParams().height = height;
			requestLayout();
		}
	}

	public boolean isHeld() {
		return held;
	}

	public void setGround(@NonNull Drawable ground, int under) {
		tone.setBackground(ground);
		plain.setBackground(new ColorDrawable(under));
		foot.setBackground(new ColorDrawable(under));
	}

	public void setGroundAlpha(int alpha) {
		tone.getBackground().setAlpha(alpha);
	}

	/** Put the ground where the first screen begins now. */
	public void layGround() {
		int left = getRoomLeft();
		plain.setTranslationY(left);
		tone.setTranslationY(left);
		// What is scrolled does not go under the upper end; at rest the
		// name reaches out of the list, to and from the bar.
		boolean clips = scrolled() > 0;
		if (clips != clipped) {
			clipped = clips;
			lists.setClipBounds(clips ? clip : null);
		}
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		int across = exactly(width);
		if (acts) {
			scroll.measure(across, MeasureSpec.makeMeasureSpec(
					MeasureSpec.getSize(heightSpec), MeasureSpec.AT_MOST));
			room = 0;
			first = scroll.getMeasuredHeight();
		} else {
			int free = MeasureSpec.makeMeasureSpec(0,
					MeasureSpec.UNSPECIFIED);
			shader.measure(across, free);
			seen.measure(across, free);
			int seenHeight = seen.getMeasuredHeight();
			first = Math.min(most, shader.getMeasuredHeight() + seenHeight +
					below);
			int whole = grown ? MeasureSpec.getSize(heightSpec) : first;
			room = Math.max(0, whole - first);
			int begins = grown ? top : 0;
			for (Side one : sides) {
				one.first.setTall(Math.max(0, room - begins) +
						shader.getMeasuredHeight() +
						(withSeen ? 0 : seenHeight));
				one.last.setTall(whole - begins);
			}
			if (side != null) {
				side.second.setTall(withSeen ? seenHeight : 0);
			}
			lists.measure(across, exactly(whole - begins));
			clip.set(0, 0, width, whole - begins);
		}
		int whole = first + room;
		plain.measure(across, exactly(whole));
		tone.measure(across, exactly(first));
		topRow.measure(across, MeasureSpec.makeMeasureSpec(whole,
				MeasureSpec.AT_MOST));
		foot.measure(across, exactly(footHeight));
		setMeasuredDimension(width, whole);
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		for (View view : new View[]{plain, tone, topRow, foot, scroll}) {
			view.layout(0, 0, view.getMeasuredWidth(),
					view.getMeasuredHeight());
		}
		int begins = grown && !acts ? top : 0;
		lists.layout(0, begins, lists.getMeasuredWidth(),
				begins + lists.getMeasuredHeight());
	}

	private static int exactly(int size) {
		return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
	}

	// Above what it shows lies the shader, which gets what is meant for it.
	@Override
	public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			if (!acts && event.getY() < getRoomLeft()) {
				return false;
			}
			held = true;
		}
		boolean taken = super.dispatchTouchEvent(event);
		if (action == MotionEvent.ACTION_UP ||
				action == MotionEvent.ACTION_CANCEL) {
			held = false;
			if (listener != null) {
				listener.onLetGo();
			}
		}
		return taken;
	}

	// A list and the rows around its own.
	private final class Side extends RecyclerView.OnScrollListener {
		private final RecyclerView list;
		private final Slot first;
		private final Slot second;
		private final Slot last;

		Side(@NonNull RecyclerView list) {
			this.list = list;
			first = new Slot(getContext());
			second = new Slot(getContext());
			last = new Slot(getContext());
			list.addOnScrollListener(this);
			list.setOnFlingListener(new RecyclerView.OnFlingListener() {
				@Override
				public boolean onFling(int x, int y) {
					return throwTo(y);
				}
			});
		}

		// By the row seen first: one of the page's own, the first one or two
		// of which can be recycled at the very rest, or the list's first.
		int scrolled() {
			int above = above();
			return above == Integer.MIN_VALUE ? Integer.MAX_VALUE
					: first.height - above;
		}

		// Where the list begins, or the least number far from there.
		int above() {
			View row = list.getChildCount() > 0 ? list.getChildAt(0) : null;
			if (row == null) {
				return first.height;
			}
			int at = manager(list).getPosition(row);
			return at == 0 ? row.getBottom()
					: at == 1 ? row.getTop()
					: at == HEADS ? row.getTop() - second.height
					: Integer.MIN_VALUE;
		}

		// Between the shader and the list it ends at one of them.
		private boolean throwTo(int speed) {
			int at = scrolled();
			if (!grown || at >= first.height || at == 0 && speed < 0) {
				return false;
			}
			list.smoothScrollBy(0, speed > 0 ? first.height - at : -at);
			return true;
		}

		@Override
		public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
			if (this == side && listener != null) {
				listener.onScrolled();
			}
		}

		@Override
		public void onScrollStateChanged(@NonNull RecyclerView view,
				int state) {
			Rests rests = (Rests) list.getLayoutManager();
			int at = scrolled();
			boolean stands = state == RecyclerView.SCROLL_STATE_IDLE;
			if (state == RecyclerView.SCROLL_STATE_DRAGGING || rests.stood) {
				// From in the list a pull or a throw ends where it begins.
				rests.within = at > first.height;
			}
			rests.stood = stands;
			if (this != side || !grown) {
				return;
			}
			if (stands && at > 0 && at < first.height) {
				list.smoothScrollBy(0, at * 2 < first.height
						? -at : first.height - at);
				return;
			}
			if (stands) {
				isPastFirst = at >= first.height;
				note();
			}
			if (listener != null) {
				listener.onScrolling(!stands);
			}
		}
	}

	/**
	 * The two ends a list has here besides those of its rows: from within
	 * the list it does not go on up to the shader, and it stops where its
	 * last row is over the bar, though an empty one follows, which lets a
	 * short list be scrolled to its beginning.
	 */
	private final class Rests extends KeptFocusLayout {
		private final RecyclerView list;
		private boolean within;
		private boolean stood = true;

		Rests(@NonNull RecyclerView list) {
			super(list);
			this.list = list;
		}

		@Override
		public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler,
				RecyclerView.State state) {
			int by = super.scrollVerticallyBy(dy, recycler, state);
			int over = over(dy);
			return over == 0 ? by
					: by + super.scrollVerticallyBy(over, recycler, state);
		}

		@Override
		public void onLayoutChildren(RecyclerView.Recycler recycler,
				RecyclerView.State state) {
			super.onLayoutChildren(recycler, state);
			int over = grown ? over(1) : 0;
			if (over != 0) {
				super.scrollVerticallyBy(over, recycler, state);
			}
		}

		private int over(int dy) {
			for (int i = 0; i < sides.size(); ++i) {
				Side one = sides.get(i);
				if (one.list != list) {
					continue;
				}
				int rest = one.above();
				if (dy < 0) {
					return within && rest > 0 ? rest : 0;
				}
				if (one.last.getParent() != list) {
					return 0;
				}
				int past = getHeight() - footHeight - one.last.getTop();
				return past <= 0 || rest > 0 ? 0
						: -(rest == Integer.MIN_VALUE ? past
						: Math.min(past, -rest));
			}
			return 0;
		}
	}

	// A row as high as it is told, what it holds at its lower end.
	private static final class Slot extends FrameLayout {
		private int height;

		Slot(@NonNull Context context) {
			super(context);
			setClipChildren(false);
			setLayoutParams(new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
		}

		void setTall(int height) {
			if (this.height != height) {
				this.height = height;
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
			setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
		}
	}

	// Rows that are always the same views.
	private static final class Fixed
			extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private final View[] views;

		Fixed(@NonNull View... views) {
			this.views = views;
			setHasStableIds(true);
		}

		@Override
		public int getItemCount() {
			return views.length;
		}

		@Override
		public int getItemViewType(int position) {
			return position;
		}

		// No row of the list has one below 0 that is so small.
		@Override
		public long getItemId(int position) {
			return Long.MIN_VALUE + 1 + position + 10L * views.length;
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int type) {
			return new RecyclerView.ViewHolder(views[type]) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
				int position) {
		}
	}
}
