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
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Opens a saved state: from a sheet of those beside the shader that runs,
 * or by a tap on its file, which runs its shader first. What ran before
 * is kept as "Before", the first of the sheet, and Undo opens it; what is
 * refused leaves what runs as it is. What the person did not touch may
 * have run on by itself, so it is kept too, but in a place of its own:
 * looking through one's worlds loses none they changed. A turn in the
 * middle has the next screen begin again. Main thread only.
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

	/** The screen it is opened in. */
	interface Host {
		/** Shows the shader at path of the folder key, which runs. */
		void show(@NonNull String key, @NonNull ProjectPath path);

		/** A state was started: what lies over the picture goes. */
		void started();

		/** Asks whether to delete a file of the folder key. */
		void delete(@NonNull String key, @NonNull ProjectPath path);
	}

	// What is wanted in the shader running of the folder key, and the file
	// it is in, or null for the Before left at before. One tapped as a file
	// first finds its shader and shows it.
	private static final class Wanted {
		final String key;
		// Null until the file was looked into.
		@Nullable
		ProjectPath running;
		final String name;
		@Nullable
		final ProjectPath file;
		final long before;
		final boolean tapped;
		// Whether the screen there is was told to show its shader.
		boolean shows;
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
			tapped = false;
		}

		Wanted(@NonNull String key, @NonNull ProjectPath file) {
			this.key = key;
			this.file = file;
			name = StateActions.name(file);
			before = 0;
			tapped = true;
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
		// What ran before the one opened last, in the same shader.
		@Nullable
		private Wanted undo;
		// The shader whose plan was set last, and whether the person changed
		// what runs since it began.
		@Nullable
		private String shader;
		private boolean touched;
		// The same as it was when the last finger came down.
		private boolean touchedBefore;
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
	// Whether a plan was set in this screen.
	private boolean ran;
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
		if (kept.refusal != null && kept.refusal.refused().turn() != 0) {
			// The screen after this one has turned, as it asks.
			kept.refusal = null;
		}
		destroyed = true;
		if (kept.wanted != null) {
			kept.wanted.begun = false;
			kept.wanted.shows = false;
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

	/**
	 * Shows what can be opened: Before, then the newest first. asked: by
	 * the shader's own button, which is there also where there is nothing,
	 * so that is said.
	 */
	void choose(boolean asked) {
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
			} else if (asked) {
				Message.show(activity, R.string.state_nothing_saved);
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

	/**
	 * Opens the state at path of the folder key: in the shader it was
	 * saved from, or, where that is not beside it, in the one that runs
	 * beside it.
	 */
	void openFile(@NonNull String key, @NonNull ProjectPath path) {
		Wanted now = kept.wanted;
		if (now != null && (now.begun || !now.tapped)) {
			return;
		}
		Wanted wanted = new Wanted(key, path);
		wanted.begun = true;
		kept.wanted = wanted;
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project != null) {
				show(wanted, project);
			} else if (kept.wanted == wanted) {
				end(wanted, StateRefused.notRead());
			}
		});
	}

	// project is held until the file was looked into.
	private void show(@NonNull Wanted wanted, @NonNull OpenProject project) {
		ProjectPath running = StateActions.runs(open.get(), wanted.key,
				project.running()) ? project.running() : null;
		String root = holds.projects().isLibrary(wanted.key) ? null
				: project.name();
		ProjectPath[] shader = {null};
		queue(wanted.key, files -> {
			byte[] head = files.head(wanted.file, HEAD);
			String from = head != null ? ShaderStateFile.savedFrom(head)
					: null;
			if (from == null) {
				// Says why, mostly.
				from = String.valueOf(read(files, wanted.file).savedFrom());
			}
			shader[0] = shaderOf(files, wanted.file, from, running);
			if (shader[0] == null || isOther(files, from, shader[0], root)) {
				throw StateRefused.notFrom(wanted.name, shader(from));
			}
		}, why -> {
			holds.release(project);
			if (!destroyed && kept.wanted == wanted) {
				if (why != null) {
					end(wanted, why);
				} else if (shader[0].equals(running)) {
					kept.wanted = null;
					open(wanted.file);
					if (!ShaderLanguage.of(open.get().getPath().getFileName())
							.changesPicture()) {
						// No picture is behind such a text.
						host.show(wanted.key, running);
					}
				} else {
					wanted.running = shader[0];
					leave(wanted);
				}
			}
		});
	}

	// What runs, if it remembers anything, becomes its own shader's Before;
	// then the wanted one is shown.
	private void leave(@NonNull Wanted wanted) {
		if (!model.screen.canSave()) {
			run(wanted);
			return;
		}
		String key = open.get().getProject().id();
		ProjectPath running = open.get().getProject().running();
		putAside(key, running, (keeps, why) -> {
			if (kept.wanted == wanted && (why != null ||
					!StateActions.runs(open.get(), key, running))) {
				end(wanted, why);
			}
			kept.touched &= !keeps;
			queue(key, files -> holds.projects().before(key).take(running, 0),
					failed -> run(wanted));
		});
	}

	private void run(@NonNull Wanted wanted) {
		if (!destroyed && kept.wanted == wanted) {
			wanted.shows = true;
			// Its first frame begins with the state.
			wanted.begun = false;
			host.show(wanted.key, wanted.running);
		}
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

	/** Opens what ran before the state opened last, if its shader runs. */
	void undo() {
		if (kept.undo != null) {
			start(kept.undo);
		}
	}

	/** A finger came down on the picture. */
	void fingerDown() {
		kept.touchedBefore = kept.touched;
	}

	/** It asked to Save or Open: that changed nothing that runs. */
	void tapAsked() {
		kept.touched = kept.touchedBefore;
	}

	/** What was tapped is not to be opened any more. */
	void giveUp() {
		kept.wanted = null;
	}

	/** Another state runs: what ran before is not put back into it. */
	void forgetUndo() {
		kept.undo = null;
	}

	/** What runs was changed by the person. */
	void touched() {
		kept.touched = true;
	}

	/**
	 * A file is shown, or null where one could not be opened. The shader of
	 * a tapped state runs only now, as one that is damaged changes nothing.
	 * For another file the tap is given up: going back to what still runs
	 * builds nothing, so no plan and no frame would tell.
	 */
	void shown(@Nullable ProjectFile file) {
		Wanted wanted = kept.wanted;
		if (wanted == null || !wanted.tapped || wanted.begun == wanted.shows) {
			return;
		}
		OpenProject project = file != null ? file.getProject() : null;
		if (project == null || !project.id().equals(wanted.key) ||
				!file.getPath().equals(wanted.running)) {
			kept.wanted = null;
		} else if (!wanted.running.equals(project.running())) {
			// A pass runs by itself, as the state was saved.
			project.runThisFile(wanted.running);
		}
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
		if (wanted == null || wanted.begun ||
				wanted.shows && !runs(wanted)) {
			// The last of these: its shader is still to come.
			return;
		}
		kept.wanted = null;
		if (runs(wanted)) {
			start(wanted);
		} else if (wanted.tapped && !wanted.shows) {
			openFile(wanted.key, wanted.file);
		}
	}

	private boolean runs(@NonNull Wanted wanted) {
		return wanted.running != null &&
				StateActions.runs(open.get(), wanted.key, wanted.running);
	}

	private void start(@NonNull Wanted wanted) {
		if (isBusy() || !runs(wanted)) {
			return;
		}
		kept.wanted = wanted;
		wanted.begun = true;
		if (wanted.tapped) {
			// Its shader has just begun: nothing to keep.
			read(wanted, false);
			return;
		}
		putAside(wanted.key, wanted.running, (keeps, why) -> {
			if (kept.wanted != wanted) {
				// Given up.
				return;
			}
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
			if (destroyed || kept.wanted != wanted) {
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
		if (kept.wanted != wanted) {
			// Given up: another state runs, which is told nothing.
			return;
		}
		if (refused != null && refused.isOvertaken() && destroyed) {
			// Its view went first.
			return;
		} else if (refused != null && !refused.isLost()) {
			drop(wanted);
			// The turn it asks for brings the tapped Undo back.
			model.again |= refused.turn() != 0 && wanted == kept.undo;
			end(wanted, refused);
			return;
		}
		kept.wanted = null;
		// Else the shader began anew.
		boolean runs = refused == null;
		kept.touched = false;
		if (!destroyed) {
			host.started();
		}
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
				.setMessage(refused.turn() != 0
						? activity.getString(refused.turn(), refusal.name())
						: refused.say(activity.getResources()))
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
