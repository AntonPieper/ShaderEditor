package de.markusfisch.android.shadereditor.activity.managers;

import android.content.pm.ActivityInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.HostDirective;

/** What Full screen says and asks of Android, decided without a screen. */
public final class FullScreenRules {
	private static final String SEPARATOR = " \u00b7 ";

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

	/**
	 * Whether the menu offers it: a picture is on screen, which is not so
	 * where shaders run in a screen of their own (full screen already) or
	 * where nothing runs, and something is open.
	 */
	static boolean offered(boolean pictureShown, boolean nothingOpen) {
		return pictureShown && !nothingOpen;
	}

	/**
	 * The line: what failed, or the frame rate when it is known, and what
	 * Back does. A failed shader draws no rate, so the error stands in its
	 * place.
	 *
	 * @param rate        as the chip has it, null where there is none
	 * @param failed      "1 error", null when nothing failed
	 * @param backEnds    "Back ends full screen"
	 * @param backShows   "Back shows it"
	 */
	@NonNull
	static String line(@Nullable CharSequence rate, @Nullable String failed,
			@NonNull String backEnds, @NonNull String backShows) {
		if (failed != null) {
			return failed + SEPARATOR + backShows;
		}
		return rate != null ? rate + SEPARATOR + backEnds : backEnds;
	}
}
