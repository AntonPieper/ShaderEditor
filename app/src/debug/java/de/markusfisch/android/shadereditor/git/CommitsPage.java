package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.graphics.Color;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.lib.ObjectId;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import de.markusfisch.android.shadereditor.R;

/** The commits of the branch, and the files of one of them. */
@RequiresApi(26)
final class CommitsPage {
	// So many are read at once; more as the list comes to its end.
	static final int PAGE = 100;

	// It belongs to the process, so it goes on over a new screen.
	private static final class Commits {
		final String repository;
		final List<History.Entry> entries = new ArrayList<>();
		ObjectId head;
		String branch;
		boolean reading;
		boolean end;
		boolean shallow;
		// Why the list could not be read on, and why the open commit
		// not at all.
		String problem;
		String filesProblem;
		// The commit that is open, with its files once they are read.
		History.Entry open;
		History.Files files;
		// The first row in view of the list and of the commit.
		int first;
		int firstFile;

		Commits(String repository) {
			this.repository = repository;
		}

		String folder() {
			return repository.substring(repository.lastIndexOf('/') + 1);
		}
	}

	private static Commits commits;

	private final DrawerGit git;
	PageDialog dialog;

	CommitsPage(DrawerGit git) {
		this.git = git;
	}

	private static CommitsPage shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.commits : null;
	}

	void open(String repository) {
		if (commits != null) {
			return;
		}
		commits = new Commits(repository);
		show();
		more(commits);
	}

	/** The screen goes. */
	void destroy() {
		if (dialog != null) {
			keepPlace();
			dialog.dismiss();
			dialog = null;
		}
		if (!git.activity.isChangingConfigurations() &&
				git.activity.isFinishing()) {
			commits = null;
		}
	}

	private void keepPlace() {
		if (commits == null) {
			return;
		}
		int first = dialog.list().getFirstVisiblePosition();
		if (commits.open == null) {
			commits.first = first;
		} else {
			commits.firstFile = first;
		}
	}

	private static void more(Commits of) {
		CommitsPage on = shownBy();
		if (on == null || of.reading || of.end) {
			return;
		}
		of.reading = true;
		File folder = new File(on.git.library, of.repository);
		ObjectId head = of.head;
		int skip = of.entries.size();
		on.git.projects.<Object>onLibrary(files -> {
			try {
				return History.page(folder, head, skip, PAGE);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			of.reading = false;
			if (commits != of) {
				return;
			}
			if (result instanceof Repo.Failure failure) {
				of.problem = MergeSheet.reason(on.git.activity, failure);
				of.end = true;
			} else {
				History.Page page = (History.Page) result;
				of.entries.addAll(page.entries());
				of.head = page.head();
				of.branch = page.branch();
				of.end = page.end();
				of.shallow = page.shallow();
			}
			CommitsPage screen = shownBy();
			if (screen != null) {
				screen.show();
			}
		});
	}

	private void openCommit(Commits of, History.Entry entry) {
		keepPlace();
		of.open = entry;
		of.files = null;
		of.firstFile = 0;
		of.filesProblem = null;
		show();
		File folder = new File(git.library, of.repository);
		git.projects.<Object>onLibrary(files -> {
			try {
				return History.files(folder, entry.id());
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			if (commits != of || of.open != entry) {
				return;
			}
			if (result instanceof Repo.Failure failure) {
				of.filesProblem = MergeSheet.reason(git.activity, failure);
				of.files = new History.Files(List.of(), false);
			} else {
				of.files = (History.Files) result;
			}
			CommitsPage screen = shownBy();
			if (screen != null) {
				screen.show();
			}
		});
	}

	// From a commit back to the list, from there away.
	private void back() {
		if (commits != null && commits.open != null) {
			commits.open = null;
			commits.files = null;
			commits.filesProblem = null;
			show();
			return;
		}
		commits = null;
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	void show() {
		Commits of = commits;
		if (of == null) {
			return;
		}
		if (dialog == null) {
			dialog = new PageDialog(git.activity);
			dialog.getOnBackPressedDispatcher().addCallback(
					new OnBackPressedCallback(true) {
						@Override
						public void handleOnBackPressed() {
							back();
						}
					});
			dialog.back(this::back);
			// Rows on the page's own ground; the darker one is code's.
			dialog.list().setBackgroundColor(Color.TRANSPARENT);
			dialog.note().setBackgroundColor(Color.TRANSPARENT);
			dialog.show();
		}
		ListView list = dialog.list();
		if (of.open == null) {
			dialog.title(git.activity.getString(R.string.git_commits),
					of.branch != null
							? git.activity.getString(R.string.git_commits_of,
									of.folder(), of.branch)
							: of.folder());
			dialog.note(of.problem != null ? of.problem
					: of.entries.isEmpty()
					? git.activity.getString(of.end
							? R.string.git_no_commit
							: R.string.git_reading, of.folder())
					: null);
		} else {
			dialog.title(of.open.title(), by(of.open));
			dialog.note(of.filesProblem != null ? of.filesProblem
					: of.files == null
					? git.activity.getString(R.string.git_reading,
							of.folder())
					: of.files.older()
					? git.activity.getString(R.string.git_older_missing)
					: of.files.files().isEmpty()
					? git.activity.getString(R.string.git_no_files)
					: null);
		}
		Object shows = of.open == null ? of : of.files;
		if (list.getAdapter() == null || list.getTag() != shows) {
			list.setTag(shows);
			list.setAdapter(of.open == null ? new Entries(of)
					: new Changed(of));
			list.setSelection(of.open == null ? of.first : of.firstFile);
		} else {
			((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
		}
	}

	// Who committed, when, and whether it is here only.
	private String by(History.Entry entry) {
		String by = entry.author() + " · " + time(git.activity, entry.time());
		return entry.pushed() ? by
				: by + " · " + git.activity.getString(R.string.git_not_pushed_mark);
	}

	// Today and yesterday with the time, else the day.
	static String time(Activity activity, long time) {
		Calendar then = Calendar.getInstance();
		then.setTimeInMillis(time);
		Calendar day = Calendar.getInstance();
		for (int text : new int[]{R.string.git_today,
				R.string.git_yesterday}) {
			if (day.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
					day.get(Calendar.DAY_OF_YEAR) ==
							then.get(Calendar.DAY_OF_YEAR)) {
				return activity.getString(text, DateFormat.getTimeFormat(
						activity).format(new Date(time)));
			}
			day.add(Calendar.DAY_OF_YEAR, -1);
		}
		boolean thisYear = then.get(Calendar.YEAR) ==
				Calendar.getInstance().get(Calendar.YEAR);
		return DateUtils.formatDateTime(activity, time,
				DateUtils.FORMAT_SHOW_DATE | (thisYear
						? DateUtils.FORMAT_NO_YEAR
						: DateUtils.FORMAT_SHOW_YEAR));
	}

	/** A row of a page, which opens something where tapped is not null. */
	static View row(Activity activity, @Nullable View row, ViewGroup parent,
			String title, String below, int color,
			@Nullable Runnable tapped) {
		if (row == null) {
			row = LayoutInflater.from(activity).inflate(
					R.layout.row_git_commit, parent, false);
		}
		((TextView) row.findViewById(R.id.git_row_title)).setText(title);
		TextView second = row.findViewById(R.id.git_row_below);
		second.setText(below);
		second.setTextColor(activity.getColor(color));
		row.findViewById(R.id.git_chevron).setVisibility(tapped != null
				? View.VISIBLE : View.GONE);
		row.setContentDescription(below.isEmpty()
				? title
				: title + ", " + below);
		row.setOnClickListener(tapped != null ? v -> tapped.run() : null);
		row.setClickable(tapped != null);
		return row;
	}

	static String name(Changes.Change change) {
		return change.from() != null
				? change.from() + " → " + change.path()
				: change.path();
	}

	static int state(Changes.Change change) {
		return switch (change.kind()) {
			case CHANGED -> R.string.git_changed;
			case NEW -> R.string.git_new;
			case DELETED -> R.string.git_deleted;
			case RENAMED -> R.string.git_renamed;
		};
	}

	abstract static class Rows extends BaseAdapter {
		@Override
		public Object getItem(int position) {
			return position;
		}

		@Override
		public long getItemId(int position) {
			return position;
		}
	}

	private final class Entries extends Rows {
		private final Commits of;

		Entries(Commits of) {
			this.of = of;
		}

		// The last one says where a shallow clone ends.
		@Override
		public int getCount() {
			return of.entries.size() + (of.shallow ? 1 : 0);
		}

		@Override
		public View getView(int position, View row, ViewGroup parent) {
			if (position >= of.entries.size()) {
				return row(git.activity, row, parent, git.activity.getString(
						R.string.git_older_missing), "",
						R.color.se_on_surface_dim, null);
			}
			if (position > of.entries.size() - PAGE / 4) {
				more(of);
			}
			History.Entry entry = of.entries.get(position);
			return row(git.activity, row, parent, entry.title(), by(entry),
					R.color.se_on_surface_dim, () -> openCommit(of, entry));
		}
	}

	private final class Changed extends Rows {
		private final Commits of;

		Changed(Commits of) {
			this.of = of;
		}

		@Override
		public int getCount() {
			return of.files != null ? of.files.files().size() : 0;
		}

		@Override
		public View getView(int position, View row, ViewGroup parent) {
			Changes.Change change = of.files.files().get(position);
			return row(git.activity, row, parent, name(change),
					git.activity.getString(state(change)), R.color.se_shared,
					() -> git.diff.open(of.repository, change,
							of.open.id()));
		}
	}
}
