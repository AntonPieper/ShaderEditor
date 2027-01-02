package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.fragment.UniformLibraryPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformMicrophonePageFragment;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyTab;
import de.markusfisch.android.shadereditor.widget.LibraryDemo;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WaitDialog;

/**
 * From the library chosen on the page to the one added: for a folder of
 * one's own the drawer's chooser first, then the sheet that says what
 * comes. Main thread only.
 */
final class LibraryPicking {
	private static final String STATE = "add_library";
	private static final String LEVEL = "level";
	private static final String NAME = "name";
	private static final String MISSING = "missing";

	private final Activity activity;
	@Nullable
	private final CommunityLibraries.Fetcher community;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ProjectHolds holds;
	private final NavigationDrawer drawer;
	private final Supplier<ProjectFile> shown;
	private final AddingLibrary adding;
	final ReturningSheet sheet;
	@Nullable
	private Dialog waits;

	LibraryPicking(@NonNull Activity activity, @NonNull ProjectHolds holds,
			@NonNull NavigationDrawer drawer,
			@NonNull Supplier<ProjectFile> shown,
			@NonNull AddingLibrary adding,
			@Nullable CommunityLibraries.Fetcher community,
			@NonNull Runnable changed) {
		sheet = new ReturningSheet(STATE, changed);
		this.community = community;
		this.activity = activity;
		this.holds = holds;
		this.drawer = drawer;
		this.shown = shown;
		this.adding = adding;
	}

	// name is that of one the app brings, the id of a published one, or
	// empty for a folder of one's own; key is the folder of the file in the
	// editor.
	void pick(@NonNull String key, @NonNull String name) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
		ask(key, file, name, null);
	}

	// name is a pass of a library the app brings, as LibraryAdding.pass
	// says it: added without another word. sampler is a channel of the file,
	// for which a pass beside it lays out what that pass says, or null.
	void addPass(@NonNull String key, @NonNull String name,
			@Nullable String sampler) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
		String[] parts = name.split("/");
		look(key, file, bundled(parts[1]),
				activity.getString(R.string.library_official),
				asked(key, file, parts[1]), () -> null,
				(source, home) -> add(key, file, source, sampler != null
						? List.of(parts[2], ShaderToyTab.EVEN)
						: List.of(parts[2]), home, sampler != null
						? sound(sampler, parts[2]) : null));
	}

	@NonNull
	private static AddingLibrary.Reader sound(@NonNull String sampler,
			@NonNull String pass) {
		String word = pass.equals(UniformMicrophonePageFragment.transform(
				HostDirective.PLAYBACK)) ? HostDirective.PLAYBACK
				: HostDirective.MICROPHONE;
		return new AddingLibrary.Reader(sampler, ShaderToyTab.soundName(word),
				ShaderToyTab.SOUND_OPTIONS,
				path -> ShaderToyTab.sound(word, path));
	}

	// The manifest says value of the folder of missing, a path below lib/,
	// which is not there: it comes without another word, as the lines that
	// include it are there.
	void bring(@NonNull String key, @NonNull String missing,
			@NonNull String value) {
		ProjectFile file = shown.get();
		if (file == null) {
			return;
		}
		if (LibraryAdding.isBundled(value)) {
			add(key, file, bundled(missing.substring(0,
					missing.indexOf('/'))), List.of(), null);
		} else {
			ask(key, file, value.substring(0, value.lastIndexOf('@')),
					missing);
		}
	}

	// A file is shown: what was asked for it before a turn is asked again;
	// the sheet of another file goes.
	void resume(@NonNull String key, @NonNull ProjectFile file) {
		String path = key + "/" + file.getPath();
		if (sheet.isOver(path)) {
			return;
		}
		sheet.close();
		Bundle left = sheet.left();
		if (left == null ||
				!path.equals(left.getString(ReturningSheet.PATH))) {
			sheet.forget();
		} else if (left.getString(LEVEL) == null) {
			ask(key, file, left.getString(NAME), left.getString(MISSING));
		} else {
			own(key, file, Level.of(left.getString(LEVEL)),
					left.getString(NAME));
		}
	}

	// missing: the file below lib/ to bring it for, or null.
	private void ask(@NonNull String key, @NonNull ProjectFile file,
			@NonNull String name, @Nullable String missing) {
		if (isPublished(name)) {
			Bundle asked = asked(key, file, name);
			asked.putString(MISSING, missing);
			load(key, file, name, missing, asked);
			return;
		} else if (!name.isEmpty()) {
			look(key, file, bundled(name),
					activity.getString(R.string.library_official),
					asked(key, file, name),
					() -> LibraryDemo.bundled(activity, name));
			return;
		}
		drawer.chooseLibrary((level, folder) ->
				own(key, file, level, folder));
	}

	private static boolean isPublished(@NonNull String name) {
		return name.indexOf('/') > -1;
	}

	@NonNull
	private LibraryAdding.Source bundled(@NonNull String name) {
		return LibraryAdding.Source.bundled(AssetProjectFiles.of(
				activity.getAssets(), LibraryAdding.BUNDLED), name);
	}

	private void load(@NonNull String key, @NonNull ProjectFile file,
			@NonNull String id, @Nullable String missing,
			@NonNull Bundle asked) {
		String name = id.substring(id.indexOf('/') + 1);
		if (community == null) {
			sheet.forget();
			return;
		}
		Runnable[] cancel = {null};
		sheet.await(asked, () -> {
			hideWait();
			cancel[0].run();
		});
		cancel[0] = community.fetch(id, 0, (library, failure) -> {
			String now = library != null ? library.library().name() : name;
			if (failure != null) {
				loaded();
				// There is no copy yet that could stay as it is.
				Message.show(activity, activity.getString(failure.why() ==
						Site.Failure.Why.OFFLINE ? R.string.nav_no_connection
						: CommunityLibraries.why(failure), name,
						SaidWords.of(activity, failure.said())));
				sheet.forget();
			} else if (missing != null) {
				loaded();
				sheet.forget();
				int slash = missing.indexOf('/');
				String folder = missing.substring(0, slash);
				String lacked = missing.substring(slash + 1);
				LibraryAdding.Source source = library.source();
				if (!now.equals(name)) {
					Message.show(activity, activity.getString(
							R.string.library_renamed, folder, now));
				} else if (!source.files().exists(ProjectPath.of(
						source.folder() + "/" + lacked))) {
					Message.show(activity, activity.getString(
							R.string.library_lacks_file, folder, lacked));
				} else {
					add(key, file, source.as(folder), List.of(), null);
				}
			} else {
				Index.Library is = library.library();
				look(key, file, library.source(), activity.getString(
						is.licence().isEmpty() ? R.string.library_by_version
								: R.string.library_by_licence, is.author(),
						is.version(), is.licence()), asked,
						() -> LibraryDemo.published(activity, library));
			}
		});
		handler.postDelayed(() -> waits = WaitDialog.show(activity,
				activity.getString(R.string.nav_other_loading, name),
				sheet::drop), WaitDialog.SHOW_AFTER_MILLIS);
	}

	// Nothing is loaded any more, and nothing says so.
	private void loaded() {
		sheet.awaited();
		hideWait();
	}

	private void hideWait() {
		handler.removeCallbacksAndMessages(null);
		if (waits != null) {
			waits.dismiss();
			waits = null;
		}
	}

	// folder is the one chosen, its name that of the folder opened where
	// it is that one.
	private void own(@NonNull String key, @NonNull ProjectFile file,
			@NonNull Level level, @NonNull String name) {
		Bundle asked = asked(key, file, name);
		asked.putString(LEVEL, level.name());
		String from = level.key();
		ProjectPath folder = level.path() != null
				? ProjectPath.parse(level.path()).value() : null;
		// Its unsaved text, as the project that edits it knows it.
		holds.look(from, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				fail(name, SaidWords.of(activity, opened.problem()));
				sheet.forget();
				return;
			}
			Set<ProjectPath> unsaved = new HashSet<>(looked.unsaved());
			holds.release(looked);
			boolean beside = from.equals(key);
			ProjectStore[] files = {null};
			holds.projects().change(from, store -> {
				files[0] = store;
				return new ProjectStore.Done(null);
			}, done -> look(key, file, new LibraryAdding.Source(files[0],
					folder, name, null, beside, unsaved),
					folder != null ? folder.toString() : name, asked,
					() -> null));
		});
	}

	// What it brings, read on the queue, then asked about; a folder of
	// one's own with nothing to choose or to know is added at once.
	private void look(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source, @NonNull String from,
			@NonNull Bundle asked,
			@NonNull Supplier<LibraryDemo> demo) {
		look(key, file, source, from, asked, demo, null);
	}

	private interface Unasked {
		void add(@NonNull LibraryAdding.Source source,
				@Nullable LibraryAdding.Home home);
	}

	// unasked: adds what was chosen already, or null.
	private void look(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source, @NonNull String from,
			@NonNull Bundle asked, @NonNull Supplier<LibraryDemo> demo,
			@Nullable Unasked unasked) {
		LibraryAdding.Edited edited = AddingLibrary.edited(file.getProject());
		LibraryAdding.Look[] look = {null};
		holds.projects().change(key, store -> {
			try {
				look[0] = LibraryAdding.look(store, file.getPath(), edited,
						source);
				return new ProjectStore.Done(null);
			} catch (LibraryAdding.Refused e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						e.said());
			}
		}, change -> {
			if (isPublished(asked.getString(NAME))) {
				if (!sheet.awaits(asked)) {
					// Cancelled, or another was asked for meanwhile.
					return;
				}
				loaded();
			}
			if (change instanceof ProjectStore.Refused refused) {
				fail(source.name(), SaidWords.of(activity, refused.said()));
				sheet.forget();
				return;
			}
			if (activity.isFinishing() || activity.isDestroyed()) {
				return;
			}
			LibraryAdding.Look found = worded(source, look[0]);
			// No sheet over another file than the one it is about.
			if (!shows(file)) {
				fail(source.name(), SaidWords.of(activity, Said.of(
					Said.Kind.WAS_CLOSED, file.getPath().toString())));
				sheet.forget();
				return;
			}
			if (unasked != null && found.taken() == null) {
				unasked.add(source, found.home());
				return;
			}
			if (!sheet.returns() && source.value() == null &&
					found.files().size() == 1 && found.needed().isEmpty() &&
					found.older().isEmpty() &&
					found.taken() == null && found.home() == null &&
					found.there() == null) {
				add(key, file, source, List.of(found.entry()), null);
				return;
			}
			Document document = file.getProject().document(file.getPath());
			BottomSheetDialog dialog = LibrarySheet.show(activity,
					source.name(), from, file.getPath().getFileName(), found,
					document == null ? Set.of() : AddingLibrary.included(
							document, file.getPath(), found),
					document != null && AddingLibrary.typed(document) != null,
					chosen -> add(key, file, source, chosen, found.home()),
					() -> drawer.remove(key, file.getProject(), found.there()));
			LibraryDemo runs = demo.get();
			if (runs != null) {
				LibrarySheet.demo(dialog, runs);
			}
			sheet.show(dialog, asked);
		});
	}

	// One the app brings begins with the line its list says.
	@NonNull
	private LibraryAdding.Look worded(@NonNull LibraryAdding.Source source,
			@NonNull LibraryAdding.Look look) {
		return source.value() == null ||
				!LibraryAdding.isBundled(source.value())
				? look
				: look.saying(UniformLibraryPageFragment.said(activity,
						source.name(), look.comment(), Locale.getDefault()));
	}

	// What is asked of a sheet about file, kept over a turn.
	@NonNull
	private static Bundle asked(@NonNull String key,
			@NonNull ProjectFile file, @NonNull String name) {
		Bundle asked = new Bundle();
		asked.putString(ReturningSheet.PATH, key + "/" + file.getPath());
		asked.putString(NAME, name);
		return asked;
	}

	private void add(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@Nullable LibraryAdding.Home home) {
		add(key, file, source, chosen, home, null);
	}

	private void add(@NonNull String key, @NonNull ProjectFile file,
			@NonNull LibraryAdding.Source source,
			@NonNull List<String> chosen,
			@Nullable LibraryAdding.Home home,
			@Nullable AddingLibrary.Reader reader) {
		if (shows(file)) {
			ProjectFile now = shown.get();
			adding.add(key, now.getProject(), now.getPath(), home, source,
					chosen, null, reader);
		} else {
			fail(source.name(), SaidWords.of(activity, Said.of(
					Said.Kind.WAS_CLOSED, file.getPath().toString())));
		}
	}

	private boolean shows(@NonNull ProjectFile file) {
		ProjectFile now = shown.get();
		return now != null && now.getProject() == file.getProject() &&
				now.getPath().equals(file.getPath());
	}

	private void fail(@NonNull String name, @NonNull String reason) {
		Message.show(activity, activity.getString(
				R.string.library_cannot_add, name, reason));
	}
}
