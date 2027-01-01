package de.markusfisch.android.shadereditor.widget;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;

import com.google.android.material.snackbar.Snackbar;

import java.lang.ref.WeakReference;

import de.markusfisch.android.shadereditor.R;

/**
 * Reports the result of what the user did in a screen of the app: a
 * snackbar at the bottom, above the drawer's buttons, the extra keys
 * or the navigation bar.
 * One that offers to undo or do something is {@link #hold held}: until
 * the user does something it is replaced by no other, and what a build
 * reports waits {@link #after} it even then.
 */
public final class Message {
	// Long enough to be read, and to see what it did.
	private static final int HOLD_MILLIS = 10_000;

	// Weakly, as what its action holds is to go with it.
	private static WeakReference<Snackbar> held = new WeakReference<>(null);
	// The user did something since.
	private static boolean letGo;
	// What a build reported last, while it waits for the messages before it
	// to go, or null. Only a newer report takes its place.
	@Nullable
	private static Runnable waits;
	private static final Runnable END = Message::tellWaiting;
	// No view: a bar that waits for the one before has no window yet.
	private static final Handler MAIN = new Handler(Looper.getMainLooper());

	private Message() {
	}

	/**
	 * Show bar, which has an action or must be read, for ten seconds, and no
	 * other by itself until it goes or the user acts.
	 */
	public static void hold(@NonNull Snackbar bar) {
		held = new WeakReference<>(bar);
		letGo = false;
		bar.setDuration(HOLD_MILLIS).show();
		endWait();
	}

	/**
	 * While bar is there, give cover what it takes of the foot of code, so
	 * that the line being typed stays above it; 0 once it is gone.
	 */
	public static void keepClear(@NonNull Snackbar bar, @NonNull View code,
			@NonNull Consumer<Integer> cover) {
		View.OnLayoutChangeListener place = (v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			int[] of = new int[2];
			int[] at = new int[2];
			code.getLocationInWindow(of);
			v.getLocationInWindow(at);
			// Beside the code, as over the list in a wide window, it takes
			// nothing.
			boolean over = at[0] < of[0] + code.getWidth() &&
					at[0] + v.getWidth() > of[0];
			cover.accept(over
					? Math.max(0, of[1] + code.getHeight() - at[1])
					: 0);
		};
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onShown(Snackbar shown) {
				View view = shown.getView();
				// Material says so at the end of its animation, also of one
				// dismissed and taken out of the window meanwhile.
				if (!view.isAttachedToWindow()) {
					return;
				}
				view.addOnLayoutChangeListener(place);
				place.onLayoutChange(view, 0, 0, 0, 0, 0, 0, 0, 0);
			}

			@Override
			public void onDismissed(Snackbar gone, int event) {
				gone.getView().removeOnLayoutChangeListener(place);
				cover.accept(0);
			}
		});
	}

	/** Show text until it is read: OK takes it away, and no other does. */
	public static void stay(@NonNull Activity activity,
			@NonNull CharSequence text) {
		Snackbar bar = make(activity, text, Snackbar.LENGTH_INDEFINITE)
				.setAction(android.R.string.ok, v -> {
				});
		held = new WeakReference<>(bar);
		letGo = false;
		bar.show();
		endWait();
	}

	public static boolean isHeld() {
		return !letGo && stands();
	}

	/**
	 * Whether a held message other than own is there, touched or not: what
	 * comes by itself does not take its place.
	 */
	public static boolean holdsAnother(@Nullable Snackbar own) {
		return held.get() != own && stands();
	}

	/** Run then once no held message is there, at once where none is. */
	public static void whenFree(@NonNull Runnable then) {
		Snackbar bar = held.get();
		if (bar == null || !stands()) {
			then.run();
			return;
		}
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				// Another may have taken its place.
				MAIN.post(() -> whenFree(then));
			}
		});
	}

	private static boolean stands() {
		Snackbar bar = held.get();
		if (bar == null || !bar.isShownOrQueued()) {
			return false;
		}
		// Material keeps the one of a screen that was turned away for a
		// while yet.
		Activity activity = activity(bar.getContext());
		return activity == null || !activity.isDestroyed();
	}

	/**
	 * Run tell, which tells what a build reported if that still holds, now
	 * or once the held message and those that follow it are gone, also by
	 * its action, which may build nothing. Only the last one waits.
	 */
	public static void after(@Nullable Runnable tell) {
		waits = tell;
		if (stands()) {
			endWait();
		} else {
			tellWaiting();
		}
	}

	private static void tellWaiting() {
		Runnable tell = waits;
		waits = null;
		if (tell != null) {
			tell.run();
		}
	}

	// Before Android 10 a message with an action never goes by itself for a
	// screen reader: what waits comes some time after the last touch.
	private static void endWait() {
		Snackbar bar = held.get();
		if (waits != null && bar != null &&
				bar.getDuration() == Snackbar.LENGTH_INDEFINITE) {
			MAIN.removeCallbacks(END);
			MAIN.postDelayed(END, HOLD_MILLIS);
		}
	}

	/** The user did something: what follows may answer that. */
	public static void letGo() {
		letGo = true;
		endWait();
	}

	/**
	 * Take bar away. One that waits for the one before to go is not
	 * dismissed until it has come: Material has it come all the same, and
	 * may have forgotten it by then, so that nothing takes it down. It does
	 * not come where another one is shown meanwhile.
	 */
	public static void dismiss(@NonNull Snackbar bar) {
		if (!bar.isShownOrQueued() || bar.isShown()) {
			bar.dismiss();
			return;
		}
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onShown(Snackbar shown) {
				shown.dismiss();
			}
		});
	}

	public static void show(@NonNull Activity activity, @StringRes int text) {
		show(activity, activity.getText(text));
	}

	public static void show(@NonNull Activity activity,
			@NonNull CharSequence text) {
		if (!isHeld()) {
			make(activity, text, Snackbar.LENGTH_LONG).show();
		}
	}

	// In the screen view is in.
	public static void show(@NonNull View view, @StringRes int text) {
		if (!isHeld()) {
			make(view, view.getResources().getText(text),
					Snackbar.LENGTH_LONG).show();
		}
	}

	@NonNull
	public static Snackbar make(@NonNull View view,
			@NonNull CharSequence text, int duration) {
		Activity activity = activity(view.getContext());
		return activity != null
				? make(activity, text, duration)
				: whole(Snackbar.make(view, text, duration));
	}

	@Nullable
	private static Activity activity(Context context) {
		while (!(context instanceof Activity) &&
				context instanceof ContextWrapper wrapper) {
			context = wrapper.getBaseContext();
		}
		return context instanceof Activity activity ? activity : null;
	}

	// Material holds a message that waits for the one before it only
	// weakly, as isHeld() does: without this a garbage collection in that
	// moment drops it, and its Undo with it. The screen holds the last one
	// until it goes.
	private static void keep(@NonNull Snackbar bar) {
		Activity activity = activity(bar.getContext());
		if (activity == null) {
			return;
		}
		View screen = activity.getWindow().getDecorView();
		screen.setTag(R.id.message_kept, bar);
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				if (screen.getTag(R.id.message_kept) == dismissed) {
					MAIN.removeCallbacks(END);
					screen.setTag(R.id.message_kept, null);
					tellWaiting();
				}
			}
		});
	}

	@NonNull
	public static Snackbar make(@NonNull Activity activity,
			@NonNull CharSequence text, int duration) {
		Snackbar snackbar = whole(Snackbar.make(root(activity), text,
				duration));
		follow(snackbar, activity);
		stand(snackbar, activity);
		return snackbar;
	}

	/**
	 * Put bar above what stands at the foot of the screen, and keep it
	 * there: the keyboard, coming or going while it shows, moves the strip
	 * and swaps the row of the files for that of the keys.
	 */
	public static void follow(@NonNull Snackbar bar,
			@NonNull Activity activity) {
		bar.setAnchorView(anchor(activity));
		bar.setAnchorViewLayoutListenerEnabled(true);
		ViewTreeObserver.OnGlobalLayoutListener follow = () -> {
			View anchor = anchor(activity);
			if (anchor != bar.getAnchorView()) {
				bar.setAnchorView(anchor);
				bar.getView().requestLayout();
			}
		};
		bar.getView().addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
					@Override
					public void onViewAttachedToWindow(@NonNull View v) {
						v.getViewTreeObserver().addOnGlobalLayoutListener(follow);
					}

					@Override
					public void onViewDetachedFromWindow(@NonNull View v) {
						v.getViewTreeObserver().removeOnGlobalLayoutListener(follow);
					}
				});
	}

	/**
	 * Show all of bar's text instead of Material's two lines (one on a
	 * tablet). Only text that would fill more than half of the screen
	 * is cut, so that the code stays to be seen and the action stays
	 * on the screen. Every message of an action passes here, which also
	 * has it {@link #touchable read when touched} and as it appears, and
	 * {@link #uncover to be seen} over the picture alone.
	 */
	@NonNull
	public static Snackbar whole(@NonNull Snackbar bar) {
		touchable(bar);
		keep(bar);
		uncover(bar);
		// Polite, as Material has it, it waits until TalkBack has read all
		// the code, focused as the screen comes back, and any touch before
		// that drops it.
		ViewCompat.setAccessibilityLiveRegion(bar.getView(),
				ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE);
		TextView text = bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_text);
		int half = bar.getContext().getResources()
				.getDisplayMetrics().heightPixels / 2;
		return bar.setTextMaxLines(Math.max(2, half / text.getLineHeight()));
	}

	// Android composes no part of the window where only the SurfaceView of
	// the picture is, and finds those parts while it lays out. Material
	// shows a bar after that, so over a screen with nothing else it is
	// there, takes touches, and is not seen: have it looked at again.
	private static void uncover(@NonNull Snackbar bar) {
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onShown(Snackbar shown) {
				View view = shown.getView();
				ViewParent parent = view.getParent();
				if (parent != null) {
					parent.requestTransparentRegion(view);
				}
			}
		});
	}

	/**
	 * Have a screen reader read bar where it is touched. Material's bar
	 * takes touches but lets the hover of a touch exploration through to
	 * what lies under it, which then gets the focus.
	 */
	public static void touchable(@NonNull Snackbar bar) {
		bar.getView().setOnHoverListener((view, event) -> {
			view.onHoverEvent(event);
			return true;
		});
	}

	@NonNull
	private static View root(@NonNull Activity activity) {
		// The list of all shaders lies over the screen, the message over
		// both.
		View root = activity.findViewById(listFoot(activity) != null
				? android.R.id.content
				: R.id.main_coordinator);
		if (root == null) {
			root = activity.findViewById(R.id.content_frame);
		}
		return root != null
				? root
				: activity.findViewById(android.R.id.content);
	}

	// Over the list alone where that stands beside the shader: else it would
	// lie over the bar as well.
	private static void stand(@NonNull Snackbar bar,
			@NonNull Activity activity) {
		SheetPage page = activity.findViewById(R.id.shader_sheet);
		if (page != null && page.isBeside() && listFoot(activity) != null) {
			var params = (ViewGroup.MarginLayoutParams)
					bar.getView().getLayoutParams();
			params.leftMargin += page.getWidth() - page.getWide() -
					page.getInsetLeft();
			bar.getView().setLayoutParams(params);
			return;
		}
		// Sideways the controls stand at the end, as high as the screen.
		View controls = activity.findViewById(R.id.control_panel);
		if (controls != null && controls.isShown() && isLandscape(activity)) {
			var params = (ViewGroup.MarginLayoutParams)
					bar.getView().getLayoutParams();
			params.rightMargin += controls.getWidth();
			bar.getView().setLayoutParams(params);
		}
	}

	private static boolean isLandscape(@NonNull Activity activity) {
		return activity.getResources().getConfiguration().orientation ==
				Configuration.ORIENTATION_LANDSCAPE;
	}

	// What stands at the foot of the list of all shaders while that is in
	// front: "New", also while it has given way to a scroll, what can be done
	// with those chosen, or the ground of the bar and the keyboard.
	@Nullable
	private static View listFoot(@NonNull Activity activity) {
		View top = activity.findViewById(R.id.page_top);
		if (top == null || !top.isShown()) {
			return null;
		}
		View choosing = activity.findViewById(R.id.choosing_foot);
		if (choosing.isShown()) {
			return choosing;
		}
		View make = activity.findViewById(R.id.navigation_new);
		View field = activity.findViewById(R.id.navigation_search_bar);
		return make.getVisibility() != View.GONE &&
				field.getVisibility() != View.VISIBLE
				? make
				: activity.findViewById(R.id.page_foot);
	}

	// The strip behind the navigation bar grows with the keyboard, so
	// a message is above both; the extra keys are above that strip.
	@Nullable
	private static View anchor(@NonNull Activity activity) {
		View list = listFoot(activity);
		if (list != null) {
			return list;
		}
		// In Full screen the controls lie over the screen and its messages.
		View controls = activity.findViewById(R.id.control_panel);
		if (controls != null && controls.isShown() &&
				!isLandscape(activity)) {
			return controls;
		}
		// The uppermost at the foot: the sound, tuning, Find, the sound's
		// strip, the files, the row of the keys, the bar.
		for (int id : new int[]{R.id.sound_over, R.id.tuning_bar,
				R.id.find_bar, R.id.sound_strip, R.id.file_row,
				R.id.extra_keys,
				R.id.bar_room, R.id.navbar}) {
			View foot = activity.findViewById(id);
			if (foot != null && foot.getVisibility() == View.VISIBLE) {
				return foot;
			}
		}
		return null;
	}
}
