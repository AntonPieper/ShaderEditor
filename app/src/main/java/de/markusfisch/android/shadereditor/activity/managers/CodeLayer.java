package de.markusfisch.android.shadereditor.activity.managers;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;

/**
 * The code over the running shader. It fades as a whole, with what darkens
 * the shader under it: away and back by its switch, and while the sheet is
 * pulled up. The shader's own surface stays as it is.
 */
final class CodeLayer {
	private static final long AWAY = 200;
	private static final long BACK = 250;

	private final EditorFragment editorFragment;
	private final ShaderViewManager shaderViewManager;
	private final CodeSwitch control;
	private final ViewGroup layout;
	private final View statusbar;
	private boolean shown = true;
	// How much of it is there by its switch, and by the sheet.
	private float there = 1;
	private float left = 1;
	private ValueAnimator fading;

	CodeLayer(@NonNull EditorFragment editorFragment,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull CodeSwitch control, @NonNull ViewGroup layout,
			@NonNull View statusbar) {
		this.editorFragment = editorFragment;
		this.shaderViewManager = shaderViewManager;
		this.control = control;
		this.layout = layout;
		this.statusbar = statusbar;
	}

	/** Show the code, or leave the shader alone. */
	void show(boolean shown) {
		if (shown == this.shown) {
			return;
		}
		this.shown = shown;
		control.setChecked(shown);
		if (fading != null) {
			fading.cancel();
			fading = null;
		}
		// Nothing is typed into code on its way out.
		layout.setDescendantFocusability(shown
				? ViewGroup.FOCUS_BEFORE_DESCENDANTS
				: ViewGroup.FOCUS_BLOCK_DESCENDANTS);
		View focus = layout.findFocus();
		if (shown) {
			layout.setVisibility(View.VISIBLE);
		} else if (focus != null) {
			focus.clearFocus();
		}
		float to = shown ? 1 : 0;
		if (!animates(layout) || !layout.isLaidOut()) {
			setThere(to);
			return;
		}
		fading = ValueAnimator.ofFloat(there, to);
		fading.setDuration(shown ? BACK : AWAY);
		fading.setInterpolator(new AccelerateDecelerateInterpolator());
		fading.addUpdateListener(a -> setThere((float) a.getAnimatedValue()));
		fading.start();
	}

	private void setThere(float there) {
		this.there = there;
		control.setLit(there);
		lay();
		if (there == 0 && !shown) {
			layout.setVisibility(View.GONE);
		}
	}

	/** Take how far the sheet is open: the code is gone half the way. */
	void setPulled(float pulled) {
		float left = 1 - SheetPath.between(.04f, .5f, pulled);
		if (left != this.left) {
			this.left = left;
			lay();
		}
	}

	private void lay() {
		layout.setAlpha(there * left);
		limit(false);
	}

	/**
	 * Code in front limits the shader's brightness, so that the code can be
	 * read, as far as it is there.
	 */
	void limit(boolean fade) {
		boolean code = editorFragment.isCodeShown();
		float part = code ? there * left : 0;
		int ceiling = ShaderEditorApp.preferences.getPictureCeiling();
		shaderViewManager.limitPicture(Math.round(PictureLimit.NONE +
				(ceiling - PictureLimit.NONE) * part), fade);
		// Android's signs are white: they need a ground on a bright picture.
		statusbar.setBackgroundColor(code
				? Color.TRANSPARENT
				: ContextCompat.getColor(statusbar.getContext(),
						R.color.se_bars_ground));
	}

	/** Whether the user lets things move. */
	static boolean animates(@NonNull View view) {
		return Settings.Global.getFloat(view.getContext()
						.getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
	}
}
