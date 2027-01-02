package de.markusfisch.android.shadereditor.activity.managers;

import android.app.ActivityManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewStub;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.git.GitFeature;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.navigation.PathName;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.BuiltLines;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.ChosenValues;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.tuning.ControlValues;
import de.markusfisch.android.shadereditor.tuning.ToControl;
import de.markusfisch.android.shadereditor.tuning.TunedPlace;
import de.markusfisch.android.shadereditor.tuning.TunedPreparation;
import de.markusfisch.android.shadereditor.tuning.Tuner;
import de.markusfisch.android.shadereditor.tuning.TuningSession;
import de.markusfisch.android.shadereditor.tuning.Window;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Opens files of folders in the editor and keeps the one open: its
 * project stays open while it is, and its unsaved text is journaled
 * when the app goes to the background and checked against storage when
 * it returns. A tap on a file runs it when it can run and what runs
 * does not use it already. Main thread only.
 */
public final class ProjectFileManager {
	public interface Listener extends ProjectFile.Listener {
		void onShown(@NonNull ProjectFile file);

		// The file in the editor is taken as another language than before.
		default void onLanguage() {
		}

		// The file in the editor is about to be left, its project still open.
		default void onLeaving() {
		}

		// The file at path of key is about to be asked into the editor; then
		// runs once what stands round it is read.
		default void onAsked(@NonNull String key, @NonNull ProjectPath path,
				@NonNull Runnable then) {
			then.run();
		}

		// A file comes into the editor, which still has the text before.
		default void onShowing() {
		}

		// A file or folder of the folder opened before with key has a new
		// name, before the file in the editor is shown under it, at shown.
		void onRenamed(@NonNull String key, @NonNull ProjectPath from,
				@NonNull ProjectPath to, @NonNull ProjectPath shown);

		/** A file that was asked for cannot be opened in its folder. */
		default void onOpenFailed(@NonNull String key,
				@NonNull ProjectPath path) {
		}

		// What a tap opened was decided: it shows a picture of its own, as a
		// shader that starts or ran already, or not, as a file of what ran
		// or a text.
		default void onTapDecided(@NonNull ProjectFile file, boolean runs) {
		}

		// What a tap opened is left before that was decided; its text tells.
		default void onTapLeft(@NonNull ProjectFile file, @NonNull Text text) {
		}

		// The engine was given what runs with other values for its
		// controls, as uniforms while their panel is open.
		default void onAdjusted(boolean open) {
		}

		// What the engine has stands for the build just made: no picture
		// of it follows.
		default void onStands() {
		}

		// A shader tapped is read, or nothing is built for it after all.
		default void onOpening(@Nullable Opening opening) {
		}

		// A file was opened, rather than followed to a new name.
		void onOpened();

		/** What runs is about to be built. */
		default void onBuilds() {
		}

		// A conflict is to be seen in the code: what lies over it goes.
		default void onDecide() {
		}

		// Whether something lies over the code and what is at its foot.
		default boolean isCodeCovered() {
			return false;
		}

		// The file in the editor was deleted, or the one open before the screen
		// was made again is gone: show something else.
		void onGone();

		// The file of what the screen saved, of the project of key, is not
		// there anymore.
		default void onWentWhileStopped(@NonNull String key) {
			onGone();
		}

		void onMoved(@NonNull String key);

		// Files were renamed, deleted or brought back: what a screen read
		// about a path of the project may have moved.
		default void onFilesMoved() {
		}

		// As asked, because the text was about to change or run, or because it
		// could not be tuned (errors say why; empty otherwise).
		default void onTuningEnded(@NonNull List<ProjectDiagnostic> errors) {
		}

		// A build of the text runs: shader, if any, has these controls, with
		// these values chosen.
		default void onControls(@Nullable ProjectPath shader,
				@NonNull List<Control> controls,
				@NonNull Map<Control.Key, double[]> values) {
		}
	}

	public interface Engine {
		// heard, if not null, hears whether it draws.
		void continuePlan(@NonNull Preparation preparation, float quality,
				@NonNull Object picture, @NonNull List<Tuning> tunings,
				@Nullable Tuning.Listener heard);

		// See ShaderEngine.setSpeed.
		void setSpeed(float speed);

		// With the next frame.
		void applyTuning();

		// What it drew last, to be drawn when picture runs again and does not
		// build, or null when that is not of picture.
		@Nullable
		ShaderEngine.Drawn drawn(@NonNull Object picture);

		// 0 while unknown.
		int language();

		// Whether error is of the last report, and that is of the build of
		// preparation.
		boolean reported(@Nullable Preparation preparation,
				@NonNull ProjectDiagnostic error);
	}

	public interface Runner {
		// Null when nothing runs, and then report nothingRuns. speed: of
		// the clock, 1 but where somebody chose another. given, once the
		// engine has both, now or later; never when another run came first.
		void run(@Nullable Preparation preparation,
				@NonNull List<ProjectDiagnostic> nothingRuns, float quality,
				float speed, @NonNull Runnable given);
	}

	@NonNull
	private final AppCompatActivity activity;
	@NonNull
	private final EditorFragment editor;
	@NonNull
	private final ProjectHolds holds;
	@NonNull
	private final Listener listener;
	@NonNull
	private final Runner runner;
	@NonNull
	private final Engine engine;
	// One at a time.
	@NonNull
	private final Tuner tuner;
	@NonNull
	private final MemoryGuard memory = MemoryGuard.install();
	private final ExecutorService tuning =
			Executors.newSingleThreadExecutor();
	private boolean tuningEdits;
	// Waits for the build of a text with a new control.
	@Nullable
	private Runnable controlMade;
	// While what runs is one of them.
	@Nullable
	private Document tunedDocument;
	@Nullable
	private OpenProject tunedProject;
	@Nullable
	private Set<Integer> tunedStates;
	// What runs.
	@Nullable
	private Chosen ran;
	@Nullable
	private Document describedDocument;
	private int describedState;
	// The open panel's build, whose uniforms take a value without a build,
	// and the values set since it was asked for; an answer for a panel
	// asked before is void.
	@Nullable
	private ControlValues.Build adjusted;
	private final Map<Control.Key, double[]> adjustedNow = new HashMap<>();
	private int adjustAsked;
	@Nullable
	private ProjectFile file;
	// What the editor took the file as when it was last given it.
	private ShaderLanguage shownAs;
	private boolean shownWithPicture;
	// What changed outside the app, once made.
	@Nullable
	private View bar;
	private final MergeWithStored merge;
	// The file being merged, and whether that takes long enough to be told.
	@Nullable
	private ProjectFile merging;
	private boolean mergesLong;
	// The sentence of the bar a screen reader was sent to last.
	@Nullable
	private String pointed;
	@Nullable
	private OpenProject.Build build;
	@Nullable
	private OpenProject built;
	// The last build handed over, and the last the engine got: the library
	// answers only the newest.
	private int handed;
	private int got;
	@Nullable
	private ProjectPath builtEntry;
	// Of what runs, as built; null while nothing does.
	@Nullable
	private ProjectHolds.Picture picture;
	// What the project in the editor tells: by it leave() knows its own.
	private final Runnable changes = this::changed;
	// Once the file asked for last is shown, or 0; the column, or -1.
	private int line;
	private int column;
	// The file asked for last came from a line, as a jump: its landing is
	// said as a jump's. Until the ask ends, a screen reader hears nothing of
	// the file left.
	private boolean landing;
	// The file asked for last until it is shown, and the one tapped in the
	// row until it is known what it is; null for the one shown. While there
	// is one, no key reaches the text shown, unless that became it.
	@Nullable
	private ProjectPath coming;
	@Nullable
	private ProjectPath tappedInRow;
	// What says that one of them is read, and which.
	@Nullable
	private Snackbar loading;
	@Nullable
	private ProjectPath said;
	final RowFiles.Opener rowOpener = new RowFiles.Opener() {
		@Override
		public void onAsked(@NonNull ProjectPath path) {
			tappedInRow = isShown(key, path) ? null : path;
			await();
		}

		@Override
		public void onForgotten() {
			tappedInRow = null;
			await();
		}

		@Override
		public void open(@NonNull ProjectPath path) {
			tappedInRow = null;
			switchTo(path);
			await();
		}
	};
	@Nullable
	private String key;
	// Until it is known whether it can run.
	@Nullable
	private ProjectPath deciding;
	// An answer for a file asked before is void.
	private int asked;
	private int heard;
	private boolean stale;
	private boolean destroyed;

	public ProjectFileManager(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editor, @NonNull ProjectHolds holds,
			@NonNull Listener listener, @NonNull Runner runner,
			@NonNull Engine engine) {
		this.activity = activity;
		this.runner = runner;
		this.engine = engine;
		tuner = new Tuner(new TuningHost(),
				ContextCompat.getMainExecutor(activity), tuning);
		this.editor = editor;
		this.holds = holds;
		this.listener = listener;
		merge = new MergeWithStored(activity, listener);
	}

	@Nullable
	public ProjectFile file() {
		return file;
	}

	@Nullable
	public String key() {
		return file != null ? key : null;
	}

	// What runs was prepared by it, or null.
	@Nullable
	public OpenProject.Build build() {
		return build;
	}

	// Of what was built last, or null.
	@Nullable
	ProjectHolds.Picture picture() {
		return picture;
	}

	/** A shader tapped, which is to be built, and what it is called. */
	record Opening(@NonNull String key, @NonNull ProjectPath path,
			@NonNull String name) {
	}

	/** Whether path is the file asked for and not shown yet. */
	boolean reads(@NonNull ProjectPath path) {
		return path.equals(coming);
	}

	// As a tap on it does.
	public void open(@NonNull String key, @NonNull ProjectPath path,
			boolean single) {
		if (!isShown(key, path) && mayBuild(key, path)) {
			// Asked for before it is named.
			asks(path);
			listener.onOpening(new Opening(key, path,
					file != null && key.equals(this.key)
							? file.called(path) : told(key, path.toString())));
		} else {
			replaces();
		}
		open(key, path, single, true, null);
	}

	// Of a project not read yet: a main file as its folder, as a row, or,
	// in no folder, as the list of recents calls its place.
	@NonNull
	private String told(@NonNull String key, @NonNull String path) {
		if (path.equals(ProjectManifest.MAIN.toString()) &&
				!holds.projects().isLibrary(key)) {
			String name = holds.projects().shownName(key);
			if (name != null && !name.isEmpty()) {
				return name;
			}
		}
		return PathName.is(path)
				? path.substring(PathName.start(path), PathName.end(path))
				: path;
	}

	// Not a note, nor what the running shader reads and a tap only shows.
	private boolean mayBuild(@NonNull String key, @NonNull ProjectPath path) {
		return ShaderLanguage.tapRule(path.getFileName()) !=
				ShaderLanguage.TapRule.OPENS && (file == null ||
				!key.equals(this.key) ||
				!path.equals(file.getProject().running()) &&
						runsTapped(file.getProject(), path, true));
	}

	// Go to path, a file of the row of the one in the editor: at once when
	// its document is in memory, with no reading of its text. What runs
	// stays. One that cannot be opened leaves the row.
	public void switchTo(@NonNull ProjectPath path) {
		ProjectFile shown = file;
		if (shown == null) {
			return;
		}
		// Before the file asked for is another.
		replaces();
		if (path.equals(shown.getPath())) {
			// A file asked for before no longer comes.
			++asked;
			arrived();
			return;
		}
		OpenProject project = shown.getProject();
		if (!showNow(key, project, path, shown.isSingle(), false, 1f)) {
			open(key, path, shown.isSingle(), false, 1f, null, () -> {
				project.forget(path);
				listener.onChanged();
			});
		}
	}

	// With no reading of its text; false when its document is not in memory.
	private boolean showNow(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, boolean single, boolean tapped,
			float quality) {
		// Also a text of an update: the row asks storage whether it still
		// waits, and what is typed in one that does not is carried on.
		if (project.document(path) == null) {
			return false;
		}
		int ask = ++asked;
		line = 0;
		asks(path);
		// show() lets go of the file left, which is of the same project.
		holds.hold(project);
		prepare(project, path, () -> {
			if (ask != asked || destroyed || project.document(path) == null) {
				if (ask == asked) {
					arrived();
					listener.onOpening(null);
				}
				holds.release(project);
				return;
			}
			// Showing may drop the file left from memory.
			keepPlace();
			Document document = project.show(path);
			show(key, project, path, document, single, tapped, quality);
			// Another app may have written it: read again behind the text
			// shown, as every opening does. What is found shows as changes do.
			ProjectFile shown = file;
			int revision = document.revision();
			project.load(path, ProjectStore.UNKNOWN, problem -> {
				if (file == shown && document.revision() != revision) {
					run();
				}
			});
		});
		return true;
	}

	// Runs then once what the editor shows of path first is made, at the line
	// a jump goes to: the file shown stays until then.
	private void prepare(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Runnable then) {
		Document document = project.document(path);
		if (document == null) {
			then.run();
		} else {
			Runnable kept = project.keep(path);
			editor.prepare(document, project.syntax(path),
					project.scroll(path), line - 1, () -> {
						then.run();
						kept.run();
					});
		}
	}

	// The library, whose root files are shaders, is known. A screen made
	// again may show its file before that: what depends on the library is
	// settled for that file now.
	public void onLibrary() {
		ProjectFile shown = file;
		if (shown != null && holds.projects().isLibrary(key)) {
			editor.setShaderToy(Library.convertsShaderToy(shown.getPath()));
		}
	}

	// As the file it showed last: what runs there runs, whatever the file
	// is.
	public void show(@NonNull String key, @NonNull ProjectPath path,
			boolean single) {
		if (!held(key, path)) {
			open(key, path, single, false, null);
		}
	}

	// Whether path is not opened again without being asked for: then nothing
	// is open.
	private boolean held(@NonNull String key, @NonNull ProjectPath path) {
		if (!memory.holds(key, path.toString())) {
			return false;
		}
		listener.onFailed(activity.getString(
				R.string.file_not_opened_after_memory, path.toString()));
		listener.onGone();
		return true;
	}

	/**
	 * Show the copy at path of the library, known by key; made runs once
	 * it is, before the file it is of is let go.
	 */
	public void showCopy(@NonNull String key, @NonNull ProjectPath path,
			@NonNull Runnable made) {
		open(key, path, false, false, made);
	}

	/** Counts the files asked for, also one that is not shown yet. */
	int asked() {
		return asked;
	}

	/**
	 * Show path at line, from 1, as an error does, with the caret at column,
	 * from 0, in it for -1, or at its error for EditorFragment.AT_ERROR;
	 * what runs stays.
	 */
	public void openAt(@NonNull ProjectPath path, int line, int column) {
		ProjectFile shown = file;
		if (shown == null) {
			return;
		}
		// Before the file asked for is another.
		replaces();
		if (path.equals(shown.getPath())) {
			// A file asked for before no longer comes.
			++asked;
			arrived();
			editor.navigateTo(line, column);
			return;
		}
		// What is shown stays where that cannot be opened, as a file that comes
		// only with an update of its library.
		open(key, path, shown.isSingle(), false, 1f, null, null);
		this.line = line;
		this.column = column;
		landing = true;
		editor.arriving(true);
	}

	// Where the caret goes once a file asked for is there, and what runs
	// then.
	private record Landing(String key, ProjectPath path, int line,
			int column, Runnable then) {
	}

	@Nullable
	private Landing land;

	/**
	 * Once the file at path of key, which is asked for next, is in the
	 * editor, goes to column of line in it and runs then; another file that
	 * comes first, or that it cannot be opened, ends that.
	 */
	public void landAt(@NonNull String key, @NonNull ProjectPath path,
			int line, int column, @NonNull Runnable then) {
		land = new Landing(key, path, line, column, then);
	}

	private void land() {
		Landing now = land;
		land = null;
		if (now != null && isShown(now.key, now.path)) {
			editor.navigateTo(now.line, now.column);
			now.then.run();
		}
	}

	private void open(@NonNull String key, @NonNull ProjectPath path,
			boolean single, boolean tapped, @Nullable Runnable made) {
		// A file asked for that is not the one shown before: something else
		// is shown.
		open(key, path, single, tapped, 1f, made,
				tapped ? null : listener::onGone);
	}

	// made runs once it opens and failed when it cannot, unless null.
	private void open(@NonNull String key, @NonNull ProjectPath path,
			boolean single, boolean tapped, float quality,
			@Nullable Runnable made, @Nullable Runnable failed) {
		int ask = ++asked;
		line = 0;
		asks(isShown(key, path) ? null : path);
		if (file == null) {
			// Of any size until it is read. Beside another file, that one is
			// what takes the memory until this one is shown.
			memory.open(key, path.toString(), Integer.MAX_VALUE);
		}
		// Counts as the folder open last once its file shows.
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				failed(ask, path, opened.problem(), failed);
				return;
			} else if (ask != asked || destroyed) {
				holds.release(project);
				return;
			}
			// Before it is asked whether the text waits: an update may end
			// while this reads, and nothing may come between that and the load.
			listener.onAsked(key, path, () -> waiting(project, path, is ->
					project.load(is, ProjectStore.UNKNOWN, problem ->
							prepare(project, is, () -> loaded(key, project,
									is, single, tapped, quality, made, failed,
									ask, problem)))));
		});
	}

	// The file to open for path: of a text of an update that no longer
	// waits, the library's file.
	private static void waiting(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Consumer<ProjectPath> then) {
		ProjectPath copy = HalfUpdate.copyOf(path);
		if (copy == null) {
			then.accept(path);
			return;
		}
		project.waits(Collections.singletonList(path), waiting ->
				then.accept(waiting.isEmpty()
						? HalfUpdate.target(path)
						: path));
	}

	private void loaded(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, boolean single, boolean tapped,
			float quality, @Nullable Runnable made, @Nullable Runnable failed,
			int ask, @Nullable Said problem) {
		boolean asks = problem == null && ask == asked && !destroyed;
		if (asks) {
			// Showing may drop the file left from memory.
			keepPlace();
		}
		Document document = asks ? project.show(path) : null;
		if (document == null) {
			holds.release(project);
			failed(ask, path, problem, failed);
			// A file tapped that cannot be opened may be gone: its folder is
			// listed as storage has it now.
			if (tapped && problem != null) {
				listener.onMoved(key);
				if (ask == asked && !destroyed) {
					listener.onOpenFailed(key, path);
				}
			}
			return;
		}
		if (made != null) {
			made.run();
		}
		show(key, project, path, document, single, tapped, quality);
	}

	private void noteOpen() {
		Document document = file != null
				? file.getProject().document(file.getPath()) : null;
		if (document != null && key != null) {
			memory.open(key, file.getPath().toString(),
					document.text().length());
		} else {
			memory.close();
		}
	}

	// A reason that names the file says enough by itself.
	static boolean names(@NonNull Said reason, @NonNull ProjectPath path) {
		return reason.values().contains(path.toString());
	}

	private void failed(int ask, @NonNull ProjectPath path,
			@Nullable Said problem, @Nullable Runnable then) {
		if (ask == asked) {
			arrived();
			land = null;
			listener.onOpening(null);
		}
		if (ask != asked || destroyed || problem == null) {
			return;
		}
		noteOpen();
		String words = SaidWords.of(activity, problem);
		listener.onFailed(names(problem, path)
				? words
				: activity.getString(R.string.file_cannot_open,
						path.toString(), words));
		if (then != null) {
			then.run();
		}
	}

	private void show(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Document document,
			boolean single, boolean tapped, float quality) {
		boolean stays = file != null && file.getProject() == project;
		if (stays) {
			// Chosen for what runs, which stays.
			quality = file.getQuality();
		}
		listener.onShowing();
		leave(stays, !stays);
		this.key = key;
		ProjectFile shown = new ProjectFile(activity, project, path, single,
				() -> holds.projects().isLibrary(key), listener);
		shown.setQuality(quality);
		file = shown;
		project.remember();
		noteOpen();
		heard = last(project.events(0));
		project.setListener(ContextCompat.getMainExecutor(activity), changes);
		project.setBeforeReading(() -> endTuning(true));
		project.setPaused(() -> {
			// A save would end the tuning, whose end saves.
			if (!isTuning()) {
				shown.savePaused();
			}
		});
		showInEditor(project, path, document, project.scroll(path));
		listener.onShown(shown);
		listener.onOpened();
		showOutside();
		merge.showNew();
		if (line > 0) {
			editor.navigateTo(line, column);
			line = 0;
		} else if (landing) {
			editor.landed();
		}
		arrived();
		land();
		deciding = tapped ? path : null;
		decide();
		if (look()) {
			listener.onChanged();
		}
		// Also for a file of the same project: an edit may still wait, and
		// the editor has to be told the lines.
		run();
	}

	// What the file in the editor is may change with what runs, with the
	// last build, with a rename, or because it was said.
	private void recolor() {
		ProjectFile shown = file;
		if (shown == null) {
			return;
		}
		OpenProject project = shown.getProject();
		Document document = project.document(shown.getPath());
		if (document == null) {
			return;
		}
		boolean picture = project.changesPicture(shown.getPath());
		if (project.language(shown.getPath()) != shownAs) {
			endTuning(true);
			shownAs = project.language(shown.getPath());
			// The text stays shown, with its marks and Find.
			editor.setSyntax(project.syntax(shown.getPath()));
		} else if (picture == shownWithPicture) {
			return;
		}
		shownWithPicture = picture;
		listener.onLanguage();
	}

	private void showInEditor(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull Document document,
			@Nullable int[] scroll) {
		shownAs = project.language(path);
		shownWithPicture = project.changesPicture(path);
		editor.showDocument(document, project.syntax(path),
				project.scope(path, UniformTable.builtins()), scroll,
				holds.projects().isLibrary(key) &&
						Library.convertsShaderToy(path));
	}

	// Of the file in the editor, while its document is in memory.
	private void keepPlace() {
		ProjectFile shown = file;
		if (shown != null) {
			shown.getProject().keepPlace(shown.getPath(),
					editor.getDocumentState());
		}
	}

	private boolean isShown(@Nullable String key, @NonNull ProjectPath path) {
		return file != null && path.equals(file.getPath()) &&
				Objects.equals(key, this.key);
	}

	/**
	 * The editor is seen again, or a key was typed that goes nowhere: say
	 * that the file asked for is still read, as a small one is there before
	 * the drawer has closed.
	 */
	public void sayLoading() {
		ProjectPath awaited = awaited();
		if (awaited != null && loading == null && !Message.isHeld()) {
			said = awaited;
			loading = Message.make(activity,
					activity.getString(R.string.nav_other_loading,
							awaited.getFileName()),
					Snackbar.LENGTH_INDEFINITE);
			loading.show();
		}
	}

	@Nullable
	private ProjectPath awaited() {
		return tappedInRow != null ? tappedInRow : coming;
	}

	private void await() {
		ProjectPath awaited = awaited();
		if (loading != null && !said.equals(awaited)) {
			Message.dismiss(loading);
			loading = null;
		}
		// Nobody asked for the file that a text of an update became: the
		// editor follows it there, and so does what is typed until then.
		boolean follows = awaited != null && file != null &&
				file.getProject().became(file.getPath(), awaited);
		editor.setAwaiting(awaited != null && !follows
				? this::sayLoading : null);
	}

	// What was asked for last is there, or does not come.
	private void arrived() {
		asks(null);
	}

	private void asks(@Nullable ProjectPath path) {
		coming = path;
		await();
		if (landing) {
			landing = false;
			editor.arriving(false);
		}
	}

	/** A text change dropped a build, and no other is asked for. */
	void buildDropped() {
		notBuilt();
	}

	// A file asked for next takes the place of one still read; one shown
	// already is prepared for its build, which still comes.
	private void replaces() {
		if (coming != null) {
			listener.onOpening(null);
		}
	}

	// Nothing is built for a shader tapped after all; one still read
	// gets its own.
	private void notBuilt() {
		if (coming == null) {
			listener.onOpening(null);
		}
	}

	// From the text the documents have now. A picture that nothing was
	// changed for is left as it is.
	public void run() {
		run(false);
	}

	// Also if nothing changed, the picture starts anew: the user asks for
	// it, or a look of its start is wanted.
	public void runAnew() {
		ran = null;
		run(false);
	}

	// Between states the last tuning session made, the build goes on from
	// the picture, as the session's builds did.
	public void runEdit() {
		run(true);
	}

	/**
	 * The edit that left document in state changed comments only: its run
	 * goes on from the picture.
	 */
	public void goesOn(@Nullable Document document, int state) {
		describedDocument = document;
		describedState = state;
	}

	private void run(boolean edit) {
		ProjectFile shown = file;
		if (shown == null) {
			return;
		}
		// What runs replaces the session's build.
		endTuning(true);
		controlMade = null;
		OpenProject project = shown.getProject();
		Document document = project.document(shown.getPath());
		boolean tuned = document != null && document == tunedDocument &&
				tunedStates != null && tunedStates.contains(document.state());
		if (!tuned) {
			tunedDocument = null;
			tunedStates = null;
		}
		boolean goesOn = edit && (tuned || document != null &&
				document == describedDocument &&
				document.state() == describedState);
		built = project;
		builtEntry = project.running();
		ProjectPath at = shown.getPath();
		if (!project.tries(at)) {
			// What was read of an update is let go with its text.
			project.tryUpdate(null);
		}
		if (!project.tries(at)) {
			showPictureOf(project, false);
		}
		listener.onBuilds();
		// The file tapped may be what runs next.
		if (deciding == null) {
			holds.trim(picture);
		}
		project.preparePicture(UniformTable.builtins(), at, prepared -> {
			ProjectFile now = file;
			if (now == null || now.getProject() != project) {
				return;
			}
			build = prepared;
			stale = false;
			// Whether the update changes what runs is known only now.
			showPictureOf(project, prepared.isTried());
			chosen(project, prepared.preparation(), made -> {
				// Another file of the project may show meanwhile.
				if (build == prepared && file != null &&
						file.getProject() == project) {
					run(prepared, made, goesOn);
				}
			});
		});
	}

	private void showPictureOf(@NonNull OpenProject project,
			boolean tried) {
		ProjectPath entry = project.running();
		setPicture(entry == null ? null
				: tried ? holds.trying(project, entry)
				: holds.picture(project, entry));
		if (!tried) {
			holds.tried();
		}
	}

	// A build with what somebody chose for its controls.
	record Chosen(@Nullable ProjectPath entry,
			@Nullable Preparation author, @Nullable Preparation preparation,
			float speed, @NonNull Map<Control.Key, double[]> values) {
		@NonNull
		private List<Control> controls() {
			return author != null && author.plan() != null
					? author.plan().controls()
					: List.of();
		}
	}

	// At once for a build without controls.
	private void chosen(@NonNull OpenProject project,
			@Nullable Preparation preparation,
			@NonNull FileTexts.Callback<Chosen> done) {
		ProjectPath entry = project.running();
		if (entry == null || preparation == null ||
				preparation.plan() == null ||
				preparation.plan().controls().isEmpty()) {
			done.done(new Chosen(entry, preparation, preparation, 1f,
					Map.of()));
			return;
		}
		holds.projects().chosen(project, entry,
				preparation.plan().controls(), values -> new Chosen(entry,
				preparation, ControlValues.prepare(preparation, entry, values,
				UniformTable.builtins()), ChosenValues.speed(values), values),
				done);
	}

	private void run(@NonNull OpenProject.Build prepared,
			@NonNull Chosen made, boolean goesOn) {
		ProjectFile now = file;
		OpenProject project = now.getProject();
		// Delivered only for the texts as they are now.
		ProjectPath at = now.getPath();
		int language = language();
		BuiltLines lines = prepared.lines();
		Preparation preparation = made.preparation();
		// What the engine was given last is of these files: going to another
		// file and back, or typing in one that is no part of the picture,
		// changes nothing, neither time nor passes nor a pause.
		boolean stands = !goesOn && got == handed && preparation != null &&
				ran != null && Objects.equals(ran.entry(), made.entry()) &&
				unchanged(ran, made) &&
				ran.preparation().temporary() == preparation.temporary() &&
				// Errors are listed by the report of a build.
				project.errors() == 0;
		Preparation given = stands ? ran.preparation() : preparation;
		// Only for what this build reported.
		BuiltTrees.Located located = lines == null ? null : error ->
				engine.reported(given, error)
						? lines.located(at, error.line(), language,
						error.isMissingSemicolon()) : null;
		editor.setBuilt(lines != null ? lines.off(at, language) : null,
				prepared.texts().get(at), language, located);
		if (stands) {
			notBuilt();
			listener.onStands();
			return;
		}
		int number = ++handed;
		run(runner, engine, made, prepared.nothingRuns(), now.getQuality(),
				goesOn ? picture : null, () -> {
			got = number;
			// The library answers later, and another build may be made
			// meanwhile. Told all the same: one of the same files finds this
			// one in the engine and hands nothing over.
			if (file != null && file.getProject() == project) {
				runs(made);
				Runnable then = controlMade;
				controlMade = null;
				if (then != null) {
					then.run();
				}
			}
		});
	}

	// Whether now is of the files before was: what a control was set to
	// does not count, as the picture goes on over that.
	static boolean unchanged(@Nullable Chosen before, @NonNull Chosen now) {
		return before != null && before.author() != null &&
				now.author() != null && Preparation.sameFiles(
						before.author().files(), now.author().files());
	}

	// The panel hears of a build only when the engine has its plan and
	// speed: what a finger set meanwhile then comes last. Goes on from
	// picture, if any.
	static void run(@NonNull Runner runner, @NonNull Engine engine,
			@NonNull Chosen made, @NonNull List<ProjectDiagnostic> nothingRuns,
			float quality, @Nullable Object picture,
			@NonNull Runnable given) {
		Preparation preparation = made.preparation();
		if (picture != null && preparation != null) {
			engine.setSpeed(made.speed());
			engine.continuePlan(preparation, quality, picture, List.of(),
					null);
			given.run();
		} else {
			// Nothing runs, as for a folder without a shader: a picture or
			// errors left from before are not this project's.
			runner.run(preparation, nothingRuns, quality, made.speed(), given);
		}
	}

	// A build of the text replaces the open panel's.
	private void runs(@NonNull Chosen made) {
		ran = made;
		adjusted = null;
		++adjustAsked;
		listener.onControls(made.entry(), made.controls(), made.values());
	}

	/**
	 * Build what runs with values, as the last build of the text read it:
	 * while open with its controls as uniforms (but those GLSL needs as
	 * constants), else in the text. The picture goes on meanwhile.
	 */
	public void adjust(@NonNull Map<Control.Key, double[]> values,
			boolean open) {
		Chosen runs = ran;
		if (runs == null || runs.controls().isEmpty()) {
			return;
		}
		int asked = ++adjustAsked;
		adjustedNow.clear();
		if (!open) {
			adjusted = null;
		}
		ran = new Chosen(runs.entry(), runs.author(), runs.preparation(),
				runs.speed(), values);
		tuning.execute(() -> {
			ControlValues.Made made = ControlValues.prepare(runs.author(),
					runs.entry(), values, open, UniformTable.builtins());
			ContextCompat.getMainExecutor(activity).execute(() -> {
				if (asked != adjustAsked) {
					return;
				}
				ControlValues.Build uniforms = made.build();
				// What a finger set meanwhile.
				for (Map.Entry<Control.Key, double[]> value :
						adjustedNow.entrySet()) {
					uniforms.set(value.getKey(), value.getValue());
				}
				adjusted = open ? uniforms : null;
				if (picture != null) {
					engine.continuePlan(made.preparation(), file.getQuality(),
							picture, uniforms.tunings(), null);
					listener.onAdjusted(open);
				}
			});
		});
	}

	/**
	 * Write value of a control that is a uniform of the open panel's
	 * build, shown with the next frame; false for any other.
	 */
	public boolean setAdjusted(@NonNull Control.Key key,
			@NonNull double[] value) {
		adjustedNow.put(key, value);
		ControlValues.Build uniforms = adjusted;
		if (uniforms == null || !uniforms.set(key, value)) {
			return false;
		}
		engine.applyTuning();
		return true;
	}

	// Its context's once it has one, else the device's, which the context
	// asks for first.
	private int language() {
		int language = engine.language();
		ActivityManager manager = activity.getSystemService(
				ActivityManager.class);
		if (language > 0 || manager == null) {
			return language;
		}
		int gles = manager.getDeviceConfigurationInfo().reqGlEsVersion;
		return CompiledSource.language(gles >> 16, gles & 0xffff);
	}

	// Once the picture of a build is there: what its texts tell that the
	// engine does not. done hears nothing of a build that moved on.
	public void readWarnings(
			@NonNull FileTexts.Callback<List<ProjectDiagnostic>> done) {
		ProjectFile shown = file;
		if (shown == null || build == null) {
			return;
		}
		shown.getProject().readWarnings(build,
				activity.getString(R.string.unset_global), found -> {
					if (file != null &&
							file.getProject() == shown.getProject()) {
						done.done(found);
					}
				});
		ProjectPath at = shown.getPath();
		OpenProject.Build of = build;
		shown.getProject().unusedNames(of, at, names -> {
			if (file != null && file.getProject() == shown.getProject() &&
					at.equals(file.getPath())) {
				editor.setUnused(of.texts().get(at), names);
			}
		});
	}

	public void onDiagnostics(@NonNull List<ProjectDiagnostic> diagnostics) {
		if (file != null && build != null &&
				file.getProject() == built) {
			file.getProject().setDiagnostics(build, diagnostics);
		}
	}

	// As another item is shown there.
	public void leave() {
		leave(false, true);
	}

	// stays: another file of the same project comes, and what was built of
	// it is kept.
	// forGood: not for a screen made again, which shows the file anew.
	private void leave(boolean stays, boolean forGood) {
		ProjectFile left = file;
		if (left == null) {
			return;
		}
		listener.onLeaving();
		endTuning(true);
		tunedDocument = null;
		tunedStates = null;
		keepPlace();
		Document undecided = deciding != null
				? left.getProject().document(deciding) : null;
		if (undecided != null &&
				runsTapped(left.getProject(), deciding, true)) {
			listener.onTapLeft(left, undecided.text());
		}
		if (forGood) {
			left.getProject().leftEditor();
		}
		left.getProject().left(left.getPath());
		file = null;
		deciding = null;
		stale = false;
		if (!stays) {
			setPicture(null);
			build = null;
			built = null;
			builtEntry = null;
			ran = null;
		}
		++adjustAsked;
		OpenProject project = left.getProject();
		// The next screen may show a file of it before this one is destroyed:
		// then they are that one's, which saves by them.
		if (project.tells(changes)) {
			project.setListener(null, null);
			project.setBeforeReading(null);
			project.setPaused(null);
		}
		holds.release(project);
		noteOpen();
		showOutside();
	}

	// What the one before drew last is kept for when it runs again.
	private void setPicture(@Nullable ProjectHolds.Picture next) {
		ShaderEngine.Drawn drawn = picture != null && picture != next
				? engine.drawn(picture) : null;
		if (drawn != null) {
			holds.keepDrawn(picture, drawn);
		}
		picture = next;
	}

	// When the app is in front again.
	public void onStart() {
		ProjectFile checked = file;
		if (checked == null) {
			return;
		}
		// A refresh may read a file again.
		endTuning(true);
		OpenProject project = checked.getProject();
		project.refresh(reread -> {
			if (file != checked) {
				return;
			}
			// The file in the editor says so in its bar; the others are named once.
			List<String> others = new ArrayList<>();
			for (ProjectPath conflict : project.conflicts().keySet()) {
				if (!conflict.equals(checked.getPath())) {
					others.add(conflict.toString());
				}
			}
			if (!others.isEmpty()) {
				Collections.sort(others);
				listener.onFailed(activity.getString(
						R.string.conflict_others,
						TextUtils.join(", ", others)));
			}
			Said unprotected = project.unprotected();
			if (unprotected != null) {
				listener.onFailed(
						SaidWords.of(activity, unprotected));
			}
			// Also what could not be saved when the app was left.
			checked.save(false);
			run();
			listener.onChanged();
		});
	}

	// When the app goes to the background.
	public void onStop() {
		// Back in front, a bar that is still shown is pointed out again.
		pointed = null;
		if (file != null) {
			keepPlace();
			file.getProject().flush(() -> {
			});
		}
	}

	// Null when there is none.
	@Nullable
	public OpenState state() {
		ProjectFile saved = file;
		if (saved == null) {
			return null;
		}
		keepPlace();
		if (key == null) {
			return null;
		}
		// Outside the library nothing else keeps the quality.
		OpenState state = OpenState.file(key, saved.getPath().toString(),
				saved.isSingle(), saved.getQuality());
		// A tap that has not found out yet whether the file runs.
		return saved.getPath().equals(deciding) ? state.undecided() : state;
	}

	// Show the file of state as it was before the screen was made again: now
	// while the screen's model has it open, as over a turn, else it is
	// opened again.
	public void restore(@NonNull OpenState state) {
		String key = state.key();
		ProjectPath path = ProjectPath.parse(state.path()).value();
		if (held(key, path)) {
			return;
		}
		OpenProject project = holds.held(key);
		if (project == null || !showNow(key, project, path, state.single(),
				state.tapped(), state.quality())) {
			open(key, path, state.single(), state.tapped(), state.quality(),
					null, () -> listener.onWentWhileStopped(key));
		}
	}

	public void destroy() {
		leave(false, false);
		tuner.destroy();
		tuning.shutdown();
		memory.close();
		destroyed = true;
	}

	@Nullable
	public TunedPlace numberAtCaret() {
		ProjectFile shown = file;
		Document document = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		int caret = document != null ? document.selection().head() : 0;
		return document != null
				? Window.around(document.text(), caret, editor::lineState)
						.place(caret)
				: null;
	}

	/**
	 * The number that stands at from as text, or null where it does not
	 * any more.
	 */
	@Nullable
	public TunedPlace numberAt(int from, @NonNull String text) {
		ProjectFile shown = file;
		Document document = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		int end = from + text.length();
		if (document == null || text.isEmpty() ||
				end > document.text().length() || !text.equals(
						document.text().substring(from, end))) {
			return null;
		}
		if (text.startsWith("(")) {
			// A negative value after a sign (TunedPlace.text).
			--end;
		}
		TunedPlace place = Window.around(document.text(), end - 1,
				editor::lineState).place(end - 1);
		return place != null && place.end == end && place.signStart >= from
				? place
				: null;
	}

	// Not while its session changes the text.
	public boolean isTuning() {
		return tuner.open() != null && !tuningEdits;
	}

	// Null when it cannot start.
	@Nullable
	public TuningSession tune(@NonNull TunedPlace place,
			@NonNull TuningSession.Listener tuned) {
		ProjectFile shown = file;
		Document document = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		if (document == null || tuner.open() != null) {
			return null;
		}
		tunedProject = shown.getProject();
		return tuner.begin(document, shown.getPath(), place, tuned);
	}

	public void endTuning(boolean keep) {
		TuningSession session = tuner.open();
		if (session == null || tuningEdits) {
			return;
		}
		session.end(keep);
		tuningEnded(session, List.of());
	}

	/**
	 * Tell then what makes the number at offset of the file shown a control,
	 * or null where it can be none or another file is shown by then; see
	 * {@link ToControl#of}. Reads the files on the worker.
	 */
	public void toControl(int offset, boolean colour,
			@NonNull BigDecimal start, @Nullable String name,
			@NonNull Consumer<ToControl> then) {
		ProjectFile shown = file;
		Document document = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		if (document == null) {
			then.accept(null);
			return;
		}
		Text text = document.text();
		Preparation author = ran != null ? ran.author() : null;
		tuning.execute(() -> {
			var others = new StringBuilder();
			if (author != null) {
				for (var entry : author.files().entrySet()) {
					if (!entry.getKey().equals(shown.getPath()) &&
							ShaderLanguage.of(entry.getKey().getFileName()) !=
									null) {
						others.append(new String(entry.getValue().bytes(),
								StandardCharsets.UTF_8)).append('\n');
					}
				}
			}
			ToControl made = ToControl.of(text.toString(), offset, colour,
					start, name, shown.getPath().getFileName(),
					others.toString());
			ContextCompat.getMainExecutor(activity).execute(() -> {
				if (!tuning.isShutdown()) {
					then.accept(file == shown ? made : null);
				}
			});
		});
	}

	/**
	 * Write what makes a number a control, and go on from the picture; then
	 * runs once the build that has it does, after its controls were told.
	 */
	public void makeControl(@NonNull ToControl made, @NonNull Runnable then) {
		ProjectFile shown = file;
		Document document = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		if (document == null) {
			return;
		}
		editor.withoutRun(() -> made.apply(document));
		goesOn(document, document.state());
		runEdit();
		// After runEdit, which ends what was waited for before.
		controlMade = then;
	}

	/** The session ended, by itself where errors say why. */
	void tuningEnded(@NonNull TuningSession session,
			@NonNull List<ProjectDiagnostic> errors) {
		ProjectFile shown = file;
		tunedDocument = shown != null
				? shown.getProject().document(shown.getPath())
				: null;
		tunedStates = session.states();
		listener.onTuningEnded(errors);
		if (shown != null) {
			shown.savePaused();
		}
	}

	private final class TuningHost implements TuningSession.Host {
		@Nullable
		@Override
		public Text text(@NonNull ProjectPath path) {
			OpenProject project = project();
			Document document = project != null
					? project.document(path)
					: null;
			return document != null ? document.text() : null;
		}

		@Override
		public void prepare(
				@NonNull List<TunedPreparation.Replacement> replacements,
				@NonNull FileTexts.Callback<Preparation> done) {
			OpenProject project = project();
			if (project == null) {
				return;
			}
			Map<ProjectPath, Text> texts = TunedPreparation.texts(this,
					replacements);
			if (texts == null) {
				done.done(null);
				return;
			}
			project.prepare(UniformTable.builtins(), texts, false, prepared -> {
				Preparation tuned = prepared.preparation();
				Chosen runs = ran;
				if (project() != project || tuned == null || runs == null ||
						runs.values().isEmpty()) {
					done.done(tuned);
					return;
				}
				tuning.execute(() -> {
					Preparation made = ControlValues.prepareTuned(tuned,
							runs.entry(), runs.controls(), runs.values(),
							UniformTable.builtins());
					ContextCompat.getMainExecutor(activity).execute(
							() -> done.done(made));
				});
			});
		}

		// Even of a text that changed meanwhile: it retires the session's.
		@Override
		public void prepare(@NonNull FileTexts.Callback<Preparation> done) {
			OpenProject project = project();
			if (project != null) {
				project.prepare(UniformTable.builtins(), Map.of(), true,
						prepared -> chosen(project, prepared.preparation(),
								made -> {
							if (project() == project) {
								runs(made);
								done.done(made.preparation());
							}
						}));
			}
		}

		@Override
		public void run(@NonNull Preparation preparation,
				@NonNull List<Tuning> tunings,
				@Nullable Tuning.Listener heard) {
			// Another project shown now runs its own picture.
			ProjectFile shown = file;
			if (shown != null && shown.getProject() == tunedProject &&
					picture != null) {
				engine.continuePlan(preparation, shown.getQuality(),
						picture, tunings, heard);
			}
		}

		@Override
		public void applyTuning() {
			engine.applyTuning();
		}

		@Override
		public void edit(@NonNull Runnable edit) {
			tuningEdits = true;
			try {
				editor.withoutRun(edit);
			} finally {
				tuningEdits = false;
			}
		}

		@Override
		public int lineState(int line) {
			return editor.lineState(line);
		}

		@Nullable
		private OpenProject project() {
			ProjectFile shown = file;
			return shown != null ? shown.getProject() : null;
		}
	}

	private void changed() {
		forgetChangedBuild();
		// Files were renamed or deleted: what is tuned may be gone. A build or a
		// keystroke tells this listener too, and does not; any change drops a
		// build being prepared.
		ProjectFile shown = file;
		if (isTuning() && shown != null &&
				!shown.getProject().events(heard).isEmpty()) {
			endTuning(true);
		}
		TuningSession session = tuner.open();
		if (session != null) {
			session.projectChanged();
		}
		follow();
		recolor();
		decide();
		look();
		// Another file was chosen or found to run, or a rename made the last
		// build stale: a build asked while the project still settles what runs
		// is not delivered, so it is asked again until one is.
		if (file != null && file.getProject() == built && (stale ||
				!Objects.equals(built.running(), builtEntry))) {
			run();
		}
		listener.onChanged();
		showOutside();
		// One the screen before a turn asked for.
		if (merging == null) {
			merge.showNew();
		}
	}

	// The last build's lines hold while every other document has the text
	// it read; the editor follows the shown one's edits itself.
	private void forgetChangedBuild() {
		ProjectFile shown = file;
		OpenProject.Build last = build;
		if (shown != null && last != null &&
				!last.holds(shown.getProject(), shown.getPath())) {
			editor.forgetBuilt();
		}
	}

	// What storage holds in place of the file in the editor, and what can be
	// done; made the first time there is something to say.
	private void showOutside() {
		ProjectFile shown = file;
		merge.look(shown);
		ProjectFile.Outside outside = shown != null ? shown.outside() : null;
		if (bar == null) {
			if (outside == null) {
				return;
			}
			bar = ((ViewStub) activity.findViewById(
					R.id.conflict_bar_stub)).inflate();
		}
		bar.setVisibility(outside != null ? View.VISIBLE : View.GONE);
		if (outside == null) {
			pointed = null;
			return;
		}
		ProjectFile.Outside.Kind kind = outside.kind();
		boolean unsaved = shown.isModified();
		TextView text = bar.findViewById(R.id.conflict_text);
		String sentence = activity.getString(switch (kind) {
			case CHANGED -> R.string.conflict_changed;
			case DELETED -> R.string.conflict_deleted;
			case GONE -> R.string.conflict_gone;
			case UNREADABLE -> unsaved
					? R.string.conflict_unreadable_unsaved
					: R.string.conflict_unreadable;
			case JOURNAL, JOURNAL_UNREAD -> R.string.conflict_journal;
		}, shown.getTitle());
		// Gone because the branch changed: saving would put it there.
		GitDrawer.Away away = !unsaved &&
				(kind == ProjectFile.Outside.Kind.GONE ||
						kind == ProjectFile.Outside.Kind.DELETED) &&
				holds.projects().isLibrary(key)
				? GitFeature.away(activity, shown.getPath())
				: null;
		if (away != null) {
			sentence = away.sentence;
		}
		if (merging == shown && mergesLong) {
			sentence = activity.getString(R.string.conflict_merging,
					shown.getTitle());
		}
		text.setText(sentence);
		TextView line = activity.findViewById(R.id.conflict_line_text);
		line.setText(unsaved
				? activity.getString(R.string.conflict_not_saved, sentence)
				: sentence);
		line.setOnClickListener(v -> SoftKeyboard.hide(activity, v));
		if (away != null) {
			((TextView) bar.findViewById(R.id.conflict_branch))
					.setText(away.action);
		}
		offer(R.id.conflict_branch, away != null,
				away != null ? away.go : () -> {
				});
		if (!sentence.equals(pointed)) {
			pointed = sentence;
			// A screen reader goes to the bar's sentence when it appears
			// or changes, as the app comes back to the front. A live
			// region was not heard then whenever the code had the input
			// focus: the reading of the code cut it short, and the same
			// sentence within half a minute is dropped.
			MenuFocus.point(text);
		}
		boolean decides = kind == ProjectFile.Outside.Kind.CHANGED;
		boolean merges = decides && !shown.getProject().isMerging(
				shown.getPath());
		offer(R.id.conflict_merge, merges, () -> mergeStored(shown, outside));
		offer(R.id.conflict_reload, decides, () -> {
			Runnable back = focusBack();
			boolean heard = bar.findViewById(R.id.conflict_reload)
					.isAccessibilityFocused();
			shown.resolve(outside, OpenProject.Choice.RELOAD, () -> {
				back.run();
				tellAtCode(heard, activity.getString(R.string.a11y_reloaded,
						shown.getTitle()));
			});
		});
		offer(R.id.conflict_keep, decides ||
						kind == ProjectFile.Outside.Kind.DELETED &&
								away == null, () -> {
			Runnable back = focusBack();
			boolean heard = bar.findViewById(R.id.conflict_keep)
					.isAccessibilityFocused();
			shown.resolve(outside, OpenProject.Choice.KEEP, () -> {
				back.run();
				tellAtCode(heard, activity.getString(R.string.a11y_kept,
						shown.getTitle()));
			});
		});
		offer(R.id.conflict_discard, kind == ProjectFile.Outside.Kind.JOURNAL,
				() -> discard(shown));
		offer(R.id.conflict_retry,
				kind == ProjectFile.Outside.Kind.JOURNAL_UNREAD,
				() -> reread(shown));
		offer(R.id.conflict_copy, away == null && unsaved && !merges &&
						shown.can(OpenItem.Action.SAVE_COPY),
				shown::saveCopy);
		offer(R.id.conflict_save, away == null &&
						kind == ProjectFile.Outside.Kind.GONE &&
						shown.can(OpenItem.Action.SAVE),
				() -> shown.save(true));
	}

	// Large texts are compared for a while, off the main thread.
	private void mergeStored(@NonNull ProjectFile shown,
			@NonNull ProjectFile.Outside outside) {
		Runnable back = focusBack();
		merging = shown;
		showOutside();
		Runnable tell = () -> {
			mergesLong = true;
			showOutside();
		};
		bar.postDelayed(tell, 300);
		shown.resolve(outside, OpenProject.Choice.MERGE, () -> {
			bar.removeCallbacks(tell);
			merging = null;
			mergesLong = false;
			if (file != shown || destroyed) {
				return;
			}
			showOutside();
			if (shown.outside() == null) {
				back.run();
				merge.showNew();
			}
		});
	}

	// A button of the bar with the input focus, as TalkBack 17 gives it the
	// button it clicks, goes with the bar, and the keys typed next would go
	// nowhere: once the bar is done, the code has it back.
	@NonNull
	private Runnable focusBack() {
		boolean focused = bar.hasFocus();
		return () -> {
			if (focused || bar.hasFocus()) {
				editor.focusCode();
			}
		};
	}

	// The bar goes with its button: heard, whether a screen reader was on one,
	// it is sent to the code first, as what is said before is cut short by
	// that, and then hears that the file's text is shown, or the edits stay.
	private void tellAtCode(boolean heard, @NonNull String said) {
		View code = activity.findViewById(R.id.code_view);
		if (code == null) {
			return;
		}
		Runnable tell = () -> code.announceForAccessibility(said);
		if (heard) {
			MenuFocus.point(code, tell);
		} else {
			tell.run();
		}
	}

	// Unsaved text that is given up is gone for good: only after a yes.
	private void discard(@NonNull ProjectFile shown) {
		new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.conflict_discard_title,
						shown.getTitle()))
				.setMessage(R.string.conflict_discard_message)
				.setPositiveButton(R.string.conflict_discard,
						(dialog, which) -> shown.discard())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// The device had no memory for it: the file is opened again, with that
	// text when it can be read now.
	private void reread(@NonNull ProjectFile shown) {
		String key = this.key;
		ProjectPath path = shown.getPath();
		shown.getProject().reread(path, problem -> {
			if (file == shown && !destroyed) {
				show(key, path, shown.isSingle());
			}
		});
	}

	// Whatever a button does may give the file another text: a number being
	// tuned is written first, like any typing.
	private void offer(int id, boolean offered, @NonNull Runnable action) {
		View button = bar.findViewById(id);
		button.setVisibility(offered ? View.VISIBLE : View.GONE);
		button.setEnabled(merging == null || merging != file);
		button.setOnClickListener(v -> {
			endTuning(true);
			action.run();
		});
	}

	// The file in the editor follows a rename of it or a folder above, with
	// the same document; the last build names old paths, so it is built
	// again until one is delivered. Deleted, it closes, unless typed in
	// after the deletion was asked for: then its document stays, as unsaved
	// text of a file that is not there.
	private void follow() {
		ProjectFile shown = file;
		if (shown == null) {
			return;
		}
		OpenProject project = shown.getProject();
		List<OpenProject.Event> events = project.events(heard);
		if (events.isEmpty()) {
			return;
		}
		// Some were missed: everything is looked at again.
		boolean gone = events.get(0).number() > heard + 1;
		heard = last(events);
		String path = shown.getPath().toString();
		boolean renamed = false;
		for (OpenProject.Event event : events) {
			if (event.change() instanceof OpenProject.Renamed rename) {
				renamed = true;
				path = Moves.renamed(path, rename.from().toString(),
						rename.to().toString());
				listener.onRenamed(key, rename.from(), rename.to(),
						ProjectPath.parse(path).value());
			} else if (event.change() instanceof
					OpenProject.Deleted deleted) {
				gone |= Moves.within(path, deleted.path().toString());
				// The picture is of a file that is not there anymore.
				stale |= project.usesWithin(deleted.path());
			}
			// Its errors and picture may be of a file that was missing.
			stale |= event.change() instanceof OpenProject.Restored;
		}
		ProjectPath now = ProjectPath.parse(path).value();
		String moved = key;
		if (gone && project.document(now) == null) {
			leave();
			listener.onGone();
		} else if (!now.equals(shown.getPath())) {
			if (deciding != null && deciding.equals(shown.getPath())) {
				deciding = now;
			}
			file = new ProjectFile(activity, project, now, shown.isSingle(),
					() -> holds.projects().isLibrary(key), listener);
			file.setQuality(shown.getQuality());
			noteOpen();
			// A file moved to or from the library's root.
			onLibrary();
			listener.onShown(file);
		}
		stale |= renamed;
		listener.onFilesMoved();
		if (moved != null) {
			listener.onMoved(moved);
		}
	}

	private static int last(@NonNull List<OpenProject.Event> events) {
		return events.isEmpty()
				? 0
				: events.get(events.size() - 1).number();
	}

	// The file in the editor is of the row of what runs, once it is known
	// whether it runs itself; whether that changed the row.
	private boolean look() {
		return file != null && deciding == null &&
				file.getProject().look(file.getPath());
	}

	// Unless what runs uses it, once it is known whether its text defines
	// main.
	private void decide() {
		ProjectFile tapped = file;
		if (tapped == null || deciding == null ||
				!deciding.equals(tapped.getPath())) {
			return;
		}
		OpenProject project = tapped.getProject();
		// A text is known not to run before its build is.
		OpenProject.Runs runs = switch (ShaderLanguage.tapRule(
				deciding.getFileName())) {
			case RUNS -> OpenProject.Runs.YES;
			case OPENS -> OpenProject.Runs.NO;
			case BY_MAIN -> project.runs(deciding);
		};
		if (runs == OpenProject.Runs.UNKNOWN) {
			return;
		}
		ProjectPath path = deciding;
		deciding = null;
		boolean runsNow = runsTapped(project, path,
				runs == OpenProject.Runs.YES);
		if (runsNow && !path.equals(project.running())) {
			project.runThisFile(path);
		}
		listener.onTapDecided(tapped, runsNow);
	}

	// Whether path runs once tapped, or does already. One that what runs
	// uses is only shown.
	private static boolean runsTapped(@NonNull OpenProject project,
			@NonNull ProjectPath path, boolean shader) {
		return path.equals(project.running()) ||
				Tap.of(shader ? Row.Kind.SHADER : Row.Kind.TEXT,
						project.uses(path)) == Tap.OPEN_AND_RUN;
	}
}
