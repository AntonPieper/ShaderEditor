package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.LibraryLooks;
import de.markusfisch.android.shadereditor.adapter.ShaderAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.navigation.NameOrder;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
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
import de.markusfisch.android.shadereditor.service.ShaderDreamService;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Where the shaders are files, the settings choose the wallpaper and the
 * screensaver among the files of the library that run, and the shader new
 * ones are copied from among the files of its root, as they are saved.
 * Nothing it hears after its screen is gone does anything.
 */
final class LibraryChoice {
	private static final Executor READING =
			Executors.newSingleThreadExecutor();
	private static final Handler MAIN = new Handler(Looper.getMainLooper());
	// Made off the main thread: making it reads the disk.
	private static Projects projects;

	private record Choice(List<ProjectPath> paths,
			List<DataRecords.ShaderInfo> rows, int chosen) {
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
			MAIN.post(() -> {
				if (fragment.isAdded()) {
					preference.setSummary(said);
				}
			});
			// Only a copy of its own can be behind. That is told on the queue
			// of the projects, which no row waits for.
			if (isScreensaver(key) && projects.screensaver().current() != null) {
				projects.onLibrary(library -> isBehind(projects),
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

	// What runs, or is copied from. Off the main thread.
	@NonNull
	private static String summary(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		String name = name(context, projects, key, id);
		if (name != null) {
			return name;
		} else if (!isScreensaver(key)) {
			return context.getString(R.string.no_shader_selected);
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
		// A file of another folder is named with that folder. No source and
		// no file of the library: its file is gone.
		return installed.source() != null
				? context.getString(R.string.file_in_folder,
						installed.entry().getFileName(), installed.source())
				: context.getString(R.string.wallpaper_of_deleted_file);
	}

	// Whether the screensaver's file is no longer what was copied of it.
	private static boolean isBehind(@NonNull Projects projects) {
		Library library = projects.library();
		WallpaperSnapshots.Snapshot copy = projects.screensaver().current();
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
		return projects.screensaver().differs(saved, paths, file,
				projects.savedNumbers(UniformTable.builtins())).reads();
	}

	/** Let the user choose for the preference of key. */
	static void show(@NonNull Fragment fragment, @NonNull String key,
			@NonNull Runnable changed) {
		Context context = fragment.requireContext().getApplicationContext();
		long id = ShaderEditorApp.preferences.getWallpaperShader();
		READING.execute(() -> {
			Projects projects = projects(context);
			Choice choice = read(context, projects, key, id);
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
						: isScreensaver(key)
						? R.string.screensaver
						: R.string.default_new_shader)
				.setSingleChoiceItems(adapter, choice.chosen(),
						(dialog, which) -> {
							dialog.dismiss();
							ProjectPath path = choice.paths().get(which);
							if (!isWallpaper(key) && !isScreensaver(key)) {
								projects.setTemplate(path, problem ->
										told(fragment, problem,
												R.string.library_not_kept,
												changed));
							} else if (path == null) {
								projects.clearScreensaver(problem ->
										told(fragment, problem,
												R.string.cannot_set_screensaver,
												changed));
							} else {
								install(fragment, projects, key, path, changed);
							}
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// Build the file as it is saved and have the wallpaper, or the
	// screensaver, show it.
	private static void install(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull String key,
			@NonNull ProjectPath path, @NonNull Runnable changed) {
		Library library = projects.library();
		boolean wallpaper = isWallpaper(key);
		READING.execute(() -> {
			WallpaperSnapshots to = snapshots(projects, key);
			Preparation preparation = library.prepareSaved(path,
					UniformTable.builtins());
			float quality = library.settings().quality(path);
			int limit = library.settings().frameRateLimit(path);
			OwnNumbers.Source numbers =
					projects.savedNumbers(UniformTable.builtins());
			MAIN.post(() -> projects.setCopy(to, preparation, path, quality,
					limit, numbers, problem -> {
						if (wallpaper && problem == null) {
							LibraryLooks.showsInstalled();
						}
						told(fragment, problem, wallpaper
								? R.string.cannot_install_wallpaper
								: R.string.cannot_set_screensaver, changed);
					}));
		});
	}

	private static void told(@NonNull Fragment fragment,
			@Nullable Said problem, int message,
			@NonNull Runnable changed) {
		Activity activity = fragment.getActivity();
		if (!fragment.isAdded() || activity == null) {
			return;
		}
		if (problem != null) {
			de.markusfisch.android.shadereditor.widget.Message.show(activity,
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

	// Where what key chooses is installed; null for the template of new
	// shaders.
	@Nullable
	private static WallpaperSnapshots snapshots(@NonNull Projects projects,
			@NonNull String key) {
		return isWallpaper(key) ? projects.wallpaper()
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

	// The files of the root; for the wallpaper and the screensaver the
	// files of every folder that run, by their paths; each from A to Z.
	// The choice of none, or of the wallpaper's, first where that can be
	// chosen. Off the main thread.
	@NonNull
	private static Choice read(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		Library library = projects.library();
		ProjectPath chosen = chosen(context, projects, key, id);
		boolean screensaver = isScreensaver(key);
		boolean runnable = screensaver || isWallpaper(key);
		List<ProjectPath> paths = new ArrayList<>();
		List<DataRecords.ShaderInfo> rows = new ArrayList<>();
		if (screensaver || !runnable) {
			paths.add(null);
			rows.add(new DataRecords.ShaderInfo(
					screensaver ? ShaderAdapter.NO_PICTURE : 0,
					context.getString(screensaver ? R.string.same_as_wallpaper
							: R.string.no_shader_selected), null, null));
		}
		int at = isWallpaper(key) || screensaver &&
				projects.screensaver().current() != null ? -1 : 0;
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
		return new Choice(paths, rows, at);
	}
}
