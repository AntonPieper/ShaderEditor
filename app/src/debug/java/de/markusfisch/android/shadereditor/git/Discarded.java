package de.markusfisch.android.shadereditor.git;

import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The message that offers to bring back what was discarded, which is kept
 * on the disk as long as that message is not gone.
 */
@RequiresApi(26)
final class Discarded {
	private final DrawerGit git;
	@Nullable
	Snackbar bar;
	// The message the sheet makes room for.
	private final AtomicReference<Snackbar> room = new AtomicReference<>();

	Discarded(DrawerGit git) {
		this.git = git;
	}

	File store() {
		return new File(git.activity.getNoBackupFilesDir(), "git-discarded");
	}

	/** kept was just taken back. */
	void done(Discard.Kept kept) {
		Message.letGo();
		dismiss();
		lookAgain(kept, () -> {
			DrawerGit on = DrawerGit.screen;
			if (on != null) {
				on.commit.refresh();
				on.discarded.offer();
			}
		});
	}

	// The files follow, and Undo in the editor does not lead back to what
	// was in them.
	private void lookAgain(Discard.Kept kept, Runnable then) {
		Set<ProjectPath> paths = new HashSet<>();
		paths.add(ProjectPath.of(kept.repository() + "/" + kept.path()));
		if (kept.from() != null) {
			paths.add(ProjectPath.of(kept.repository() + "/" + kept.from()));
		}
		DrawerGit on = DrawerGit.screen != null ? DrawerGit.screen : git;
		on.lookAgain(paths, then);
	}

	/** Offer what is kept, where nothing offers it yet. */
	void offer() {
		if (bar != null) {
			return;
		}
		File store = store();
		git.projects.<Discard.Kept>onLibrary(files -> {
			Discard.settle(git.library, store);
			Discard.Kept kept = Discard.kept(store);
			// Back already: a process that ended beside the change.
			try {
				if (kept != null && Discard.isBack(git.library, kept, store)) {
					Discard.forget(store);
					return null;
				}
			} catch (Repo.Failure e) {
				return kept;
			}
			return kept;
		}, problem -> null, kept -> {
			DrawerGit on = DrawerGit.screen;
			if (kept != null && on != null && on.discarded.bar == null) {
				on.discarded.tell(kept, on.activity.getString(
						kept.kind() == Changes.Kind.NEW
								? R.string.git_discarded_new
								: R.string.git_discarded, name(kept)));
			}
		});
	}

	private static String name(Discard.Kept kept) {
		return kept.path().substring(kept.path().lastIndexOf('/') + 1);
	}

	// Over the sheet where there is one, or it would hide the message.
	private void tell(Discard.Kept kept, String text) {
		View sheet = git.commit.dialog != null
				? git.commit.dialog.findViewById(R.id.git_commit)
				: null;
		Snackbar told = sheet != null
				? Message.whole(Snackbar.make(sheet, text,
						Snackbar.LENGTH_LONG))
				: Message.make(git.activity, text, Snackbar.LENGTH_LONG);
		// Only as long as it is the message there is: a second tap on one
		// that goes does nothing.
		Snackbar offers = told;
		told.setAction(R.string.undo, v -> {
			if (bar == offers) {
				undo(kept);
			}
		});
		if (sheet != null) {
			makeRoom((View) sheet.getParent(), told);
		}
		File store = store();
		told.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				// One that was replaced says nothing about what is kept.
				if (bar != dismissed) {
					return;
				}
				bar = null;
				// Gone for good: not by a press of its action, and not by
				// the screen that takes it along.
				if (event == DISMISS_EVENT_TIMEOUT ||
						event == DISMISS_EVENT_SWIPE ||
						event == DISMISS_EVENT_CONSECUTIVE) {
					git.projects.onLibrary(files -> {
						// Not what was taken since.
						if (kept.equals(Discard.kept(store))) {
							Discard.forget(store);
						}
						return null;
					}, problem -> null, done -> {
					});
				}
			}
		});
		bar = told;
		Message.hold(told);
	}

	// The sheet ends above its message, which would cover its button.
	private void makeRoom(View sheet, Snackbar told) {
		room.set(told);
		told.getView().addOnLayoutChangeListener((bar, left, top, right,
				bottom, l, t, r, b) -> {
			View parent = (View) bar.getParent();
			int high = parent != null ? parent.getHeight() - top : 0;
			if (room.get() == told && high != sheet.getPaddingBottom()) {
				sheet.post(() -> sheet.setPadding(0, 0, 0, high));
			}
		});
		told.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				// Where another has come, its room stays.
				if (sheet.findViewById(R.id.git_commit) != null &&
						room.get() == told) {
					sheet.setPadding(0, 0, 0, 0);
				}
			}
		});
	}

	private void undo(Discard.Kept kept) {
		bar = null;
		git.unsaved(kept.repository(), unsaved -> {
			File store = store();
			git.projects.<Object>onLibrary(files -> {
				try {
					if (DrawerGit.isAmong(unsaved, kept.path(),
							kept.from())) {
						throw new Repo.Failure(Repo.Problem.CHANGED, null);
					}
					Discard.undo(git.library, kept, store);
					return null;
				} catch (Repo.Failure e) {
					return e;
				}
			}, CommitSheet::failure, result -> {
				DrawerGit on = DrawerGit.screen;
				if (result instanceof Repo.Failure failure) {
					// It stays kept, and offered.
					if (on != null) {
						Message.letGo();
						on.discarded.tell(kept, failure.problem ==
								Repo.Problem.CHANGED
								? on.activity.getString(
										R.string.git_not_undone, name(kept))
								: on.activity.getString(
										R.string.git_undo_failed,
										MergeSheet.reason(on.activity,
												failure)));
					}
					return;
				}
				lookAgain(kept, () -> {
					if (DrawerGit.screen != null) {
						DrawerGit.screen.commit.refresh();
					}
				});
			});
		});
	}

	/** The sheet came or went: the message goes where it can be seen. */
	void move() {
		if (bar != null) {
			dismiss();
			offer();
		}
	}

	// Without forgetting what is kept.
	void dismiss() {
		if (bar != null) {
			Snackbar old = bar;
			bar = null;
			Message.dismiss(old);
		}
	}
}
