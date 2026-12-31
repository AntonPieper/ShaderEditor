package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.os.Build;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.BarsGround;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * Every point of the picture belongs to the shader: the toolbar, code,
 * drawer and sheets are in the one view that goes, and Android's bars with
 * it, but for the line of gesture navigation: with all bars away the first
 * stroke from an edge would only bring them, and go to the shader, and only
 * the second would be Back. The picture's view is not in that layout, and the window is laid out
 * under the bars, and into a cutout, with or without them, so its size and
 * time are not touched. A small bar with the way out comes
 * and goes as FullScreenRules.Bar says, and Android's bars with it, on the
 * grey that Android puts behind bars that a stroke brought: it draws none
 * behind bars that an app shows. The bar itself is the frame's
 * ({@link FullScreenBar}). With
 * buttons, a stroke from the screen's edge shows Android's bars over the
 * picture for a moment (developer.android.com/develop/ui/views/layout/
 * immersive); the shader gets the first such stroke whole. With gestures,
 * a stroke from a side is Back at once, and the preview, only here, holds
 * such a touch back from the shader while Android may take it. A turn
 * keeps it, by a view model, the end of the process does not. Main thread
 * only.
 */
public final class FullScreen {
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
		// Android's navigation is by gestures, as last seen. Before
		// Android 11 bars that are away do not say.
		boolean gestures;
		// The name of the film to make once the picture stands as the
		// shader wants it held.
		@Nullable
		String film;
	}

	// For the turn a shader asks for to come. Android does not say that it
	// will not, as in split screen.
	private static final int TURN_MILLIS = 2000;

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ShaderView picture;
	private final FullScreenBar bar;
	private final BarsGround barsGround;
	private final State state;
	private final WindowInsetsControllerCompat bars;
	private final Runnable limitPicture;
	private final Runnable toggleAdjust;
	private final Filming filming;
	private Runnable showError = () -> {
	};
	private Runnable onStart = () -> {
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
	private int adjustAction;
	private boolean adjusts;
	private boolean offered;
	// Whether this screen, new after a turn, has drawn a picture.
	private boolean drawn;
	@Nullable
	private Runnable afterFirst;
	@Nullable
	private CharSequence rate;

	public FullScreen(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull FullScreenBar bar,
			@NonNull Runnable limitPicture,
			@NonNull Runnable toggleAdjust) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.bar = bar;
		this.limitPicture = limitPicture;
		this.toggleAdjust = toggleAdjust;
		picture = activity.findViewById(R.id.preview);
		filming = new Filming(activity, picture);
		barsGround = activity.findViewById(R.id.full_screen_bars_ground);
		barsGround.setBelow(bar.needsGroundBelow());
		bar.setActions(this::end, toggleAdjust, () -> {
			end();
			// Once the code is laid out again.
			bar.screen().post(showError);
		});
		watchTouches();
		state = new ViewModelProvider(activity).get(State.class);
		// The user may change the kind of navigation at any time. Posted:
		// the insets are still being handed on.
		barsGround.setOnInsets(() -> picture.post(() -> {
			if (state.active && readNavigation()) {
				showSystemBars();
			}
		}));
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
	}

	// The shader's view gets every touch whole; this only looks on.
	@SuppressLint("ClickableViewAccessibility")
	private void watchTouches() {
		picture.setOnTouchListener((v, event) -> {
			if (state.active) {
				touchBar(event);
			}
			return false;
		});
		// A touch held at a side counts as it goes on to the shader, but not
		// one that went the way of Back: Android, when busy, may send Back
		// after it, which then finds the bar and leaves.
		picture.setOnHandedOn(sideways -> {
			if (!sideways && state.active && state.bar.touchUp()) {
				showBar();
			}
		});
	}

	private void touchBar(@NonNull MotionEvent event) {
		int action = event.getActionMasked();
		boolean changed = false;
		if (action == MotionEvent.ACTION_DOWN) {
			changed = state.bar.touchDown(isAtEdge(event));
		} else if (action == MotionEvent.ACTION_POINTER_DOWN &&
				!isAtEdge(event)) {
			// Also while a first finger rests at an edge.
			changed = state.bar.touchDown(false);
		} else if (action == MotionEvent.ACTION_UP) {
			changed = !picture.holdsTouch() && state.bar.touchUp();
		}
		// Only for a change: Android's bars that a first stroke showed
		// stay for the second, which is then Back.
		if (changed) {
			showBar();
		}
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

	/** Take what runs each time {@link #start()} has taken the picture. */
	public void setOnStart(@NonNull Runnable onStart) {
		this.onStart = onStart;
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
		if (!state.active || bar.closeOver()) {
			return;
		}
		if (state.bar.isAside()) {
			toggleAdjust.run();
			focus(bar.adjust(), byKey);
			return;
		}
		if (!state.bar.call()) {
			end();
			return;
		}
		ShaderEditorApp.preferences.setFullScreenBarCalled();
		showBar();
		focus(bar.leave(), byKey);
	}

	// Keys and a screen reader go to it, once it is laid out: a screen
	// reader is taken only to what it asked for. Not to a button that is
	// gone by then, as the bar may be: Android would. Nor once Full screen
	// ended: the code has its focus back, and the bar's button stands there.
	private void focus(@NonNull View button, boolean byKey) {
		picture.post(() -> {
			if (!state.active || !button.isShown()) {
				return;
			}
			// Escape, unlike Tab, leaves the window in touch mode, which
			// refuses focus to a button. Back by touch must not end it.
			if (byKey) {
				button.requestFocusFromTouch();
			} else {
				button.requestFocus();
			}
			tell(button);
		});
	}

	@SuppressLint("AccessibilityFocus")
	private static void tell(@NonNull View button) {
		if (button.isShown()) {
			button.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
		}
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
				focus(bar.adjust(), false);
			}
		} else if (!open) {
			// The code has the keys again; a screen reader goes on where
			// it opened the panel.
			picture.post(() -> tell(bar.adjust()));
		}
	}

	/** Take whether what runs has controls: an action of the picture. */
	public void setAdjusts(boolean adjusts) {
		this.adjusts = adjusts;
		offerAdjust();
	}

	// A screen reader reaches the bar only once it is called.
	private void offerAdjust() {
		boolean offers = state.active && adjusts;
		if (offers == offered) {
			return;
		}
		offered = offers;
		if (offers) {
			adjustAction = ViewCompat.addAccessibilityAction(picture,
					activity.getText(R.string.adjust), (v, args) -> {
						if (!state.bar.isAside()) {
							toggleAdjust.run();
						}
						return true;
					});
		} else {
			ViewCompat.removeAccessibilityAction(picture, adjustAction);
		}
	}

	/**
	 * Let panel stand over the picture until it closes.
	 */
	public void lift(@NonNull ControlPanel panel) {
		bar.lift(panel);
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
		View focus = bar.screen().findFocus();
		state.focus = focus != null ? focus.getId() : View.NO_ID;
		SoftKeyboard.hide(activity, bar.screen());
		state.active = true;
		state.bar.enter(ShaderEditorApp.preferences.fullScreenBarCalled());
		show();
		onStart.run();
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

	/**
	 * Film the picture alone, touched as one likes, in a file called name:
	 * {@link Filming#setOnFilm}. Says so where it cannot. A turn ends a
	 * film, so the one that a shader asks for comes first.
	 */
	public void film(@NonNull String name) {
		start();
		state.film = name;
		beginFilm(false);
	}

	/** Once a build has drawn its first picture, or an earlier one runs on. */
	public void onDrawn() {
		drawn = true;
		beginFilm(false);
	}

	/** Once the app is left, which ends a film: none begins on return. */
	public void onLeft() {
		state.film = null;
	}

	/** Once a build failed. */
	public void onFailed() {
		if (!drawn && state.film != null) {
			// Nothing is there to film.
			state.film = null;
			filming.say(Film.Problem.FAILED);
		}
	}

	private void beginFilm(boolean anyway) {
		String name = state.film;
		if (name == null || !drawn) {
			return;
		} else if (!anyway && !FullScreenRules.isHeld(state.orientation,
				activity.getResources().getConfiguration().orientation)) {
			picture.postDelayed(() -> {
				// Else the screen after the turn has it.
				if (activity.getLifecycle().getCurrentState().isAtLeast(
						Lifecycle.State.STARTED)) {
					beginFilm(true);
				}
			}, TURN_MILLIS);
			return;
		}
		state.film = null;
		filming.start(name);
	}

	@NonNull
	public Filming filming() {
		return filming;
	}

	/** Give back what was in sight. */
	public void end() {
		if (!state.active) {
			return;
		}
		if (state.bar.isAside()) {
			toggleAdjust.run();
		}
		state.film = null;
		filming.end();
		state.active = false;
		picture.holdAtSides(false);
		holdOrientation();
		back.setEnabled(false);
		bar.end();
		barsGround.setVisibility(View.INVISIBLE);
		bar.showScreen(true);
		ViewCompat.removeAccessibilityAction(picture, endAction);
		offerAdjust();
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
			bar.screen().post(editorFragment::showKeyboard);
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

	private void show() {
		back.setEnabled(true);
		bar.showScreen(false);
		bar.place();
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
		offerAdjust();
		limitPicture.run();
		holdOrientation();
	}

	// Ours and Android's come and go together.
	private void showBar() {
		bar.show(state.bar.isShown(), state.bar.hasHint());
		barsGround.setVisibility(
				state.bar.isShown() ? View.VISIBLE : View.INVISIBLE);
		showStatus();
		showSystemBars();
	}

	private void showSystemBars() {
		readNavigation();
		// Only with the picture alone does a Back stroke leave no mark.
		picture.holdAtSides(state.active && state.gestures);
		if (state.bar.isShown()) {
			bars.show(WindowInsetsCompat.Type.systemBars());
		} else if (state.gestures) {
			bars.hide(WindowInsetsCompat.Type.statusBars());
			// Hidden if it had buttons until now.
			bars.show(WindowInsetsCompat.Type.navigationBars());
		} else {
			bars.hide(WindowInsetsCompat.Type.systemBars());
		}
	}

	// Returns whether the kind of navigation is another than thought.
	private boolean readNavigation() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(picture);
		if (insets == null) {
			return false;
		}
		int tappable = WindowInsetsCompat.Type.tappableElement();
		boolean gestures;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			gestures = FullScreenRules.byGestures(
					insets.getInsetsIgnoringVisibility(tappable));
		} else if (insets.isVisible(
				WindowInsetsCompat.Type.navigationBars())) {
			gestures = FullScreenRules.byGestures(insets.getInsets(tappable));
		} else {
			return false;
		}
		if (gestures == state.gestures) {
			return false;
		}
		state.gestures = gestures;
		return true;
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

	private void showStatus() {
		if (state.active && state.bar.isShown()) {
			bar.say(rate, failed());
		}
	}

	private void describePicture() {
		if (state.active) {
			String failed = failed();
			picture.setContentDescription(failed == null
					? activity.getString(R.string.full_screen)
					: activity.getString(R.string.full_screen_failed, failed));
		}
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
