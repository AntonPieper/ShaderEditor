package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.RenameDialog;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Saves the state of what runs as a file beside it, under a free name,
 * without a question; Rename stands beside the answer. Where nothing can
 * be put beside it, as in an example, a copy takes the state along. A
 * message tells the answer. Main thread only.
 */
public final class StateActions {
	/** The ending of a saved state. */
	public static final String SUFFIX = FileKind.STATE;

	/** What became of Save or Open, in the words of the screen that shows it. */
	record Answer(@StringRes int said, @Nullable Object word,
			@Nullable String other, @Nullable StateRefused refused,
			@StringRes int action, @NonNull String key,
			@Nullable ProjectPath file) {
		Answer(@StringRes int said, @Nullable Object word,
				@Nullable StateRefused refused, @StringRes int action,
				@NonNull String key, @Nullable ProjectPath file) {
			this(said, word, null, refused, action, key, file);
		}

		@NonNull
		String text(@NonNull Context context) {
			return refused != null ? refused.say(context.getResources())
					: context.getString(said, word instanceof Said why
							? SaidWords.of(context, why) : word, other);
		}

		static Answer saved(@NonNull String key, @NonNull ProjectPath file) {
			return new Answer(R.string.state_saved, name(file), null,
					R.string.nav_rename, key, file);
		}

		// Worded when a screen tells it.
		static Answer failed(@NonNull String key, @NonNull Said reason) {
			return isFull(reason.english())
					? new Answer(R.string.state_phone_full, null, null, 0, key,
							null)
					: new Answer(R.string.state_not_saved, reason, null, 0,
							key, null);
		}

		static Answer refused(@NonNull String key,
				@NonNull StateRefused refused) {
			return new Answer(0, null, refused, 0, key, null);
		}
	}

	// A state asked for: of running of the folder key, for a file of its
	// own or for a copy.
	private static final class Wish {
		final String key;
		final ProjectPath running;
		final boolean copy;
		// What the file is called, and what it says it is from.
		final String stem;
		final String from;
		// Whether the view of the screen there is was asked.
		boolean asked;

		Wish(@NonNull String key, @NonNull ProjectPath running, boolean copy,
				@NonNull String stem, @NonNull String from) {
			this.key = key;
			this.running = running;
			this.copy = copy;
			this.stem = stem;
			this.from = from;
		}
	}

	/** What a turn keeps: a file is written on, and its answer told after. */
	public static final class Model extends ViewModel {
		// Never cleared: what comes while no screen is there is kept here.
		final Handler main = new Handler(Looper.getMainLooper());
		// Until its state came. A view that goes before tells nothing: the
		// next one is asked, once it draws.
		@Nullable
		private Wish wish;
		@Nullable
		private Carried carried;
		private boolean writing;
		@Nullable
		private Answer answer;
		private boolean told = true;
		// The next screen tells the answer once more.
		boolean again;
		@Nullable
		StateActions screen;
		final StateOpening.Kept opening = new StateOpening.Kept();

		void answer(@NonNull Answer answer) {
			this.answer = answer;
			writing = false;
			told = false;
			again = false;
			tell();
		}

		void tell() {
			if (screen == null) {
				return;
			} else if (!told && answer != null) {
				told = true;
				screen.tell(answer);
			}
			screen.opening.tell();
		}

	}

	// The state a copy takes along: where it is from and, once that is
	// known, which file of which folder shows the copy.
	private static final class Carried {
		final ShaderState state;
		final byte[] picture;
		@Nullable
		String key;
		@Nullable
		ProjectPath shown;

		Carried(@NonNull ShaderState state, @Nullable byte[] picture) {
			this.state = state;
			this.picture = picture;
		}
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final ShaderViewManager view;
	// The file in the editor, null where none of a folder is.
	private final Supplier<ProjectFile> open;
	// Hears of a folder with a new or renamed file.
	private final Consumer<String> changed;
	private final Model model;
	private final StateOpening opening;
	@Nullable
	private Snackbar said;
	// A Restart was asked for and is not made yet.
	private boolean restarting;

	StateActions(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open,
			@NonNull Consumer<String> changed,
			@NonNull StateOpening.Host host) {
		this.activity = activity;
		this.holds = holds;
		this.view = view;
		this.open = open;
		this.changed = changed;
		model = new ViewModelProvider(activity).get(Model.class);
		model.screen = this;
		opening = new StateOpening(activity, holds, view, open, host, model);
		// Of the screen before this one, once this is made.
		model.main.post(model::tell);
	}

	void destroy() {
		opening.destroy();
		// A turn tells it again, as its Undo is not to be lost.
		if (model.again || said != null && said.isShownOrQueued()) {
			model.told = false;
			model.again = false;
		}
		if (model.screen == this) {
			model.screen = null;
		}
		if (model.wish != null) {
			model.wish.asked = false;
		}
		// A copy that is still made is shown by no other screen, which
		// offers one again.
		if (model.carried != null && model.carried.key == null) {
			model.carried = null;
			model.told = false;
		}
	}

	/** Whether what runs is of the file open, and remembers something. */
	boolean canSave() {
		ProjectFile file = open.get();
		return file != null && file.getProject().running() != null &&
				view.showsPicture() && view.hasShaderSettled() &&
				view.passes().remembers();
	}

	/** Whether look found something to open. */
	boolean canOpen() {
		return opening.hasFound() && canSave();
	}

	void open() {
		if (model.wish == null) {
			opening.choose(false);
		}
	}

	/**
	 * The shader's own button, Save or Open. Each tap saves a file at most,
	 * and none while the message of the last still shows: a shader that
	 * says Save everywhere fills no folder.
	 */
	void asked(boolean save) {
		opening.tapAsked();
		if (!save) {
			if (model.wish == null && canSave()) {
				opening.choose(true);
			}
		} else {
			// Once for each tap, and none until the save before is done.
			save();
		}
	}

	/** Opens the state in the file at path of the folder key. */
	void openFile(@NonNull String key, @NonNull ProjectPath path) {
		if (model.wish == null) {
			opening.openFile(key, path);
		}
	}

	/** Looks for what Open can show; then runs found. */
	void look(@NonNull Runnable found) {
		opening.look(found);
	}

	void save() {
		if (!canSave() || model.wish != null || model.writing ||
				opening.isBusy()) {
			return;
		}
		ProjectFile file = open.get();
		OpenProject project = file.getProject();
		String key = project.id();
		ProjectPath running = project.running();
		if (file.isReadOnly() || file.isSingle()) {
			boolean example = holds.projects().isExamples(key);
			model.answer(new Answer(example ? R.string.state_in_example
					: R.string.state_no_place, running.getFileName(), null,
					R.string.duplicate_shader, key, null));
			return;
		}
		String name = project.name();
		ask(new Wish(key, running, false, stem(running, name),
				from(holds.projects(), project, running)));
	}

	// Which shader it is, for a person to read.
	@NonNull
	static String from(@NonNull Projects projects,
			@NonNull OpenProject project, @NonNull ProjectPath running) {
		return projects.isLibrary(project.id()) || project.name() == null
				? running.toString() : project.name() + "/" + running;
	}

	/** A frame was drawn: what a turn cut short is asked for again. */
	void drawn() {
		opening.drawn();
		Wish wish = model.wish;
		if (wish == null || wish.asked) {
			return;
		} else if (runs(wish)) {
			// Even if it remembers nothing any more, as that is an answer.
			ask(wish);
		} else {
			model.wish = null;
			model.answer(notRunning(wish));
		}
	}

	// Taken on the GL thread.
	private void ask(@NonNull Wish wish) {
		model.wish = wish;
		wish.asked = true;
		view.takeState((state, refused, picture) -> model.main.post(() ->
				taken(wish, state, refused, picture)));
	}

	// This screen may have gone meanwhile.
	private void taken(@NonNull Wish wish, @Nullable ShaderState state,
			@Nullable StateRefused refused, @Nullable byte[] picture) {
		StateActions now = model.screen;
		if (model.wish != wish ||
				now != this && state == null && refused == null ||
				now == null && wish.copy) {
			// It came already, or the next screen asks.
			return;
		}
		model.wish = null;
		if (refused != null) {
			model.answer(Answer.refused(wish.key, refused));
		} else if (state == null || now != null && !now.runs(wish)) {
			// Else the state of another shader would get its name.
			model.answer(notRunning(wish));
		} else if (wish.copy) {
			now.open.get().copyElsewhere();
			model.carried = new Carried(state.seenFrom(wish.running),
					picture);
		} else {
			write(wish.key, wish.running, wish.stem, wish.from,
					state.seenFrom(wish.running), picture, null);
		}
	}

	private boolean runs(@NonNull Wish wish) {
		return runs(open.get(), wish.key, wish.running);
	}

	// Whether running of the folder key runs, file being the one open.
	static boolean runs(@Nullable ProjectFile file, @NonNull String key,
			@NonNull ProjectPath running) {
		return file != null && file.getProject().id().equals(key) &&
				running.equals(file.getProject().running());
	}

	static boolean isFull(@Nullable String reason) {
		return reason != null && reason.contains("No space left on device");
	}

	@NonNull
	private static Answer notRunning(@NonNull Wish wish) {
		return new Answer(R.string.state_not_running,
				wish.running.getFileName(), null, 0, wish.key, null);
	}

	// state is as seen from running; instead is told where it is saved, if
	// not null.
	private void write(@NonNull String key, @NonNull ProjectPath running,
			@NonNull String stem, @NonNull String from,
			@NonNull ShaderState state, @Nullable byte[] picture,
			@Nullable Answer instead) {
		// The model alone: the screen may go meanwhile.
		Model model = this.model;
		Projects projects = holds.projects();
		ProjectPath[] made = {null};
		model.writing = true;
		projects.change(key, files -> put(files, running, stem,
				out -> ShaderStateFile.write(state, from, out), made),
				change -> {
			if (change instanceof ProjectStore.Done done) {
				if (picture != null) {
					projects.setPreview(key, made[0], done.revision(), picture,
							problem -> {
							});
				}
				if (model.screen != null) {
					model.screen.changed.accept(key);
				}
				model.answer(instead != null ? instead
						: Answer.saved(key, made[0]));
			} else {
				model.answer(Answer.failed(key,
						((ProjectStore.Refused) change).said()));
			}
		});
	}

	// On the projects' queue. The first free name beside running, which
	// made gets.
	@NonNull
	static ProjectStore.Change put(@NonNull ProjectStore files,
			@NonNull ProjectPath running, @NonNull String stem,
			@NonNull ProjectStore.Source source,
			@NonNull ProjectPath[] made) {
		String folder = running.getFolder();
		ProjectStore.Listing listing = files.list(folder.isEmpty()
				? null : ProjectPath.of(folder));
		if (!(listing instanceof ProjectStore.Entries entries)) {
			return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
					listing instanceof ProjectStore.Unlisted unlisted
							? unlisted.said()
							: Said.of(Said.Kind.FOLDER_GONE));
		}
		List<String> names = new ArrayList<>();
		for (ProjectStore.Entry entry : entries.entries()) {
			names.add(entry.name());
		}
		made[0] = beside(running, new Naming(names).numbered(stem, SUFFIX));
		try {
			return files.write(made[0], source, null);
		} catch (OutOfMemoryError e) {
			// A folder elsewhere takes the bytes only as a whole.
			return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.TOO_LARGE_FOR_DEVICE));
		}
	}

	// What the shader is called: a main.frag as its folder, the project of
	// name where it lies at the root.
	@NonNull
	static String stem(@NonNull ProjectPath running, @Nullable String name) {
		String folder = running.getFolder();
		return Naming.stem(!running.getFileName().equals(
				ProjectManifest.MAIN.toString()) ? running.getFileName()
				: folder.isEmpty() ? name
				: folder.substring(folder.lastIndexOf('/') + 1), "main");
	}

	@NonNull
	static ProjectPath beside(@NonNull ProjectPath file,
			@NonNull String name) {
		String folder = file.getFolder();
		return ProjectPath.of(folder.isEmpty() ? name : folder + "/" + name);
	}

	// Without its ending.
	@NonNull
	static String name(@NonNull ProjectPath file) {
		String name = file.getFileName();
		return name.endsWith(SUFFIX)
				? name.substring(0, name.length() - SUFFIX.length())
				: name;
	}

	private void tell(@NonNull Answer answer) {
		Snackbar bar = Message.make(activity,
				answer.text(activity), Snackbar.LENGTH_LONG);
		said = bar;
		if (answer.action() != 0) {
			Message.hold(bar.setAction(answer.action(), v -> act(answer)));
		} else {
			bar.show();
		}
	}

	@NonNull
	String answer() {
		return model.answer != null
				? model.answer.text(activity) : "";
	}

	int action() {
		return model.answer != null ? model.answer.action() : 0;
	}

	void act() {
		if (model.answer != null) {
			act(model.answer);
		}
	}

	private void act(@NonNull Answer answer) {
		if (answer.said() == R.string.restarted) {
			view.undoRestart();
			opening.touched();
		} else if (answer.action() == R.string.undo) {
			opening.undo();
		} else if (answer.file() != null) {
			rename(answer.key(), answer.file());
		} else {
			copy(answer.key());
		}
	}

	private void rename(@NonNull String key, @NonNull ProjectPath file) {
		Naming naming = new Naming(List.of());
		RenameDialog.Shown[] shown = {null};
		boolean[] busy = {false};
		shown[0] = RenameDialog.show(activity, R.string.nav_rename,
				R.string.nav_rename, name(file), name -> NewSheet.describe(
						activity, naming.check(name), name), null, null,
				name -> {
			ProjectPath to = beside(file, name + SUFFIX);
			if (to.equals(file)) {
				shown[0].dismiss();
			} else if (!busy[0]) {
				busy[0] = true;
				rename(key, file, to, problem -> {
					busy[0] = false;
					if (problem != null) {
						shown[0].fail(problem);
					} else {
						shown[0].dismiss();
					}
				});
			}
		});
	}

	// done gets why it was not renamed, or null.
	private void rename(@NonNull String key, @NonNull ProjectPath file,
			@NonNull ProjectPath to, @NonNull Consumer<String> done) {
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				done.accept(activity.getString(R.string.nav_cannot_rename,
						name(file),
						SaidWords.of(activity, opened.problem())));
				return;
			}
			project.rename(file, to, moved -> {
				holds.release(project);
				if (moved instanceof OpenProject.Refused refused) {
					done.accept(refused.refusal() == ProjectStore.Refusal.EXISTS
							? activity.getString(R.string.nav_name_taken,
									name(to))
							: activity.getString(R.string.nav_cannot_rename,
									name(file),
									SaidWords.of(activity, refused.said())));
					return;
				}
				done.accept(null);
				changed.accept(key);
				model.answer(Answer.saved(key, to));
			});
		});
	}

	// Of the file open, if it is still the one the answer was about.
	private void copy(@NonNull String key) {
		ProjectFile file = open.get();
		if (file == null || !file.getProject().id().equals(key) ||
				model.wish != null) {
			return;
		}
		ProjectPath running = file.getProject().running();
		if (running == null) {
			file.copyElsewhere();
		} else {
			ask(new Wish(key, running, true, "", ""));
		}
	}

	/** A copy is asked for, by whomever, or failed: no other's state goes. */
	void copying() {
		model.carried = null;
	}

	/** The copy is made and shows shown of the folder key. */
	void copied(@NonNull String key, @NonNull ProjectPath shown) {
		if (model.carried != null) {
			model.carried.key = key;
			model.carried.shown = shown;
		}
	}

	/**
	 * Another state of the shader is about to run: a saved one on its way is
	 * not put into that.
	 */
	void leaving() {
		opening.giveUp();
	}

	/** Another state of the shader runs: what was to be undone ends. */
	void wentElsewhere() {
		touched();
		restarting = false;
		// Also what is not shown at this moment, as after a turn.
		opening.forgetUndo();
		if (model.answer != null && model.answer.action() == R.string.undo) {
			model.answer = null;
		}
		if (said != null && action() == R.string.undo) {
			said.dismiss();
		}
	}

	/** A finger came down on the picture. */
	void fingerDown() {
		opening.fingerDown();
	}

	/** The person changes what runs. */
	void touched() {
		opening.touched();
	}

	/**
	 * What runs is started anew. Returns whether the Undo of the Restart
	 * before still stands or is about to: a second tap is not to take it
	 * away.
	 */
	boolean restarts() {
		touched();
		boolean again = restarting || model.answer != null &&
				model.answer.said() == R.string.restarted &&
				said != null && said.isShownOrQueued();
		restarting = true;
		return again;
	}

	/** It was: whether what the shader kept is aside, for Undo. */
	void restarted(boolean undoable) {
		restarting = false;
		if (!undoable) {
			return;
		}
		ProjectFile file = open.get();
		ProjectPath running = file != null ? file.getProject().running() : null;
		if (running != null) {
			model.answer(new Answer(R.string.restarted, null, null,
					R.string.undo, file.getProject().id(), running));
		}
	}

	/** file is in the editor now, or null: one could not be opened. */
	void shown(@Nullable ProjectFile file) {
		opening.shown(file);
	}

	/** The plan of running of file was set: a copy goes on as it was. */
	void ran(@NonNull ProjectFile file, @NonNull ProjectPath running) {
		if (opening.ran(file.getProject().id(), running)) {
			restarting = false;
			if (said != null && action() == R.string.undo) {
				// It is of the shader before.
				said.dismiss();
			}
		}
		Carried copy = model.carried;
		if (copy == null || copy.key == null) {
			return;
		}
		OpenProject project = file.getProject();
		String key = project.id();
		if (!key.equals(copy.key) || !file.getPath().equals(copy.shown)) {
			// It runs before its file is shown.
			return;
		}
		String stem = stem(running, project.name());
		view.startFrom(copy.state.runBy(running), refused ->
				model.main.post(() -> {
			boolean overtaken = refused != null && refused.isOvertaken();
			if (model.carried != copy || overtaken && model.screen != this) {
				// The next screen starts it.
				return;
			}
			model.carried = null;
			write(key, running, stem, running.toString(), copy.state,
					copy.picture, refused != null && !overtaken
							? Answer.refused(key, refused) : null);
		}));
	}
}
