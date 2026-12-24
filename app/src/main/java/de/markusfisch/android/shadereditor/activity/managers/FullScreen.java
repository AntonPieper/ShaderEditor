package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.insets.ColorProtection;
import androidx.core.view.insets.ProtectionLayout;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.color.MaterialColors;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ControlPanel;

/**
 * Every point of the picture belongs to the shader: the toolbar, code,
 * drawer and sheets are in the one view that goes, and Android's bars with
 * it. The picture's view is not in that layout, and the window is laid out
 * under the bars, and into a cutout, with or without them, so its size and
 * time are not touched. A small bar at the top, with the way out, comes
 * and goes as FullScreenRules.Bar says, and Android's bars with it, on the
 * grey that Android puts behind bars that a stroke brought: it draws none
 * behind bars that an app shows. A
 * stroke from the screen's edge shows Android's bars over the picture for
 * a moment (developer.android.com/develop/ui/views/layout/immersive). The
 * shader gets the first such stroke whole; of a later one nothing, or a
 * short movement from the edge. A turn keeps it, by a view model, the end
 * of the process does not. Main thread only.
 */
public final class FullScreen {
	/** Saves and opens states, and has the answer the bar shows after. */
	interface Saving {
		/** Whether what runs remembers something. */
		boolean canSave();

		void save();

		/** Whether there is a state to open in what runs. */
		boolean canOpen();

		void open();

		/** Full screen begins: look whether there is one. */
		void look();

		/** A finger changes what runs. */
		void touched();

		@NonNull
		String answer();

		/** What can be done about the answer, or 0. */
		@StringRes
		int action();

		void act();
	}

	/** What a turn keeps. */
	public static final class State extends ViewModel {
		boolean active;
		final FullScreenRules.Bar bar = new FullScreenRules.Bar();
		// The code had the keyboard, or only the focus, when it went.
		boolean typing;
		boolean focused;
		// What else had it, as the button that led here, by its id.
		int focus = View.NO_ID;
		// What the shader that runs says, also while nothing runs yet
		// after a turn.
		@Nullable
		HostDirective.Orientation orientation;
	}

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final View picture;
	private final View bar;
	private final View barsGround;
	private final View leave;
	private final View adjust;
	private final TextView status;
	private final Button open;
	private final Button action;
	private final View hint;
	private final State state;
	private final WindowInsetsControllerCompat bars;
	private final Runnable limitPicture;
	private final Runnable toggleAdjust;
	private Runnable showError = () -> {
	};
	// Over everything else, which cannot be open while the picture is
	// alone but for a page to go back to: registered last, see registerBack.
	private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			back(false);
		}
	};
	private int endAction;
	private int saveAction;
	private int openAction;
	// Null where no shader can be saved.
	@Nullable
	private Saving saving;
	// When a button of the bar was tapped, 0 for never.
	private long tappedAt;
	@Nullable
	private Runnable afterFirst;
	@Nullable
	private CharSequence rate;

	public FullScreen(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull Runnable limitPicture,
			@NonNull Runnable toggleAdjust) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.limitPicture = limitPicture;
		this.toggleAdjust = toggleAdjust;
		picture = activity.findViewById(R.id.preview);
		bar = activity.findViewById(R.id.full_screen_bar);
		barsGround = groundBars();
		leave = bar.findViewById(R.id.full_screen_leave);
		adjust = bar.findViewById(R.id.full_screen_adjust);
		status = bar.findViewById(R.id.full_screen_status);
		open = bar.findViewById(R.id.full_screen_open);
		action = bar.findViewById(R.id.full_screen_action);
		hint = bar.findViewById(R.id.full_screen_hint);
		leave.setOnClickListener(v -> end());
		ViewCompat.setTooltipText(leave,
				activity.getText(R.string.full_screen_end));
		adjust.setOnClickListener(v -> toggleAdjust.run());
		ViewCompat.setTooltipText(adjust, activity.getText(R.string.adjust));
		ViewCompat.setAccessibilityPaneTitle(bar,
				activity.getText(R.string.full_screen));
		watchTouches();
		state = new ViewModelProvider(activity).get(State.class);
		Window window = activity.getWindow();
		// The window reaches into a cutout whether the bars are there or
		// not: by default it is pushed out of it once the status bar goes,
		// which would resize the picture (developer.android.com/develop/
		// ui/views/layout/display-cutout). EdgeToEdge 1.8 sets none.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			var attributes = window.getAttributes();
			attributes.layoutInDisplayCutoutMode =
					Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
							? WindowManager.LayoutParams
							.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
							: WindowManager.LayoutParams
							.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
			window.setAttributes(attributes);
		}
		bars = WindowCompat.getInsetsController(window, window.getDecorView());
		bars.setSystemBarsBehavior(WindowInsetsControllerCompat
				.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
		// Below where Android's bars are when they are there, also while
		// they are not, so that the bar never jumps; and outside a cutout.
		ViewCompat.setOnApplyWindowInsetsListener(bar, (v, insets) -> {
			place();
			return insets;
		});
	}

	// androidx's strips, only as far as a system bar is: none behind a
	// gesture line or a cutout. A bar at the side goes before the status
	// bar in the corner they share, as Android's own do.
	private ProtectionLayout groundBars() {
		ProtectionLayout ground =
				activity.findViewById(R.id.full_screen_bars_ground);
		int grey = ContextCompat.getColor(activity, R.color.se_bars_ground);
		ground.setProtections(Arrays.asList(
				new ColorProtection(WindowInsetsCompat.Side.TOP, grey),
				new ColorProtection(WindowInsetsCompat.Side.LEFT, grey),
				new ColorProtection(WindowInsetsCompat.Side.RIGHT, grey),
				new ColorProtection(WindowInsetsCompat.Side.BOTTOM, grey)));
		return ground;
	}

	// The shader's view gets every touch whole; this only looks on. A
	// touch on the bar ends there, without making it something to click.
	@SuppressLint("ClickableViewAccessibility")
	private void watchTouches() {
		bar.setOnTouchListener((v, event) -> true);
		// What the touch there is does beside: it takes the bar away, or it
		// may become a stroke of Android's.
		boolean[] took = {false};
		boolean[] atEdge = {false};
		picture.setOnTouchListener((v, event) -> {
			int action = event.getActionMasked();
			if (action == MotionEvent.ACTION_DOWN) {
				took[0] = false;
				atEdge[0] = isAtEdge(event);
			}
			took[0] |= state.active && touchBar(event);
			// A tap for the bar, or a stroke for Back, was not meant for the
			// shader, though it gets them.
			if (saving != null && action != MotionEvent.ACTION_CANCEL &&
					(event.getEventTime() - event.getDownTime() >=
							ViewConfiguration.getLongPressTimeout() ||
							action == MotionEvent.ACTION_POINTER_DOWN ||
							!took[0] && (!atEdge[0] ||
									action == MotionEvent.ACTION_UP))) {
				saving.touched();
			}
			return false;
		});
	}

	// Returns whether that changed the bar.
	private boolean touchBar(@NonNull MotionEvent event) {
		int action = event.getActionMasked();
		boolean changed = false;
		if (action == MotionEvent.ACTION_DOWN) {
			changed = state.bar.touchDown(isAtEdge(event));
		} else if (action == MotionEvent.ACTION_POINTER_DOWN &&
				!isAtEdge(event)) {
			// Also while a first finger rests at an edge.
			changed = state.bar.touchDown(false);
		} else if (action == MotionEvent.ACTION_UP) {
			changed = state.bar.touchUp();
		}
		// Only for a change: Android's bars that a first stroke showed
		// stay for the second, which is then Back.
		if (changed) {
			showBar();
		}
		return changed;
	}

	private boolean isAtEdge(@NonNull MotionEvent event) {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(picture);
		if (insets == null) {
			return false;
		}
		Insets edges = insets.getInsets(
				WindowInsetsCompat.Type.systemGestures());
		int finger = event.getActionIndex();
		float x = event.getX(finger);
		float y = event.getY(finger);
		return x < edges.left || y < edges.top ||
				x >= picture.getWidth() - edges.right ||
				y >= picture.getHeight() - edges.bottom;
	}

	// The root's insets: before Android 11 a view before this one may
	// have consumed what is handed on.
	private void place() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(bar);
		if (insets == null) {
			return;
		}
		Insets taken = insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.displayCutout());
		var params = (ViewGroup.MarginLayoutParams) bar.getLayoutParams();
		int side = bar.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen);
		int top = taken.top + bar.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_bar_top);
		int left = side + taken.left;
		int right = side + taken.right;
		if (params.leftMargin != left || params.topMargin != top ||
				params.rightMargin != right) {
			// The side the insets are on, whichever way the layout runs.
			params.setMargins(left, top, right, 0);
			bar.setLayoutParams(params);
		}
	}

	void setSaving(@NonNull Saving saving) {
		this.saving = saving;
	}

	/** Show what became of Save, until the next touch on the picture. */
	void answer() {
		state.bar.answer();
		showBar();
	}

	/** What runs changed: Save may come or go. */
	void refresh() {
		showStatus();
		describePicture();
	}

	/** Take what leads to the first error in the code. */
	public void setOnShowError(@NonNull Runnable showError) {
		this.showError = showError;
	}

	/**
	 * Back, or Escape where {@code byKey}: close the panel of controls,
	 * else call the bar, or leave where it is there.
	 */
	public void back(boolean byKey) {
		if (!state.active) {
			return;
		}
		if (state.bar.isAside()) {
			toggleAdjust.run();
			focus(adjust, byKey);
			return;
		}
		if (!state.bar.call()) {
			end();
			return;
		}
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		showBar();
		focus(leave, byKey);
	}

	// Keys and a screen reader go to it, once it is laid out: a screen
	// reader is taken only to what it asked for. Not to a button that is
	// gone by then, as Full screen or the bar may be: Android would.
	@SuppressLint("AccessibilityFocus")
	private void focus(@NonNull View button, boolean byKey) {
		bar.post(() -> {
			if (!button.isShown()) {
				return;
			}
			// Escape, unlike Tab, leaves the window in touch mode, which
			// refuses focus to a button. Back by touch must not end it.
			if (byKey) {
				button.requestFocusFromTouch();
			} else {
				button.requestFocus();
			}
			button.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
		});
	}

	/**
	 * Take whether the panel of controls is open: the bar stands aside for
	 * it, so that nothing else is over the picture.
	 */
	public void setAdjusting(boolean open) {
		if (open == state.bar.isAside()) {
			return;
		}
		state.bar.setAside(open);
		if (state.active) {
			showBar();
			if (!open) {
				focus(adjust, false);
			}
		}
	}

	/**
	 * Let panel stand over the picture until it closes, out of the layout
	 * that is hidden, and below the place of the bar, which an error brings.
	 */
	public void lift(@NonNull ControlPanel panel) {
		ViewGroup content = (ViewGroup) bar.getParent();
		var params = new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				Gravity.BOTTOM | Gravity.END);
		params.topMargin = ((ViewGroup.MarginLayoutParams)
				bar.getLayoutParams()).topMargin +
				((View) leave.getParent()).getMinimumHeight();
		panel.lift(content, content.indexOfChild(bar), params);
		// A screen reader hears that it is there; keys go on in it.
		ViewCompat.setAccessibilityPaneTitle(panel,
				activity.getText(R.string.adjust));
		panel.post(panel::requestFocus);
	}

	/**
	 * Register Back's callback. Callbacks added later are asked first, so
	 * this is called after every other callback of the screen is added.
	 */
	public void registerBack() {
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
	}

	/** Once the screen is made: after a turn the picture is alone again. */
	public void restore() {
		if (state.active) {
			show();
		} else {
			// Android may keep a request over the end of the process.
			holdOrientation();
		}
	}

	/**
	 * Take how what runs wants the screen held, null for any way. It is
	 * held only while the picture is alone.
	 */
	public void setOrientation(
			@Nullable HostDirective.Orientation orientation) {
		state.orientation = orientation;
		holdOrientation();
	}

	public boolean isActive() {
		return state.active;
	}

	/** Take the picture alone, from what is in sight now. */
	public void start() {
		if (state.active) {
			return;
		}
		CodeView code = editorFragment.findableCode();
		state.focused = code != null && code.hasFocus();
		state.typing = state.focused && SoftKeyboard.isOpen(code);
		View focus = screen().findFocus();
		state.focus = focus != null ? focus.getId() : View.NO_ID;
		SoftKeyboard.hide(activity, screen());
		state.active = true;
		state.bar.enter(ShaderEditorApp.preferences.fullScreenBarCalled());
		show();
		if (saving != null) {
			saving.look();
		}
	}

	/**
	 * As {@link #start()}, for somebody who did not ask for it: the bar
	 * with the way out is there. Afterwards runs once it ended, unless a
	 * turn came between.
	 */
	public void startFirst(@NonNull Runnable afterwards) {
		start();
		state.bar.enter(false);
		showBar();
		afterFirst = afterwards;
	}

	/** Give back what was in sight. */
	public void end() {
		if (!state.active) {
			return;
		}
		if (state.bar.isAside()) {
			toggleAdjust.run();
		}
		state.active = false;
		holdOrientation();
		back.setEnabled(false);
		bar.setVisibility(View.GONE);
		barsGround.setVisibility(View.INVISIBLE);
		screen().setVisibility(View.VISIBLE);
		ViewCompat.removeAccessibilityAction(picture, endAction);
		ViewCompat.removeAccessibilityAction(picture, saveAction);
		ViewCompat.removeAccessibilityAction(picture, openAction);
		saveAction = 0;
		openAction = 0;
		picture.setContentDescription(null);
		ViewCompat.setImportantForAccessibility(picture,
				ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
		bars.show(WindowInsetsCompat.Type.systemBars());
		limitPicture.run();
		SoftKeyboard.setReturning(activity.getWindow(), state.typing);
		if (state.focused) {
			// Now: giving up the orientation may make the screen again before
			// anything posted runs, and it saves whether the code had the
			// focus.
			editorFragment.focusCode();
		} else if (state.focus != View.NO_ID) {
			View focus = activity.findViewById(state.focus);
			if (focus != null) {
				focus.requestFocus();
			}
		}
		if (state.typing) {
			// Once the code is laid out again.
			screen().post(editorFragment::showKeyboard);
		}
		if (afterFirst != null) {
			afterFirst.run();
			afterFirst = null;
		}
	}

	/**
	 * Put Android's bars as ours is, where they came back without the user
	 * asking, as on Android 6 to 10 when the window gets the focus again.
	 */
	public void onWindowFocus() {
		if (state.active) {
			showSystemBars();
		}
	}

	/** Take the frame rate as the chip has it, null for none. */
	public void setRate(@Nullable CharSequence rate) {
		if (!TextUtils.equals(rate, this.rate)) {
			this.rate = rate;
			showStatus();
		}
	}

	/** Take how many errors the last build has. */
	public void setErrors(int errors) {
		if (errors != state.bar.errors()) {
			state.bar.setErrors(errors);
			if (state.active) {
				showBar();
				describePicture();
			}
		}
	}

	// What holds the toolbar, code, sheets and drawer: a child of the
	// content, and the coordinator in it or, where the drawer holds the
	// screen (NavigationDrawer.holdScreen), the drawer layout around it,
	// which takes touches of its own. Found when needed, as that moves it.
	private View screen() {
		View view = activity.findViewById(R.id.main_coordinator);
		View content = activity.findViewById(android.R.id.content);
		while (view.getParent() != content) {
			view = (View) view.getParent();
		}
		return view;
	}

	private void show() {
		back.setEnabled(true);
		screen().setVisibility(View.GONE);
		place();
		showBar();
		// One item, with one action, for a screen reader.
		describePicture();
		ViewCompat.setImportantForAccessibility(picture,
				ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_YES);
		endAction = ViewCompat.addAccessibilityAction(picture,
				activity.getString(R.string.full_screen_end),
				(v, args) -> {
					end();
					return true;
				});
		limitPicture.run();
		holdOrientation();
	}

	// Ours and Android's come and go together.
	private void showBar() {
		int visibility = state.bar.isShown() ? View.VISIBLE : View.GONE;
		bar.setVisibility(visibility);
		// Never gone, see its layout.
		barsGround.setVisibility(
				state.bar.isShown() ? View.VISIBLE : View.INVISIBLE);
		hint.setVisibility(state.bar.hasHint() ? View.VISIBLE : View.GONE);
		showStatus();
		showSystemBars();
	}

	private void showSystemBars() {
		if (state.bar.isShown()) {
			bars.show(WindowInsetsCompat.Type.systemBars());
		} else {
			bars.hide(WindowInsetsCompat.Type.systemBars());
		}
	}

	// Android keeps a request over a turn, and ignores it in split screen
	// and on screens of 600 dp and more (SPEC 5).
	private void holdOrientation() {
		int requested = FullScreenRules.requested(
				state.active ? state.orientation : null);
		if (activity.getRequestedOrientation() != requested) {
			activity.setRequestedOrientation(requested);
		}
	}

	// The rate, or the errors with what leads to them, or what became of
	// Save. A new text only where the words changed, and none while the bar
	// is away.
	private void showStatus() {
		if (!state.active || !state.bar.isShown()) {
			return;
		}
		boolean answers = saving != null && state.bar.isAnswered();
		String failed = answers ? null : failed();
		CharSequence text = answers ? saving.answer() : failed == null
				? rate != null ? rate : ""
				: failedAndShow(failed);
		// The rate changes all the time and is not said.
		ViewCompat.setAccessibilityLiveRegion(status, answers
				? ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
				: ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE);
		if (!TextUtils.equals(text, status.getText())) {
			status.setText(text);
		}
		status.setOnClickListener(failed == null ? null : v -> {
			end();
			// Once the code is laid out again.
			screen().post(showError);
		});
		status.setClickable(failed != null);
		status.setFocusable(failed != null);
		showAction(answers);
	}

	// Save, or in its place what can be done about its answer.
	private void showAction(boolean answers) {
		int label = answers ? saving.action()
				: saving != null && saving.canSave()
						? R.string.state_save_short : 0;
		open.setVisibility(!answers && saving != null && saving.canOpen()
				? View.VISIBLE : View.GONE);
		open.setOnClickListener(v -> tap(saving::open));
		action.setVisibility(label != 0 ? View.VISIBLE : View.GONE);
		if (label == 0) {
			return;
		}
		String text = activity.getString(label);
		if (!TextUtils.equals(text, action.getText())) {
			action.setText(text);
		}
		action.setOnClickListener(v -> tap(answers ? saving::act
				: saving::save));
	}

	// The second tap of two is not one on what took the button's place.
	private void tap(@NonNull Runnable does) {
		long now = SystemClock.uptimeMillis();
		if (now - tappedAt > ViewConfiguration.getDoubleTapTimeout()) {
			tappedAt = now;
			does.run();
		}
	}

	private CharSequence failedAndShow(@NonNull String failed) {
		String show = activity.getString(R.string.full_screen_show);
		var text = new SpannableString(failed + " \u00b7 " + show);
		text.setSpan(new ForegroundColorSpan(MaterialColors.getColor(status,
						androidx.appcompat.R.attr.colorPrimary)),
				text.length() - show.length(), text.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return text;
	}

	private void describePicture() {
		if (state.active) {
			String failed = failed();
			picture.setContentDescription(failed == null
					? activity.getString(R.string.full_screen)
					: activity.getString(R.string.full_screen_failed, failed));
			saveAction = offer(saveAction, saving != null && saving.canSave(),
					R.string.state_save_short, () -> saving.save());
			openAction = offer(openAction, saving != null && saving.canOpen(),
					R.string.nav_open, () -> saving.open());
		}
	}

	// The action of the picture for TalkBack, 0 for none.
	private int offer(int action, boolean offers, @StringRes int label,
			@NonNull Runnable does) {
		if (offers == (action != 0)) {
			return action;
		}
		ViewCompat.removeAccessibilityAction(picture, action);
		return !offers ? 0 : ViewCompat.addAccessibilityAction(picture,
				activity.getString(label), (v, args) -> {
					does.run();
					return true;
				});
	}

	@Nullable
	private String failed() {
		int errors = state.bar.errors();
		return errors > 0
				? activity.getResources().getQuantityString(
						R.plurals.full_screen_errors, errors, errors)
				: null;
	}
}
