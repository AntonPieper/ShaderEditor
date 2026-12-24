package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
import de.markusfisch.android.shadereditor.project.BeforeStates;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/**
 * Opens a saved state from a sheet of those beside the shader that runs.
 * What ran before is kept as "Before", the first of the sheet, and Undo
 * opens it; what is refused leaves what runs as it is. What the person
 * did not touch may have run on by itself, so it is kept too, but in a
 * place of its own: looking through one's worlds loses none they changed.
 * A turn in the middle has the next screen begin again. Main thread only.
 */
final class StateOpening {
	// Bytes of a state that tell which shader it is from.
	private static final int HEAD = 4096;

	/**
	 * A state beside the shader, as its folder lists it; other is the
	 * shader it was saved from, where that is not the one that runs.
	 */
	record Saved(@NonNull ProjectPath path, long modified,
			@Nullable String other) {
	}

	// What is wanted in the shader running of the folder key, and the file
	// it is in, or null for the Before left at before.
	private static final class Wanted {
		final String key;
		final ProjectPath running;
		final String name;
		@Nullable
		final ProjectPath file;
		final long before;
		// Whether the screen there is has begun with it.
		boolean begun;

		Wanted(@NonNull String key, @NonNull ProjectPath running,
				@NonNull String name, @Nullable ProjectPath file,
				long before) {
			this.key = key;
			this.running = running;
			this.name = name;
			this.file = file;
			this.before = before;
		}
	}

	private record Refusal(@NonNull Wanted wanted,
			@NonNull StateRefused refused) {
	}

	/** What a turn keeps. */
	static final class Kept {
		@Nullable
		private Wanted wanted;
		// What ran before the one opened last, in the same shader.
		@Nullable
		private Wanted undo;
		// The shader whose plan was set last, and whether the person changed
		// what runs since it began.
		@Nullable
		private String shader;
		private boolean touched;
		// Until it was read.
		@Nullable
		private Refusal refusal;
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final ShaderViewManager view;
	private final Supplier<ProjectFile> open;
	// Asks whether to delete a file of the folder open.
	private final Consumer<ProjectPath> delete;
	private final StateActions.Model model;
	private final Kept kept;
	private boolean destroyed;
	// Whether there is one to open for the shader that runs.
	private boolean found;
	// Whether a plan was set in this screen.
	private boolean ran;
	@Nullable
	private BottomSheetDialog sheet;
	@Nullable
	private AlertDialog says;

	StateOpening(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open,
			@NonNull Consumer<ProjectPath> delete,
			@NonNull StateActions.Model model) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.delete = delete;
		this.model = model;
		kept = model.opening;
	}

	void destroy() {
		destroyed = true;
		if (kept.wanted != null) {
			kept.wanted.begun = false;
		}
		if (sheet != null) {
			sheet.dismiss();
		}
		if (says != null) {
			// It was not read: the next screen says it.
			says.setOnDismissListener(null);
			says.dismiss();
		}
	}

	boolean isBusy() {
		return kept.wanted != null;
	}

	boolean hasFound() {
		return found;
	}

	/** Looks whether there is something to open; then runs changed. */
	void look(@NonNull Runnable changed) {
		ProjectFile file = open.get();
		ProjectPath running = file != null ? file.getProject().running() : null;
		if (running == null || isBusy()) {
			found &= running != null;
			return;
		}
		String key = file.getProject().id();
		String project = project(file);
		boolean[] any = {false};
		queue(key, files -> any[0] = !left(key, running).isEmpty() ||
				!saved(files, running, project, true).isEmpty(), why -> {
			if (StateActions.runs(open.get(), key, running)) {
				found = any[0];
				changed.run();
			}
		});
	}

	/** Shows what can be opened: Before, then the newest first. */
	void choose() {
		ProjectFile file = open.get();
		ProjectPath running = file != null ? file.getProject().running() : null;
		if (running == null || isBusy() || sheet != null && sheet.isShowing()) {
			return;
		}
		String key = file.getProject().id();
		String project = project(file);
		List<Saved> saved = new ArrayList<>();
		List<Long> before = new ArrayList<>();
		Previews[] pictures = {null};
		queue(key, files -> {
			saved.addAll(saved(files, running, project, false));
			before.addAll(left(key, running));
			Previews all = holds.projects().previews(key);
			pictures[0] = all != null ? all.listed() : null;
		}, why -> {
			if (destroyed || !StateActions.runs(open.get(), key, running)) {
				return;
			}
			long now = System.currentTimeMillis();
			List<StatesSheet.Tile> tiles = new ArrayList<>();
			for (long left : before) {
				tiles.add(new StatesSheet.Tile(
						activity.getString(R.string.state_before),
						activity.getString(R.string.state_unsaved,
								ChangeTimes.describe(activity, left, now)),
						() -> holds.projects().before(key)
								.picture(running, left),
						() -> openBefore(left)));
			}
			for (Saved one : saved) {
				tiles.add(new StatesSheet.Tile(
						one.other() == null ? StateActions.name(one.path())
								: activity.getString(R.string.state_saved_from,
										StateActions.name(one.path()),
										one.other()),
						ChangeTimes.describe(activity, one.modified(), now),
						() -> picture(pictures[0], one.path()),
						() -> open(one.path())));
			}
			if (!tiles.isEmpty()) {
				sheet = StatesSheet.show(activity, tiles);
			}
		});
	}

	@Nullable
	private static byte[] picture(@Nullable Previews pictures,
			@NonNull ProjectPath path) {
		Previews.Picture picture = pictures != null ? pictures.get(path)
				: null;
		return picture != null ? picture.png() : null;
	}

	/** Opens the state at path in what runs, which is Before then. */
	void open(@NonNull ProjectPath path) {
		open(StateActions.name(path), path, 0);
	}

	/** The same with what ran before and was left then. */
	void openBefore(long left) {
		open(activity.getString(R.string.state_before), null, left);
	}

	private void open(@NonNull String name, @Nullable ProjectPath path,
			long before) {
		ProjectFile file = open.get();
		ProjectPath running = file != null ? file.getProject().running() : null;
		if (running != null) {
			start(new Wanted(file.getProject().id(), running, name, path,
					before));
		}
	}

	/** Opens what ran before the state opened last, if its shader runs. */
	void undo() {
		if (kept.undo != null) {
			start(kept.undo);
		}
	}

	/** What runs was changed by the person. */
	void touched() {
		kept.touched = true;
	}

	/**
	 * A plan was set, and what runs begins. Only the first one of a screen
	 * goes on with what ran before a turn.
	 *
	 * @return whether it is of another shader than the one before
	 */
	boolean ran(@NonNull String key, @NonNull ProjectPath running) {
		String shader = key + "/" + running;
		boolean another = !shader.equals(kept.shader);
		if (another) {
			kept.shader = shader;
			kept.undo = null;
		}
		kept.touched &= !another && !ran;
		ran = true;
		return another;
	}

	/** A frame was drawn: what a turn cut short begins again. */
	void drawn() {
		Wanted wanted = kept.wanted;
		if (wanted == null || wanted.begun) {
			return;
		}
		kept.wanted = null;
		if (runs(wanted)) {
			start(wanted);
		}
	}

	private boolean runs(@NonNull Wanted wanted) {
		return StateActions.runs(open.get(), wanted.key, wanted.running);
	}

	private void start(@NonNull Wanted wanted) {
		if (isBusy() || !runs(wanted)) {
			return;
		}
		kept.wanted = wanted;
		wanted.begun = true;
		putAside(wanted.key, wanted.running, (keeps, why) -> {
			if (why != null || !runs(wanted)) {
				drop(wanted);
				end(wanted, why);
			} else {
				read(wanted, keeps);
			}
		});
	}

	private interface Put {
		// keeps is whether it is put aside; false with no reason where what
		// runs remembers nothing.
		void done(boolean keeps, @Nullable StateRefused why);
	}

	// Puts what runs, running of the folder key, into storage before
	// another is read: a small phone has no room for both. Where this screen
	// goes meanwhile, the next one does it again.
	private void putAside(@NonNull String key, @NonNull ProjectPath running,
			@NonNull Put put) {
		String own = StateActions.from(holds.projects(),
				open.get().getProject(), running);
		view.takeState((state, refused, picture) -> {
			// Let go once it is stored.
			ShaderState[] was = {state};
			boolean keeps = state != null;
			model.main.post(() -> {
				if (destroyed) {
					return;
				} else if (!keeps || !StateActions.runs(open.get(), key,
						running)) {
					// What is too large is not the one to be opened.
					put.done(false, refused != null && refused.isTooLarge()
							? StateRefused.notKept(false) : refused);
					return;
				}
				boolean touched = kept.touched;
				queue(key, files -> {
					ShaderState seen = was[0].seenFrom(running);
					was[0] = null;
					try {
						holds.projects().before(key).put(running, out ->
								ShaderStateFile.write(seen, own, out), picture,
								touched);
					} catch (IOException e) {
						throw StateRefused.notKept(StateActions.isFull(
								e.getMessage()));
					}
				}, why -> {
					if (!destroyed) {
						put.done(why == null, why);
					}
				});
			});
		});
	}

	private void read(@NonNull Wanted wanted, boolean keeps) {
		String project = project(open.get());
		ShaderState[] next = {null};
		String[] other = {null};
		queue(wanted.key, files -> {
			next[0] = wanted.file != null ? read(files, wanted.file)
					: read(holds.projects().before(wanted.key), wanted);
			String from = next[0].savedFrom();
			if (wanted.file != null) {
				if (isOther(files, from, wanted.running, project)) {
					throw StateRefused.notFrom(wanted.name, shader(from));
				}
				other[0] = other(from, wanted.running, project);
			}
		}, why -> {
			if (destroyed) {
				return;
			} else if (why != null || !runs(wanted)) {
				drop(wanted);
				end(wanted, why);
				return;
			}
			view.startFrom(next[0].runBy(wanted.running), refused ->
					model.main.post(() -> started(wanted, refused, keeps,
							other[0])));
		});
	}

	// keeps: what ran is put aside; other: the shader the state names, if
	// not the one that runs. This screen may have gone meanwhile.
	private void started(@NonNull Wanted wanted,
			@Nullable StateRefused refused, boolean keeps,
			@Nullable String other) {
		if (refused != null && refused.isOvertaken() && destroyed) {
			// Its view went first.
			return;
		} else if (refused != null && !refused.isLost()) {
			drop(wanted);
			end(wanted, refused);
			return;
		}
		kept.wanted = null;
		// Else the shader began anew.
		boolean runs = refused == null;
		kept.touched = false;
		long[] left = {0};
		queue(wanted.key, files -> {
			if (keeps) {
				left[0] = holds.projects().before(wanted.key).take(
						wanted.running, runs ? wanted.before : 0);
			}
		}, why -> {
			kept.undo = left[0] == 0 ? null : new Wanted(wanted.key,
					wanted.running, activity.getString(R.string.state_before),
					null, left[0]);
			model.answer(new StateActions.Answer(other != null
					? R.string.state_saved_from : R.string.state_opened,
					wanted.name, other, refused,
					kept.undo != null ? R.string.undo : 0, wanted.key,
					wanted.running));
			model.look();
		});
	}

	private void drop(@NonNull Wanted wanted) {
		queue(wanted.key, files -> holds.projects().before(wanted.key)
				.drop(wanted.running), why -> {
		});
	}

	// Not opened, for refused, or null where something else runs now.
	private void end(@NonNull Wanted wanted, @Nullable StateRefused refused) {
		kept.wanted = null;
		if (refused != null && !refused.isOvertaken()) {
			kept.refusal = new Refusal(wanted, refused);
			model.tell();
		}
	}

	/** Says why nothing was opened, until that was read. */
	void tell() {
		Refusal refusal = kept.refusal;
		if (refusal == null || says != null && says.isShowing()) {
			return;
		}
		Wanted wanted = refusal.wanted();
		StateRefused refused = refusal.refused();
		var dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(refused.title(), wanted.name))
				.setMessage(refused.say(activity.getResources()))
				.setPositiveButton(android.R.string.ok, null)
				.setOnDismissListener(d -> kept.refusal = null);
		if (refused.isUnreadable() && wanted.file != null) {
			dialog.setNegativeButton(R.string.delete, (d, which) -> {
				if (runs(wanted)) {
					delete.accept(wanted.file);
				}
			});
		}
		says = dialog.show();
	}

	private interface Work {
		void run(@NonNull ProjectStore files)
				throws IOException, StateRefused;
	}

	// On the projects' queue; done gets here why it is refused, or null.
	private void queue(@NonNull String key, @NonNull Work work,
			@NonNull Consumer<StateRefused> done) {
		StateRefused[] why = {null};
		holds.projects().change(key, files -> {
			try {
				work.run(files);
			} catch (StateRefused e) {
				why[0] = e;
			} catch (IOException e) {
				why[0] = StateRefused.notRead();
			} catch (OutOfMemoryError e) {
				why[0] = StateRefused.tooLarge();
			}
			return new ProjectStore.Done(null);
		}, change -> done.accept(why[0] == null &&
				change instanceof ProjectStore.Refused
				? StateRefused.notRead() : why[0]));
	}

	@NonNull
	private static ShaderState read(@NonNull ProjectStore files,
			@NonNull ProjectPath path) throws IOException, StateRefused {
		ProjectFiles.Read read = files.read(path);
		if (ProjectFiles.isNoMemory(read)) {
			throw StateRefused.tooLarge();
		} else if (read instanceof ProjectFiles.Content content) {
			return ShaderStateFile.read(new ByteArrayInputStream(
					content.bytes()));
		}
		throw StateRefused.notRead();
	}

	@NonNull
	private static ShaderState read(@NonNull BeforeStates before,
			@NonNull Wanted wanted) throws IOException, StateRefused {
		try (var in = before.read(wanted.running, wanted.before)) {
			return ShaderStateFile.read(in);
		} catch (EOFException e) {
			throw StateRefused.damaged();
		}
	}

	// On the projects' queue while nothing is opened: what an app that
	// ended in the middle put aside is what ran before, too.
	@NonNull
	private List<Long> left(@NonNull String key,
			@NonNull ProjectPath running) {
		BeforeStates before = holds.projects().before(key);
		if (before == null) {
			return new ArrayList<>();
		}
		before.take(running, 0);
		return before.left(running);
	}

	// The name StateActions.from() writes before the path of a shader of
	// file's project, or null.
	@Nullable
	private String project(@NonNull ProjectFile file) {
		OpenProject project = file.getProject();
		return holds.projects().isLibrary(project.id()) ? null
				: project.name();
	}

	/**
	 * The states beside running that are of it, the newest first, or one
	 * alone. project is the name its files are saved from under, if any.
	 */
	@NonNull
	static List<Saved> saved(@NonNull ProjectStore files,
			@NonNull ProjectPath running, @Nullable String project,
			boolean one) {
		String folder = running.getFolder();
		List<Saved> saved = new ArrayList<>();
		if (!(files.list(folder.isEmpty() ? null : ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries)) {
			return saved;
		}
		// As Save calls them: those need no look into each.
		Pattern own = Pattern.compile(Pattern.quote(StateActions.stem(running,
				project)) + " \\d+" + Pattern.quote(StateActions.SUFFIX));
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			if (one && !saved.isEmpty()) {
				break;
			} else if (entry.folder() || ProjectPath.isHidden(name) ||
					!name.endsWith(StateActions.SUFFIX)) {
				continue;
			}
			ProjectPath path = StateActions.beside(running, name);
			byte[] head = own.matcher(name).matches() ? null
					: files.head(path, HEAD);
			String from = head != null ? ShaderStateFile.savedFrom(head)
					: null;
			if (!isOther(files, from, running, project)) {
				saved.add(new Saved(path, entry.modified(),
						other(from, running, project)));
			}
		}
		Collections.sort(saved, (a, b) ->
				Long.compare(b.modified(), a.modified()));
		return saved;
	}

	/**
	 * Whether the shader from names is another one than running: it has
	 * another name and is still there. One that is not was renamed or
	 * moved, and may be running.
	 */
	static boolean isOther(@NonNull ProjectStore files, @Nullable String from,
			@NonNull ProjectPath running, @Nullable String project) {
		if (other(from, running, project) == null) {
			return false;
		}
		String name = from.substring(from.lastIndexOf('/') + 1);
		// Beside it, or where it was when it was saved.
		String folder = running.getFolder();
		return isThere(files, folder.isEmpty() ? name : folder + "/" + name,
				running) || isThere(files, project != null
				? from.substring(from.indexOf('/') + 1) : from, running);
	}

	/**
	 * What the shader from names is called, where its name or its folder is
	 * another than running's, else null.
	 */
	@Nullable
	static String other(@Nullable String from, @NonNull ProjectPath running,
			@Nullable String project) {
		String now = project != null ? project + "/" + running
				: running.toString();
		if (from == null || from.isEmpty() ||
				from.substring(from.lastIndexOf('/') + 1)
						.equals(running.getFileName()) &&
						last(from).equals(last(now))) {
			return null;
		}
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(from);
		return path.isSuccess() ? StateActions.stem(path.value(), null)
				: from;
	}

	private static boolean isThere(@NonNull ProjectStore files,
			@NonNull String path, @NonNull ProjectPath running) {
		ProjectParseResult<ProjectPath> there = ProjectPath.parse(path);
		return there.isSuccess() && !there.value().equals(running) &&
				files.exists(there.value());
	}

	// The name of the folder a shader is in, or "".
	@NonNull
	private static String last(@NonNull String shader) {
		int slash = shader.lastIndexOf('/');
		return shader.substring(slash < 0 ? 0
				: shader.lastIndexOf('/', slash - 1) + 1, Math.max(slash, 0));
	}

	// As a person calls it: a main.frag by its folder.
	@NonNull
	private static String shader(@NonNull String from) {
		String main = "/" + ProjectManifest.MAIN;
		return from.endsWith(main)
				? from.substring(0, from.length() - main.length()) : from;
	}
}
