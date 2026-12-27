package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.util.Consumer;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.Deciding;
import de.markusfisch.android.shadereditor.activity.managers.FileMerge;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Git's merge around the file in the editor, as last looked at. Its
 * conflicts are decided in the text, see {@link Deciding}.
 */
@RequiresApi(26)
final class OpenMerge implements FileMerge {
	// A merge that is open; url is null where it came from nowhere.
	private record Found(String repository, @Nullable String url,
			Merge.Look look) {
	}

	private record Files(File folder, String path,
			@Nullable ObjectId base, @Nullable ObjectId phone,
			@Nullable ObjectId there) implements Texts {
		@NonNull
		@Override
		public ConflictWords read() throws IOException {
			try {
				return Merge.words(folder, base, phone, there);
			} catch (Repo.Failure e) {
				throw new IOException(e);
			}
		}
	}

	private final DrawerGit git;
	private final Deciding deciding;
	// The merge open around the file, or null.
	@Nullable
	private String repository;
	@Nullable
	private Merge.Look look;

	OpenMerge(DrawerGit git) {
		this.git = git;
		deciding = git.deciding;
	}

	/** As {@link DrawerGit#setShown}. */
	void setShown(@Nullable ProjectPath path, boolean drawn) {
		if (deciding.setShown(path, drawn)) {
			look(null);
			show();
		}
	}

	private void show() {
		deciding.show(listed() != null ? this : null);
	}

	/** Look for the merge around the file again; then runs in one. */
	void look(@Nullable Runnable then) {
		ProjectPath of = deciding.path();
		if (of == null) {
			return;
		}
		File library = git.library;
		git.projects.<Found>onLibrary(files -> find(library, of),
				problem -> null, found -> {
			if (DrawerGit.screen != git || !of.equals(deciding.path())) {
				return;
			}
			if (found != null && found.url() != null &&
					git.lines.address(found.repository()) == null) {
				RepoLines.put(found.repository(), found.url());
			}
			looked(found != null ? found.repository() : null,
					found != null ? found.look() : null);
			if (then != null && look != null) {
				then.run();
			}
		});
	}

	@Nullable
	private static Found find(File library, ProjectPath path) {
		String repository = Repo.of(library, path.getFolder());
		if (repository == null) {
			return null;
		}
		File folder = new File(library, repository);
		File state = new File(folder, Constants.DOT_GIT);
		// What a process left half written is made whole by the sheet.
		if (!new File(state, Constants.MERGE_HEAD).exists() ||
				new File(state, "index.lock").exists()) {
			return null;
		}
		try {
			return new Found(repository, Repo.remote(folder),
					Merge.look(folder));
		} catch (Repo.Failure e) {
			// The sheet says why.
			return null;
		}
	}

	/** The merge open in repository is as look now, or over with null. */
	void looked(@Nullable String repository, @Nullable Merge.Look look) {
		ProjectPath path = deciding.path();
		if (look != null && (path == null ||
				!path.toString().startsWith(repository + "/"))) {
			// Not the one around the file.
			return;
		}
		this.repository = repository;
		this.look = look;
		show();
	}

	// The file as the merge lists it, where its text has conflicts or had.
	@Nullable
	private Merge.Conflict listed() {
		ProjectPath path = deciding.path();
		if (path == null || look == null) {
			return null;
		}
		for (Merge.Conflict conflict : look.conflicts()) {
			if (conflict.text() && Normalizer.normalize(repository + "/" +
					conflict.path(), Normalizer.Form.NFC)
					.equals(path.toString())) {
				return conflict;
			}
		}
		return null;
	}

	@NonNull
	@Override
	public Side yours() {
		return side(MergeSheet.mine(git.activity, look), look.phone(),
				listed().phone(), R.drawable.ic_git_phone);
	}

	@NonNull
	@Override
	public Side theirs() {
		return side(look.branch() != null
						? look.branch()
						: git.lines.forge(repository), look.there(),
				listed().there(), R.drawable.ic_git_cloud);
	}

	// Of two branches neither is this phone or the host.
	private Side side(String name, Merge.Tip tip, @Nullable Merge.Side file,
			int icon) {
		return new Side(name, look.branch() != null
				? R.drawable.ic_git_branch
				: icon, tip.title(), file != null && file.cut());
	}

	@NonNull
	@Override
	public Texts texts() {
		Merge.Conflict file = listed();
		return new Files(folder(), file.path(), file.base(),
				file.phone() != null ? file.phone().id() : null,
				file.there() != null ? file.there().id() : null);
	}

	private File folder() {
		return new File(git.library, repository);
	}

	// One begun by Git on a PC may name a branch: then nothing tells its
	// marks from others.
	@NonNull
	@Override
	public String name() {
		return look.there().id();
	}

	@Override
	public boolean isSettled() {
		return listed().settled();
	}

	@NonNull
	@Override
	public String onwards() {
		Merge.Conflict here = listed();
		for (Merge.Conflict conflict : look.conflicts()) {
			if (conflict != here && conflict.inEditor()) {
				return git.activity.getString(R.string.merge_next_file);
			}
		}
		return git.activity.getString(R.string.git_to_commit);
	}

	@Override
	public void goOn() {
		look(() -> {
			Merge.Conflict next = look.next();
			if (next != null) {
				edit(repository, next.path());
			} else {
				git.merge.start(repository);
			}
		});
	}

	@Override
	public void showFiles() {
		look(() -> git.merge.start(repository));
	}

	/** Show the first conflict of the file at path of repository. */
	void edit(String repository, String path) {
		deciding.edit(ProjectPath.parse(repository + "/" + path).value());
	}

	// Git takes the file as it is saved.
	@Override
	public void settle() {
		look(() -> {
			Merge.Conflict file = listed();
			if (file != null) {
				change(folder -> {
					Merge.keep(folder, file);
					return null;
				});
			}
		});
	}

	@Override
	public void bringBack() {
		String file = listed().path();
		change(folder -> Merge.reopen(folder, file));
	}

	private interface Work {
		String run(File folder) throws Repo.Failure;
	}

	// Change what Git has of the file shown; a text it gives is the file's.
	private void change(Work work) {
		ProjectPath of = deciding.path();
		File folder = folder();
		git.projects.<Object>onLibrary(files -> {
			try {
				return work.run(folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			if (DrawerGit.screen != git || !deciding.shows(of)) {
				return;
			} else if (result instanceof Repo.Failure failure) {
				Message.show(git.activity,
						MergeSheet.reason(git.activity, failure));
				return;
			} else if (result instanceof String laid) {
				deciding.put(laid);
			}
			// The same text is built otherwise now.
			git.lookAgain(git.host::buildAgain);
			look(result != null ? deciding::showFirst : null);
		});
	}
}
