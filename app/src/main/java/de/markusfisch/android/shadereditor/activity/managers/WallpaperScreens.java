package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.Copies.On;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Which screen a shader is set for, the home screen, the lock screen or
 * both, and what is said once it is. It asks only while two different ones
 * run.
 */
final class WallpaperScreens {
	/** Takes the screen; again: the shader runs there alone already. */
	interface Taken {
		void on(@NonNull On on, boolean again);
	}

	private final Activity activity;
	private final Projects projects;
	private final LibraryLooks looks;
	private final Runnable showWallpaper;
	private final Runnable changed;
	// The shader Android's screen was opened for, until that is left.
	@Nullable
	private String picking;

	WallpaperScreens(@NonNull Activity activity, @NonNull Projects projects,
			@NonNull LibraryLooks looks, @NonNull Runnable showWallpaper,
			@NonNull Runnable changed) {
		this.activity = activity;
		this.projects = projects;
		this.looks = looks;
		this.showWallpaper = showWallpaper;
		this.changed = changed;
	}

	/** Say where file of the folder key goes, asked at button if need be. */
	void ask(@NonNull View button, @Nullable String key,
			@Nullable ProjectPath file, @NonNull Taken taken) {
		Shown shown = looks.shown();
		ProjectPath known = looks.known(key, file);
		On on = shown.on(known);
		if (on != null) {
			taken.on(on, shown.onlyLocked(known));
			return;
		}
		PopupMenu popup = new PopupMenu(activity, button, Gravity.END);
		add(popup, R.string.home_screen, On.HOME, taken);
		add(popup, R.string.lock_screen, On.LOCK, taken);
		add(popup, R.string.both_screens, On.BOTH, taken);
		Runnable back = MenuFocus.opened(button);
		popup.setOnDismissListener(closed -> back.run());
		popup.show();
	}

	private static void add(@NonNull PopupMenu popup, int title,
			@NonNull On on, @NonNull Taken taken) {
		popup.getMenu().add(Menu.NONE, title, Menu.NONE, title)
				.setOnMenuItemClickListener(item -> {
					taken.on(on, false);
					return true;
				});
	}

	/** The shader called name was set for on, or not for problem. */
	void isSet(@NonNull On on, boolean again, @NonNull String name,
			@Nullable String problem) {
		if (problem != null) {
			Message.show(activity, activity.getString(on == On.LOCK
					? R.string.cannot_set_lock_screen
					: R.string.cannot_install_wallpaper, problem));
			return;
		}
		changed.run();
		if (on != On.LOCK) {
			showWallpaper.run();
		} else if (LiveWallpaper.lock(activity) != LiveWallpaper.Lock.OTHER) {
			tell(name, again, true);
		} else {
			int why = LiveWallpaper.pick(activity);
			if (why != 0) {
				Message.show(activity, why);
			} else {
				picking = name;
			}
		}
	}

	/** Back from Android's screen, or the settings: say what is true now. */
	void onResume() {
		String name = picking;
		picking = null;
		looks.lookAgain(() -> {
			changed.run();
			if (name != null) {
				tell(name, false, false);
			}
		});
	}

	private void tell(@NonNull String name, boolean again, boolean undo) {
		LiveWallpaper.Lock lock = LiveWallpaper.lock(activity);
		if (lock == LiveWallpaper.Lock.OTHER) {
			Message.show(activity, activity.getString(
					R.string.lock_screen_not_shown, name));
			return;
		}
		boolean ours = lock == LiveWallpaper.Lock.OURS;
		if (ours && again) {
			Message.show(activity, R.string.lock_screen_updated);
			return;
		}
		String text = activity.getString(ours ? R.string.on_lock_screen
				: R.string.for_lock_screen);
		Shown shown = looks.shown();
		if (shown.two() && shown.home() != null) {
			text = activity.getString(R.string.home_screen_keeps, text,
					Kept.of(projects.libraryKey()).called(
							shown.home().toString(), null));
		}
		Snackbar bar = Message.make(activity, text, Snackbar.LENGTH_LONG);
		if (!undo) {
			bar.show();
			return;
		}
		Message.hold(bar.setAction(R.string.undo, v ->
				looks.undoLockScreen(problem -> {
					if (problem != null) {
						Message.show(activity, activity.getString(
								R.string.cannot_set_lock_screen, problem));
					}
					changed.run();
				})));
	}
}
