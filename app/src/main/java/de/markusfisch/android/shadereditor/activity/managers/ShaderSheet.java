package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.NestedScrollView;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.Motion;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.RateText;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * The bar at the foot and the sheet it becomes. Material's behaviour leads
 * the finger, the speed and where it comes to rest; from how far it is
 * open follow all places ({@link SheetPath}). A turn keeps it open. Main
 * thread only. It is one class because every step asks whether it is open,
 * moves or stands at the list, which parts of it would have to share.
 */
final class ShaderSheet {
	interface Host {
		/** It began to open, or is closed again. */
		void onOpen(boolean open);

		/** It comes in front of the code, or gives way to it. */
		void onFront(boolean sheet);

		/** It is open so far, 0 to 1. */
		void onPulled(float part);

		/** It began to move, or stands. */
		void onMoves(boolean moves);

		/** It hides the whole shader, or no longer. */
		void onCovered(boolean covered);

		/** The shader above or beside it was touched. */
		void onShader();

		/** What that does, for a screen reader. */
		@NonNull
		CharSequence sayShader();
	}

	/** Has the list of all shaders in the page. */
	interface PageHost {
		/** It is open at the shader, under which the list begins. */
		void onShader();

		/**
		 * It goes to the list, or stands there; told once an opening.
		 * again: it only stands there as before the screen was made anew.
		 */
		void onList(boolean again);

		/** The list is laid out and about to be seen, by no finger. */
		void onListShown();

		/** It stands at the list, wherever it came from. */
		void onListStands();

		/** It goes from the list to the shader, or closes. */
		void onLeaves();

		/** It is closed. */
		void onClosed();

		/** Back in the list: end the search, or go up; whether it did. */
		boolean back();
	}

	/** What a turn keeps. */
	public static final class Kept extends ViewModel {
		// The sheet is, at the shader or with what else can be done.
		boolean open;
		boolean list;
		// The list of all shaders is in front.
		boolean all;
	}

	private final AppCompatActivity activity;
	private final Host host;
	private final Kept kept;
	private final BottomSheetBehavior<View> behavior;
	private final View bar;
	private final FileNameView barName;
	private final RateText barLine;
	private final NestedScrollView scroll;
	private final ViewGroup rest;
	private final View list;
	private final View signs;
	private final View more;
	private final View close;
	private final FileNameView name;
	private final RateText line;
	private final View over;
	private final SheetContent content;
	private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			back();
		}
	};
	private final SheetPath path;
	// Not at rest closed.
	private boolean open;
	// The finger on the shader above came when the page stood.
	private boolean met;
	// Nothing in it changes its size on the way: that waits for the end.
	private boolean moving;
	private final List<Runnable> waiting = new ArrayList<>();
	private int barHeight;
	private int below;
	private Insets edges = Insets.NONE;
	private final SheetPage page;
	// The same.
	private final View sheet;
	@Nullable
	private PageHost pageHost;
	// Whether the foot of the screen is the bar's.
	private boolean shown = true;
	// The page has the window, as from when it stands open.
	private boolean raised;
	private boolean scrolling;
	// The page told its host of the list since it opened.
	private boolean listed;
	// While the screen made anew is brought back to where it stood.
	private boolean restoring;

	ShaderSheet(@NonNull AppCompatActivity activity, @NonNull Host host) {
		this.activity = activity;
		this.host = host;
		kept = new ViewModelProvider(activity).get(Kept.class);
		ViewGroup screen = activity.findViewById(R.id.main_coordinator);
		over = new View(activity);
		over.setId(R.id.sheet_shader);
		// With a size at once when it comes, or a finger is through it.
		over.setVisibility(View.INVISIBLE);
		int at = screen.indexOfChild(
				activity.findViewById(R.id.main_layout)) + 1;
		screen.addView(over, at, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		page = (SheetPage) activity.getLayoutInflater().inflate(
				R.layout.shader_sheet, screen, false);
		sheet = page;
		// Last: over the strip behind the navigation bar.
		screen.addView(sheet);
		signs = activity.getLayoutInflater().inflate(R.layout.sheet_signs,
				screen, false);
		screen.addView(signs);
		// Measured after the page, which says where the folder stands.
		((CoordinatorLayout.LayoutParams) signs.getLayoutParams()).setBehavior(
				new CoordinatorLayout.Behavior<View>() {
			@Override
			public boolean layoutDependsOn(@NonNull CoordinatorLayout parent,
					@NonNull View child, @NonNull View on) {
				return on == page;
			}
		});
		// The upper end of the sheet reaches over it.
		screen.setClipChildren(false);
		bar = sheet.findViewById(R.id.shader_bar);
		barName = bar.findViewById(R.id.bar_name);
		barLine = bar.findViewById(R.id.bar_line);
		scroll = sheet.findViewById(R.id.sheet_scroll);
		rest = page.find(R.id.sheet_rest);
		list = sheet.findViewById(R.id.sheet_list);
		close = signs.findViewById(R.id.sheet_close);
		more = signs.findViewById(R.id.sheet_more);
		name = rest.findViewById(R.id.sheet_name);
		name.setWraps(true);
		line = rest.findViewById(R.id.sheet_line);
		path = new SheetPath(page, over, signs,
				activity.findViewById(R.id.preview));
		content = new SheetContent(activity, page, signs, this::close);

		behavior = BottomSheetBehavior.from(sheet);
		behavior.setHideable(false);
		behavior.setGestureInsetBottomIgnored(true);
		behavior.addBottomSheetCallback(
				new BottomSheetBehavior.BottomSheetCallback() {
			@Override
			public void onStateChanged(@NonNull View view, int state) {
				settled(state);
			}

			@Override
			public void onSlide(@NonNull View view, float offset) {
				lay(Math.max(0, Math.min(1, offset)));
			}
		});
		bar.findViewById(R.id.bar_names).setOnClickListener(v -> {
			if (open && !moving) {
				goToShader();
			} else {
				open();
			}
		});
		sayWhatTheNameOpens(R.string.menu_btn);
		close.setOnClickListener(v -> back());
		more.setOnClickListener(v -> showList(true));
		ViewCompat.setTooltipText(more, more.getContentDescription());
		over.setOnClickListener(v -> {
			if (isAtList()) {
				// Beside the list it stands for the name.
				goToShader();
			} else {
				host.onShader();
			}
		});
		// For fingers and screen readers. From Android 8 on what takes a click
		// takes the keys as well, and this has the whole window: the bar has
		// keys for both.
		over.setFocusable(false);
		// Only a tap is one: a pull that ends on it is none.
		var taps = new GestureDetector(activity,
				new GestureDetector.SimpleOnGestureListener() {
			@Override
			public boolean onSingleTapUp(@NonNull MotionEvent event) {
				return over.performClick();
			}
		});
		taps.setIsLongpressEnabled(false);
		over.setOnTouchListener((v, event) -> {
			if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
				met = page == null || page.stoodAt(event.getEventTime());
			}
			if (met) {
				taps.onTouchEvent(event);
			}
			return true;
		});
		ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
			Insets bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			below = bars.bottom;
			setBarHeight(barHeight);
			path.pad(bars);
			edges = bars;
			page.setBars(bars, barHeight);
			page.setKeyboard(SystemBarMetrics.bottomInset(v, insets));
			limitHeight();
			return insets;
		});
		setUpPage();
		showList(kept.list, false);
		blockWhenClosed();
	}

	private void sayWhatTheNameOpens(int label) {
		ViewCompat.replaceAccessibilityAction(
				bar.findViewById(R.id.bar_names), AccessibilityNodeInfoCompat
						.AccessibilityActionCompat.ACTION_CLICK,
				activity.getText(label), null);
	}

	private void goToShader() {
		page.toShader(Motion.animates(sheet));
		stood();
	}

	private void setUpPage() {
		page.setListener(new SheetPage.Listener() {
			@Override
			public void onScrolled() {
				path.scrolled();
				cover();
			}

			@Override
			public void onStands() {
				path.stands();
				stood();
				if (isAtList()) {
					pageHost.onListStands();
				}
			}

			@Override
			public void onScrolling(boolean scrolls) {
				scrolling = scrolls;
				tellMoves();
			}

			@Override
			public void onLetGo() {
				size();
			}

			@Override
			public void onBegins(int left) {
				path.setBegins(left);
			}
		});
		sheet.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			// The room may be another.
			setBarHeight(barHeight);
			cover();
		});
	}

	/** Take who has the list of all shaders in the page. */
	void setPageHost(@NonNull PageHost pageHost) {
		this.pageHost = pageHost;
	}

	@NonNull
	SheetPage page() {
		return page;
	}

	/** Whether the list of all shaders is what the open sheet shows. */
	boolean isAtList() {
		return open && page.isAtList();
	}

	/** Whether the list is what one looks at, beside the shader. */
	boolean isListBeside() {
		return page.isBeside() && isAtList();
	}

	/** Open the page at the list, where that was left; open, go there. */
	void openList() {
		if (kept.list) {
			showList(false, false);
		}
		if (open && moving && isAtList()) {
			to(BottomSheetBehavior.STATE_EXPANDED);
			return;
		}
		if (open) {
			page.toList(Motion.animates(sheet) && !moving);
			stood();
			pageHost.onListStands();
			return;
		}
		page.toList(false);
		opened(true);
		path.setOpen(true);
		raised = true;
		limitHeight();
		stood();
		page.setGoes(true);
		// Once it is as high as it will be.
		OneShotPreDrawListener.add(sheet, () -> {
			if (isAtList()) {
				pageHost.onListShown();
				to(BottomSheetBehavior.STATE_EXPANDED);
			} else {
				page.setGoes(false);
				if (open) {
					to(BottomSheetBehavior.STATE_EXPANDED);
				}
			}
		});
	}

	// The page is at the shader, or in the list: what follows from that.
	private void stood() {
		boolean leaves = kept.all && !isAtList();
		kept.all = isAtList();
		kept.open = open && !kept.all;
		sayWhatTheNameOpens(kept.all ? R.string.shader : R.string.menu_btn);
		over.setContentDescription(kept.all ? activity.getText(R.string.shader)
				: host.sayShader());
		setBarHeight(barHeight);
		// In the list no pull but the list's own closes it.
		behavior.setDraggable(!isAtList());
		cover();
		if (leaves) {
			pageHost.onLeaves();
		}
		if (kept.all) {
			blockWhenClosed();
			if (!listed) {
				listed = true;
				pageHost.onList(restoring);
			}
		}
	}

	// As high as the window only while it stands open: closed it would lie
	// over the code. A finger still on it would be elsewhere in a new box.
	private void size() {
		if (moving || page.isHeld()) {
			return;
		}
		if (!open && page.isAtList()) {
			page.toShader(false);
		}
		if (raised != open) {
			raised = open;
			limitHeight();
		}
		setBarHeight(barHeight);
	}

	private void tellMoves() {
		host.onMoves(moving || scrolling);
	}

	/**
	 * After a turn it is open again, after the end of the process closed,
	 * whatever the behaviour made of what Android kept of its views.
	 */
	void restore() {
		boolean all = kept.all;
		if (kept.open || all) {
			restoring = true;
			if (all) {
				showList(false, false);
				page.toList(false);
			}
			lay(1);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
			opened(true);
			blockWhenClosed();
			path.setOpen(true);
			size();
			stood();
			if (!kept.all) {
				pageHost.onShader();
			}
			restoring = false;
		} else {
			behavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
		}
	}

	/** After what the sheet lies over, as Back asks the last first. */
	void registerBack() {
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
	}

	@NonNull
	View bar() {
		return bar;
	}

	@NonNull
	SheetContent content() {
		return content;
	}

	boolean isOpen() {
		return open;
	}

	/** Take whether the bar is there; hidden on its way it goes back. */
	void setShown(boolean shown) {
		this.shown = shown;
		showFoot();
	}

	// The list stays: its field brings a keyboard, and it opens over what
	// stands in the bar's place.
	private void showFoot() {
		boolean shown = this.shown || isAtList();
		boolean cut = !shown && moving && sheet.getVisibility() == View.VISIBLE;
		sheet.setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
		if (cut) {
			close();
		}
	}

	/** Take the height of the bar, without what Android has below it. */
	void setBarHeight(int height) {
		barHeight = height;
		int peek = height + below;
		page.setBars(edges, height);
		// Down to the bar goes its name, and with the list all of it.
		peek += raised && !page.isAtList() ? page.getRoom() : 0;
		if (height > 0 && behavior.getPeekHeight() != peek) {
			behavior.setPeekHeight(peek);
		}
		path.setWay(((View) sheet.getParent()).getHeight() - peek);
	}

	/** Take the name in the bar, which may be of a shader still read. */
	void setBarName(@NonNull CharSequence text) {
		// The same again would lay the bar out, also while it is dragged.
		if (!text.toString().equals(barName.getName())) {
			barName.setName(text);
		}
	}

	/** Take the name of what is open, over what can be done with it. */
	void setName(@NonNull CharSequence text) {
		name.setName(text);
		((TextView) list.findViewById(R.id.list_name)).setText(text);
	}

	/**
	 * Take the second line and what of it the bar says, in its colour; said
	 * and after as {@link RateText#say} takes them.
	 */
	void setLine(@Nullable CharSequence text, @Nullable CharSequence barText,
			@Nullable String said, @Nullable String after,
			@Nullable String tried, int color,
			boolean rate) {
		for (RateText view : new RateText[]{barLine, line,
				list.findViewById(R.id.list_line)}) {
			view.setTried(tried);
			view.say(view == barLine ? barText : text, said, after, rate);
			view.setTextColor(color);
		}
	}

	/** Take the stored picture of what is open, null for none. */
	void setPicture(@Nullable Bitmap bitmap) {
		path.setPicture(bitmap);
		atRest(() -> path.setOpen(open));
	}

	/** Run change, which may lay the sheet out, once it is at rest. */
	void atRest(@NonNull Runnable change) {
		if (moving) {
			waiting.add(change);
		} else {
			change.run();
		}
	}

	void open() {
		page.quiet();
		to(BottomSheetBehavior.STATE_EXPANDED);
	}

	void close() {
		// A finger or a fling that ends before the sheet has gone a pixel
		// would make it open for the behaviour, which moves it all the same.
		scroll.stopNestedScroll(ViewCompat.TYPE_TOUCH);
		scroll.stopNestedScroll(ViewCompat.TYPE_NON_TOUCH);
		if (open) {
			page.quiet();
			page.stopScroll();
			if (page.share() > 0 && page.share() < 1) {
				// Between the two it goes as from the shader.
				page.toShader(false);
			}
			stood();
			host.onCovered(false);
			if (behavior.getState() ==
					BottomSheetBehavior.STATE_COLLAPSED) {
				// Told to open, and not begun to.
				host.onFront(false);
				settled(BottomSheetBehavior.STATE_COLLAPSED);
				return;
			}
		}
		to(BottomSheetBehavior.STATE_COLLAPSED);
	}

	/** Go one step back: the list, then the sheet; whether there was one. */
	boolean back() {
		if (!open) {
			return false;
		}
		if (kept.list) {
			showList(false);
		} else if (!isAtList() || !pageHost.back()) {
			close();
		}
		return true;
	}

	// Without animations it is there at once, which the behaviour, moving
	// the view itself, does not do: it finds the view in its place.
	private void to(int state) {
		boolean opens = state == BottomSheetBehavior.STATE_EXPANDED;
		if (!opens) {
			host.onFront(false);
			// Also for a turn that comes while it still goes.
			kept.open = kept.all = false;
		} else if (sheet.getVisibility() == View.VISIBLE) {
			opened(true);
		} else {
			return;
		}
		if (!Motion.animates(sheet) && sheet.isLaidOut()) {
			int top = opens
					? behavior.getExpandedOffset()
					: ((View) sheet.getParent()).getHeight() -
							behavior.getPeekHeight();
			ViewCompat.offsetTopAndBottom(sheet, top - sheet.getTop());
			lay(opens ? 1 : 0);
		}
		if (page.isLaidOut() && behavior.getState() != state) {
			page.setGoes(true);
		}
		behavior.setState(state);
	}

	private void settled(int state) {
		moving = state == BottomSheetBehavior.STATE_DRAGGING ||
				state == BottomSheetBehavior.STATE_SETTLING;
		tellMoves();
		page.setGoes(state == BottomSheetBehavior.STATE_SETTLING);
		if (state == BottomSheetBehavior.STATE_EXPANDED) {
			lay(1);
			opened(true);
			blockWhenClosed();
			if (!isAtList()) {
				close.sendAccessibilityEvent(
						AccessibilityEvent.TYPE_VIEW_FOCUSED);
			}
		} else if (state == BottomSheetBehavior.STATE_COLLAPSED) {
			lay(0);
			opened(false);
			blockWhenClosed();
		} else if (state == BottomSheetBehavior.STATE_DRAGGING) {
			opened(true);
		}
		if (!moving) {
			path.setOpen(open);
			size();
			if (open && !listed && !kept.list) {
				pageHost.onShader();
			}
		}
		while (!moving && !waiting.isEmpty()) {
			waiting.remove(0).run();
		}
	}

	// Nobody finds the shader's own button while the list hides it.
	private void cover() {
		boolean covers = path.covers();
		over.setVisibility(open && !covers ? View.VISIBLE : View.INVISIBLE);
		host.onCovered(covers);
	}

	private void lay(float part) {
		path.lay(part);
		host.onPulled(part);
		cover();
	}

	private void opened(boolean opened) {
		back.setEnabled(opened);
		host.onFront(opened);
		kept.open = opened && !kept.all;
		if (open == opened) {
			return;
		}
		open = opened;
		if (!opened) {
			showList(false, false);
		}
		cover();
		host.onOpen(opened);
		over.setContentDescription(host.sayShader());
		if (!opened) {
			listed = false;
			page.toShader(false);
			stood();
			// The rows under the shader were read as well.
			pageHost.onClosed();
		}
		showFoot();
	}

	// What lies under the bar is there for the behaviour, which looks for
	// a list to scroll as it lays the sheet out, and for nobody else.
	private void blockWhenClosed() {
		int read = open
				? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
				: View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
		int focus = open
				? ViewGroup.FOCUS_AFTER_DESCENDANTS
				: ViewGroup.FOCUS_BLOCK_DESCENDANTS;
		for (int id : new int[]{R.id.sheet_scroll, R.id.navigation_lists}) {
			ViewGroup all = sheet.findViewById(id);
			all.setImportantForAccessibility(read);
			all.setDescendantFocusability(focus);
		}
	}

	private void showList(boolean shown) {
		showList(shown, Motion.animates(sheet));
	}

	private void showList(boolean shown, boolean fades) {
		kept.list = shown;
		int top = top();
		if (shown) {
			content.showActs();
		}
		// The rest goes, so that the page is as long as what it shows.
		page.setActs(shown);
		list.setVisibility(shown ? View.VISIBLE : View.GONE);
		more.setVisibility(shown ? View.INVISIBLE : View.VISIBLE);
		scroll.scrollTo(0, 0);
		View comes = shown ? list : rest;
		comes.animate().cancel();
		comes.setAlpha(fades ? 0 : 1);
		if (fades) {
			comes.animate().alpha(1).setDuration(200);
		}
		path.setList(shown);
		limitHeight();
		if (fades && !page.isBeside()) {
			// Laid out once at its new height, and moved there.
			OneShotPreDrawListener.add(sheet, () -> {
				sheet.setTranslationY(top - top());
				sheet.animate().translationY(0).setDuration(250);
			});
		}
	}

	// Where what it shows begins, under the room for the shader.
	private int top() {
		return sheet.getTop() + page.getRoom();
	}

	// The rest leaves the shader its room, and the list the signs above it.
	private void limitHeight() {
		if (page.isBeside()) {
			// It has all of it, and the list as well.
			return;
		}
		int height = activity.getResources().getDisplayMetrics().heightPixels;
		int first = Math.round(height * .7f);
		int most = kept.list
				? height - signs.getPaddingTop() -
						close.getLayoutParams().height
				: raised ? -1 : first;
		page.setRaised(raised && !kept.list, first);
		if (behavior.getMaxHeight() != most) {
			behavior.setMaxHeight(most);
		}
		int least = kept.list ? most : 0;
		if (scroll.getMinimumHeight() != least) {
			scroll.setMinimumHeight(least);
		}
	}
}
