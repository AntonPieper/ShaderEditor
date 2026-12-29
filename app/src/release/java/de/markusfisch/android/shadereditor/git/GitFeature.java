package de.markusfisch.android.shadereditor.git;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceScreen;

import java.io.File;

import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** The store build has no Git, and no network to use it with. */
public final class GitFeature {
	private GitFeature() {
	}

	@Nullable
	public static GitDrawer of(@NonNull Activity activity,
			@NonNull ProjectHolds holds, @NonNull GitDrawer.Host host) {
		return null;
	}

	public static void addSettings(@NonNull PreferenceScreen screen) {
	}

	@Nullable
	public static GitDrawer.Away away(@NonNull Activity activity,
			@NonNull ProjectPath path) {
		return null;
	}

	@Nullable
	public static String undecided(@NonNull File root,
			@NonNull ProjectPath path) {
		return null;
	}

	public static boolean isMerging(@NonNull File root,
			@NonNull ProjectPath path) {
		return false;
	}
}
