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
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Which screen a shader is set for, the home screen, the lock screen or
 * both, and what is said once it is. It asks only while the lock screen has
 * one of its own.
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
	// The shader Android's screen was opened for, until what came of it is
	// read: the new wallpaper's colours make this screen anew right after it
	// is back, and so does a turn.
	@Nullable
	private static String picking;
	// Of the copy set last, while it can be taken back.
	@Nullable
	private Snackbar undoing;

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
			taken.on(on, on == On.LOCK);
			return;
		}
		PopupMenu popup = new PopupMenu(activity, button, Gravity.END);
		add(popup, R.string.home_screen, On.HOME, taken);
		add(popup, R.string.the_lock_screen, On.LOCK, taken);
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
		} else if (!LiveWallpaper.isOther(activity)) {
			tell(name, again, true);
		} else if (LiveWallpaper.pick(activity, true)) {
			picking = name;
		}
	}

	/** Back from Android's screen, or the settings: say what is true now. */
	void onResume() {
		String name = picking;
		LiveWallpaper.picked();
		Shown before = looks.shown();
		looks.lookAgain(() -> {
			if (undoing != null && !before.equals(looks.shown())) {
				// The settings chose another since, which it would take away.
				undoing.dismiss();
				undoing = null;
			}
			changed.run();
			if (name != null) {
				tell(name, false, false);
			}
		});
	}

	private void tell(@NonNull String name, boolean again, boolean undo) {
		if (LiveWallpaper.isOther(activity)) {
			tellPicked(activity.getString(R.string.lock_screen_not_shown,
					name));
			return;
		}
		boolean ours = LiveWallpaper.lock(activity) ==
				LiveWallpaper.Lock.OURS;
		if (ours && again) {
			Message.show(activity, R.string.lock_screen_updated);
			return;
		}
		String text = activity.getString(ours ? R.string.on_lock_screen
				: R.string.for_lock_screen);
		Shown shown = looks.shown();
		// An example is no file of the library; its copy still has a name.
		WallpaperSnapshots.Snapshot copy = looks.atHome();
		if (shown.two() && (shown.home() != null || copy != null)) {
			text = activity.getString(R.string.home_screen_keeps, text,
					Kept.of(projects.libraryKey()).called(shown.home() != null
									? shown.home().toString()
									: copy.entry().toString(),
							shown.home() != null ? null : copy.source()));
		}
		if (!undo) {
			tellPicked(text);
			return;
		}
		Snackbar bar = Message.make(activity, text, Snackbar.LENGTH_LONG);
		undoing = bar;
		Message.hold(bar.setAction(R.string.undo, v ->
				looks.undoLockScreen(problem -> {
					if (problem != null) {
						Message.show(activity, activity.getString(
								R.string.cannot_set_lock_screen, problem));
					}
					changed.run();
				})));
	}

	private void tellPicked(@NonNull String text) {
		Message.make(activity, text, Snackbar.LENGTH_LONG).addCallback(
				new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar bar, int event) {
				if (!activity.isChangingConfigurations()) {
					picking = null;
				}
			}
		}).show();
	}
}
