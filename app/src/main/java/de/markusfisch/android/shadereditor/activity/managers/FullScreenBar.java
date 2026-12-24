package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.widget.ControlPanel;

/**
 * The bar with the way out of Full screen, which the frame has: at the top
 * where the toolbar is, the frame's own where that stands at the foot.
 * FullScreen says when it is there and what it leads to.
 */
interface FullScreenBar {
	/** What leads out, to the controls, and to the first error. */
	default void setActions(@NonNull Runnable leave, @NonNull Runnable adjust,
			@NonNull Runnable showError) {
		// The frame's own bar leads there already.
	}

	/** What goes while the picture is alone; found anew, as it moves. */
	@NonNull
	View screen();

	/** Show what goes while the picture is alone, or let it go. */
	void showScreen(boolean shown);

	@NonNull
	View leave();

	@NonNull
	View adjust();

	/** Stand clear of Android's bars and a cutout. */
	default void place() {
		// The frame's own does always.
	}

	/** Be there or not, with the words on how to call it or without. */
	void show(boolean shown, boolean hint);

	/** The picture is alone no more. */
	void end();

	/** Say the rate, or what failed where that is not null. */
	default void say(@Nullable CharSequence rate, @Nullable String failed) {
		// The frame's own line and state do.
	}

	/** Close what the bar opened over the picture; whether there was any. */
	boolean closeOver();

	/** Whether Android's bar below it needs a ground of its own. */
	boolean needsGroundBelow();

	/** Let panel stand over the picture until it closes. */
	void lift(@NonNull ControlPanel panel);
}
