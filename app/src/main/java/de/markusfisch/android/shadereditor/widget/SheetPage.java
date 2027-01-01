package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Tiles;

/**
 * The sheet of the bar: one page, a grid whose first row is the open shader
 * with its buttons and Last opened, and then the list of all shaders. It
 * stands in one of two places, at the shader or in the list
 * ({@link PageRows}); between them everything only moves and fades. Raised
 * it is as high as the window, with room above for the shader; else as high
 * as what it shows of that, which is what a finger pulls up. In a window
 * wider than tall, and wide enough for both, it stands beside the shader
 * instead, over three fifths of the width, and is always as high as that;
 * the bar has the foot of the rest. Main thread
 * only. It is one class because its box, its touches and its place in the
 * list are laid out from the same measures.
 */
public final class SheetPage extends FrameLayout {
	/** The rows that stand before those of the list. */
	public static final int HEADS = 1;

	public interface Listener {
		/** It was scrolled: only move and fade. */
		void onScrolled();

		/** It stands at the shader, or in the list. */
		void onStands();

		/** It is scrolled from now on, or not. */
		void onScrolling(boolean scrolling);

		/** No finger is on it any more. */
		void onLetGo();

		/** Beside the shader it begins there; told before that is laid. */
		void onBegins(int left);
	}

	// From here on, in dp, there is room for both.
	private static final int BESIDE = 600;
	private static final float PART = .6f;

	private final Rect clip = new Rect();
	private final boolean beside;
	// What stands over the shader, and beside it over the page.
	private final int signs;
	private final List<PageRows> sides = new ArrayList<>();
	// How much of the list is seen under the shader's part.
	private final int peek;
	private final int plainColor;
	// Over the shader, where the list lies behind it and would take a pull:
	// it moves the sheet. A touch goes on to the shader.
	private ImageView pull;
	private View plain;
	private View tone;
	private View foot;
	private View strip;
	private View lists;
	private View scroll;
	private View top;
	private PageNew make;
	private View bar;
	// In the bar's place while shaders are chosen in the list.
	private View choosing;
	private View handle;
	private View edge;
	private ViewGroup shader;
	private LinearLayout seen;
	// The first row: the shader, and under it Last opened.
	private LinearLayout column;
	private PageRows side;
	private Listener listener;
	// The list that comes in, until it stands.
	private boolean slides;
	private boolean isTop = true;
	private boolean searching;
	private boolean acts;
	private boolean raised;
	private boolean atList;
	private boolean held;
	private boolean dropped;
	private boolean went;
	private boolean clipped;
	// Until then a touch may be the second of two quick taps, meant for
	// what stood there before.
	private long quietUntil;
	// When it came to stand: a tap from before met what still moved.
	private long stoodAt;
	private final GestureDetector taps;
	private Insets bars = Insets.NONE;
	private int keyboard;
	private int most = Integer.MAX_VALUE;
	private int barHeight;
	private int room;
	// Where the list was left, as PageRows knows a place.
	private int leftAt;
	private int leftTop;
	private int wide;
	private int perLine;
	// The shader comes back by a tap, which keeps that.
	private boolean keeps;

	public SheetPage(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		Configuration window = getResources().getConfiguration();
		beside = window.screenWidthDp >= BESIDE &&
				window.screenWidthDp > window.screenHeightDp;
		signs = dp(56);
		perLine = Tiles.perLine(window.screenWidthDp * (beside ? PART : 1),
				window.fontScale);
		peek = getResources().getDimensionPixelSize(R.dimen.sheet_page_peek);
		plainColor = MaterialColors.getColor(
				this, com.google.android.material.R.attr
						.colorSurfaceContainer);
		taps = new GestureDetector(context,
				new GestureDetector.SimpleOnGestureListener() {
			@Override
			public boolean onSingleTapUp(@NonNull MotionEvent event) {
				return true;
			}
		});
		taps.setOnDoubleTapListener(null);
		// Held it is a tap as well.
		taps.setIsLongpressEnabled(false);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		pull = findViewById(R.id.page_pull);
		// Material draws its handle whatever the layout says.
		pull.setImageDrawable(null);
		// A mouse that rests on the picture is told of no handle.
		ViewCompat.setTooltipText(pull, null);
		plain = findViewById(R.id.page_plain);
		tone = findViewById(R.id.page_tone);
		foot = findViewById(R.id.page_foot);
		strip = findViewById(R.id.page_strip);
		lists = findViewById(R.id.navigation_lists);
		scroll = findViewById(R.id.sheet_scroll);
		// Beside the shader its top is kept free for the signs: nothing
		// scrolls up under them.
		((ViewGroup) scroll).setClipToPadding(beside);
		top = findViewById(R.id.page_top);
		make = new PageNew(findViewById(R.id.navigation_new));
		bar = findViewById(R.id.shader_bar);
		choosing = findViewById(R.id.choosing_foot);
		handle = findViewById(R.id.sheet_handle);
		edge = findViewById(R.id.sheet_edge);
		shader = findViewById(R.id.sheet_rest);
		((ViewGroup) lists).setClipChildren(false);
		removeView(shader);
		// Last opened stays in the list's first screen, when the shader is
		// scrolled away.
		seen = new LinearLayout(getContext());
		seen.setOrientation(LinearLayout.VERTICAL);
		for (int id : new int[]{R.id.sheet_seen_head,
				R.id.sheet_seen_scroll}) {
			View part = shader.findViewById(id);
			shader.removeView(part);
			seen.addView(part);
		}
		column = new LinearLayout(getContext()) {
			// The page measures it, also while it is scrolled away and in
			// no window: who asks there would not be heard.
			@Override
			public void requestLayout() {
				super.requestLayout();
				SheetPage.this.requestLayout();
			}
		};
		column.setOrientation(LinearLayout.VERTICAL);
		column.setClipChildren(false);
		column.addView(shader);
		column.addView(seen);
		for (View ground : new View[]{plain, foot, strip}) {
			ground.setBackground(new ColorDrawable(plainColor));
		}
		// Rows lie behind these too, and get no touch that is meant for
		// none. Not clickable: a screen reader would stop there.
		for (View over : new View[]{top, strip}) {
			over.setOnTouchListener((v, event) -> true);
		}
		if (beside) {
			raised = true;
			// It comes from behind the page, and is not under its edge.
			removeView(bar);
			addView(bar, 0);
			removeView(edge);
			addView(edge, 0);
		}
	}

	/** Whether it stands beside the shader, not under it. */
	public boolean isBeside() {
		return beside;
	}

	/** How wide it is. */
	public int getWide() {
		return wide;
	}

	/** What Android has at its left. */
	public int getInsetLeft() {
		return bars.left;
	}

	/** How many tiles are side by side in it. */
	public int perLine() {
		return perLine;
	}

	/** Beside the shader: move it so far to its end, but not the bar. */
	public void slide(float by) {
		for (int i = getChildCount(); i-- > 0; ) {
			View child = getChildAt(i);
			if (child != bar) {
				child.setTranslationX(by);
			}
		}
	}

	/** The view with id, also in the first row while that is scrolled away. */
	public <T extends View> T find(int id) {
		T found = column.findViewById(id);
		return found != null ? found : findViewById(id);
	}

	/** The ground under the bar at the list. */
	@NonNull
	public View foot() {
		return foot;
	}

	/** Take how much of "New" is there, and where the bar begins. */
	public void placeNew(float there, int floor) {
		make.place(searching || isChoosing() ? 0 : there, floor);
	}

	/** What stands over the list: its level, search and the menu. */
	@NonNull
	public View top() {
		return top;
	}

	public void setListener(@NonNull Listener listener) {
		this.listener = listener;
	}

	// The two lists, which take turns as folders slide.

	/** Put rows, which are of list, into the page. */
	public void take(@NonNull RecyclerView list,
			@NonNull RecyclerView.Adapter<?> rows) {
		PageRows made = (PageRows) list.getLayoutManager();
		sides.add(made);
		if (side == null) {
			side = made;
			made.head.take(column);
		}
		// Its ends are where the page's rows are.
		list.setPadding(0, 0, 0, 0);
		list.setClipChildren(false);
		list.setVerticalScrollBarEnabled(false);
		list.setNestedScrollingEnabled(side == made);
		list.setAdapter(new ConcatAdapter(new ConcatAdapter.Config.Builder()
				.setIsolateViewTypes(false)
				.setStableIdMode(ConcatAdapter.Config.StableIdMode
						.SHARED_STABLE_IDS)
				.build(), new PageRows.Fixed(made.head, 1), rows,
				new PageRows.Fixed(made.end, 2)));
	}

	/**
	 * List shows another level from now on, the top or a folder, from its
	 * beginning. The sheet asks for the one that scrolls as it is laid out:
	 * only this one may.
	 */
	public void show(@NonNull RecyclerView list, boolean isTop,
			boolean slides) {
		for (PageRows one : sides) {
			one.list.setNestedScrollingEnabled(one.list == list);
			side = one.list == list ? one : side;
		}
		setTop(isTop);
		this.slides = slides;
		if (isTop || !slides) {
			// Else it is seen where it was until that is gone.
			side.head.take(column);
		}
		leftAt = HEADS;
		leftTop = 0;
		side.begin();
		make.setAway(false);
		requestLayout();
	}

	/** Take whether the level is the first, over which Last opened stands. */
	public void setTop(boolean isTop) {
		if (isTop != this.isTop) {
			this.isTop = isTop;
			blockHead();
			requestLayout();
		}
	}

	/** The list that came in stands. */
	public void stands() {
		slides = false;
		side.head.take(column);
	}

	boolean isRaised() {
		return raised;
	}

	/** Whether it stands in the list, or is on its way out from there. */
	public boolean isAtList() {
		return atList;
	}

	/**
	 * Whether the list can be scrolled to a row: not while a tap leads
	 * from it to the shader, or what is read just then would keep it here.
	 */
	public boolean takesRows() {
		return atList && !keeps;
	}

	/** Whether a pull or a throw that begins now may not leave the list. */
	boolean keepsList() {
		return slides || isChoosing() || scrolled() > rest();
	}

	boolean is(@NonNull PageRows rows) {
		return rows == side;
	}

	// Where it is scrolled to.

	/** How far it is on its way from the shader to the list, 0 to 1. */
	public float share() {
		int rest = rest();
		return side == null || side.isPending() ? atList ? 1 : 0
				: rest <= 0 ? 0 : Math.min(1, scrolled() / (float) rest);
	}

	/** How far it is scrolled; once the first row is gone, very far. */
	public int scrolled() {
		// Told to go somewhere it is there with the next layout.
		return side == null || side.isPending()
				? atList ? Integer.MAX_VALUE : 0
				: side.scrolled();
	}

	// Where the list begins: Last opened stays in sight at the top.
	int rest() {
		return side == null ? 0 : side.head.getTall() -
				(isTop && !searching ? seen.getMeasuredHeight() : 0);
	}

	/** How much of the shader is seen above it. */
	public int getRoom() {
		return room;
	}

	public int getRoomLeft() {
		return Math.max(0, room - Math.min(room, scrolled()));
	}

	/** Go to the shader: at once, or as the way there. */
	public void toShader(boolean smooth) {
		note();
		quiet();
		side.list.stopScroll();
		if (smooth && raised) {
			keeps = atList;
			side.scrollToShader();
			return;
		}
		setAtList(false);
		side.scrollToPositionWithOffset(0, 0);
	}

	/** Go to the list: to where it was left, in it to its beginning. */
	public void toList(boolean smooth) {
		boolean away = !atList || keeps;
		keeps = false;
		quiet();
		side.list.stopScroll();
		boolean left = leftAt != HEADS || leftTop != 0;
		if (smooth && raised && !(away && left)) {
			side.scrollToBeginning();
		} else if (away) {
			make.setAway(false);
			setAtList(true);
			side.put(leftAt, leftTop);
		} else if (raised) {
			side.begin();
		}
	}

	/** Keep where the list is, to go there again. */
	private void note() {
		if (atList && !side.isPending()) {
			leftAt = side.placeAt();
			leftTop = side.placeTop();
		}
	}

	// The place of the list, wherever the page stands.
	int leftAt() {
		note();
		return leftAt;
	}

	int leftTop() {
		return leftTop;
	}

	/** Take the place of the list from before a turn. */
	void restore(int at, int top) {
		leftAt = at;
		leftTop = top;
		if (takesRows()) {
			side.put(at, top);
		}
	}

	void scrolledTo() {
		listener.onScrolled();
	}

	// Where the list begins, and at its end, nothing is hidden by it.
	void scrolledBy(int by) {
		if (by != 0) {
			make.setAway(by > 0 && atList && scrolled() > rest() &&
					side.list.canScrollVertically(1));
		}
	}

	// It can come to its beginning or its end without being scrolled: told
	// to be there, or as it got shorter.
	void laidOut() {
		if (scrolled() <= rest() || !side.list.canScrollVertically(1)) {
			make.setAway(false);
		}
	}

	void scrolling(boolean scrolling) {
		listener.onScrolling(scrolling);
	}

	void standsAt(boolean list) {
		if (!list && atList && !keeps) {
			// Pulled past its beginning.
			leftAt = HEADS;
			leftTop = 0;
		}
		keeps = false;
		setAtList(list);
		listener.onStands();
	}

	private void setAtList(boolean atList) {
		this.atList = atList;
		blockHead();
	}

	// Neither a key nor a screen reader goes to what is scrolled away over
	// the list: the list would follow it there.
	private void blockHead() {
		block(shader, atList);
		block(seen, atList && (!isTop || searching));
	}

	private static void block(@NonNull ViewGroup part, boolean blocks) {
		part.setDescendantFocusability(blocks
				? FOCUS_BLOCK_DESCENDANTS : FOCUS_AFTER_DESCENDANTS);
		part.setImportantForAccessibility(blocks
				? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
				: IMPORTANT_FOR_ACCESSIBILITY_AUTO);
	}

	// Tab goes round in what the list has, as it is read. Before Android 8
	// it would go by upper edges alone: by those the bar and New stand among
	// the rows and are not found, as the list has a next row for each of its
	// own.
	@Override
	public View focusSearch(View focused, int direction) {
		boolean on = direction == FOCUS_FORWARD;
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && atList &&
				(on || direction == FOCUS_BACKWARD)) {
			ArrayList<View> stops = new ArrayList<>();
			for (int i = 0; i < getChildCount(); ++i) {
				View part = getChildAt(i);
				if (part.getVisibility() == VISIBLE) {
					part.addFocusables(stops, direction);
				}
			}
			// A message lies over the page, on New: its action is before that.
			View action = getRootView().findViewById(
					com.google.android.material.R.id.snackbar_action);
			if (action != null && action.isShown()) {
				stops.add(Math.max(0, stops.indexOf(
						findViewById(R.id.navigation_new))), action);
			}
			int at = stops.indexOf(focused);
			int count = stops.size();
			if (at >= 0 && count > 1) {
				return stops.get((at + (on ? 1 : count - 1)) % count);
			}
		}
		return super.focusSearch(focused, direction);
	}

	/** Stop what scrolls, and what was told of it. */
	public void stopScroll() {
		for (int type : new int[]{ViewCompat.TYPE_TOUCH,
				ViewCompat.TYPE_NON_TOUCH}) {
			side.list.stopNestedScroll(type);
		}
		side.list.stopScroll();
	}

	// Its box.

	/** Take whether what else can be done is shown instead. */
	public void setActs(boolean acts) {
		this.acts = acts;
		scroll.setVisibility(acts ? VISIBLE : GONE);
		lists.setVisibility(acts ? GONE : VISIBLE);
		requestLayout();
	}

	/**
	 * Take whether it has the window, and how high it is else at most, but
	 * for what would not be seen then.
	 */
	public void setRaised(boolean raised, int most) {
		if (this.raised != raised || this.most != most) {
			this.raised = raised;
			this.most = most;
			requestLayout();
		}
	}

	/** Take what Android has at the edges, and how high the bar is. */
	public void setBars(@NonNull Insets bars, int barHeight) {
		if (!bars.equals(this.bars) || barHeight != this.barHeight) {
			this.bars = bars;
			this.barHeight = barHeight;
			top.setPadding(beside ? 0 : bars.left, bars.top, bars.right, 0);
			int edge = dp(12);
			choosing.setPadding(edge + (beside ? 0 : bars.left), edge,
					edge + bars.right, edge + bars.bottom);
			requestLayout();
		}
	}

	/** Take how far a keyboard reaches up, 0 for none. */
	public void setKeyboard(int keyboard) {
		if (keyboard != this.keyboard) {
			this.keyboard = keyboard;
			requestLayout();
		}
	}

	public void setSearching(boolean searching) {
		if (searching != this.searching) {
			this.searching = searching;
			blockHead();
			requestLayout();
		}
	}

	/** Take whether shaders are chosen: what can be done is at the foot. */
	public void setChoosing(boolean on) {
		choosing.setVisibility(on ? VISIBLE : INVISIBLE);
		listener.onScrolled();
		requestLayout();
	}

	public boolean isChoosing() {
		return choosing.getVisibility() == VISIBLE;
	}

	/** Whether the field with its keyboard stands where the bar was. */
	public boolean isTyping() {
		return searching && keyboard > bars.bottom;
	}

	/** How high what stands at the foot of the list is, bars and all. */
	int covered() {
		return isChoosing() ? choosing.getMeasuredHeight()
				: (searching ? 0 : make.height()) + under();
	}

	/** How much of its lower end has the bar, a keyboard, or Android. */
	public int under() {
		return beside && !isTyping() ? bars.bottom : footHeight();
	}

	/** How high the bar is with what Android has below it. */
	public int footHeight() {
		return isTyping() ? keyboard : bars.bottom + barHeight;
	}

	public boolean isHeld() {
		return held;
	}

	/** Take the ground, which ends in the plain colour. */
	public void setGround(@NonNull Drawable ground) {
		tone.setBackground(ground);
		if (beside) {
			// Its colours change across, not down to the plain one.
			strip.setBackground(ground.getConstantState().newDrawable());
		}
	}

	public void setGroundAlpha(int alpha) {
		tone.getBackground().setAlpha(alpha);
	}

	/** Take how much of the list is there, with the shader's part in it. */
	public void setListAlpha(float alpha) {
		lists.setAlpha(alpha);
	}

	/** Put the ground where the first screen begins now. */
	public void layGround() {
		int left = getRoomLeft();
		pull.setTranslationY(left - room);
		pull.setVisibility(left > 0 && left == room ? VISIBLE : INVISIBLE);
		plain.setTranslationY(left);
		tone.setTranslationY(left);
		// What is scrolled does not go under the path; at the shader the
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
		int height = MeasureSpec.getSize(heightSpec);
		int all = exactly(width);
		int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
		int before = beside ? 0 : bars.left;
		if (beside) {
			// Of what neither a camera nor Android's bar takes at a side.
			width = bars.right + Math.round(
					(width - bars.left - bars.right) * PART);
		}
		if (wide != width) {
			wide = width;
			if (beside) {
				listener.onBegins(MeasureSpec.getSize(widthSpec) - wide);
			}
		}
		int across = exactly(width);
		int within = width - before - bars.right;
		bar.measure(all, free);
		choosing.measure(across, free);
		make.measure(within);
		// Also under the acts: laid out without it, what asks for a layout
		// inside it is not heard any more.
		top.measure(across, free);
		int whole;
		if (acts) {
			scroll.measure(across, MeasureSpec.makeMeasureSpec(height,
					beside ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST));
			whole = scroll.getMeasuredHeight();
			room = 0;
			tone.measure(across, exactly(whole));
		} else {
			int begins = top.getMeasuredHeight();
			int inside = exactly(within);
			column.measure(inside, free);
			perLine = Tiles.perLine(within / getResources()
							.getDisplayMetrics().density,
					getResources().getConfiguration().fontScale);
			// Under the path there is room for the shader's part always. Not
			// heightPixels: old Android takes its bar of buttons off that.
			int first = first(height - begins);
			whole = raised ? height : first;
			room = beside ? 0 : Math.max(0, whole - first);
			// Lying, it is the same but for the room above.
			begins = raised ? begins : 0;
			int above = beside ? bars.top + signs : room;
			for (PageRows one : sides) {
				one.setTall(Math.max(0, above - begins) +
						column.getMeasuredHeight(), whole - begins);
				one.setPerLine(perLine);
			}
			lists.measure(inside, exactly(whole - begins));
			clip.set(-before, 0, width, whole - begins);
			if (clipped) {
				// It took a copy, before a turn's first measuring an empty one.
				lists.setClipBounds(clip);
			}
			tone.measure(across, exactly(beside ? whole : first));
		}
		pull.measure(across, exactly(Math.max(0,
				room - top.getMeasuredHeight())));
		plain.measure(across, exactly(whole));
		foot.measure(across, exactly(footHeight()));
		strip.measure(across, exactly(bars.bottom));
		for (View one : new View[]{handle, edge}) {
			one.measure(one != edge ? exactly(one.getLayoutParams().width)
							: beside ? exactly(dp(64)) : across,
					exactly(one == edge && beside ? whole
							: one.getLayoutParams().height));
		}
		setMeasuredDimension(MeasureSpec.getSize(widthSpec), whole);
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		int left = getMeasuredWidth() - wide;
		for (View view : new View[]{plain, tone, top, foot, scroll}) {
			// What is gone was not measured, see onMeasure.
			if (view.getVisibility() != GONE) {
				view.layout(left, 0, left + view.getMeasuredWidth(),
						view.getMeasuredHeight());
			}
		}
		// The page clips no child, and the rows scrolled up would stand over
		// the shader, under the signs.
		scroll.setClipBounds(new Rect(0, 0, scroll.getMeasuredWidth(),
				scroll.getMeasuredHeight()));
		int height = getMeasuredHeight();
		// Where they stand at the list, not only moved there: the keys and a
		// screen reader find what is next to what by the layout.
		int floor = raised ? height - footHeight() : 0;
		bar.layout(0, floor, bar.getMeasuredWidth(),
				floor + bar.getMeasuredHeight());
		make.layout(getMeasuredWidth() - bars.right,
				raised ? height - under() : 0);
		for (View view : new View[]{strip, choosing}) {
			view.layout(left, height - view.getMeasuredHeight(),
					left + view.getMeasuredWidth(), height);
		}
		if (beside) {
			edge.layout(left - edge.getMeasuredWidth(), 0, left, height);
		} else {
			edge.layout(0, -edge.getMeasuredHeight(),
					edge.getMeasuredWidth(), 0);
		}
		int middle = (getMeasuredWidth() - handle.getMeasuredWidth()) / 2;
		int under = ((MarginLayoutParams) handle.getLayoutParams()).topMargin;
		handle.layout(middle, under, middle + handle.getMeasuredWidth(),
				under + handle.getMeasuredHeight());
		int begins = raised && !acts ? top.getMeasuredHeight() : 0;
		int first = beside ? left : bars.left;
		if (lists.getVisibility() != GONE) {
			lists.layout(first, begins, first + lists.getMeasuredWidth(),
					begins + lists.getMeasuredHeight());
		}
		pull.layout(0, begins, pull.getMeasuredWidth(),
				begins + pull.getMeasuredHeight());
		// Scrolled away, the first row is laid out by nobody else, and
		// keeps asking: what asks inside it then is not heard.
		if (!acts && !column.isAttachedToWindow()) {
			column.layout(column.getLeft(), column.getTop(),
					column.getLeft() + column.getMeasuredWidth(),
					column.getTop() + column.getMeasuredHeight());
		}
	}

	// How high it is at the shader, of what there is. The next stop is the
	// list, with the shader's part scrolled away: what that says is seen here
	// or nowhere, so in large letters it may take more than most. Where not
	// even the window has room for it, no line and no button is cut.
	private int first(int window) {
		int first = Math.min(window, Math.min(
				Math.max(most, shader.getMeasuredHeight() + bars.bottom),
				column.getMeasuredHeight() + peek + bars.bottom));
		// Last opened, begun there, is named in whole: it says more follows.
		View head = seen.findViewById(R.id.sheet_seen_head);
		int above = shader.getMeasuredHeight() + bars.bottom;
		int named = above + head.getMeasuredHeight();
		if (head.getVisibility() != GONE && first > above && first < named &&
				named <= window) {
			first = named;
		}
		return bars.bottom + uncut(column, first - bars.bottom);
	}

	// Where view, measured and not yet laid out, can end at or above fold.
	private static int uncut(@NonNull View view, int fold) {
		if (fold <= 0 || fold >= view.getMeasuredHeight() ||
				view.getId() == R.id.sheet_seen_scroll) {
			// A picture that is cut says that more comes.
			return fold;
		} else if (view instanceof LinearLayout group &&
				group.getOrientation() == LinearLayout.VERTICAL) {
			int top = group.getPaddingTop();
			for (int i = 0; i < group.getChildCount() && top < fold; ++i) {
				View child = group.getChildAt(i);
				if (child.getVisibility() != GONE) {
					MarginLayoutParams at = (MarginLayoutParams)
							child.getLayoutParams();
					top += at.topMargin;
					int bottom = top + child.getMeasuredHeight();
					if (top < fold && fold < bottom) {
						return top + uncut(child, fold - top);
					}
					top = bottom + at.bottomMargin;
				}
			}
			return fold;
		} else if (view instanceof TextView text &&
				!(view instanceof Button) && text.getLayout() != null) {
			int in = fold - text.getTotalPaddingTop();
			int line = text.getLayout().getLineForVertical(in);
			return in >= text.getLayout().getLineBottom(line) ? fold
					: line == 0 ? 0 : text.getTotalPaddingTop() +
					text.getLayout().getLineTop(line);
		}
		return 0;
	}

	private int dp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}

	private static int exactly(int size) {
		return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
	}

	/**
	 * Something else stands under the finger from now on: a second tap that
	 * comes as quick as one of a double tap is dropped.
	 */
	public void quiet() {
		quietUntil = SystemClock.uptimeMillis() +
				ViewConfiguration.getDoubleTapTimeout();
	}

	/** Whether what was touched at time is what stands there now. */
	public boolean stoodAt(long time) {
		return time >= quietUntil && time >= stoodAt;
	}

	/** Take whether it goes by itself: then a tap on it is none. */
	public void setGoes(boolean goes) {
		stoodAt = goes ? Long.MAX_VALUE : SystemClock.uptimeMillis();
	}

	// The shader is seen there, above the page or beside it.
	private boolean isShaders(float x, float y) {
		return beside ? x < plain.getX() &&
				(bar.getVisibility() != VISIBLE || y < bar.getY())
				: !acts && y < getRoomLeft();
	}

	// The shader gets what is meant for it.
	@Override
	public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			// By its own time: it may have waited for a busy app.
			dropped = event.getEventTime() < quietUntil;
			went = event.getEventTime() < stoodAt;
			if (!dropped && !went && isShaders(event.getX(), event.getY())) {
				return false;
			}
			held = !dropped;
		}
		if (dropped) {
			return true;
		}
		if (taps.onTouchEvent(event) && went) {
			event.setAction(MotionEvent.ACTION_CANCEL);
		}
		boolean taken = super.dispatchTouchEvent(event) || went;
		if (action == MotionEvent.ACTION_UP ||
				action == MotionEvent.ACTION_CANCEL) {
			held = false;
			listener.onLetGo();
		}
		return taken;
	}
}
