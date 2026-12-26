package de.markusfisch.android.shadereditor.git;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.lib.ObjectId;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.highlighter.Highlight;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.EditorLanguage;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/** The lines a change added and removed in a file, over the sheet. */
@RequiresApi(26)
final class DiffPage {
	// What is read and drawn; it belongs to the process, so it goes on over
	// a new screen.
	private static final class Reading {
		final String repository;
		final Changes.Change change;
		// The commit that made it, or null for what is not committed.
		final ObjectId commit;
		final AtomicBoolean stop = new AtomicBoolean();
		// Null until read.
		Discard.Shown shown;
		FileDiff.Lines lines;
		// The colours of the file before and after.
		LineStyles before;
		LineStyles after;
		// Why nothing could be done.
		String problem;
		boolean busy;
		// The first line in view, or -1 before there is one.
		int first = -1;

		Reading(String repository, Changes.Change change, ObjectId commit) {
			this.repository = repository;
			this.change = change;
			this.commit = commit;
		}

		// As it is, once read: the list it was opened from may be old.
		Changes.Change change() {
			return shown != null ? shown.change() : change;
		}

		String name() {
			Changes.Change change = change();
			String path = change.path();
			String name = path.substring(path.lastIndexOf('/') + 1);
			return change.from() == null ? name
					: change.from().substring(change.from()
							.lastIndexOf('/') + 1) + " → " + name;
		}
	}

	private static Reading reading;

	private final DrawerGit git;
	PageDialog dialog;

	DiffPage(DrawerGit git) {
		this.git = git;
	}

	private static DiffPage shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.diff : null;
	}

	/** What commit changed, or with null what is not committed yet. */
	void open(String repository, Changes.Change change,
			@Nullable ObjectId commit) {
		if (reading != null) {
			return;
		}
		reading = new Reading(repository, change, commit);
		show();
		read(reading);
	}

	/** The screen goes. */
	void destroy() {
		if (dialog != null) {
			if (reading != null && reading.lines != null) {
				reading.first = dialog.list().getFirstVisiblePosition();
			}
			dialog.dismiss();
			dialog = null;
		}
		if (!git.activity.isChangingConfigurations() &&
				git.activity.isFinishing()) {
			drop(reading);
		}
	}

	private static void drop(@Nullable Reading of) {
		if (of != null) {
			of.stop.set(true);
			if (reading == of) {
				reading = null;
			}
		}
	}

	private void close() {
		drop(reading);
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	private void read(Reading page) {
		File folder = new File(git.library, page.repository);
		git.projects.<Object>onLibrary(files -> {
			try {
				return page.commit != null
						? History.read(folder, page.commit, page.change)
						: Discard.read(folder, page.change);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			if (result instanceof Repo.Failure failure) {
				failed(page, failure.problem == Repo.Problem.CHANGED
						? git.activity.getString(R.string.git_changed_now,
								page.name())
						: git.activity.getString(R.string.git_not_read,
								MergeSheet.reason(git.activity, failure)));
				return;
			}
			Discard.Shown shown = (Discard.Shown) result;
			DrawerGit.NETWORK.execute(() -> compare(page, shown));
		});
	}

	// Beside the queue: it takes long for a long file.
	private void compare(Reading page, Discard.Shown shown) {
		try {
			compareNow(page, shown);
		} catch (OutOfMemoryError e) {
			DrawerGit.MAIN.post(() -> failed(page, git.activity.getString(
					R.string.git_too_large)));
		}
	}

	private void compareNow(Reading page, Discard.Shown shown) {
		FileDiff.Lines lines = shown.link()
				? FileDiff.Lines.of(FileDiff.Note.LINK)
				: shown.tooLarge()
				? FileDiff.Lines.of(FileDiff.Note.TOO_LARGE)
				: FileDiff.of(shown.before(), shown.after(), page.stop::get);
		if (lines == null) {
			return;
		}
		LineStyles before = styles(page, lines, FileDiff.Kind.REMOVED);
		LineStyles after = styles(page, lines, FileDiff.Kind.ADDED);
		DrawerGit.MAIN.post(() -> {
			if (reading != page) {
				return;
			}
			page.shown = shown;
			page.lines = lines;
			page.before = before;
			page.after = after;
			page.busy = false;
			page.first = -1;
			DiffPage on = shownBy();
			if (on != null) {
				on.show();
			}
		});
	}

	// The colours of the side of the file that has lines of kind.
	private static LineStyles styles(Reading page, FileDiff.Lines lines,
			FileDiff.Kind kind) {
		StringBuilder text = new StringBuilder();
		boolean first = true;
		for (FileDiff.Line line : lines.lines()) {
			if (line.kind() == kind || line.kind() == FileDiff.Kind.SAME) {
				if (!first) {
					text.append('\n');
				}
				first = false;
				text.append(line.text());
			}
		}
		return new LineStyles(Document.readOnly(Text.of(text)),
				EditorLanguage.syntax(ShaderLanguage.of(page.change.path())),
				LineStyles.BUDGET);
	}

	private void failed(Reading page, String message) {
		if (reading != page) {
			return;
		}
		page.problem = message;
		page.shown = null;
		page.lines = FileDiff.Lines.of(FileDiff.Note.NONE);
		DiffPage on = shownBy();
		if (on != null) {
			on.show();
		}
	}

	void show() {
		Reading page = reading;
		if (page == null) {
			return;
		}
		if (dialog == null) {
			dialog = new PageDialog(git.activity);
			dialog.setOnCancelListener(d -> {
				dialog = null;
				drop(page);
			});
			dialog.back(this::close);
			dialog.show();
		}
		dialog.title(page.name(), subtitle(page));
		Button action = dialog.action();
		TextView note = dialog.note();
		if (page.lines == null) {
			dialog.note(git.activity.getString(R.string.git_reading,
					page.name()));
			action.setVisibility(View.VISIBLE);
			action.setText(android.R.string.cancel);
			action.setEnabled(true);
			action.setOnClickListener(v -> close());
			return;
		}
		dialog.note(page.problem != null ? page.problem : says(page.lines));
		note.setTextColor(git.activity.getColor(page.problem != null
				? R.color.se_error
				: R.color.se_on_surface_dim));
		boolean may = page.shown != null && page.shown.may();
		action.setVisibility(may ? View.VISIBLE : View.GONE);
		action.setText(R.string.git_discard);
		action.setEnabled(!page.busy);
		action.setOnClickListener(v -> discard(page));
		list(page);
	}

	@Nullable
	private String says(FileDiff.Lines lines) {
		int text = switch (lines.note()) {
			case NONE -> 0;
			case NOT_TEXT -> R.string.git_not_text;
			case TOO_LARGE -> R.string.git_too_large;
			case LINK -> R.string.git_link;
			case NOTHING -> R.string.git_no_lines;
			case LINE_ENDS -> R.string.git_line_ends;
			case LAST_BREAK -> R.string.git_last_break;
		};
		return text != 0 ? git.activity.getString(text) : null;
	}

	private String subtitle(Reading page) {
		if (page.shown == null) {
			return "";
		}
		String title = page.shown.title();
		if (page.commit != null) {
			return git.activity.getString(switch (page.change.kind()) {
				case CHANGED -> R.string.git_changed_in;
				case NEW -> R.string.git_new_in;
				case DELETED -> R.string.git_deleted_in;
				case RENAMED -> R.string.git_renamed_in;
			}, title);
		}
		if (title == null) {
			return git.activity.getString(R.string.git_new_first);
		}
		return git.activity.getString(switch (page.change().kind()) {
			case CHANGED -> R.string.git_changed_since;
			case NEW -> R.string.git_new_since;
			case DELETED -> R.string.git_deleted_since;
			case RENAMED -> R.string.git_renamed_since;
		}, title);
	}

	private void list(Reading page) {
		ListView list = dialog.list();
		if (list.getTag() == page.lines) {
			return;
		}
		list.setTag(page.lines);
		list.setAdapter(new Lines(page));
		// From one line above the first change.
		list.setSelection(page.first >= 0 ? page.first
				: Math.max(0, page.lines.firstChanged() - 1));
	}

	// The unsaved text of a file is nowhere else: it is not taken back.
	private void discard(Reading page) {
		page.busy = true;
		page.problem = null;
		show();
		git.unsaved(page.repository, unsaved -> {
			if (DrawerGit.isAmong(unsaved, page.shown.change().path(),
					page.shown.change().from())) {
				changed(page);
				return;
			}
			File store = git.discarded.store();
			git.projects.<Object>onLibrary(files -> {
				try {
					return Discard.discard(git.library, page.repository,
							page.shown, store);
				} catch (Repo.Failure e) {
					return e;
				}
			}, CommitSheet::failure, result -> {
				DiffPage on = shownBy();
				if (result instanceof Repo.Failure failure) {
					if (failure.problem == Repo.Problem.CHANGED) {
						changed(page);
						return;
					}
					page.busy = false;
					page.problem = git.activity.getString(
							R.string.git_not_discarded,
							MergeSheet.reason(git.activity, failure));
					if (on != null) {
						on.show();
					}
					return;
				}
				if (reading == page && on != null) {
					on.close();
				}
				drop(page);
				DrawerGit screen = DrawerGit.screen != null
						? DrawerGit.screen : git;
				screen.discarded.done((Discard.Kept) result);
			});
		});
	}

	// Read anew, and say why.
	private void changed(Reading page) {
		if (reading != page) {
			return;
		}
		page.problem = git.activity.getString(R.string.git_changed_now,
				page.name());
		page.lines = null;
		DiffPage on = shownBy();
		if (on != null) {
			on.show();
		}
		read(page);
	}

	private final class Lines extends BaseAdapter {
		private final Reading page;
		private final List<FileDiff.Line> lines;
		private final Typeface font;
		private final float size;
		private final String features;
		private final int tab;
		private final int numberWidth;

		Lines(Reading page) {
			this.page = page;
			lines = page.lines.lines();
			Preferences preferences = ShaderEditorApp.preferences;
			font = preferences.getFont();
			size = preferences.getTextSize();
			features = font == Typeface.MONOSPACE ? null
					: preferences.useLigatures() ? "normal" : "calt off";
			tab = preferences.getTabWidth();
			int most = 1;
			for (FileDiff.Line line : lines) {
				most = Math.max(most, line.number());
			}
			TextView measure = new TextView(git.activity);
			style(measure);
			numberWidth = (int) Math.ceil(measure.getPaint()
					.measureText(Integer.toString(most))) +
					Math.round(12 * git.activity.getResources()
							.getDisplayMetrics().density);
		}

		private void style(TextView view) {
			view.setTypeface(font);
			view.setFontFeatureSettings(features);
			view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
		}

		@Override
		public int getCount() {
			return lines.size();
		}

		@Override
		public Object getItem(int position) {
			return lines.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public boolean areAllItemsEnabled() {
			return false;
		}

		@Override
		public boolean isEnabled(int position) {
			return false;
		}

		@Override
		public View getView(int position, View row, ViewGroup parent) {
			if (row == null) {
				row = LayoutInflater.from(git.activity).inflate(
						R.layout.row_git_line, parent, false);
				for (int id : new int[]{R.id.git_number, R.id.git_sign,
						R.id.git_code}) {
					style(row.findViewById(id));
				}
				((TextView) row.findViewById(R.id.git_number))
						.setWidth(numberWidth);
			}
			FileDiff.Line line = lines.get(position);
			boolean added = line.kind() == FileDiff.Kind.ADDED;
			boolean removed = line.kind() == FileDiff.Kind.REMOVED;
			((TextView) row.findViewById(R.id.git_number)).setText(
					Integer.toString(line.number()));
			TextView sign = row.findViewById(R.id.git_sign);
			// As wide without one.
			sign.setText(removed ? "-" : "+");
			sign.setVisibility(added || removed
					? View.VISIBLE : View.INVISIBLE);
			sign.setTextColor(git.activity.getColor(removed
					? R.color.se_error : R.color.se_shared));
			((TextView) row.findViewById(R.id.git_code)).setText(
					code(line));
			row.setBackgroundColor(added
					? git.activity.getColor(R.color.git_added_line)
					: removed
					? git.activity.getColor(R.color.git_removed_line)
					: 0);
			row.setContentDescription(git.activity.getString(added
					? R.string.git_added
					: removed ? R.string.git_removed
					: R.string.git_line, line.number(), line.text()));
			return row;
		}

		private CharSequence code(FileDiff.Line line) {
			LineStyles styles = line.kind() == FileDiff.Kind.REMOVED
					? page.before : page.after;
			int at = line.number() - 1;
			styles.show(at, at + 1);
			LineStyles.Runs runs = styles.runs(at);
			SpannableStringBuilder text =
					new SpannableStringBuilder(line.text());
			for (int i = 0; i < runs.size(); ++i) {
				text.setSpan(new ForegroundColorSpan(git.activity.getColor(
								Highlight.colorOf(runs.style(i)))),
						Math.min(runs.start(i), text.length()),
						Math.min(runs.end(i), text.length()), 0);
			}
			StringBuilder spaces = new StringBuilder();
			while (spaces.length() < tab) {
				spaces.append(' ');
			}
			for (int i = line.text().length() - 1; i >= 0; --i) {
				if (line.text().charAt(i) == '\t') {
					text.replace(i, i + 1, spaces);
				}
			}
			return text;
		}
	}
}
