package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import java.io.File;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** Git in this build, from Android 8 on, which JGit needs. */
public final class GitFeature {
	private GitFeature() {
	}

	@Nullable
	public static GitDrawer of(@NonNull Activity activity,
			@NonNull ProjectHolds holds, @NonNull GitDrawer.Host host) {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
				? DrawerGit.attach(activity, holds, host)
				: null;
	}

	/** The entry of the settings for what is kept to sign in. */
	public static void addSettings(@NonNull PreferenceScreen screen) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return;
		}
		Preference entry = new Preference(screen.getContext());
		entry.setTitle(R.string.git_sign_ins);
		entry.setIconSpaceReserved(false);
		entry.setIntent(new Intent(screen.getContext(),
				SignInsActivity.class));
		screen.addPreference(entry);
	}

	/**
	 * Why the file at path of the library is gone, where the branch left
	 * last has it and the one checked out has not; else null.
	 */
	@Nullable
	public static GitDrawer.Away away(@NonNull Activity activity,
			@NonNull ProjectPath path) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return null;
		}
		File root = UserFilesProvider.getUserFilesDir(activity);
		String repository = Repo.of(root, path.getFolder());
		if (repository == null) {
			return null;
		}
		File folder = new File(root, repository);
		String full = path.toString();
		String[] left = Branches.left(folder,
				full.substring(repository.length() + 1));
		if (left == null || !Repo.branch(folder).equals(left[1])) {
			return null;
		}
		return new GitDrawer.Away(activity.getString(R.string.git_not_on,
				full.substring(full.lastIndexOf('/') + 1), left[1]),
				activity.getString(R.string.git_change_to, left[0]), () -> {
			if (DrawerGit.screen != null) {
				DrawerGit.screen.branches.change(repository, left[0]);
			}
		});
	}

	/** As {@code ProjectStore.undecided}, of path below root. */
	@Nullable
	public static String undecided(@NonNull File root,
			@NonNull ProjectPath path) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return null;
		}
		String repository = Repo.of(root, path.getFolder());
		return repository != null
				? Merge.undecided(new File(root, repository),
						path.toString().substring(repository.length() + 1))
				: null;
	}

	/** As {@code ProjectStore.isMerging}, of path below root. */
	public static boolean isMerging(@NonNull File root,
			@NonNull ProjectPath path) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return false;
		}
		String repository = Repo.of(root, path.getFolder());
		return repository != null && Merge.lists(new File(root, repository),
				path.toString().substring(repository.length() + 1));
	}
}
