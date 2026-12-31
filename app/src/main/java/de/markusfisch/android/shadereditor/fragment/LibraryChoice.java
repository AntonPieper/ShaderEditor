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
import java.util.List;
import java.util.Objects;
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
			String said = summary(context, projects(context), key, id);
			MAIN.post(() -> {
				if (fragment.isAdded()) {
					preference.setSummary(said);
				}
			});
		});
	}

	// What runs, or is copied from. Off the main thread.
	@NonNull
	private static String summary(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		if (Preferences.SCREENSAVER_SHADER.equals(key)) {
			WallpaperSnapshots.Snapshot own = projects.screensaver().current();
			if (own != null) {
				ProjectPath file = projects.library().wallpaperFile(own, 0);
				return file != null ? file.toString() : from(context, own);
			}
			String name = wallpaperName(context, projects, id);
			// Set, and still a shader of the database.
			DataRecords.Shader row = name == null &&
					ShaderDreamService.wallpaperIsSet(context)
					? Database.getInstance(context).getDataSource().shader
							.getShader(id)
					: null;
			return context.getString(R.string.same_as_wallpaper_named,
					name != null ? name
							: row != null ? row.getTitle()
							: FirstSteps.title(context) + ".frag");
		}
		String name = isWallpaper(key)
				? wallpaperName(context, projects, id)
				: Objects.toString(chosen(context, projects, key, id), null);
		return name != null ? name
				: context.getString(R.string.no_shader_selected);
	}

	// Null where none is set.
	@Nullable
	private static String wallpaperName(@NonNull Context context,
			@NonNull Projects projects, long id) {
		ProjectPath chosen = chosen(context, projects,
				Preferences.WALLPAPER_SHADER, id);
		if (chosen != null) {
			return chosen.toString();
		}
		WallpaperSnapshots.Snapshot installed = projects.wallpaper().current();
		return installed != null ? from(context, installed) : null;
	}

	// A file of another folder is not one of the library: named with that
	// folder.
	@NonNull
	private static String from(@NonNull Context context,
			@NonNull WallpaperSnapshots.Snapshot installed) {
		// No source and no file of the library: its file is gone.
		return installed.source() != null
				? context.getString(R.string.file_in_folder,
						installed.entry().getFileName(), installed.source())
				: context.getString(R.string.wallpaper_of_deleted_file);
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
						: Preferences.SCREENSAVER_SHADER.equals(key)
						? R.string.screensaver
						: R.string.default_new_shader)
				.setSingleChoiceItems(adapter, choice.chosen(),
						(dialog, which) -> {
							dialog.dismiss();
							ProjectPath path = choice.paths().get(which);
							if (isWallpaper(key)) {
								install(fragment, projects, key, path, changed);
							} else if (!Preferences.SCREENSAVER_SHADER
									.equals(key)) {
								projects.setTemplate(path, problem ->
										told(fragment, problem,
												R.string.library_not_kept,
												changed));
							} else if (path != null) {
								install(fragment, projects, key, path, changed);
							} else {
								projects.clearScreensaver(problem ->
										told(fragment, problem,
												R.string.cannot_set_screensaver,
												changed));
							}
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// Build the file as it is saved and have the wallpaper, or the
	// screensaver, show it.
	private static void install(@NonNull Fragment fragment,
			@NonNull Projects projects, @NonNull String key,
			@Nullable ProjectPath path, @NonNull Runnable changed) {
		if (path == null) {
			return;
		}
		Library library = projects.library();
		READING.execute(() -> {
			Preparation preparation = library.prepareSaved(path,
					UniformTable.builtins());
			float quality = library.settings().quality(path);
			int limit = library.settings().frameRateLimit(path);
			OwnNumbers.Source numbers =
					projects.savedNumbers(UniformTable.builtins());
			MAIN.post(() -> {
				if (!isWallpaper(key)) {
					projects.setScreensaver(preparation, path, quality, limit,
							numbers, problem -> told(fragment, problem,
									R.string.cannot_set_screensaver, changed));
					return;
				}
				projects.setWallpaper(preparation, path, quality, limit, path,
						null, numbers, null, problem -> {
							if (problem == null) {
								LibraryLooks.showsInstalled();
							}
							told(fragment, problem,
									R.string.cannot_install_wallpaper, changed);
						});
			});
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

	// Off the main thread.
	@Nullable
	private static ProjectPath chosen(@NonNull Context context,
			@NonNull Projects projects, @NonNull String key, long id) {
		Library library = projects.library();
		if (isWallpaper(key)) {
			WallpaperSnapshots.Snapshot installed =
					projects.wallpaper().current();
			return installed != null || ShaderDreamService.wallpaperIsSet(context)
					? library.wallpaperFile(installed, id)
					: null;
		} else if (Preferences.SCREENSAVER_SHADER.equals(key)) {
			WallpaperSnapshots.Snapshot own = projects.screensaver().current();
			return own != null ? library.wallpaperFile(own, 0) : null;
		}
		return library.settings().template();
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
		boolean screensaver = Preferences.SCREENSAVER_SHADER.equals(key);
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
