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
 * Opens a saved state: from a sheet of those beside the shader that runs,
 * or by a tap on its file, which runs its shader first. What ran before is kept as "Before", the first of the sheet, and Undo
 * opens it; what is refused leaves what runs as it is. A turn in the
 * middle has the next screen begin again. Main thread only.
 */
final class StateOpening {
	// Bytes of a state that tell which shader it is from.
	private static final int HEAD = 4096;

	/** A state beside the shader, as its folder lists it. */
	record Saved(@NonNull ProjectPath path, long modified) {
	}

	/** The screen it is opened in. */
	interface Host {
		/** Shows the shader at path of the folder key, which runs. */
		void show(@NonNull String key, @NonNull ProjectPath path);

		/** A state was started: what lies over the picture goes. */
		void started();

		/** Asks whether to delete a file of the folder key. */
		void delete(@NonNull String key, @NonNull ProjectPath path);
	}

	// A file that was tapped. Once it was read, its state waits for shader
	// to run.
	private static final class Tapped {
		final String key;
		final ProjectPath file;
		// Whether the screen there is has begun with it.
		boolean begun;
		// What ran then, which may be built once more.
		@Nullable
		String ran;
		@Nullable
		ProjectPath shader;
		@Nullable
		ShaderState state;

		Tapped(@NonNull String key, @NonNull ProjectPath file) {
			this.key = key;
			this.file = file;
		}
	}

	// What is wanted in the shader running of the folder key, and the file
	// it is in, null for Before.
	private static final class Wanted {
		final String key;
		final ProjectPath running;
		final String name;
		@Nullable
		final ProjectPath file;
		// Whether the screen there is has begun with it.
		boolean begun;

		Wanted(@NonNull String key, @NonNull ProjectPath running,
				@NonNull String name, @Nullable ProjectPath file) {
			this.key = key;
			this.running = running;
			this.name = name;
			this.file = file;
		}
	}

	// file is null for Before.
	private record Refusal(@NonNull String key, @NonNull String name,
			@Nullable ProjectPath file, @NonNull StateRefused refused) {
	}

	/** What a turn keeps. */
	static final class Kept {
		@Nullable
		private Wanted wanted;
		@Nullable
		private Tapped tapped;
		// Until it was read.
		@Nullable
		private Refusal refusal;
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final ShaderViewManager view;
	private final Supplier<ProjectFile> open;
	private final Host host;
	private final StateActions.Model model;
	private final Kept kept;
	private boolean destroyed;
	// Whether there is one to open for the shader that runs.
	private boolean found;
	@Nullable
	private BottomSheetDialog sheet;
	@Nullable
	private AlertDialog says;

	StateOpening(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open,
			@NonNull Host host,
			@NonNull StateActions.Model model) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.host = host;
		this.model = model;
		kept = model.opening;
	}

	void destroy() {
		destroyed = true;
		if (kept.wanted != null) {
			kept.wanted.begun = false;
		}
		if (kept.tapped != null) {
			kept.tapped.begun = false;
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
		queue(key, files -> any[0] = left(key, running) > 0 ||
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
		long[] left = {0};
		Previews[] pictures = {null};
		queue(key, files -> {
			saved.addAll(saved(files, running, project, false));
			left[0] = left(key, running);
			Previews all = holds.projects().previews(key);
			pictures[0] = all != null ? all.listed() : null;
		}, why -> {
			if (destroyed || !StateActions.runs(open.get(), key, running)) {
				return;
			}
			long now = System.currentTimeMillis();
			List<StatesSheet.Tile> tiles = new ArrayList<>();
			if (left[0] > 0) {
				tiles.add(new StatesSheet.Tile(
						activity.getString(R.string.state_before),
						activity.getString(R.string.state_unsaved,
								ChangeTimes.describe(activity, left[0], now)),
						() -> holds.projects().before(key).picture(running),
						() -> open(null)));
			}
			for (Saved one : saved) {
				tiles.add(new StatesSheet.Tile(
						StateActions.name(one.path()),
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

	/**
	 * Opens the state at path in what runs, or, null, what ran before;
	 * what runs is Before then.
	 */
	void open(@Nullable ProjectPath path) {
		ProjectFile file = open.get();
		ProjectPath running = file != null ? file.getProject().running() : null;
		if (running != null) {
			start(new Wanted(file.getProject().id(), running, path != null
					? StateActions.name(path)
					: activity.getString(R.string.state_before), path));
		}
	}

	/**
	 * Opens the state at path of the folder key: in the shader it was
	 * saved from, or, where that is not beside it, in the one that runs
	 * beside it. What ran in another shader is not kept, as at any tap on
	 * a shader.
	 */
	void openFile(@NonNull String key, @NonNull ProjectPath path) {
		if (isBusy() || kept.tapped != null && kept.tapped.shader == null &&
				kept.tapped.begun) {
			return;
		}
		Tapped tapped = new Tapped(key, path);
		tapped.begun = true;
		kept.tapped = tapped;
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				refuse(tapped, StateRefused.notRead());
				return;
			}
			openFile(tapped, project);
		});
	}

	// project is held until its shader is shown.
	private void openFile(@NonNull Tapped tapped,
			@NonNull OpenProject project) {
		ProjectPath running = StateActions.runs(open.get(), tapped.key,
				project.running()) ? project.running() : null;
		String root = holds.projects().isLibrary(tapped.key) ? null
				: project.name();
		ShaderState[] state = {null};
		ProjectPath[] shader = {null};
		queue(tapped.key, files -> {
			state[0] = read(files, tapped.file);
			String from = state[0].savedFrom();
			shader[0] = shaderOf(files, tapped.file, from, running);
			if (shader[0] == null || isOther(files, from, shader[0], root)) {
				throw StateRefused.notFrom(StateActions.name(tapped.file),
						shader(String.valueOf(from)));
			}
		}, why -> {
			if (!destroyed && kept.tapped == tapped) {
				if (why != null) {
					refuse(tapped, why);
				} else if (shader[0].equals(running)) {
					// It is read again, once there is room for it.
					state[0] = null;
					kept.tapped = null;
					open(tapped.file);
				} else {
					ProjectFile file = open.get();
					tapped.ran = file == null ? null
							: file.getProject().id() + "/" +
									file.getProject().running();
					tapped.shader = shader[0];
					tapped.state = state[0];
					// A pass runs by itself, as the state was saved.
					project.runThisFile(shader[0]);
					host.show(tapped.key, shader[0]);
				}
			}
			holds.release(project);
		});
	}

	// Beside the file at path: the one its state was saved from, else
	// running, else null.
	@Nullable
	static ProjectPath shaderOf(@NonNull ProjectStore files,
			@NonNull ProjectPath path, @Nullable String from,
			@Nullable ProjectPath running) {
		String folder = path.getFolder();
		String name = from != null
				? from.substring(from.lastIndexOf('/') + 1) : "";
		ProjectParseResult<ProjectPath> there = ProjectPath.parse(
				folder.isEmpty() ? name : folder + "/" + name);
		return !name.isEmpty() && there.isSuccess() &&
				files.exists(there.value())
				? there.value()
				: running != null && running.getFolder().equals(folder)
						? running : null;
	}

	/** The plan of running of the folder key was set. */
	void ran(@NonNull String key, @NonNull ProjectPath running) {
		Tapped tapped = kept.tapped;
		if (tapped == null || tapped.shader == null || !tapped.begun) {
			return;
		} else if (!key.equals(tapped.key) ||
				!running.equals(tapped.shader)) {
			if (!(key + "/" + running).equals(tapped.ran)) {
				// Something else was opened.
				kept.tapped = null;
			}
			return;
		}
		ShaderState state = tapped.state;
		tapped.state = null;
		if (state == null) {
			return;
		}
		view.startFrom(state.runBy(running), refused ->
				model.main.post(() -> ranFrom(tapped, refused)));
	}

	// It ran nothing yet that Undo could bring back.
	private void ranFrom(@NonNull Tapped tapped,
			@Nullable StateRefused refused) {
		if (kept.tapped != tapped || refused != null &&
				refused.isOvertaken() && destroyed) {
			// Its view went first: the next screen opens it again.
			return;
		} else if (refused != null && !refused.isLost()) {
			refuse(tapped, refused);
			return;
		}
		kept.tapped = null;
		model.answer(new StateActions.Answer(R.string.state_opened,
				StateActions.name(tapped.file), refused, 0, tapped.key,
				tapped.shader));
		model.look();
	}

	private void refuse(@NonNull Tapped tapped,
			@NonNull StateRefused refused) {
		if (kept.tapped == tapped) {
			kept.tapped = null;
			refuse(tapped.key, StateActions.name(tapped.file), tapped.file,
					refused);
		}
	}

	/** A frame was drawn: what a turn cut short begins again. */
	void drawn() {
		Tapped tapped = kept.tapped;
		if (tapped != null && !tapped.begun) {
			openFile(tapped.key, tapped.file);
		}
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

	// What runs is put into storage before the other is read: a small
	// phone has no room for both.
	private void start(@NonNull Wanted wanted) {
		if (isBusy() || !runs(wanted)) {
			return;
		}
		kept.wanted = wanted;
		wanted.begun = true;
		OpenProject open = this.open.get().getProject();
		String own = StateActions.from(holds.projects(), open,
				wanted.running);
		view.takeState((state, refused, picture) -> {
			ShaderState[] was = {state};
			model.main.post(() -> {
				if (destroyed) {
					return;
				} else if (refused != null || !runs(wanted)) {
					end(wanted, refused);
					return;
				}
				read(wanted, was, own, picture, project(this.open.get()));
			});
		});
	}

	// was is let go once it is stored.
	private void read(@NonNull Wanted wanted, @NonNull ShaderState[] was,
			@NonNull String own, @Nullable byte[] picture,
			@Nullable String project) {
		boolean keeps = was[0] != null;
		ShaderState[] next = {null};
		queue(wanted.key, files -> {
			BeforeStates before = holds.projects().before(wanted.key);
			if (keeps) {
				ShaderState seen = was[0].seenFrom(wanted.running);
				was[0] = null;
				try {
					before.put(wanted.running, out ->
							ShaderStateFile.write(seen, own, out), picture);
				} catch (IOException e) {
					throw StateRefused.notKept(StateActions.isFull(
							e.getMessage()));
				}
			}
			next[0] = wanted.file != null ? read(files, wanted.file)
					: read(before, wanted.running);
			String from = next[0].savedFrom();
			if (wanted.file != null && isOther(files, from, wanted.running,
					project)) {
				throw StateRefused.notFrom(wanted.name, shader(from));
			}
		}, why -> {
			if (destroyed) {
				// The next screen puts aside what runs then.
				return;
			} else if (why != null || !runs(wanted)) {
				drop(wanted);
				end(wanted, why);
				return;
			}
			view.startFrom(next[0].runBy(wanted.running), refused ->
					model.main.post(() -> started(wanted, refused, keeps)));
		});
	}

	// keeps: what ran is put aside. This screen may have gone meanwhile.
	private void started(@NonNull Wanted wanted,
			@Nullable StateRefused refused, boolean keeps) {
		if (refused != null && refused.isOvertaken() && destroyed) {
			// Its view went first.
			return;
		} else if (refused != null && !refused.isLost()) {
			drop(wanted);
			end(wanted, refused);
			return;
		}
		kept.wanted = null;
		if (!destroyed) {
			host.started();
		}
		int undo = keeps ? R.string.undo : 0;
		queue(wanted.key, files -> holds.projects().before(wanted.key)
				.take(wanted.running), why -> {
			model.answer(refused != null
					? new StateActions.Answer(0, null, refused, undo,
							wanted.key, wanted.running)
					: new StateActions.Answer(R.string.state_opened,
							wanted.name, null, undo, wanted.key,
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
		if (refused != null) {
			refuse(wanted.key, wanted.name, wanted.file, refused);
		}
	}

	private void refuse(@NonNull String key, @NonNull String name,
			@Nullable ProjectPath file, @NonNull StateRefused refused) {
		if (!refused.isOvertaken()) {
			kept.refusal = new Refusal(key, name, file, refused);
			model.tell();
		}
	}

	/** Says why nothing was opened, until that was read. */
	void tell() {
		Refusal refusal = kept.refusal;
		if (refusal == null || says != null && says.isShowing()) {
			return;
		}
		StateRefused refused = refusal.refused();
		var dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(refused.title(), refusal.name()))
				.setMessage(refused.say(activity.getResources()))
				.setPositiveButton(android.R.string.ok, null)
				.setOnDismissListener(d -> kept.refusal = null);
		if (refused.isUnreadable() && refusal.file() != null) {
			dialog.setNegativeButton(R.string.delete, (d, which) ->
					host.delete(refusal.key(), refusal.file()));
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
			@NonNull ProjectPath running) throws IOException, StateRefused {
		try (var in = before.read(running)) {
			return ShaderStateFile.read(in);
		} catch (EOFException e) {
			throw StateRefused.damaged();
		}
	}

	// On the projects' queue while nothing is opened: what an app that
	// ended in the middle put aside is what ran before, too.
	private long left(@NonNull String key, @NonNull ProjectPath running) {
		BeforeStates before = holds.projects().before(key);
		if (before == null) {
			return 0;
		}
		before.take(running);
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
			if (head == null || !isOther(files,
					ShaderStateFile.savedFrom(head), running, project)) {
				saved.add(new Saved(path, entry.modified()));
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
		if (from == null) {
			return false;
		}
		String now = project != null ? project + "/" + running
				: running.toString();
		int slash = from.lastIndexOf('/');
		String name = from.substring(slash + 1);
		if (name.equals(running.getFileName()) && last(from).equals(last(now))) {
			return false;
		}
		// Beside it, or where it was when it was saved.
		String folder = running.getFolder();
		return isThere(files, folder.isEmpty() ? name : folder + "/" + name,
				running) || isThere(files, project != null
				? from.substring(from.indexOf('/') + 1) : from, running);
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
