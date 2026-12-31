package de.markusfisch.android.shadereditor.activity.managers;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;

import de.markusfisch.android.shadereditor.project.HostDirective;

/** What Full screen says and asks of Android, decided without a screen. */
public final class FullScreenRules {
	private FullScreenRules() {
	}

	/**
	 * What to request where the picture is alone, for what its shader says.
	 * Portrait is the one upright way, so that the sensors' axes fit the
	 * picture; landscape is either side, as the user's settings allow.
	 */
	public static int requested(
			@Nullable HostDirective.Orientation orientation) {
		if (orientation == null) {
			return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
		}
		return orientation == HostDirective.Orientation.PORTRAIT
				? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
				: ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
	}

	/** Whether a screen that stands as stands is as orientation asks. */
	static boolean isHeld(@Nullable HostDirective.Orientation orientation,
			int stands) {
		return orientation == null || stands ==
				(orientation == HostDirective.Orientation.PORTRAIT
						? Configuration.ORIENTATION_PORTRAIT
						: Configuration.ORIENTATION_LANDSCAPE);
	}

	/**
	 * Whether Android's navigation is by gestures, from what of its bars
	 * can be tapped: nothing at the sides or at the bottom, where it is
	 * only a line. Buttons would cover the picture.
	 */
	static boolean byGestures(@NonNull Insets tappable) {
		return tappable.left == 0 && tappable.right == 0 &&
				tappable.bottom == 0;
	}

	/**
	 * Whether it is offered: a picture is on screen, which is not so
	 * where shaders run in a screen of their own (full screen already) or
	 * where nothing runs, and something is open.
	 */
	static boolean offered(boolean pictureShown, boolean nothingOpen) {
		return pictureShown && !nothingOpen;
	}

	/**
	 * Whether the bar over the picture is there. It stands at the start
	 * until it was once called, comes when Back calls it and while an
	 * error holds it, and goes with a touch on the picture. No time. It
	 * stands aside for the panel of controls, and is back after it.
	 */
	static final class Bar {
		private boolean raised;
		// The words on how to call it, at the start only.
		private boolean hint;
		// A touch at an edge, which Android may still take for itself.
		private boolean atEdge;
		private int errors;
		private boolean aside;

		/** Start anew, learned once the bar was called. */
		void enter(boolean learned) {
			raised = !learned;
			hint = !learned;
			atEdge = false;
			aside = false;
		}

		/**
		 * Call it, as Back does.
		 *
		 * @return false where it is there already, and Back leaves
		 */
		boolean call() {
			if (isShown()) {
				return false;
			}
			raised = true;
			return true;
		}

		/**
		 * A finger went down on the picture. Where Android takes a stroke
		 * from there for itself (a side stroke is Back), it may still
		 * lift it again: that one counts only once the finger is up, or
		 * Back would find the bar gone and call it instead of leaving.
		 *
		 * @return whether that changed the bar
		 */
		boolean touchDown(boolean atEdge) {
			this.atEdge = atEdge;
			return !atEdge && touched();
		}

		/** @return whether that changed the bar */
		boolean touchUp() {
			return atEdge && touched();
		}

		private boolean touched() {
			boolean shown = isShown();
			boolean hinted = hint;
			atEdge = false;
			raised = false;
			hint = false;
			return shown != isShown() || hinted;
		}

		void setAside(boolean aside) {
			this.aside = aside;
		}

		boolean isAside() {
			return aside;
		}

		void setErrors(int errors) {
			this.errors = errors;
		}

		int errors() {
			return errors;
		}

		boolean isShown() {
			return raised && !aside || errors > 0;
		}

		boolean hasHint() {
			return hint && !aside;
		}
	}
}
