package de.markusfisch.android.shadereditor.git;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/** The sheet Commit: what changed, what of it goes in, its message. */
@RequiresApi(26)
final class CommitSheet {
	// A file listed: changed, or with unsaved text, or both.
	private record Row(String path, Changes.Change change, boolean unsaved) {
	}

	private record Read(Changes.Look look, Changes.Author author,
			String draft, boolean finished) {
	}

	// A commit being prepared or made.
	private static final class Committing extends WhoCommits {
		// The branch to change to once it is committed, or null.
		String then;
		final AtomicBoolean keeping = new AtomicBoolean();
		// The files left out, by path.
		final Set<String> out = new HashSet<>();
		// Those deleted whose text is still open, which go in only when
		// they are ticked.
		Set<String> open = Set.of();
		// Null until they are read first.
		List<Row> rows;
		int shown = PAGE;
		// The file whose lines open once it is saved.
		String opens;
		// Read again after a discard, which says itself what went.
		boolean quiet;
		volatile String message = "";
		String problem;
		// Something is read or written: nothing can be changed.
		boolean busy = true;
		// It is the commit that is written.
		boolean commits;
		Committing(String path) {
			super(path);
		}

		@Override
		void save(Bundle into) {
			into.putString(THEN, then);
		}

		String folder() {
			return path.substring(path.lastIndexOf('/') + 1);
		}

		List<Changes.Change> chosen() {
			List<Changes.Change> chosen = new ArrayList<>();
			for (Row row : rows) {
				if (row.change() != null && !out.contains(row.path())) {
					chosen.add(row.change());
				}
			}
			return chosen;
		}

		boolean ready() {
			return !busy && !message.isBlank() && !name.isBlank() &&
					!mail.isBlank() && !chosen().isEmpty();
		}
	}

	// So many files are listed at first; more on demand.
	private static final int PAGE = 20;
	private static final int MORE = 100;
	private static final String STATE = "git-commit";
	private static final String THEN = "then";

	// It belongs to the process, so it goes on over a new screen.
	private static Committing committing;
	// What an ended process kept, until its sheet stands again.
	private static Bundle ended;

	private final DrawerGit git;
	BottomSheetDialog dialog;
	// Says what runs while there is no sheet.
	Snackbar bar;

	CommitSheet(DrawerGit git) {
		this.git = git;
		WhoCommits.keep(git, STATE, () -> committing, kept -> ended = kept);
	}

	private static CommitSheet shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.commit : null;
	}

	/** The screen goes; the message is kept in the repository. */
	void destroy() {
		dismissBar();
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		if (!git.activity.isChangingConfigurations() &&
				git.activity.isFinishing() && committing != null) {
			close(committing);
		}
	}

	private void dismissBar() {
		if (bar != null) {
			Message.dismiss(bar);
			bar = null;
		}
	}

	private static void close(Committing commit) {
		commit.closed = true;
		if (!commit.busy && committing == commit) {
			committing = null;
		}
		CommitSheet on = shownBy();
		if (on != null) {
			on.show();
		}
	}

	void start(String repository) {
		start(repository, null);
	}

	/** As {@link #start}; committed, the change to branch then follows. */
	void start(String repository, String then) {
		if (committing != null) {
			return;
		}
		committing = new Committing(repository);
		committing.then = then;
		// Undo would take the message typed with it.
		git.publish.forgetUndo();
		Message.letGo();
		show();
		read(committing, null);
	}

	// Look what is changed; problem is said above the button then.
	private static void read(Committing commit, String problem) {
		commit.busy = true;
		// A screen that went opens no project any more.
		CommitSheet on = shownBy();
		if (on != null) {
			on.look(commit, problem);
		} else {
			committing = null;
		}
	}

	private void look(Committing commit, String problem) {
		File folder = new File(git.library, commit.path);
		git.unsaved(commit.path, unsaved ->
				git.projects.<Object>onLibrary(files -> {
					try {
						boolean finished = Repo.finish(folder);
						Repo.Failure cut = finish(git.activity, folder);
						if (cut != null) {
							return cut;
						}
						return new Read(Changes.look(folder, unsaved),
								Changes.author(), Changes.draft(folder),
								finished);
					} catch (Repo.Failure e) {
						return e;
					}
				}, CommitSheet::failure, result -> wasRead(commit, problem,
						result)));
	}

	/** Finish a change of branches cut short; why it cannot be, or null. */
	static Repo.Failure finish(Activity activity, File folder)
			throws Repo.Failure {
		String to = Branches.pending(folder);
		Branches.Changed cut = Branches.finish(folder);
		return cut.done() ? null : failure(cut.inTheWay().isEmpty()
				? activity.getString(R.string.git_branch_would_lose)
				: activity.getString(R.string.git_switch_cut,
						cut.inTheWay().get(0), to));
	}

	static Repo.Failure failure(String problem) {
		return new Repo.Failure(Repo.Problem.OTHER,
				new IllegalStateException(problem));
	}

	private void wasRead(Committing commit, String problem, Object result) {
		commit.busy = false;
		CommitSheet on = shownBy();
		if (commit.closed || on == null && commit.rows == null) {
			committing = null;
			if (on != null) {
				on.show();
			}
			return;
		}
		if (result instanceof Repo.Failure failure) {
			if (failure.problem == Repo.Problem.MERGE_OPEN && on != null) {
				// Its commit is made there.
				end(commit, null);
				on.git.merge.start(commit.path);
				return;
			}
			end(commit, reason(failure));
			return;
		}
		Read read = (Read) result;
		if (read.finished() && on != null) {
			on.git.lookAgain(null);
		}
		if (commit.rows == null) {
			commit.message = read.draft().isEmpty() && read.look().first()
					? git.activity.getString(R.string.git_first_commit)
					: read.draft();
			commit.found(read.author());
		}
		commit.rows = rows(read.look());
		Set<String> open = new HashSet<>();
		for (Row row : commit.rows) {
			if (row.unsaved() && row.change() != null &&
					row.change().kind() == Changes.Kind.DELETED) {
				open.add(row.path());
				if (!commit.open.contains(row.path())) {
					commit.out.add(row.path());
				}
			}
		}
		for (String path : commit.open) {
			if (!open.contains(path)) {
				commit.out.remove(path);
			}
		}
		commit.open = open;
		commit.problem = problem;
		// Said for one reading only.
		boolean quiet = commit.quiet;
		commit.quiet = false;
		if (commit.rows.isEmpty()) {
			// The last change went by a discard, which says so itself.
			end(commit, quiet
					? null
					: git.activity.getString(R.string.git_nothing_to_commit));
		} else if (on != null) {
			on.show();
			on.openSaved(commit);
		}
	}

	// The lines of the file that was saved for that.
	private void openSaved(Committing commit) {
		String path = commit.opens;
		commit.opens = null;
		for (Row row : commit.rows) {
			if (row.path().equals(path) && !row.unsaved() &&
					row.change() != null && commit.problem == null) {
				git.diff.open(commit.path, row.change(), null);
			}
		}
	}

	/** Look anew, where files changed beside the sheet. */
	void refresh() {
		if (committing != null && !committing.busy) {
			committing.quiet = true;
			read(committing, null);
		}
	}

	// What has unsaved text first, as it asks for something.
	private static List<Row> rows(Changes.Look look) {
		Map<String, Row> unsaved = new TreeMap<>();
		for (String path : look.unsaved()) {
			unsaved.put(path, new Row(path, null, true));
		}
		List<Row> changed = new ArrayList<>();
		for (Changes.Change change : look.files()) {
			String path = ProjectPath.parse(change.path()).value() != null
					? ProjectPath.parse(change.path()).value().toString()
					: change.path();
			if (unsaved.containsKey(path)) {
				unsaved.put(path, new Row(path, change, true));
			} else {
				changed.add(new Row(change.path(), change, false));
			}
		}
		List<Row> rows = new ArrayList<>(unsaved.values());
		rows.addAll(changed);
		return rows;
	}

	// The sheet goes, and message, unless it is null, says why.
	private static void end(Committing commit, String message) {
		commit.busy = false;
		if (committing == commit) {
			committing = null;
		}
		CommitSheet on = shownBy();
		if (on == null) {
			return;
		}
		if (on.dialog != null) {
			on.dialog.dismiss();
			on.dialog = null;
			on.git.discarded.move();
		}
		on.dismissBar();
		if (message != null) {
			Message.letGo();
			Message.make(on.git.activity, message, Snackbar.LENGTH_LONG)
					.show();
		}
		on.git.host.relist();
	}

	private String reason(Repo.Failure failure) {
		return git.activity.getString(R.string.git_not_committed,
				switch (failure.problem) {
					case NO_STORAGE -> git.activity.getString(
							R.string.git_storage_full);
					case MERGE_OPEN -> git.activity.getString(
							R.string.git_merge_open);
					case NO_REPOSITORY -> git.activity.getString(
							R.string.git_folder_gone);
					case CHANGED -> git.activity.getString(
							R.string.git_changed_meanwhile);
					default -> failure.getMessage();
				});
	}

	/** A sheet of layout, all of it open, not shown yet. */
	@SuppressLint("InflateParams")
	static BottomSheetDialog sheet(Activity activity, int layout, int title) {
		BottomSheetDialog dialog = new BottomSheetDialog(activity);
		dialog.setTitle(title);
		dialog.setContentView(LayoutInflater.from(activity).inflate(layout,
				null));
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		if (dialog.getWindow() != null) {
			dialog.getWindow().setSoftInputMode(
					WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		return dialog;
	}

	/** Show the commit being prepared or made, where there is one. */
	void show() {
		if (ended != null) {
			Bundle kept = ended;
			ended = null;
			start(WhoCommits.path(kept), kept.getString(THEN));
			committing.typed(kept);
			return;
		}
		Committing commit = committing;
		dismissBar();
		if (commit == null) {
			return;
		}
		if (commit.rows == null || commit.closed) {
			bar = Message.make(git.activity, commit.commits
					? git.activity.getString(R.string.git_committing)
					: git.activity.getString(R.string.git_looking,
							commit.folder()), Snackbar.LENGTH_INDEFINITE);
			Message.hold(bar);
			return;
		}
		if (dialog == null) {
			dialog = sheet(git.activity, R.layout.sheet_git_commit,
					R.string.git_commit);
			dialog.setOnCancelListener(d -> {
				dialog = null;
				git.discarded.move();
				close(commit);
			});
			bind(commit);
			dialog.show();
			git.discarded.move();
		}
		list(commit);
		update(commit);
	}

	private void bind(Committing commit) {
		String name = commit.folder();
		String address = git.lines.address(commit.path);
		((TextView) dialog.findViewById(R.id.git_commit_to)).setText(
				address != null
						? git.activity.getString(R.string.git_commit_to, name,
								address)
						: name);
		File folder = new File(git.library, commit.path);
		type(dialog.findViewById(R.id.git_message), commit.message, text -> {
			commit.message = text;
			// The newest text is written, however many came. What is being
			// committed is no draft any more.
			if (!commit.commits && commit.keeping.compareAndSet(false, true)) {
				git.projects.onLibrary(files -> {
					commit.keeping.set(false);
					Changes.keepDraft(folder, commit.message);
					return null;
				}, problem -> null, done -> {
				});
			}
			update(commit);
		});
		type(dialog.findViewById(R.id.git_name), commit.name, text -> {
			commit.name = text;
			update(commit);
		});
		type(dialog.findViewById(R.id.git_mail), commit.mail, text -> {
			commit.mail = text;
			update(commit);
		});
		dialog.findViewById(R.id.git_change).setOnClickListener(v -> {
			commit.asksWho = true;
			update(commit);
			dialog.findViewById(R.id.git_name).requestFocus();
		});
		dialog.findViewById(R.id.git_more).setOnClickListener(v -> {
			commit.shown += MORE;
			list(commit);
			update(commit);
		});
		dialog.findViewById(R.id.git_all).setOnClickListener(v -> {
			boolean all = ((CompoundButton) v).isChecked();
			commit.out.clear();
			for (Row row : commit.rows) {
				if (!all) {
					commit.out.add(row.path());
				}
			}
			list(commit);
			update(commit);
		});
		dialog.findViewById(R.id.git_commit).setOnClickListener(v -> {
			if (commit.ready()) {
				commit(commit);
			}
		});
	}

	interface Typed {
		void to(String text);
	}

	static void type(EditText field, String text, Typed typed) {
		field.setText(text);
		field.setSelection(field.length());
		field.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				typed.to(s.toString());
			}
		});
	}

	// The rows of the files, as many as are shown.
	private void list(Committing commit) {
		ViewGroup list = dialog.findViewById(R.id.git_files);
		list.removeAllViews();
		LayoutInflater inflater = LayoutInflater.from(git.activity);
		int shown = Math.min(commit.shown, commit.rows.size());
		for (Row row : commit.rows.subList(0, shown)) {
			View view = inflater.inflate(R.layout.row_git_file, list, false);
			bind(commit, row, view);
			list.addView(view);
		}
		int more = commit.rows.size() - shown;
		TextView next = dialog.findViewById(R.id.git_more);
		next.setVisibility(more > 0 ? View.VISIBLE : View.GONE);
		next.setText(git.activity.getResources().getQuantityString(
				R.plurals.git_more_files, more, more));
	}

	private void bind(Committing commit, Row row, View view) {
		Changes.Change change = row.change();
		String name = change != null && change.from() != null
				? change.from() + " → " + change.path()
				: row.path();
		String state = git.activity.getString(row.unsaved()
				? R.string.git_unsaved
				: switch (change.kind()) {
					case CHANGED -> R.string.git_changed;
					case NEW -> R.string.git_new;
					case DELETED -> R.string.git_deleted;
					case RENAMED -> R.string.git_renamed;
				});
		if (commit.open.contains(row.path())) {
			state = git.activity.getString(R.string.git_deleted) + ", " +
					state;
		}
		CompoundButton box = view.findViewById(R.id.git_file);
		((TextView) view.findViewById(R.id.git_name_of_file)).setText(name);
		box.setContentDescription(name + ", " + state);
		// Without a saved change there is nothing of it to commit yet.
		box.setEnabled(change != null);
		box.setChecked(change != null && !commit.out.contains(row.path()));
		box.setOnCheckedChangeListener((button, checked) -> {
			if (checked) {
				commit.out.remove(row.path());
			} else {
				commit.out.add(row.path());
			}
			update(commit);
		});
		View open = view.findViewById(R.id.git_open);
		// Its unsaved text would be saved first, which brings the file
		// back: only Save does that.
		boolean opens = !row.unsaved() || change == null ||
				change.kind() != Changes.Kind.DELETED;
		view.findViewById(R.id.git_chevron).setVisibility(opens
				? View.VISIBLE : View.INVISIBLE);
		// Beside the box, which says the file and its state: what a tap
		// here opens.
		open.setContentDescription(opens
				? git.activity.getString(R.string.git_changes_in, name, state)
				: name + ", " + state);
		if (opens) {
			ViewCompat.replaceAccessibilityAction(open,
					AccessibilityNodeInfoCompat.AccessibilityActionCompat
							.ACTION_CLICK,
					git.activity.getString(R.string.git_show), null);
		} else {
			ViewCompat.removeAccessibilityAction(open,
					AccessibilityNodeInfoCompat.AccessibilityActionCompat
							.ACTION_CLICK.getId());
		}
		open.setOnClickListener(v -> {
			// While a commit is written, what a row lists is not so.
			if (commit.busy) {
				return;
			}
			if (row.unsaved()) {
				// What is shown, and can be discarded, is the saved file.
				commit.opens = row.path();
				save(commit, row);
			} else {
				git.diff.open(commit.path, change, null);
			}
		});
		open.setClickable(opens);
		open.setFocusable(opens);
		TextView says = view.findViewById(R.id.git_state);
		says.setText(state);
		says.setTextColor(git.activity.getColor(row.unsaved()
				? R.color.se_warning
				: R.color.se_shared));
		View save = view.findViewById(R.id.git_save);
		save.setVisibility(row.unsaved() ? View.VISIBLE : View.GONE);
		save.setContentDescription(git.activity.getString(
				R.string.git_save) + ", " + name);
		save.setOnClickListener(v -> save(commit, row));
	}

	// What follows from what is typed and chosen.
	private void update(Committing commit) {
		if (dialog == null) {
			return;
		}
		int out = 0;
		int changed = 0;
		for (Row row : commit.rows) {
			if (row.change() != null) {
				++changed;
				out += commit.out.contains(row.path()) ? 1 : 0;
			}
		}
		CompoundButton all = dialog.findViewById(R.id.git_all);
		all.setVisibility(changed > PAGE ? View.VISIBLE : View.GONE);
		all.setText(git.activity.getString(R.string.git_all_files, changed));
		all.setChecked(out == 0);
		dialog.findViewById(R.id.git_who).setVisibility(commit.asksWho
				? View.VISIBLE
				: View.GONE);
		dialog.findViewById(R.id.git_author_row).setVisibility(commit.asksWho
				? View.GONE
				: View.VISIBLE);
		((TextView) dialog.findViewById(R.id.git_author)).setText(
				git.activity.getString(R.string.git_author,
						commit.name + ", " + commit.mail));
		TextView problem = dialog.findViewById(R.id.git_commit_problem);
		problem.setText(commit.problem);
		problem.setVisibility(commit.problem != null
				? View.VISIBLE
				: View.GONE);
		for (int field : new int[]{R.id.git_message, R.id.git_name,
				R.id.git_mail}) {
			dialog.findViewById(field).setEnabled(!commit.commits);
		}
		Button button = dialog.findViewById(R.id.git_commit);
		button.setEnabled(commit.ready());
		// Spoken as it begins, not each time the button turns on or off.
		button.setAccessibilityLiveRegion(commit.commits
				? View.ACCESSIBILITY_LIVE_REGION_POLITE
				: View.ACCESSIBILITY_LIVE_REGION_NONE);
		button.setText(commit.commits
				? R.string.git_committing
				: commit.then != null
						? R.string.git_commit_change
						: R.string.git_commit);
	}

	private void save(Committing commit, Row row) {
		if (commit.busy) {
			return;
		}
		commit.busy = true;
		update(commit);
		git.withLibrary(project -> {
			if (project == null) {
				read(commit, null);
				return;
			}
			git.holds.hold(project);
			project.save(ProjectPath.of(commit.path + "/" + row.path()),
					outcome -> {
						git.holds.release(project);
						read(commit, notSaved(row, outcome));
					});
		});
	}

	private String notSaved(Row row, OpenProject.Outcome outcome) {
		String reason = outcome instanceof OpenProject.Conflict conflict
				? conflict.reason()
				: outcome instanceof OpenProject.Failed failed
				? failed.reason()
				: outcome instanceof OpenProject.Unreadable unreadable
				? unreadable.reason()
				: null;
		return reason != null
				? git.activity.getString(R.string.file_not_saved, row.path(),
						reason)
				: null;
	}

	private void commit(Committing commit) {
		commit.busy = true;
		commit.commits = true;
		commit.problem = null;
		update(commit);
		File folder = new File(git.library, commit.path);
		List<Changes.Change> chosen = commit.chosen();
		String message = commit.message;
		Changes.Author author = new Changes.Author(commit.name.trim(),
				commit.mail.trim());
		boolean keeps = commit.asksWho;
		git.projects.<Repo.Failure>onLibrary(files -> {
			try {
				if (keeps) {
					Changes.keep(author);
				}
				Changes.commit(folder, chosen, message, author);
				return null;
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, failure -> {
			commit.commits = false;
			if (failure == null) {
				end(commit, git.activity.getString(R.string.git_committed,
						Changes.title(message)));
				CommitSheet after = shownBy();
				if (commit.then != null && after != null) {
					after.git.branches.change(commit.path, commit.then);
				}
			} else if (commit.closed) {
				end(commit, reason(failure));
			} else if (failure.problem == Repo.Problem.CHANGED) {
				read(commit, reason(failure));
			} else {
				commit.busy = false;
				commit.problem = reason(failure);
				CommitSheet on = shownBy();
				if (on != null) {
					on.update(commit);
				}
			}
		});
	}
}
