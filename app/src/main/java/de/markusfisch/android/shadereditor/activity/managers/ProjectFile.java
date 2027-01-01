package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.FileLine;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * A file of a folder, or a single file, open in the editor. Its text is
 * the project's document of it, which the project keeps, journals and
 * saves. It can only be saved with every other unsaved file of the
 * project.
 */
public final class ProjectFile implements OpenItem {
	public interface Listener {
		void onChanged();

		// An explicit save went through; count is how many files it wrote.
		void onSaved(int count);

		// Files were written, whatever else was not. A save on request
		// counts for the file shown also when it had nothing to write.
		void onWritten(@NonNull ProjectFile file,
				@NonNull Set<ProjectPath> written);

		void onFailed(@NonNull String message);

		// The file was changed for the first time, where it cannot be saved:
		// offer to save a copy.
		void onReadOnly(@NonNull ProjectFile file);

		void onDelete(@NonNull ProjectFile file);

		// With what it reads, and also, elsewhere.
		void onSaveCopy(@NonNull ProjectFile file,
				@Nullable ProjectPath also);

		// With what it reads, to another app.
		void onShare(@NonNull ProjectFile file);
	}

	/**
	 * What storage holds in place of the file, as far as the user has to
	 * know: it changed or was deleted while the file has unsaved text, it
	 * was deleted while it has none, or it cannot be read anymore; seen is
	 * the revision the user decides about, null when there is no file.
	 */
	public record Outside(@NonNull Kind kind, @Nullable String seen) {
		public enum Kind {
			CHANGED, DELETED, GONE, UNREADABLE,
			// Its unsaved text could not be read when opened, and reading it again
			// finds the same: it can be given up.
			JOURNAL,
			// The same, but the device only had no memory to read it: it may be
			// whole, and is read again.
			JOURNAL_UNREAD
		}

		/**
		 * found is null when not in memory; journal: why its unsaved text could
		 * not be read, else null; conflict: its unsaved text is on another base
		 * than storage has, seen at seen. Null when nothing is to be said. Of
		 * two that hold, the first here is told.
		 */
		@Nullable
		public static Outside of(@Nullable FileTexts.Found found,
				@Nullable Said journal, boolean damaged, boolean conflict,
				@Nullable String seen, boolean modified) {
			if (journal != null) {
				return new Outside(damaged
						? Kind.JOURNAL
						: Kind.JOURNAL_UNREAD, null);
			} else if (found == FileTexts.Found.UNAVAILABLE ||
					found == FileTexts.Found.NOT_TEXT ||
					found == FileTexts.Found.TOO_LARGE) {
				// Also with unsaved text: what is there now is nothing to reload, and
				// nothing to consent to write over.
				return new Outside(Kind.UNREADABLE, null);
			} else if (conflict) {
				return new Outside(found == FileTexts.Found.MISSING
						? Kind.DELETED
						: Kind.CHANGED, seen);
			} else if (found == FileTexts.Found.MISSING && !modified) {
				return new Outside(Kind.GONE, null);
			}
			return null;
		}
	}

	@NonNull
	private final Context context;
	@NonNull
	private final OpenProject project;
	@NonNull
	private final ProjectPath path;
	@NonNull
	private final String folder;
	@NonNull
	private final Listener listener;
	private final boolean single;
	/** Whether the folder is the library; known late after a restart. */
	public interface Library {
		boolean is();
	}

	// Asked when the line is made: a screen made again shows its file
	// before the library is known.
	private final Library library;
	private float quality = 1f;
	private boolean toldReadOnly;
	private boolean drawing;

	// single: the project is a single file rather than a folder; library:
	// it is the library.
	public ProjectFile(@NonNull Context context, @NonNull OpenProject project,
			@NonNull ProjectPath path, boolean single,
			@NonNull Library library, @NonNull Listener listener) {
		this.library = library;
		this.context = context;
		this.project = project;
		this.path = path;
		this.listener = listener;
		this.single = single;
		String name = project.name();
		folder = single || name == null
				? context.getString(R.string.nav_single_file)
				: name;
	}

	@NonNull
	public OpenProject getProject() {
		return project;
	}

	@NonNull
	public ProjectPath getPath() {
		return path;
	}

	public boolean isSingle() {
		return single;
	}

	@NonNull
	@Override
	public String getTitle() {
		return path.getFileName();
	}

	/** What a file of its project is called, as the drawer calls it. */
	@NonNull
	String called(@NonNull ProjectPath file) {
		return Kept.of(project.id()).called(HalfUpdate.place(file).toString(),
				library.is() ? null : project.name());
	}

	@Nullable
	@Override
	public String getSubtitle() {
		List<String> there = inExplore();
		if (!there.isEmpty()) {
			return there.get(0);
		}
		ProjectPath running = running();
		return FileLine.of(folder, HalfUpdate.place(path).toString(),
				running != null ? running.toString() : null,
				library.is());
	}

	@Nullable
	@Override
	public String getRunsElsewhere() {
		ProjectPath running = running();
		return running == null || running.toString().equals(
				HalfUpdate.place(path).toString()) ? null : running.toString();
	}

	@NonNull
	@Override
	public List<String> getShorterSubtitles() {
		List<String> there = inExplore();
		return there.isEmpty() ? there : there.subList(1, there.size());
	}

	// None for what is not of Explore, or while another file runs.
	@NonNull
	private List<String> inExplore() {
		ProjectPath running = running();
		if (!project.fromElsewhere() ||
				running != null && !running.equals(path)) {
			return List.of();
		}
		String made = project.madeAs();
		return FileLine.inExplore(context.getString(R.string.nav_explore),
				context.getString(made != null
						? R.string.nav_community
						: R.string.nav_examples),
				path.toString(), made != null ? folder : null, made != null
						? context.getString(R.string.nav_by,
								made.split("/")[0])
						: null);
	}

	// "▶ file" only while that file is drawn: chosen is not running.
	@Nullable
	private ProjectPath running() {
		return drawing ? project.running() : null;
	}

	// As the engine reports it.
	public void setDrawing(boolean drawing) {
		this.drawing = drawing;
	}

	@Override
	public boolean isModified() {
		return project.unsaved().contains(path);
	}

	// Unsaved, and no save by itself will change that.
	public boolean isStuck() {
		return project.stuck().contains(path);
	}

	@Override
	public void onTextModified() {
		listener.onChanged();
		tellReadOnly();
	}

	/**
	 * A change of the project, in this file or another one, once says that
	 * a read-only project keeps it in memory, with Save a copy.
	 */
	public void tellReadOnly() {
		if (tells(isReadOnly(), toldReadOnly, !project.unsaved().isEmpty())) {
			toldReadOnly = true;
			listener.onReadOnly(this);
		}
	}

	static boolean tells(boolean readOnly, boolean told, boolean unsaved) {
		return readOnly && !told && unsaved;
	}

	public boolean isReadOnly() {
		return project.storage().access() == OpenProject.Access.READ_ONLY;
	}

	@Nullable
	public Outside outside() {
		return Outside.of(project.found(path), project.unreadable(path),
				project.damaged(path), project.conflict(path) != null,
				project.seen(path), isModified());
	}

	// As the user saw it in outside. Nothing happens when storage was seen
	// to change again since. done runs once it is, of a merge in any case.
	public void resolve(@NonNull Outside outside,
			@NonNull OpenProject.Choice choice, @Nullable Runnable done) {
		Callback<Said> told = problem -> {
			if (problem != null) {
				listener.onFailed(context.getString(R.string.file_problem,
						path.toString(), SaidWords.of(context, problem)));
				if (choice != OpenProject.Choice.MERGE) {
					return;
				}
			}
			if (choice == OpenProject.Choice.KEEP) {
				// Kept is written: nothing else asks for it.
				save(true);
			}
			if (done != null) {
				done.run();
			}
		};
		project.resolve(path, choice, outside.seen(), told);
	}

	// The user confirmed; nothing happens to one that is not damaged.
	public void discard() {
		project.dismiss(path);
	}

	@Override
	public float getQuality() {
		return quality;
	}

	// Kept by the library for its files, through the activity.
	@Override
	public void setQuality(float quality) {
		this.quality = quality;
	}

	// Read-only files are kept with Save a copy instead of Save, and so is
	// unsaved text that cannot be saved where it is, and the text shown of
	// a file that is gone.
	@Override
	public boolean can(@NonNull Action action) {
		boolean readOnly = isReadOnly();
		if (HalfUpdate.copyOf(path) != null) {
			// It is no file until its library is updated.
			return action == Action.SAVE ||
					action == Action.WALLPAPER && project.running() != null;
		}
		return action == Action.SHARE ||
				action == Action.SAVE && !readOnly ||
				action == Action.SAVE_COPY && (readOnly || atRisk() || gone()) ||
				action == Action.DELETE && !single && !readOnly ||
				action == Action.WALLPAPER && project.running() != null ||
				action == Action.RUN_THIS_FILE && project.offersRun(path);
	}

	// Nothing is left to copy beside.
	private boolean gone() {
		Outside outside = outside();
		return outside != null && outside.kind() == Outside.Kind.GONE;
	}

	// Until the user decides.
	private boolean atRisk() {
		Outside outside = outside();
		return outside != null && outside.kind() != Outside.Kind.GONE &&
				outside.kind() != Outside.Kind.JOURNAL &&
				outside.kind() != Outside.Kind.JOURNAL_UNREAD && isModified();
	}

	// Run this file only when it can run and does not; the wallpaper only
	// when something runs, since it is what runs.
	@Override
	public boolean offers(@NonNull Action action) {
		return (action == Action.SAVE || action == Action.SAVE_COPY ||
				action == Action.DELETE || action == Action.SHARE ||
				action == Action.WALLPAPER ||
				action == Action.RUN_THIS_FILE) && can(action);
	}

	/**
	 * Save after a pause in typing, where a write replaces the file in one
	 * step: the library. Another app's storage is written in place, may
	 * send each write over the network, and waits until the file is left.
	 */
	public void savePaused() {
		if (library.is()) {
			save(false);
		}
	}

	// Unsaved text of a read-only file stays journaled until it is copied
	// or reloaded.
	@Override
	public void save(boolean explicit) {
		if (isReadOnly()) {
			if (explicit && isModified()) {
				listener.onReadOnly(this);
			}
			return;
		}
		project.save(explicit, outcomes -> {
			List<String> told = failures(outcomes, explicit);
			Set<ProjectPath> written = written(outcomes,
					explicit ? getPath() : null);
			if (!written.isEmpty()) {
				listener.onWritten(this, written);
			}
			// "Saved" only when every write was made and nothing else happened;
			// else each file is named with what became of it.
			if (told.isEmpty()) {
				if (explicit) {
					listener.onSaved(written.size());
				}
			} else {
				listener.onFailed(TextUtils.join("\n", told));
			}
			listener.onChanged();
		});
	}

	// asked is the file a save was asked for, or null.
	@NonNull
	static Set<ProjectPath> written(
			@NonNull Map<ProjectPath, OpenProject.Outcome> outcomes,
			@Nullable ProjectPath asked) {
		Set<ProjectPath> written = new LinkedHashSet<>();
		for (Map.Entry<ProjectPath, OpenProject.Outcome> entry :
				outcomes.entrySet()) {
			if (entry.getValue() instanceof OpenProject.Saved ||
					entry.getValue() instanceof OpenProject.Created) {
				written.add(entry.getKey());
			}
		}
		if (asked != null) {
			written.add(asked);
		}
		return written;
	}

	// A file changed outside is said by its bar and its mark in the drawer;
	// a save the user did not ask for does not say it again.
	@NonNull
	private List<String> failures(
			@NonNull Map<ProjectPath, OpenProject.Outcome> outcomes,
			boolean explicit) {
		List<String> failures = new ArrayList<>();
		for (Map.Entry<ProjectPath, OpenProject.Outcome> entry :
				outcomes.entrySet()) {
			if (!explicit &&
					entry.getValue() instanceof OpenProject.Conflict) {
				continue;
			}
			if (!explicit && HalfUpdate.copyOf(entry.getKey()) != null &&
					entry.getValue() instanceof OpenProject.Failed failed &&
					failed.said().kind() == Said.Kind.IS_GONE) {
				// Its update is written: it goes into the library's file.
				continue;
			}
			String name = entry.getKey().toString();
			String reason = reason(entry.getValue());
			if (reason != null) {
				failures.add(context.getString(R.string.file_not_saved,
						name, reason));
			} else if (entry.getValue() instanceof OpenProject.Created) {
				failures.add(context.getString(R.string.file_saved_again,
						name));
			} else if (entry.getValue() instanceof OpenProject.Reread) {
				failures.add(context.getString(R.string.file_read_again,
						name));
			}
		}
		return failures;
	}

	// For the file in the editor the bar above the code says what can be
	// done.
	@Nullable
	private String reason(@Nullable OpenProject.Outcome outcome) {
		if (outcome instanceof OpenProject.Conflict conflict) {
			return SaidWords.of(context, conflict.said());
		} else if (outcome instanceof OpenProject.Failed failed) {
			return SaidWords.of(context, failed.said());
		} else if (outcome instanceof OpenProject.Unreadable unreadable) {
			return SaidWords.of(context, unreadable.said());
		}
		return null;
	}

	@Override
	public void saveCopy() {
		if (can(Action.SAVE_COPY)) {
			listener.onSaveCopy(this, null);
		}
	}

	/** Save a copy also where the file itself could be saved. */
	void copyElsewhere() {
		listener.onSaveCopy(this, null);
	}

	/** As {@link #copyElsewhere()}, the file at also with it. */
	void copyElsewhere(@NonNull ProjectPath also) {
		listener.onSaveCopy(this, also);
	}

	@Override
	public boolean asksToDelete() {
		return true;
	}

	// The editor closes once the project says it is deleted.
	@Override
	public void delete() {
		if (can(Action.DELETE)) {
			listener.onDelete(this);
		}
	}

	@Override
	public void share() {
		listener.onShare(this);
	}

	// The library knows what the wallpaper shows; the activity asks it.
	@Override
	public boolean isWallpaper() {
		return false;
	}

	// The activity installs what runs, through the library.
	@Override
	public void setAsWallpaper() {
	}

	@Override
	public void runThisFile() {
		if (can(Action.RUN_THIS_FILE)) {
			project.runThisFile(path);
		}
	}
}
