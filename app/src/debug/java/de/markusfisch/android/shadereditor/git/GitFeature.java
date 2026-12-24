package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.ProjectPath;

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

	/** Whether Git has path below root in conflict still. */
	public static boolean isUndecided(@NonNull File root,
			@NonNull ProjectPath path) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return false;
		}
		String repository = Repo.of(root, path.getFolder());
		return repository != null && Merge.isUndecided(
				new File(root, repository),
				path.toString().substring(repository.length() + 1));
	}
}
