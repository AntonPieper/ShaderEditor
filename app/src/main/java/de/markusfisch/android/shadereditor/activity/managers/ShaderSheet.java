package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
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
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.SheetPicture;

/**
 * The bar at the foot and the sheet it becomes. Material's behaviour leads
 * the finger, the speed and where it comes to rest; from how far it is
 * open follow all places ({@link SheetPath}). A turn keeps it open. Main
 * thread only.
 */
final class ShaderSheet {
	interface Host {
		/** It began to open, or is closed again. */
		void onOpen(boolean open);

		/**
		 * It stands open, or no longer: the picture has its large place
		 * only then. Again when that place is another one.
		 */
		void onStands(boolean stands);

		/** What the large picture is tapped for. */
		void onPicture();
	}

	/** What a turn keeps. */
	public static final class Kept extends ViewModel {
		boolean open;
		boolean list;
	}

	private final AppCompatActivity activity;
	private final Host host;
	private final Kept kept;
	private final View sheet;
	private final BottomSheetBehavior<View> behavior;
	private final View bar;
	private final FileNameView barName;
	private final TextView barLine;
	private final SheetPicture picture;
	private final View pictureTap;
	private final NestedScrollView scroll;
	private final ViewGroup rest;
	private final View list;
	private final View more;
	private final View close;
	private final TextView name;
	private final TextView line;
	private final View code;
	private final View scrim;
	private final SheetContent content;
	private final boolean sideways;
	private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			back();
		}
	};
	private final SheetPath path;
	// Not at rest closed.
	private boolean open;
	// Nothing in it changes its size on the way: that waits for the end.
	private boolean moving;
	private boolean stands;
	private final List<Runnable> waiting = new ArrayList<>();
	private int barHeight;
	private int below;

	ShaderSheet(@NonNull AppCompatActivity activity, @NonNull Host host) {
		this.activity = activity;
		this.host = host;
		kept = new ViewModelProvider(activity).get(Kept.class);
		ViewGroup screen = activity.findViewById(R.id.main_coordinator);
		code = activity.findViewById(R.id.main_layout);
		scrim = new View(activity);
		scrim.setBackgroundColor(0xff000000);
		scrim.setAlpha(0);
		scrim.setVisibility(View.INVISIBLE);
		int at = screen.indexOfChild(code) + 1;
		screen.addView(scrim, at, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		sheet = activity.getLayoutInflater().inflate(R.layout.shader_sheet,
				screen, false);
		// Last: over the strip behind the navigation bar.
		screen.addView(sheet);
		bar = sheet.findViewById(R.id.shader_bar);
		barName = bar.findViewById(R.id.bar_name);
		barLine = bar.findViewById(R.id.bar_line);
		picture = sheet.findViewById(R.id.sheet_picture);
		pictureTap = sheet.findViewById(R.id.sheet_picture_tap);
		scroll = sheet.findViewById(R.id.sheet_scroll);
		rest = sheet.findViewById(R.id.sheet_rest);
		list = sheet.findViewById(R.id.sheet_list);
		View signs = sheet.findViewById(R.id.sheet_signs);
		close = signs.findViewById(R.id.sheet_close);
		more = signs.findViewById(R.id.sheet_more);
		name = rest.findViewById(R.id.sheet_name);
		line = rest.findViewById(R.id.sheet_line);
		sideways = activity.getResources().getConfiguration().orientation ==
				Configuration.ORIENTATION_LANDSCAPE;
		path = new SheetPath(sheet, scrim, sideways);
		picture.setOnPlaced(() -> {
			path.tint();
			if (stands) {
				host.onStands(true);
			}
		});
		content = new SheetContent(activity, sheet, this::close);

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
				path.lay(Math.max(0, Math.min(1, offset)));
			}
		});
		bar.findViewById(R.id.bar_names).setOnClickListener(v -> open());
		ViewCompat.replaceAccessibilityAction(
				bar.findViewById(R.id.bar_names), AccessibilityNodeInfoCompat
						.AccessibilityActionCompat.ACTION_CLICK,
				activity.getText(R.string.menu_btn), null);
		close.setOnClickListener(v -> back());
		more.setOnClickListener(v -> showList(true));
		ViewCompat.setTooltipText(more, more.getContentDescription());
		pictureTap.setOnClickListener(v -> host.onPicture());
		ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
			Insets bars = insets.getInsetsIgnoringVisibility(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			below = bars.bottom;
			setBarHeight(barHeight);
			path.pad(bars);
			return insets;
		});
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
		showList(kept.list, false);
		blockWhenClosed();
	}

	/**
	 * After a turn it is open again. Once Android gave the views what they
	 * keep: the behaviour closes there a sheet that was on its way.
	 */
	void restore() {
		if (kept.open) {
			path.lay(1);
			stands = true;
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
			opened(true);
			blockWhenClosed();
		}
	}

	@NonNull
	View bar() {
		return bar;
	}

	@NonNull
	SheetPicture picture() {
		return picture;
	}

	@NonNull
	SheetContent content() {
		return content;
	}

	boolean isOpen() {
		return open;
	}

	/** Take whether the bar is there; closed it goes with what is on it. */
	void setShown(boolean shown) {
		sheet.setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
	}

	/** Take the height of the bar, without what Android has below it. */
	void setBarHeight(int height) {
		barHeight = height;
		int peek = height + below;
		if (height > 0 && behavior.getPeekHeight() != peek) {
			behavior.setPeekHeight(peek);
		}
	}

	void setName(@NonNull CharSequence text) {
		barName.setName(text);
		if (!TextUtils.equals(text, name.getText())) {
			name.setText(text);
			((TextView) list.findViewById(R.id.list_name)).setText(text);
		}
	}

	/** Take the second line, in its colour. */
	void setLine(@Nullable CharSequence text, int color) {
		for (TextView view : new TextView[]{barLine, line,
				list.findViewById(R.id.list_line)}) {
			if (!TextUtils.equals(text == null ? "" : text, view.getText())) {
				view.setText(text);
			}
			view.setTextColor(color);
		}
	}

	/** Take the stored picture of what is open, null for none. */
	void setPicture(@Nullable Bitmap bitmap) {
		picture.setPicture(bitmap);
		content.setPicture(bitmap);
		path.tint();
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
		to(BottomSheetBehavior.STATE_EXPANDED);
	}

	void close() {
		to(BottomSheetBehavior.STATE_COLLAPSED);
	}

	/** Go one step back: the list, then the sheet; whether there was one. */
	boolean back() {
		if (!open) {
			return false;
		}
		if (kept.list) {
			showList(false);
		} else {
			close();
		}
		return true;
	}

	// Without animations it is there at once, which the behaviour, moving
	// the view itself, does not do: it finds the view in its place.
	private void to(int state) {
		boolean opens = state == BottomSheetBehavior.STATE_EXPANDED;
		if (opens && sheet.getVisibility() != View.VISIBLE) {
			return;
		}
		if (opens) {
			opened(true);
		} else {
			stand(false);
		}
		if (!animates() && sheet.isLaidOut()) {
			int top = opens ? 0 : ((View) sheet.getParent()).getHeight() -
					behavior.getPeekHeight();
			ViewCompat.offsetTopAndBottom(sheet, top - sheet.getTop());
			path.lay(opens ? 1 : 0);
		}
		behavior.setState(state);
	}

	private void settled(int state) {
		moving = state == BottomSheetBehavior.STATE_DRAGGING ||
				state == BottomSheetBehavior.STATE_SETTLING;
		stand(state == BottomSheetBehavior.STATE_EXPANDED);
		if (state == BottomSheetBehavior.STATE_EXPANDED) {
			path.lay(1);
			opened(true);
			blockWhenClosed();
			close.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED);
		} else if (state == BottomSheetBehavior.STATE_COLLAPSED) {
			path.lay(0);
			opened(false);
			blockWhenClosed();
		} else if (state == BottomSheetBehavior.STATE_DRAGGING) {
			opened(true);
		}
		if (!moving && !waiting.isEmpty()) {
			List<Runnable> changes = new ArrayList<>(waiting);
			waiting.clear();
			for (Runnable change : changes) {
				change.run();
			}
		}
	}

	private void stand(boolean now) {
		if (now != stands) {
			stands = now;
			host.onStands(now);
		}
	}

	private void opened(boolean opened) {
		kept.open = opened;
		back.setEnabled(opened);
		if (open == opened) {
			return;
		}
		open = opened;
		if (!opened) {
			showList(false, false);
		}
		scrim.setVisibility(opened ? View.VISIBLE : View.INVISIBLE);
		// The code under it is neither read out nor reached by keys.
		code.setImportantForAccessibility(opened
				? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
				: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
		host.onOpen(opened);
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
		scroll.setImportantForAccessibility(read);
		scroll.setDescendantFocusability(focus);
		pictureTap.setImportantForAccessibility(open
				? View.IMPORTANT_FOR_ACCESSIBILITY_YES
				: View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		pictureTap.setFocusable(open);
		pictureTap.setClickable(open);
	}

	private void showList(boolean shown) {
		showList(shown, animates());
	}

	private void showList(boolean shown, boolean fades) {
		kept.list = shown;
		if (shown) {
			content.showActs();
		}
		// The rest goes, so that the page is as long as what it shows.
		rest.setVisibility(shown ? View.GONE : View.VISIBLE);
		if (!sideways) {
			pictureTap.setVisibility(shown ? View.GONE : View.VISIBLE);
			picture.setVisibility(shown ? View.INVISIBLE : View.VISIBLE);
		}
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
	}

	boolean animates() {
		return Settings.Global.getFloat(activity.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
	}
}
