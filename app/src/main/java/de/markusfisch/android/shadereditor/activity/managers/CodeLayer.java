package de.markusfisch.android.shadereditor.activity.managers;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.view.Motion;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;

/**
 * The code over the running shader. It fades as a whole, with what darkens
 * the shader under it: away and back by its switch, and while the sheet is
 * pulled up. The shader's own surface stays as it is. It alone knows whether
 * the code is in front ({@link #isInFront}).
 */
final class CodeLayer {
	private static final long AWAY = 200;
	private static final long BACK = 250;

	private final EditorFragment editorFragment;
	private final ShaderViewManager shaderViewManager;
	private final CodeSwitch control;
	private final ViewGroup layout;
	private final View statusbar;
	private final View navbar;
	private boolean shown = true;
	// The sheet is in front of it.
	private boolean under;
	// What was last made of these two, and whether the code had the focus.
	private boolean inFront = true;
	private boolean focused;
	// How much of it is there by its switch, and by the sheet.
	private float there = 1;
	private float left = 1;
	private ValueAnimator fading;
	// Its text cannot change the picture, so none is seen behind it.
	private boolean opaque;
	private boolean covers;
	// The list in the sheet hides the whole shader.
	private boolean sheetCovers;
	private final Consumer<Boolean> onCovers;

	CodeLayer(@NonNull EditorFragment editorFragment,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull CodeSwitch control, @NonNull ViewGroup layout,
			@NonNull View statusbar, @NonNull View navbar,
			@NonNull Consumer<Boolean> onCovers) {
		this.editorFragment = editorFragment;
		this.shaderViewManager = shaderViewManager;
		this.control = control;
		this.layout = layout;
		this.statusbar = statusbar;
		this.navbar = navbar;
		this.onCovers = onCovers;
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
		if (shown) {
			layout.setVisibility(View.VISIBLE);
		}
		reach();
		float to = shown ? 1 : 0;
		if (!Motion.animates(layout) || !layout.isLaidOut()) {
			setThere(to);
			return;
		}
		fading = ValueAnimator.ofFloat(there, to);
		fading.setDuration(shown ? BACK : AWAY);
		fading.setInterpolator(new AccelerateDecelerateInterpolator());
		fading.addUpdateListener(a -> setThere((float) a.getAnimatedValue()));
		fading.start();
	}

	/** Take whether the sheet is in front of the code. */
	void setUnder(boolean under) {
		this.under = under;
		reach();
	}

	/**
	 * Whether the code, and what stands over it, is what the user works
	 * with: neither the shader alone nor the sheet is in front.
	 */
	boolean isInFront() {
		return shown && !under;
	}

	/** Whether the code has the focus, or gets it once it is in front. */
	boolean hasFocus() {
		return inFront ? editorFragment.hasCodeFocus() : focused;
	}

	// Only in front is it read out and reached by keys, and nothing is
	// typed into code on its way out. The focus comes back to it.
	private void reach() {
		boolean front = isInFront();
		if (front == inFront) {
			return;
		}
		inFront = front;
		View focus = layout.findFocus();
		if (!front) {
			focused = editorFragment.hasCodeFocus();
		}
		layout.setDescendantFocusability(front
				? ViewGroup.FOCUS_BEFORE_DESCENDANTS
				: ViewGroup.FOCUS_BLOCK_DESCENDANTS);
		layout.setImportantForAccessibility(front
				? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
				: View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
		if (front && focused) {
			editorFragment.focusCode();
		} else if (focus != null) {
			focus.clearFocus();
		}
		if (!front) {
			// A finger on it lets go, or its long press comes over the sheet.
			// After the focus: a word held would ask for the keyboard.
			long now = SystemClock.uptimeMillis();
			MotionEvent cancel = MotionEvent.obtain(now, now,
					MotionEvent.ACTION_CANCEL, 0, 0, 0);
			layout.dispatchTouchEvent(cancel);
			cancel.recycle();
		}
	}

	private void setThere(float there) {
		this.there = there;
		control.setLit(there);
		// Not in the layout, and before Android 11 as high while Android's
		// bar is away. Without a layout, which may be lost there.
		navbar.setAlpha(there);
		lay();
		if (there == 0 && !shown) {
			// It keeps its size, and measures the bar also after a turn.
			layout.setVisibility(View.INVISIBLE);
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

	/** Take whether no picture stands behind the text of the file shown. */
	void setOpaque(boolean opaque) {
		if (opaque != this.opaque) {
			this.opaque = opaque;
			limit(false);
		}
	}

	// The ground of a Markdown page, bars and all; it fades with the text.
	// The shader rests only while nothing of it is in sight.
	private void cover(float part) {
		boolean ground = opaque && editorFragment.isCodeShown();
		// None, not a clear one: that would be drawn over the shader.
		if (ground != (layout.getBackground() != null)) {
			layout.setBackground(ground
					? new ColorDrawable(MaterialColors.getColor(layout,
							com.google.android.material.R.attr
									.colorSurfaceContainerLow))
					: null);
		}
		boolean covers = ground && shown && part == 1;
		if (covers != this.covers) {
			this.covers = covers;
			tellCovered();
		}
	}

	/** Take whether the sheet hides the whole shader, which rests then. */
	void setSheetCovers(boolean covers) {
		if (covers != sheetCovers) {
			sheetCovers = covers;
			tellCovered();
		}
	}

	private void tellCovered() {
		shaderViewManager.setUnseen(covers || sheetCovers);
		onCovers.accept(covers || sheetCovers);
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
		cover(part);
		int ceiling = ShaderEditorApp.preferences.getPictureCeiling();
		shaderViewManager.limitPicture(Math.round(PictureLimit.NONE +
				(ceiling - PictureLimit.NONE) * part), fade);
		// Android's signs are white: they need a ground on a bright picture.
		statusbar.setBackgroundColor(code
				? Color.TRANSPARENT
				: ContextCompat.getColor(statusbar.getContext(),
						R.color.se_bars_ground));
	}
}
