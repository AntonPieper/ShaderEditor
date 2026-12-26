package de.markusfisch.android.shadereditor.git;

import android.annotation.SuppressLint;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/** The sheet Branches, and what changing and making one says. */
@RequiresApi(26)
final class BranchSheet {
	// What is shown of one repository.
	private static final class Shown {
		final String path;
		// Null until they are read.
		Branches.All all;
		// The files changed, which a new branch takes along.
		int changes;

		Shown(String path) {
			this.path = path;
		}
	}

	// It belongs to the process: a turn keeps what is open.
	private static Shown shown;
	// The name being typed for a new branch, or null.
	private static String naming;
	// A change under way; one at a time.
	private static boolean changing;
	// The message a change was refused with, or null.
	private static Refused refused;

	private record Refused(String path, String name, String message,
			boolean commit) {
	}

	private final DrawerGit git;
	BottomSheetDialog sheet;
	AlertDialog dialog;

	BranchSheet(DrawerGit git) {
		this.git = git;
	}

	private static BranchSheet shownBy() {
		return DrawerGit.screen != null ? DrawerGit.screen.branches : null;
	}

	/** Show the branches of the repository at path. */
	void open(String path) {
		shown = new Shown(path);
		naming = null;
		read();
	}

	/** Look again, where a fetch or a change ran. */
	void refresh() {
		if (shown != null) {
			read();
		}
	}

	private void read() {
		Shown of = shown;
		File folder = new File(git.library, of.path);
		git.projects.<Object>onLibrary(files -> {
			try {
				Branches.finish(folder);
				Branches.All all = Branches.list(folder);
				int changes = 0;
				try {
					changes = Changes.look(folder, Set.of()).files().size();
				} catch (Repo.Failure e) {
					// Of a merge, which the change itself says.
				}
				return new Object[]{all, changes};
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			BranchSheet on = shownBy();
			if (shown != of) {
				return;
			}
			if (result instanceof Repo.Failure failure) {
				shown = null;
				if (on != null) {
					on.tell(on.git.activity.getString(
							R.string.git_not_changed,
							MergeSheet.reason(on.git.activity, failure)));
				}
				return;
			}
			Object[] read = (Object[]) result;
			of.all = (Branches.All) read[0];
			of.changes = (int) read[1];
			if (on != null) {
				on.show();
			}
		});
	}

	/** The screen goes; what is open stays. */
	void destroy() {
		if (git.activity.isFinishing()) {
			shown = null;
			naming = null;
			refused = null;
		}
		dismissDialog();
		if (sheet != null) {
			sheet.dismiss();
			sheet = null;
		}
	}

	private void dismissDialog() {
		if (dialog != null) {
			dialog.dismiss();
			dialog = null;
		}
	}

	private void close() {
		shown = null;
		naming = null;
		if (sheet != null) {
			sheet.dismiss();
			sheet = null;
		}
		dismissDialog();
	}

	void show() {
		dismissDialog();
		Shown of = shown;
		if (of != null && of.all != null) {
			if (sheet == null) {
				sheet = CommitSheet.sheet(git.activity,
						R.layout.sheet_git_branches, R.string.git_branches);
				sheet.setOnCancelListener(d -> {
					sheet = null;
					shown = null;
					naming = null;
				});
				sheet.show();
			}
			list(of);
		}
		if (naming != null && of != null && of.all != null) {
			showNaming(of);
		}
		if (refused != null) {
			showRefused(refused);
		}
	}

	@SuppressLint("InflateParams")
	private void list(Shown of) {
		String address = git.lines.address(of.path);
		TextView to = sheet.findViewById(R.id.git_branches_of);
		to.setText(address != null
				? address
				: of.path.substring(of.path.lastIndexOf('/') + 1));
		MaterialButton make = sheet.findViewById(R.id.git_branch_new);
		make.setIconResource(R.drawable.ic_add);
		make.setOnClickListener(v -> {
			naming = "";
			showNaming(of);
		});
		ViewGroup local = sheet.findViewById(R.id.git_branch_local);
		local.removeAllViews();
		for (Branches.Branch branch : of.all.local()) {
			boolean open = branch.name().equals(of.all.open());
			local.addView(row(local, branch, open
							? R.drawable.ic_check
							: R.drawable.ic_git_branch,
					open ? null : () -> change(of.path, branch.name())));
		}
		ViewGroup remote = sheet.findViewById(R.id.git_branch_remote);
		remote.removeAllViews();
		for (Branches.Branch branch : of.all.remote()) {
			remote.addView(row(remote, branch, R.drawable.ic_git_branch,
					() -> change(of.path, branch.name())));
		}
		View host = sheet.findViewById(R.id.git_branch_host);
		host.setVisibility(address != null ? View.VISIBLE : View.GONE);
		((TextView) sheet.findViewById(R.id.git_branch_host_name)).setText(
				git.activity.getString(R.string.git_only_on,
						git.lines.forge(of.path)));
		sheet.findViewById(R.id.git_branch_fetch).setOnClickListener(
				v -> git.pull.fetch(of.path));
	}

	private View row(ViewGroup parent, Branches.Branch branch,
			@DrawableRes int icon, @Nullable Runnable tapped) {
		View row = LayoutInflater.from(git.activity).inflate(
				R.layout.row_git_commit, parent, false);
		row.findViewById(R.id.git_chevron).setVisibility(View.GONE);
		ImageView sign = new ImageView(git.activity);
		sign.setImageResource(icon);
		sign.setImageTintList(android.content.res.ColorStateList.valueOf(
				git.activity.getColor(R.color.se_on_surface_dim)));
		sign.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		int size = Math.round(24 * git.activity.getResources()
				.getDisplayMetrics().density);
		ViewGroup.MarginLayoutParams params =
				new ViewGroup.MarginLayoutParams(size, size);
		params.setMarginEnd(Math.round(size * 2 / 3f));
		((ViewGroup) row).addView(sign, 0, new android.widget.LinearLayout
				.LayoutParams(params));
		((TextView) row.findViewById(R.id.git_row_title)).setText(
				branch.name());
		List<String> about = new ArrayList<>();
		if (branch.time() > 0) {
			about.add(branch.author());
			about.add(CommitsPage.time(git.activity, branch.time()));
		}
		if (branch.waiting() > 0) {
			about.add(git.activity.getResources().getQuantityString(
					R.plurals.git_waiting, branch.waiting(),
					branch.waiting()));
		}
		TextView below = row.findViewById(R.id.git_row_below);
		below.setText(String.join(" · ", about));
		below.setVisibility(about.isEmpty() ? View.GONE : View.VISIBLE);
		// The tick says it is the open one; TalkBack says it too.
		row.setSelected(icon == R.drawable.ic_check);
		row.setEnabled(tapped != null);
		row.setOnClickListener(tapped != null ? v -> tapped.run() : null);
		row.setClickable(tapped != null);
		return row;
	}

	private void showNaming(Shown of) {
		if (dialog != null) {
			return;
		}
		View view = LayoutInflater.from(git.activity).inflate(
				R.layout.dialog_git_branch, null);
		EditText field = view.findViewById(R.id.git_branch_name);
		TextInputLayout layout = view.findViewById(
				R.id.git_branch_name_layout);
		field.setText(naming);
		field.setSelection(field.length());
		dialog = new MaterialAlertDialogBuilder(git.activity)
				.setTitle(R.string.git_branch_new)
				.setView(view)
				.setPositiveButton(R.string.git_create, (d, which) -> {
					String name = Branches.nameOf(naming);
					naming = null;
					dialog = null;
					create(of.path, name);
				})
				.setNegativeButton(android.R.string.cancel, (d, which) -> {
					naming = null;
					dialog = null;
				})
				.setOnCancelListener(d -> {
					naming = null;
					dialog = null;
				})
				.show();
		Button make = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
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
				naming = s.toString();
				check(of, layout, make);
			}
		});
		check(of, layout, make);
		field.requestFocus();
	}

	// What the name typed gives, or why it cannot be.
	private void check(Shown of, TextInputLayout layout, Button make) {
		String name = Branches.nameOf(naming);
		String in = Branches.refused(name, of.all);
		make.setEnabled(in == null);
		if (in != null && !name.isEmpty()) {
			layout.setError(in.isEmpty()
					? git.activity.getString(R.string.git_branch_bad_name)
					: git.activity.getString(R.string.git_branch_taken, in));
			return;
		}
		layout.setError(null);
		StringBuilder helper = new StringBuilder();
		if (!name.isEmpty()) {
			if (!name.equals(naming)) {
				helper.append(git.activity.getString(
						R.string.git_branch_will_be, name)).append(' ');
			}
			helper.append(git.activity.getString(R.string.git_branch_starts,
					of.all.open() != null
							? of.all.open()
							: of.all.commit().abbreviate(7).name()));
			if (of.changes > 0) {
				helper.append(' ').append(git.activity.getResources()
						.getQuantityString(R.plurals.git_branch_takes,
								of.changes, of.changes));
			}
		}
		layout.setHelperText(helper.length() > 0 ? helper : null);
	}

	private void create(String path, String name) {
		if (busy(path)) {
			return;
		}
		changing = true;
		File folder = new File(git.library, path);
		git.projects.<Object>onLibrary(files -> {
			try {
				return Branches.create(folder, name);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			changing = false;
			BranchSheet on = shownBy();
			if (on == null) {
				return;
			}
			if (result instanceof Repo.Failure failure) {
				on.failed(path, failure);
				return;
			}
			Branches.Changed made = (Branches.Changed) result;
			if (made.done()) {
				on.moved(path, List.of());
			} else {
				on.changed(path, name, made);
			}
		});
	}

	private boolean busy(String path) {
		if (changing || git.pull.runs(path)) {
			tell(git.activity.getString(R.string.git_not_changed,
					git.activity.getString(R.string.git_something_runs)));
			return true;
		}
		return false;
	}

	/** git switch name, in the repository at path. */
	void change(String path, String name) {
		if (busy(path)) {
			return;
		}
		changing = true;
		// What is typed is saved first, as whenever a file is left.
		git.withLibrary(project -> {
			if (project == null) {
				changing = false;
				return;
			}
			git.holds.hold(project);
			String inside = path + "/";
			List<ProjectPath> typed = project.unsaved().stream()
					.filter(file -> file.toString().startsWith(inside))
					.collect(Collectors.toList());
			save(project, typed.iterator(), () -> {
				git.holds.release(project);
				changeSaved(path, name);
			});
		});
	}

	private void save(OpenProject project, Iterator<ProjectPath> files,
			Runnable then) {
		if (!files.hasNext()) {
			then.run();
			return;
		}
		project.save(files.next(), outcome -> save(project, files, then));
	}

	private void changeSaved(String path, String name) {
		File folder = new File(git.library, path);
		git.unsaved(path, unsaved ->
				git.projects.<Object>onLibrary(files -> {
					try {
						return Branches.change(folder, name, unsaved);
					} catch (Repo.Failure e) {
						return e;
					}
				}, CommitSheet::failure, result -> {
					changing = false;
					BranchSheet on = shownBy();
					if (on != null) {
						on.changed(path, name, result);
					}
				}));
	}

	private void changed(String path, String name, Object result) {
		if (result instanceof Repo.Failure failure) {
			failed(path, failure);
			return;
		}
		Branches.Changed change = (Branches.Changed) result;
		if (change.done()) {
			moved(path, change.written());
			return;
		}
		if (change.wouldLose()) {
			refused = new Refused(path, name, git.activity.getString(
					R.string.git_branch_would_lose), false);
		} else if (!change.unsaved().isEmpty()) {
			refused = new Refused(path, name, git.activity.getString(
					R.string.git_branch_unsaved, change.unsaved().get(0)),
					false);
		} else {
			List<String> way = change.inTheWay();
			String files = way.size() == 1
					? way.get(0)
					: git.activity.getResources().getQuantityString(
							R.plurals.git_held_more, way.size() - 1,
							way.get(0), way.size() - 1);
			refused = new Refused(path, name, git.activity.getString(
					change.commit()
							? R.string.git_branch_in_way
							: R.string.git_branch_move, files),
					change.commit());
		}
		showRefused(refused);
	}

	// The change happened: the files are read again, and the line.
	private void moved(String path, List<String> written) {
		close();
		Set<ProjectPath> anew = written.stream()
				.map(file -> ProjectPath.parse(path + "/" + file).value())
				.filter(file -> file != null)
				.collect(Collectors.toSet());
		RepoLines.forgetCount(path);
		git.lookAgain(anew, null);
		git.host.relist();
	}

	private void showRefused(Refused why) {
		dismissDialog();
		MaterialAlertDialogBuilder builder =
				new MaterialAlertDialogBuilder(git.activity)
						.setTitle(git.activity.getString(
								R.string.git_no_change_to, why.name()))
						.setMessage(why.message())
						.setNegativeButton(android.R.string.cancel,
								(d, which) -> {
									refused = null;
									dialog = null;
								})
						.setOnCancelListener(d -> {
							refused = null;
							dialog = null;
						});
		if (why.commit()) {
			builder.setPositiveButton(R.string.git_commit_more,
					(d, which) -> {
						refused = null;
						dialog = null;
						close();
						git.commit.start(why.path(), why.name());
					});
		}
		dialog = builder.show();
	}

	private void failed(String path, Repo.Failure failure) {
		if (failure.problem == Repo.Problem.MERGE_OPEN) {
			Message.letGo();
			Message.make(git.activity, git.activity.getString(
							R.string.git_no_change_merge),
							Snackbar.LENGTH_LONG)
					.setAction(R.string.git_merge_more,
							v -> git.merge.start(path)).show();
			close();
			return;
		}
		tell(git.activity.getString(R.string.git_not_changed,
				MergeSheet.reason(git.activity, failure)));
	}

	private void tell(String message) {
		Message.letGo();
		Message.make(git.activity, message, Snackbar.LENGTH_LONG).show();
	}
}
