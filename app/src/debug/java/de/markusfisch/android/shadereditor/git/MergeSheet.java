package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.app.Activity;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Consumer;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ChangeTimes;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The sheet Merge: whose file it shall be where both sides changed it, and
 * the commit. What is decided stands in the repository; only who commits, as
 * far as typed, is kept over the end of the process.
 */
@RequiresApi(26)
final class MergeSheet {
	private static final class Merging {
		final String path;
		final AtomicBoolean keeping = new AtomicBoolean();
		// Null until it is read first.
		Merge.Look look;
		volatile String message = "";
		String name = "";
		String mail = "";
		boolean asksWho;
		int shown = PAGE;
		boolean names;
		String problem;
		// Something is read or written: nothing can be changed.
		boolean busy;
		// The sheet was closed meanwhile.
		boolean closed;

		Merging(String path) {
			this.path = path;
		}
	}

	// In the queue of the projects.
	private interface Work {
		Object run(File folder) throws Repo.Failure;
	}

	// So many files are listed at first; more on demand.
	private static final int PAGE = 20;
	private static final int MORE = 100;
	private static final String STATE = "git-merge";
	private static final String PATH = "path";
	private static final String NAME = "name";
	private static final String MAIL = "mail";

	// It belongs to the process, so it goes on over a new screen.
	private static Merging merging;
	// What an ended process kept, until its sheet stands again.
	private static Bundle ended;

	private final DrawerGit git;
	BottomSheetDialog dialog;
	AlertDialog asks;

	MergeSheet(DrawerGit git) {
		this.git = git;
		git.keep(STATE, state -> {
			String path = state.getString(PATH);
			if (path != null && git.has(path)) {
				ended = state;
			}
		}, MergeSheet::save);
	}

	// Name and address, where they were asked for and typed.
	private static Bundle save() {
		Bundle state = new Bundle();
		Merging merge = merging;
		if (merge == null || merge.closed) {
			return state;
		}
		Changes.Author author = merge.look == null
				? new Changes.Author("", "")
				: merge.look.author();
		if ((merge.look == null || merge.asksWho) &&
				!(merge.name.equals(author.name()) &&
						merge.mail.equals(author.mail()))) {
			state.putString(PATH, merge.path);
			state.putString(NAME, merge.name);
			state.putString(MAIL, merge.mail);
		}
		return state;
	}

	private static MergeSheet shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.merge : null;
	}

	/** The screen goes. */
	void destroy() {
		if (asks != null) {
			asks.dismiss();
		}
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
		if (!git.activity.isChangingConfigurations() &&
				git.activity.isFinishing() && merging != null) {
			close(merging);
		}
	}

	private static void close(Merging merge) {
		merge.closed = true;
		if (!merge.busy && merging == merge) {
			merging = null;
		}
	}

	void start(String repository) {
		start(repository, false);
	}

	/** With begun a pull has just written the merge into the files. */
	void start(String repository, boolean begun) {
		if (merging != null) {
			return;
		}
		Merging merge = new Merging(repository);
		merging = merge;
		run(merge, null, folder -> Merge.look(folder), look -> {
			merge.message = merge.look.message();
			merge.asksWho = !merge.look.author().known();
			// What an ended process had typed stays.
			if (!merge.asksWho ||
					merge.name.isEmpty() && merge.mail.isEmpty()) {
				merge.name = merge.look.author().name();
				merge.mail = merge.look.author().mail();
			}
			// What an ended process left was made whole.
			lookAgain(begun ? merge : null);
		});
	}

	// Where a merge began or ended, Undo would take back what Git did, and
	// the other side with it: it ends there.
	private void lookAgain(Merging merge) {
		(DrawerGit.screen != null ? DrawerGit.screen : git).lookAgain(
				merge != null ? merge.look.files(merge.path) : Set.of(), null);
	}

	// Work in the repository; a look it gives is shown, then done.
	private void run(Merging merge, String problem, Work work,
			Consumer<Object> done) {
		merge.busy = true;
		merge.problem = problem;
		update(merge);
		File folder = new File(git.library, merge.path);
		git.projects.<Object>onLibrary(files -> {
			try {
				return work.run(folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			merge.busy = false;
			if (result instanceof Repo.Failure failure) {
				failed(merge, failure);
				return;
			}
			if (result instanceof Merge.Look look) {
				merge.look = look;
				if (DrawerGit.screen != null) {
					DrawerGit.screen.deciding.looked(merge.path, look);
				}
			}
			done.accept(result);
			if (merge.closed && merging == merge) {
				merging = null;
			}
			MergeSheet on = shownBy();
			if (on != null) {
				on.show();
			}
		});
	}

	private void failed(Merging merge, Repo.Failure failure) {
		if (failure.problem == Repo.Problem.CHANGED && !merge.closed) {
			run(merge, git.activity.getString(R.string.git_not_merged,
							git.activity.getString(
									R.string.git_changed_meanwhile)),
					folder -> Merge.look(folder), look -> {
					});
			return;
		}
		String reason = git.activity.getString(R.string.git_not_merged,
				reason(git.activity, failure));
		MergeSheet on = shownBy();
		if (merge.look == null || merge.closed || on == null) {
			end(merge, reason);
		} else {
			merge.problem = reason;
			on.show();
		}
	}

	/** Why a merge does not go on, and what helps. */
	static String reason(Activity activity, Repo.Failure failure) {
		String of = failure.getMessage();
		return switch (failure.problem) {
			case NO_STORAGE -> activity.getString(R.string.git_storage_full);
			case NO_REPOSITORY -> activity.getString(R.string.git_folder_gone);
			case CHANGED -> activity.getString(R.string.git_changed_meanwhile);
			case UNSAVED -> activity.getString(R.string.git_has_unsaved, of);
			case FILE_AND_FOLDER -> activity.getString(
					R.string.git_file_and_folder, of);
			case SUBMODULE -> activity.getString(R.string.git_submodule, of);
			case UNRELATED -> activity.getString(R.string.git_unrelated);
			case MERGE_OPEN -> activity.getString(R.string.git_merge_open);
			case IN_PLACE_OF_FOLDER -> activity.getString(
					R.string.git_in_place_of_folder, of);
			default -> of;
		};
	}

	// The sheet goes, and message, unless it is null, says why.
	private static void end(Merging merge, String message) {
		if (merging == merge) {
			merging = null;
		}
		MergeSheet on = shownBy();
		if (on == null) {
			return;
		}
		if (on.dialog != null) {
			on.dialog.dismiss();
			on.dialog = null;
		}
		on.git.deciding.look(null);
		if (message != null) {
			Message.letGo();
			Message.make(on.git.activity, message, Snackbar.LENGTH_LONG)
					.show();
		}
		on.git.host.relist();
	}

	/** Show the merge that is open, where the sheet is. */
	void show() {
		if (ended != null) {
			Bundle kept = ended;
			ended = null;
			start(kept.getString(PATH));
			merging.name = kept.getString(NAME);
			merging.mail = kept.getString(MAIL);
			return;
		}
		Merging merge = merging;
		if (merge == null || merge.look == null || merge.closed) {
			return;
		}
		if (dialog == null) {
			dialog = CommitSheet.sheet(git.activity, R.layout.sheet_git_merge,
					R.string.git_merge);
			dialog.setOnCancelListener(d -> {
				dialog = null;
				close(merge);
			});
			bind(merge);
			dialog.show();
		}
		update(merge);
	}

	private void bind(Merging merge) {
		File folder = new File(git.library, merge.path);
		CommitSheet.type(dialog.findViewById(R.id.git_message), merge.message,
				text -> {
					merge.message = text;
					// The newest text is written, however many came.
					if (merge.keeping.compareAndSet(false, true)) {
						git.projects.onLibrary(files -> {
							merge.keeping.set(false);
							Merge.keepMessage(folder, merge.message);
							return null;
						}, problem -> null, done -> {
						});
					}
					update(merge);
				});
		CommitSheet.type(dialog.findViewById(R.id.git_name), merge.name,
				text -> {
					merge.name = text;
					update(merge);
				});
		CommitSheet.type(dialog.findViewById(R.id.git_mail), merge.mail,
				text -> {
					merge.mail = text;
					update(merge);
				});
		dialog.findViewById(R.id.git_more).setOnClickListener(v -> {
			merge.shown += MORE;
			update(merge);
		});
		dialog.findViewById(R.id.git_merged_files).setOnClickListener(v -> {
			merge.names = !merge.names;
			update(merge);
		});
		dialog.findViewById(R.id.git_abort).setOnClickListener(v -> asks =
				new MaterialAlertDialogBuilder(git.activity)
						.setTitle(R.string.git_abort_ask)
						.setMessage(R.string.git_abort_what)
						.setNegativeButton(android.R.string.cancel, null)
						.setPositiveButton(R.string.git_abort_merge,
								(d, which) -> abort(merge))
						.show());
		dialog.findViewById(R.id.git_next).setOnClickListener(v ->
				edit(merge, merge.look.next()));
		dialog.findViewById(R.id.git_commit).setOnClickListener(
				v -> commit(merge, false));
		dialog.findViewById(R.id.git_commit_push).setOnClickListener(
				v -> commit(merge, true));
	}

	// Its conflicts are decided in its text.
	private void edit(Merging merge, Merge.Conflict conflict) {
		dialog.cancel();
		git.deciding.edit(merge.path, conflict.path());
	}

	private void abort(Merging merge) {
		if (merge.busy) {
			return;
		}
		run(merge, null, folder -> {
			Merge.abort(folder);
			return "";
		}, aborted -> {
			end(merge, git.activity.getString(R.string.git_merge_aborted));
			lookAgain(merge);
		});
	}

	private void choose(Merging merge, Merge.Conflict conflict,
			boolean there) {
		if (merge.busy) {
			return;
		}
		Work choose = folder -> {
			Merge.choose(folder, conflict, there);
			return Merge.look(folder);
		};
		if (!conflict.own()) {
			run(merge, null, choose, look -> lookAgain(null));
			return;
		}
		// Somebody's work, which nothing else has.
		MaterialAlertDialogBuilder ask =
				new MaterialAlertDialogBuilder(git.activity)
						.setTitle(R.string.git_overwrite_ask)
						.setMessage(git.activity.getString(
								R.string.git_overwrite_what, conflict.path()))
						.setNegativeButton(android.R.string.cancel, null)
						.setPositiveButton((there
								? conflict.there()
								: conflict.phone()) != null
								? R.string.git_overwrite
								: R.string.git_delete_it, (d, which) -> run(
								merge, null, choose, look -> lookAgain(null)));
		if (conflict.keepable()) {
			ask.setNeutralButton(R.string.git_leave_it, (d, which) -> run(
					merge, null, folder -> {
						Merge.keep(folder, conflict);
						return Merge.look(folder);
					}, look -> {
					}));
		}
		asks = ask.show();
	}

	private void commit(Merging merge, boolean push) {
		if (merge.busy) {
			return;
		}
		String message = merge.message;
		Merge.Look seen = merge.look;
		Changes.Author author = merge.asksWho
				? new Changes.Author(merge.name.trim(), merge.mail.trim())
				: null;
		merge.busy = true;
		update(merge);
		git.unsaved(merge.path, unsaved -> run(merge, null,
				folder -> {
					if (author != null) {
						Changes.keep(author);
					}
					return Merge.commit(folder, seen, message, unsaved);
				},
				commits -> {
					end(merge, null);
					lookAgain(merge);
					MergeSheet on = shownBy();
					if (on != null) {
						on.git.pull.merged(merge.path, (Integer) commits,
								push);
					}
				}));
	}

	/** What the side of the files here is called in the merge of look. */
	static String mine(Context context, @Nullable Merge.Look look) {
		return look != null && look.into() != null
				? look.into()
				: context.getString(R.string.git_this_phone);
	}

	// What follows from what is decided.
	private void update(Merging merge) {
		Merge.Look look = merge.look;
		if (dialog == null || look == null) {
			return;
		}
		String there = look.branch() != null
				? look.branch()
				: git.lines.forge(merge.path);
		tip(R.id.git_tip_phone, mine(git.activity, look), look.phone());
		tip(R.id.git_tip_there, there, look.there());
		if (look.branch() != null) {
			// Neither side is the host's.
			for (int id : new int[]{R.id.git_tip_phone, R.id.git_tip_there}) {
				((TextView) dialog.findViewById(id))
						.setCompoundDrawablesRelativeWithIntrinsicBounds(
								R.drawable.ic_git_branch, 0, 0, 0);
			}
		}
		ViewGroup list = dialog.findViewById(R.id.git_conflicts);
		int shown = Math.min(merge.shown, look.conflicts().size());
		// Rows stay, or TalkBack would lose its place.
		while (list.getChildCount() > shown) {
			list.removeViewAt(shown);
		}
		for (int i = 0; i < shown; ++i) {
			if (i == list.getChildCount()) {
				LayoutInflater.from(git.activity).inflate(
						R.layout.row_git_conflict, list);
			}
			bind(merge, look.conflicts().get(i), there, list.getChildAt(i));
		}
		more(R.id.git_more, R.plurals.git_more_files,
				look.conflicts().size() - shown);
		List<String> merged = look.merged();
		more(R.id.git_merged_files, R.plurals.git_merged_files,
				merged.size());
		TextView names = dialog.findViewById(R.id.git_merged_names);
		names.setVisibility(merge.names ? View.VISIBLE : View.GONE);
		names.setText(String.join("\n", merged.subList(0,
				Math.min(MORE, merged.size()))) +
				(merged.size() > MORE ? "\n…" : ""));
		boolean decided = look.decided();
		boolean next = look.next() != null;
		dialog.findViewById(R.id.git_next).setVisibility(next
				? View.VISIBLE
				: View.GONE);
		dialog.findViewById(R.id.git_commit).setVisibility(next
				? View.GONE
				: View.VISIBLE);
		dialog.findViewById(R.id.git_commit_push).setVisibility(next
				? View.GONE
				: View.VISIBLE);
		dialog.findViewById(R.id.git_message_box).setVisibility(decided
				? View.VISIBLE
				: View.GONE);
		dialog.findViewById(R.id.git_who).setVisibility(
				decided && merge.asksWho ? View.VISIBLE : View.GONE);
		TextView problem = dialog.findViewById(R.id.git_merge_problem);
		problem.setText(merge.problem);
		problem.setVisibility(merge.problem != null
				? View.VISIBLE
				: View.GONE);
		boolean ready = decided && !merge.busy && !merge.message.isBlank() &&
				!merge.name.isBlank() && !merge.mail.isBlank();
		dialog.findViewById(R.id.git_commit).setEnabled(ready);
		dialog.findViewById(R.id.git_commit_push).setEnabled(ready);
		dialog.findViewById(R.id.git_abort).setEnabled(!merge.busy);
	}

	private void more(int id, int text, int count) {
		TextView button = dialog.findViewById(id);
		button.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
		button.setText(git.activity.getResources().getQuantityString(text,
				count, count));
	}

	private void tip(int id, String who, Merge.Tip tip) {
		((TextView) dialog.findViewById(id)).setText(who + "\n" +
				tip.title() + " · " + time(tip.time()));
	}

	private String time(long time) {
		String said = ChangeTimes.describe(git.activity, time,
				System.currentTimeMillis());
		return said != null ? said : "";
	}

	private void bind(Merging merge, Merge.Conflict conflict, String host,
			View row) {
		((TextView) row.findViewById(R.id.git_file)).setText(conflict.path());
		boolean open = conflict.choice() == Merge.Choice.OPEN;
		// Git merged it, and somebody changed it since: nothing to choose.
		boolean sides = conflict.phone() != null || conflict.there() != null;
		// Neither side deleted it, or that would be the choice.
		boolean gone = conflict.choice() == Merge.Choice.BY_HAND &&
				conflict.is() == null;
		TextView state = row.findViewById(R.id.git_state);
		// Decided in the editor, also once more; else a file is taken whole.
		boolean edits = conflict.text() &&
				(conflict.marks() > 0 || !open);
		state.setText(conflict.inEditor()
				? git.activity.getResources().getQuantityString(
						R.plurals.git_conflicts, conflict.marks(),
						conflict.marks())
				: git.activity.getString(switch (conflict.choice()) {
					case OPEN -> R.string.git_decide;
					case BY_HAND -> gone
							? R.string.git_deleted
							: sides
							? R.string.git_merged
							: R.string.git_changed;
					default -> R.string.git_decided;
				}));
		View file = row.findViewById(R.id.git_file_row);
		file.setOnClickListener(edits ? v -> edit(merge, conflict) : null);
		file.setClickable(edits);
		file.setFocusable(edits);
		state.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
				edits ? R.drawable.ic_chevron_right : 0, 0);
		state.setTextColor(git.activity.getColor(open || gone
				? R.color.se_warning
				: R.color.se_shared));
		((View) row.findViewById(R.id.git_phone_card).getParent())
				.setVisibility(sides && !edits ? View.VISIBLE : View.GONE);
		if (!sides) {
			return;
		}
		boolean there = conflict.phone() == null;
		// The file that is still there stands first.
		bind(merge, conflict, there, host, row.findViewById(R.id.git_phone),
				row.findViewById(R.id.git_phone_card));
		bind(merge, conflict, !there, host, row.findViewById(R.id.git_there),
				row.findViewById(R.id.git_there_card));
	}

	private void bind(Merging merge, Merge.Conflict conflict, boolean there,
			String host, CompoundButton button, MaterialCardView card) {
		Merge.Side side = there ? conflict.there() : conflict.phone();
		String what;
		if (conflict.phone() != null && conflict.there() != null) {
			what = (there ? host : mine(git.activity, merge.look)) + "\n" +
					Formatter.formatShortFileSize(git.activity, side.size()) +
					", " + time(side.time());
		} else {
			what = git.activity.getString(side != null
					? R.string.git_keep_it
					: R.string.git_delete_it) + "\n" + (there ||
					merge.look.into() != null
					? git.activity.getString(side != null
							? R.string.git_changed_at
							: R.string.git_deleted_at,
							there ? host : merge.look.into())
					: git.activity.getString(side != null
							? R.string.git_changed_phone
							: R.string.git_deleted_phone));
		}
		boolean chosen = conflict.choice() == (there
				? Merge.Choice.THERE
				: Merge.Choice.PHONE);
		button.setText(what);
		button.setContentDescription(conflict.path() + ", " +
				what.replace("\n", ", "));
		button.setChecked(chosen);
		button.setEnabled(!merge.busy);
		button.setOnClickListener(v -> {
			// Shown once it is so.
			button.setChecked(chosen);
			choose(merge, conflict, there);
		});
		card.setOnClickListener(v -> button.performClick());
		card.setStrokeColor(MaterialColors.getColor(card, chosen
				? androidx.appcompat.R.attr.colorPrimary
				: com.google.android.material.R.attr.colorOutline));
	}
}
