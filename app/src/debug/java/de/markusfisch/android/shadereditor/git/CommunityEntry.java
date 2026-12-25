package de.markusfisch.android.shadereditor.git;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.ViewModelStoreOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.CommunityHold;
import de.markusfisch.android.shadereditor.community.Catalog;

/**
 * From a repository of GitHub to its entry in the Community list: an issue
 * of the list's repository, at GitHub's own pages. The person sends it
 * there; the app only opens the page.
 */
@RequiresApi(26)
final class CommunityEntry {
	private static final String ISSUES =
			"https://github.com/AntonPieper/shadereditor-community/issues";
	// The text of the list's issue template, .github/ISSUE_TEMPLATE/add.md,
	// which its script reads: the address on a line of its own.
	private static final String BODY = "https://github.com/%s\n\n" +
			"- [ ] Changed something? Tap this box. " +
			"It is empty again when the answer below is new.\n";

	private final DrawerGit git;
	private AlertDialog dialog;

	CommunityEntry(DrawerGit git) {
		this.git = git;
	}

	/**
	 * owner/repository where address, as the line under the path shows it,
	 * is a repository of GitHub, else null.
	 */
	@Nullable
	static String gitHubOf(@Nullable String address) {
		if (address == null) {
			return null;
		}
		try {
			Address there = Address.of("https://" + address);
			String path = there.path().substring(1);
			return there.gitHub() && path.split("/").length == 2 ? path : null;
		} catch (Address.Refused e) {
			return null;
		}
	}

	/**
	 * Reads the stored list, which asks nobody, so that a menu opened later
	 * knows what it has.
	 */
	void ready(@Nullable String address) {
		if (gitHubOf(address) != null) {
			catalog().read(() -> {
			});
		}
	}

	boolean isListed(@NonNull String gitHub) {
		return catalog().lists("https://github.com/" + gitHub);
	}

	/**
	 * Opens the page of the repository at path of the library, after saying
	 * so where others would not see what is here.
	 */
	void open(@NonNull String path, @NonNull String gitHub, boolean listed) {
		Uri page = listed
				? Uri.parse(ISSUES).buildUpon().appendQueryParameter("q",
						"is:issue \"" + gitHub + "\"").build()
				: Uri.parse(ISSUES + "/new").buildUpon()
						.appendQueryParameter("title", "Add " + gitHub)
						.appendQueryParameter("body",
								String.format(Locale.ROOT, BODY, gitHub))
						.build();
		File folder = new File(git.library, path);
		git.unsaved(path, unsaved -> DrawerGit.NETWORK.execute(() -> {
			int say = unpushed(folder, !unsaved.isEmpty());
			DrawerGit.MAIN.post(() -> {
				if (DrawerGit.screen != git) {
					return;
				}
				if (say == 0) {
					browse(page);
				} else {
					dialog = new MaterialAlertDialogBuilder(git.activity)
							.setMessage(say)
							.setPositiveButton(android.R.string.ok,
									(d, which) -> browse(page))
							.setNegativeButton(android.R.string.cancel, null)
							.show();
				}
			});
		}));
	}

	void destroy() {
		if (dialog != null) {
			dialog.dismiss();
		}
	}

	// What to say of the repository at folder, or 0 where GitHub has it as
	// it is here, as far as this phone knows.
	private static int unpushed(File folder, boolean unsaved) {
		try (Git repository = Git.open(folder)) {
			if (repository.getRepository().getRefDatabase()
					.getRefsByPrefix(Constants.R_REMOTES).isEmpty()) {
				return R.string.git_community_never_pushed;
			}
			Changes.Look look = Changes.look(folder, Set.of());
			return unsaved || !look.files().isEmpty() || look.waiting() > 0
					? R.string.git_community_not_pushed
					: 0;
		} catch (Repo.Failure e) {
			return e.problem == Repo.Problem.MERGE_OPEN
					? R.string.git_community_not_pushed
					: 0;
		} catch (IOException | RuntimeException e) {
			// The page opens all the same.
			return 0;
		}
	}

	private void browse(Uri page) {
		try {
			git.activity.startActivity(new Intent(Intent.ACTION_VIEW, page)
					.addCategory(Intent.CATEGORY_BROWSABLE));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(git.activity, R.string.about_no_browser,
					Toast.LENGTH_LONG).show();
		}
	}

	private Catalog catalog() {
		return new ViewModelProvider((ViewModelStoreOwner) git.activity)
				.get(CommunityHold.class)
				.catalog(git.activity.getApplicationContext(), git.projects);
	}
}
