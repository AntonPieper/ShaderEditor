package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;

/**
 * Every point of the picture belongs to the shader: the toolbar, code,
 * drawer and sheets are in the one view that goes, and Android's bars with
 * it. The picture's view is not in that layout, and the window is laid out
 * under the bars, and into a cutout, with or without them, so its size and
 * time are not touched. One line stays at the top, only to be read, and
 * takes no touch. A stroke from the screen's edge shows Android's bars over
 * the picture for a moment (developer.android.com/develop/ui/views/layout/
 * immersive); the shader gets no touch of it. A turn keeps it, by a view
 * model, the end of the process does not. Main thread only.
 */
public final class FullScreen {
	/** What a turn keeps. */
	public static final class State extends ViewModel {
		boolean active;
		// The code had the keyboard, or only the focus, when it went.
		boolean typing;
		boolean focused;
		// What the shader that runs says, also while nothing runs yet
		// after a turn.
		@Nullable
		HostDirective.Orientation orientation;
	}

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final View picture;
	private final TextView line;
	private final State state;
	private final WindowInsetsControllerCompat bars;
	private final Runnable limitPicture;
	// Over everything else, which cannot be open while the picture is
	// alone but for a page to go back to: registered last, see registerBack.
	private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			end();
		}
	};
	private int endAction;
	@Nullable
	private CharSequence rate;
	private int errors;

	public FullScreen(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull Runnable limitPicture) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.limitPicture = limitPicture;
		picture = activity.findViewById(R.id.preview);
		line = activity.findViewById(R.id.full_screen_line);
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
		// The bars are away, but a cutout stays: the line keeps out of it.
		ViewCompat.setOnApplyWindowInsetsListener(line, (v, insets) -> {
			Insets cutout = insets.getInsets(
					WindowInsetsCompat.Type.displayCutout());
			var params = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
			int margin = v.getResources()
					.getDimensionPixelSize(R.dimen.se_margin_screen);
			// The side the line is on, whichever way the layout runs.
			params.setMargins(margin + cutout.left, margin + cutout.top,
					margin + cutout.right, margin);
			v.setLayoutParams(params);
			return insets;
		});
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
		SoftKeyboard.hide(activity, screen());
		state.active = true;
		show();
	}

	/** Give back what was in sight. */
	public void end() {
		if (!state.active) {
			return;
		}
		state.active = false;
		holdOrientation();
		back.setEnabled(false);
		line.setVisibility(View.GONE);
		screen().setVisibility(View.VISIBLE);
		ViewCompat.removeAccessibilityAction(picture, endAction);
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
		}
		if (state.typing) {
			// Once the code is laid out again.
			screen().post(editorFragment::showKeyboard);
		}
	}

	/**
	 * Hide Android's bars again where they came back without the user
	 * asking, as on Android 6 to 10 when the window gets the focus again.
	 */
	public void onWindowFocus() {
		if (state.active) {
			bars.hide(WindowInsetsCompat.Type.systemBars());
		}
	}

	/** Take the frame rate as the chip has it, null for none. */
	public void setRate(@Nullable CharSequence rate) {
		if (!TextUtils.equals(rate, this.rate)) {
			this.rate = rate;
			showLine();
		}
	}

	/** Take how many errors the last build has. */
	public void setErrors(int errors) {
		if (errors != this.errors) {
			this.errors = errors;
			showLine();
			describePicture();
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
		line.setVisibility(View.VISIBLE);
		showLine();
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
		bars.hide(WindowInsetsCompat.Type.systemBars());
		limitPicture.run();
		holdOrientation();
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

	// A new text only where the words changed: the rate is told at most
	// every 200 ms and not at all while it holds, so nothing is drawn
	// while nothing changes.
	private void showLine() {
		if (!state.active) {
			return;
		}
		CharSequence text = FullScreenRules.line(rate, failed(),
				activity.getString(R.string.full_screen_back_ends),
				activity.getString(R.string.full_screen_back_shows));
		if (!TextUtils.equals(text, line.getText())) {
			line.setText(text);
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
		return errors > 0
				? activity.getResources().getQuantityString(
						R.plurals.full_screen_errors, errors, errors)
				: null;
	}
}
