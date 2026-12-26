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
}
