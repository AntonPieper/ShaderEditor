package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.LibraryLooks;
import de.markusfisch.android.shadereditor.adapter.ShaderAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.graphics.PictureSize;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.NameOrder;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.navigation.Tiles;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.preference.ShaderListPreference;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceAssembly;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderDreamService;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Where the shaders are files, the settings choose the wallpaper, the lock
 * screen's and the screensaver among the files of the library that run, and
 * the shader new ones are copied from among the files of its root, as they
 * are saved. Nothing it hears after its screen is gone does anything.
 */
final class LibraryChoice {
	private static final Executor READING =
			Executors.newSingleThreadExecutor();
	private static final Handler MAIN = new Handler(Looper.getMainLooper());
	// Made off the main thread: making it reads the disk.
	private static Projects projects;

	// others: by the row, the shaders of no file of the library, whose path
	// is null; null for the one that only is installed.
	private record Choice(List<ProjectPath> paths,
			List<DataRecords.ShaderInfo> rows, int chosen,
			Map<Integer, Projects.Seen> others) {
	}

	private LibraryChoice() {
	}

	/** Say which file preference, of key, has chosen. */
	static void summarize(@NonNull Fragment fragment,
			@NonNull Preference preference) {
		Context context = fragment.requireContext().getApplicationContext();
		String key = preference.getKey();
		long id = ShaderEditorApp.preferences.getWallpaperShader();
		READING.execute(() -> {
			Projects projects = projects(context);
			String said = summary(context, projects, key, id);
			Copies copies = projects.copies(id);
			Shown shown = LiveWallpaper.shown(context, copies);
			Bitmap picture = picture(context, projects,
					isWallpaper(key) ? shown.home()
							: isLockScreen(key) ? shown.lock() : null);
			boolean waits = copies.own() && LiveWallpaper.isOther(context);
			MAIN.post(() -> {
				if (!fragment.isAdded()) {
					return;
				}
				preference.setSummary(said);
				((ShaderListPreference) preference).setPicture(picture);
				if (isLockScreen(key)) {
					Preference turnOn = Objects.requireNonNull(
							preference.getPreferenceManager().findPreference(
									Preferences.LOCK_SCREEN_TURN_ON));
					turnOn.setSummary(context.getString(
							R.string.lock_screen_not_shown, said));
					turnOn.setVisible(waits);
				}
			});
			// Only a copy of its own can be behind. That is told on the queue
			// of the projects, which no row waits for.
			WallpaperSnapshots copy = snapshots(projects, key);
			if (!isWallpaper(key) && copy != null && copy.current() != null) {
				projects.onLibrary(library -> isBehind(projects, copy),
						problem -> false, behind -> {
							if (behind && fragment.isAdded()) {
								preference.setSummary(context.getString(
										R.string.screensaver_changed_since,
										said));
							}
						});
			}
		});
	}

	/** Have the row under the lock screen's open Android's screen. */
	static void wire(@NonNull PreferenceFragmentCompat fragment) {
		Preference turnOn = fragment.findPreference(
				Preferences.LOCK_SCREEN_TURN_ON);
		if (turnOn != null) {
			turnOn.setOnPreferenceClickListener(preference -> {
				LiveWallpaper.pick(fragment.requireActivity(), true);
				return true;
			});
		}
	}

	// Null where there is none, and at a large font, as in the lists.
	@Nullable
	private static Bitmap picture(@NonNull Context context,
			@NonNull Projects projects, @Nullable ProjectPath file) {
		Previews.Picture picture = file == null || Tiles.isLarge(
				context.getResources().getConfiguration().fontScale) ? null
				: projects.library().previews().get(file);
		return picture == null ? null : PictureSize.decode(picture.png(),
				context.getResources().getDimensionPixelSize(
						R.dimen.se_thumbnail));
	}

	// What runs, or is copied from. Off the main thread.
	@NonNull
	private static String summary(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		String name = name(context, projects, key, id);
		if (name != null) {
			return name;
		} else if (snapshots(projects, key) == null || isWallpaper(key)) {
			return context.getString(R.string.no_shader_selected);
		} else if (isLockScreen(key) && LiveWallpaper.isOther(context)) {
			return context.getString(R.string.lock_screen_other);
		}
		String wallpaper = name(context, projects,
				Preferences.WALLPAPER_SHADER, id);
		// Set, and still a shader of the database.
		DataRecords.Shader row = wallpaper == null &&
				ShaderDreamService.wallpaperIsSet(context)
				? Database.getInstance(context).getDataSource().shader
						.getShader(id)
				: null;
		return context.getString(R.string.same_as_wallpaper_named,
				wallpaper != null ? wallpaper
						: row != null ? row.getTitle()
						: FirstSteps.title(context) + ".frag");
	}

	// Of what key has chosen; null where nothing is.
	@Nullable
	private static String name(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		ProjectPath chosen = chosen(context, projects, key, id);
		if (chosen != null) {
			return chosen.toString();
		}
		WallpaperSnapshots snapshots = snapshots(projects, key);
		WallpaperSnapshots.Snapshot installed = snapshots != null
				? snapshots.current()
				: null;
		if (installed == null) {
			return null;
		}
		// A file of another folder is called as Last opened calls it. No
		// source and no file of the library: its file is gone.
		return installed.source() != null
				? Kept.of(installed.project() != null ? installed.project()
						: projects.libraryKey()).called(
						installed.entry().toString(), installed.source())
				: context.getString(R.string.wallpaper_of_deleted_file);
	}

	// Whether the file of copies is no longer what was copied of it.
	private static boolean isBehind(@NonNull Projects projects,
			@NonNull WallpaperSnapshots copies) {
		Library library = projects.library();
		WallpaperSnapshots.Snapshot copy = copies.current();
		ProjectPath file = copy != null
				? library.wallpaperFile(copy, 0)
				: null;
		if (file == null) {
			return false;
		}
		Preparation saved = library.prepareSaved(file,
				UniformTable.builtins());
		Set<ProjectPath> paths = new HashSet<>();
		paths.add(file);
		for (SourceAssembly.Dependency used : saved.uses()) {
			paths.add(used.path());
		}
		return copies.differs(saved, paths, file,
				projects.savedNumbers(UniformTable.builtins()), null).reads();
	}

	/** Let the user choose for the preference of key. */
	static void show(@NonNull Fragment fragment, @NonNull String key,
			@NonNull Runnable changed) {
		Context context = fragment.requireContext().getApplicationContext();
		long id = ShaderEditorApp.preferences.getWallpaperShader();
		READING.execute(() -> {
			Projects projects = projects(context);
			// The wallpapers can also be any shader opened before elsewhere.
			MAIN.post(() -> {
				if (isWallpaper(key) || isLockScreen(key)) {
					projects.lastOpened(Integer.MAX_VALUE, seen -> show(
							fragment, projects, context, key, id, seen,
							changed));
				} else {
					show(fragment, projects, context, key, id, List.of(),
							changed);
				}
			});
		});
	}

	private static void show(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull Context context,
			@NonNull String key, long id, @NonNull List<Projects.Seen> seen,
			@NonNull Runnable changed) {
		READING.execute(() -> {
			Choice choice = read(context, projects, key, id, seen);
			MAIN.post(() -> {
				if (fragment.isAdded()) {
					show(fragment, projects, key, choice, changed);
				}
			});
		});
	}

	private static void show(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull String key,
			@NonNull Choice choice, @NonNull Runnable changed) {
		Context context = fragment.requireContext();
		ShaderAdapter adapter = new ShaderAdapter(context,
				R.layout.row_shader_choice);
		// A file without a picture shows the file icon, as in the drawer.
		adapter.setPlaceholder(R.drawable.ic_draft);
		adapter.setData(choice.rows());
		adapter.setSelectedId(choice.chosen() >= 0
				? choice.rows().get(choice.chosen()).id()
				: Long.MIN_VALUE);
		new MaterialAlertDialogBuilder(context)
				.setTitle(isWallpaper(key)
						? R.string.wallpaper
						: isLockScreen(key)
						? R.string.the_lock_screen
						: isScreensaver(key)
						? R.string.screensaver
						: R.string.default_new_shader)
				.setSingleChoiceItems(adapter, choice.chosen(),
						(dialog, which) -> {
							dialog.dismiss();
							ProjectPath path = choice.paths().get(which);
							WallpaperSnapshots to = snapshots(projects, key);
							if (choice.others().containsKey(which)) {
								Projects.Seen other = choice.others().get(which);
								if (other != null) {
									install(fragment, projects, key, other,
											changed);
								}
							} else if (to == null) {
								projects.setTemplate(path, problem ->
										told(fragment, problem,
												R.string.library_not_kept,
												changed));
							} else if (path == null) {
								projects.removeCopy(to, problem -> {
									ShaderWallpaperService.lockScreenChanged();
									told(fragment, problem, cannot(key), changed);
								});
							} else {
								install(fragment, projects, key, path, changed);
							}
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static int cannot(@NonNull String key) {
		return isWallpaper(key) ? R.string.cannot_install_wallpaper
				: isLockScreen(key) ? R.string.cannot_set_lock_screen
				: R.string.cannot_set_screensaver;
	}

	// Build the file as it is saved and have the wallpaper, the lock screen
	// or the screensaver show it.
	private static void install(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull String key,
			@NonNull ProjectPath path, @NonNull Runnable changed) {
		Context context = fragment.requireContext().getApplicationContext();
		Library library = projects.library();
		Copies.On on = isWallpaper(key) ? Copies.On.HOME
				: LibraryLooks.first(context, Copies.On.LOCK);
		READING.execute(() -> {
			Preparation preparation = library.prepareSaved(path,
					UniformTable.builtins());
			float quality = library.settings().quality(path);
			int limit = library.settings().frameRateLimit(path);
			OwnNumbers.Source numbers =
					projects.savedNumbers(UniformTable.builtins());
			MAIN.post(() -> {
				if (isScreensaver(key)) {
					projects.setCopy(projects.screensaver(), preparation, path,
							quality, limit, numbers, problem -> told(fragment,
									problem, cannot(key), changed));
					return;
				}
				projects.setWallpaper(on, preparation, path, quality, limit,
						path, null, numbers, null, problem -> installed(
								fragment, key, on, problem, changed));
			});
		});
	}

	private static void install(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull String key,
			@NonNull Projects.Seen seen, @NonNull Runnable changed) {
		Copies.On on = isWallpaper(key) ? Copies.On.HOME : LibraryLooks.first(
				fragment.requireContext(), Copies.On.LOCK);
		projects.setWallpaper(on, new Projects.Whole(seen.id(), null,
						seen.path(), seen.name(), null), 1f, 0,
				UniformTable.builtins(), problem -> installed(fragment, key, on,
						problem, changed));
	}

	private static void installed(@NonNull Fragment fragment,
			@NonNull String key, @NonNull Copies.On on, @Nullable Said problem,
			@NonNull Runnable changed) {
		if (problem == null) {
			LibraryLooks.showsInstalled(on);
		}
		told(fragment, problem, cannot(key), changed);
		if (problem == null && isLockScreen(key) && fragment.isAdded() &&
				LiveWallpaper.isOther(fragment.requireContext())) {
			LiveWallpaper.pick(fragment.requireActivity(), true);
		}
	}

	private static void told(@NonNull Fragment fragment,
			@Nullable Said problem, int message,
			@NonNull Runnable changed) {
		Activity activity = fragment.getActivity();
		if (!fragment.isAdded() || activity == null) {
			return;
		}
		if (problem != null) {
			Message.show(activity,
					fragment.getString(message,
							SaidWords.of(activity, problem)));
		}
		changed.run();
	}

	// On READING.
	@NonNull
	private static Projects projects(@NonNull Context context) {
		if (projects == null) {
			projects = new Projects(context);
		}
		return projects;
	}

	private static boolean isWallpaper(@Nullable String key) {
		return Preferences.WALLPAPER_SHADER.equals(key);
	}

	private static boolean isScreensaver(@Nullable String key) {
		return Preferences.SCREENSAVER_SHADER.equals(key);
	}

	private static boolean isLockScreen(@Nullable String key) {
		return Preferences.LOCK_SCREEN_SHADER.equals(key);
	}

	// Where what key chooses is installed; null for the template of new
	// shaders.
	@Nullable
	private static WallpaperSnapshots snapshots(@NonNull Projects projects,
			@NonNull String key) {
		return isWallpaper(key) ? projects.wallpaper()
				: isLockScreen(key) ? projects.lockScreen()
				: isScreensaver(key) ? projects.screensaver() : null;
	}

	// Off the main thread.
	@Nullable
	private static ProjectPath chosen(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		Library library = projects.library();
		WallpaperSnapshots snapshots = snapshots(projects, key);
		if (snapshots == null) {
			return library.settings().template();
		}
		WallpaperSnapshots.Snapshot installed = snapshots.current();
		// The id of the database says a file only for a wallpaper.
		return installed != null || isWallpaper(key) &&
				ShaderDreamService.wallpaperIsSet(context)
				? library.wallpaperFile(installed, id)
				: null;
	}

	// The files of the root; for the wallpaper, the lock screen and the
	// screensaver the files of every folder that run, by their paths; each
	// from A to Z. Then the shaders of other places in seen, and the one
	// installed from there. The choice of none, or of the wallpaper's, first where
	// that can be chosen. Off the main thread.
	@NonNull
	private static Choice read(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id,
			@NonNull List<Projects.Seen> seen) {
		Library library = projects.library();
		ProjectPath chosen = chosen(context, projects, key, id);
		WallpaperSnapshots copies = snapshots(projects, key);
		boolean runnable = copies != null;
		boolean follows = runnable && !isWallpaper(key);
		List<ProjectPath> paths = new ArrayList<>();
		List<DataRecords.ShaderInfo> rows = new ArrayList<>();
		if (follows || !runnable) {
			paths.add(null);
			rows.add(new DataRecords.ShaderInfo(
					follows ? ShaderAdapter.NO_PICTURE : 0,
					context.getString(follows ? R.string.same_as_wallpaper
							: R.string.no_shader_selected), null, null));
		}
		int at = isWallpaper(key) || follows && copies.current() != null
				? -1 : 0;
		Previews previews = library.previews();
		for (Library.RootFile file : NameOrder.sort(runnable
				? library.runnableFiles()
				: library.rootFiles(), Library.RootFile::name)) {
			ProjectPath path = ProjectPath.parse(file.name()).value();
			if (path == null) {
				continue;
			}
			if (path.equals(chosen)) {
				at = paths.size();
			}
			Previews.Picture picture = previews.get(path);
			rows.add(new DataRecords.ShaderInfo(paths.size(),
					file.name(), null, picture != null
							? picture.png()
							: null));
			paths.add(path);
		}
		Map<Integer, Projects.Seen> others = new HashMap<>();
		WallpaperSnapshots.Snapshot installed = copies != null &&
				(isWallpaper(key) || isLockScreen(key)) ? copies.current()
				: null;
		for (Projects.Seen one : seen) {
			if (one.kind() == null ||
					!one.path().getFileName().endsWith(".frag")) {
				continue;
			}
			if (installed != null && one.id().equals(installed.project()) &&
					one.path().equals(installed.entry())) {
				at = paths.size();
				installed = null;
			}
			others.put(paths.size(), one);
			rows.add(new DataRecords.ShaderInfo(paths.size(),
					Kept.of(one.id()).called(one.path().toString(),
							one.name()), null, one.png()));
			paths.add(null);
		}
		if (installed != null && installed.project() != null) {
			at = paths.size();
			others.put(at, null);
			rows.add(new DataRecords.ShaderInfo(at,
					name(context, projects, key, id), null, null));
			paths.add(null);
		}
		return new Choice(paths, rows, at, others);
	}
}
