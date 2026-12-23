package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Sharing;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Shares a file of a folder with what it reads: one file as text, more
 * as an archive. Of one screen: what is ready once it is not started any
 * more is let go. Call it on the main thread.
 */
final class LibraryShare {
	// Below cacheDir, as res/xml/share_paths.xml says.
	private static final String FOLDER = "share";
	// An intent takes about 1 MB, and the text is in it twice.
	private static final int LONGEST_TEXT = 100000;

	// problem says why there is no archive.
	private record Written(@Nullable File zip, @Nullable String problem) {
	}

	private final AppCompatActivity activity;
	private final Projects projects;
	private final NavigationManager navigation;
	// Until it is asked about, sent or failed: a second tap does nothing.
	private boolean sharing;

	LibraryShare(@NonNull AppCompatActivity activity,
			@NonNull Projects projects,
			@NonNull NavigationManager navigation) {
		this.activity = activity;
		this.projects = projects;
		this.navigation = navigation;
	}

	/** Share file of the folder key, unless something is being shared. */
	void share(@NonNull ProjectFile file, @Nullable String key) {
		if (sharing) {
			return;
		}
		sharing = true;
		OpenProject project = file.getProject();
		boolean library = projects.isLibrary(key);
		float quality = file.getQuality();
		ProjectPath running = project.running();
		project.share(UniformTable.builtins(), file.getPath(),
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> shared(shared, problem, library ||
						file.isSingle() ? null : project.name(), library,
						// What another folder runs at is known of what runs.
						shared != null && shared.entry().equals(running)
								? quality
								: 1f));
	}

	/** Share whole, a shader somebody else made or an example, as it is. */
	void share(@NonNull Projects.Whole whole) {
		if (sharing) {
			return;
		}
		sharing = true;
		projects.share(whole, UniformTable.builtins(), (shared, problem) ->
				shared(shared, problem, whole.name(), false, 1f));
	}

	// root: the name of the project's folder, or null.
	private void shared(@Nullable Sharing shared, @Nullable String problem,
			@Nullable String root, boolean library, float quality) {
		if (!answers()) {
			return;
		} else if (shared == null) {
			failed(problem);
			return;
		}
		String name = name(shared.entry(), root);
		Runnable send = () -> send(shared, name, root, library, quality);
		if (shared.missing().isEmpty()) {
			send.run();
		} else {
			ask(shared, send);
		}
	}

	// As the drawer calls it: a main.frag by its folder; root is the
	// name of the project's, or null.
	@NonNull
	static String name(@NonNull ProjectPath entry, @Nullable String root) {
		String name = entry.getFileName();
		if (name.equals(ProjectManifest.MAIN.toString())) {
			String folder = entry.getFolder();
			name = !folder.isEmpty()
					? folder.substring(folder.lastIndexOf('/') + 1)
					: root != null ? root : name;
		}
		return Naming.stem(name, "Shader");
	}

	private void ask(@NonNull Sharing shared, @NonNull Runnable send) {
		new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.share_missing)
				.setMessage(activity.getString(R.string.share_missing_message,
						String.join("\n", shared.missing())))
				.setPositiveButton(R.string.share_anyway,
						(d, w) -> send.run())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void send(@NonNull Sharing shared, @NonNull String name,
			@Nullable String root, boolean library, float quality) {
		String text = shared.text();
		if (text != null && NavigationManager.withTabs(text).length() <=
				LONGEST_TEXT) {
			navigation.shareShader(text);
			return;
		}
		sharing = true;
		File folder = new File(activity.getCacheDir(), FOLDER);
		projects.onLibrary(files -> {
			try {
				return new Written(shared.write(folder, name, root,
						library ? files.settings() : null, quality,
						BuildConfig.VERSION_NAME,
						System.currentTimeMillis()), null);
			} catch (IOException e) {
				return new Written(null, e.getMessage());
			}
		}, problem -> new Written(null, problem), written -> {
			if (!answers()) {
				return;
			} else if (written.zip() == null) {
				failed(written.problem());
				return;
			}
			navigation.shareArchive(FileProvider.getUriForFile(activity,
					BuildConfig.APPLICATION_ID + ".share", written.zip()));
		});
	}

	// Nothing waits anymore; whether the screen is there to hear it.
	private boolean answers() {
		sharing = false;
		return activity.getLifecycle().getCurrentState().isAtLeast(
				Lifecycle.State.STARTED);
	}

	private void failed(@Nullable String problem) {
		Message.show(activity, activity.getString(R.string.not_shared,
				problem));
	}
}
