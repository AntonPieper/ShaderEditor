package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.util.Supplier;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.ShareList;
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
	private static final String CHOOSING = "share_choosing";
	private static final String TICKED = "share_ticked";
	// An intent takes about 1 MB, and the text is in it twice.
	private static final int LONGEST_TEXT = 100000;

	// problem says why there is no archive.
	private record Written(@Nullable File zip, @Nullable String problem) {
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Supplier<ProjectFile> open;
	private final NavigationManager navigation;
	// Until it is asked about, sent or failed: a second tap does nothing.
	private boolean sharing;
	// What is chosen from, from the moment it is asked for; its sheet is
	// null until it is read. ticked: what was before a turn.
	@Nullable
	private Asked asked;
	@Nullable
	private ShareSheet sheet;

	private record Asked(@NonNull String key, @Nullable String folder,
			@NonNull List<String> ticked) {
	}

	LibraryShare(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds,
			@NonNull NavigationManager navigation,
			@NonNull Supplier<ProjectFile> open) {
		this.activity = activity;
		this.holds = holds;
		projects = holds.projects();
		this.open = open;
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

	/**
	 * Choose what to share of folder of the folder key, null for all of
	 * it. Where all of it is needed it is shared at once.
	 */
	void choose(@NonNull String key, @Nullable ProjectPath folder) {
		choose(new Asked(key, folder != null ? folder.toString() : null,
				List.of()));
	}

	private void choose(@NonNull Asked asks) {
		if (sharing || sheet != null) {
			return;
		}
		sharing = true;
		asked = asks;
		ProjectPath folder = asks.folder() != null
				? ProjectPath.of(asks.folder()) : null;
		// Held until the sheet is gone: its texts are read when they are
		// sent.
		holds.look(asks.key(), opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				asked = null;
				if (answers()) {
					failed(opened.problem());
				}
				return;
			}
			project.shareList(UniformTable.builtins(), folder, null,
					projects.numbers(project, UniformTable.builtins()),
					(list, problem) -> {
						if (!answers() || list == null ||
								list.others().isEmpty()) {
							asked = null;
							holds.release(project);
							// Says itself whether anything is missing.
							shared(list != null ? list.needed() : null,
									problem, project, asks.key());
							return;
						}
						show(asks, project, list);
					});
		});
	}

	private void shared(@Nullable Sharing needed, @Nullable String problem,
			@NonNull OpenProject project, @NonNull String key) {
		if (needed != null && needed.files().isEmpty()) {
			needed = null;
			problem = "the folder holds no files to send";
		}
		boolean library = projects.isLibrary(key);
		shared(needed, problem, library ? null : project.name(), library,
				needed != null ? quality(project, needed.entry()) : 1f);
	}

	// What another folder runs at is known of what runs in the editor.
	private float quality(@NonNull OpenProject project,
			@Nullable ProjectPath entry) {
		ProjectFile file = open.get();
		return file != null && file.getProject() == project &&
				entry != null && entry.equals(project.running())
				? file.getQuality() : 1f;
	}

	private void show(@NonNull Asked asks, @NonNull OpenProject project,
			@NonNull ShareList list) {
		String folder = asks.folder() != null
				? ProjectPath.of(asks.folder()).getFileName()
				: project.name();
		String title = folder != null ? folder : "";
		sheet = new ShareSheet(activity, title, list, asks.ticked(),
				new ShareSheet.Host() {
					@Override
					public void onShare(@NonNull List<String> more) {
						boolean library = projects.isLibrary(asks.key());
						String root = library ? null : project.name();
						Sharing needed = list.needed();
						float quality = quality(project, needed.entry());
						if (more.isEmpty()) {
							sheet.dismiss();
							send(needed, name(needed.entry(), root), root,
									library, quality);
							return;
						}
						String name = Naming.stem(title, "Shader");
						ShareSheet from = sheet;
						send(from, list, more, false, (shared, files) ->
								list.write(more, shared, name, root, library
												? files.settings() : null, quality,
										BuildConfig.VERSION_NAME,
										System.currentTimeMillis(),
										from::isShowing));
					}

					@Override
					public void onDismissed() {
						sheet = null;
						asked = null;
						holds.release(project);
					}
				});
	}

	private interface Writing {
		File write(@NonNull File shared, @NonNull Library files)
				throws IOException;
	}

	// With more, unless a shader among them reads what does not go along
	// and that was not agreed to.
	private void send(@NonNull ShareSheet from, @NonNull ShareList list,
			@NonNull List<String> more, boolean agreed,
			@NonNull Writing writing) {
		from.setPacking(true);
		File folder = new File(activity.getCacheDir(), FOLDER);
		List<String> lacks = new ArrayList<>();
		projects.onLibrary(files -> {
			try {
				if (!agreed) {
					lacks.addAll(list.lacks(more, UniformTable.builtins(),
							from::isShowing));
				}
				return new Written(lacks.isEmpty()
						? writing.write(folder, files) : null, null);
			} catch (IOException e) {
				return new Written(null, e.getMessage());
			}
		}, problem -> new Written(null, problem), written -> {
			// Put away meanwhile, or the screen is out of sight.
			boolean answers = answers();
			if (!from.isShowing() || !answers) {
				from.again(null);
				if (written.zip() != null) {
					projects.onLibrary(files -> {
						Sharing.discard(written.zip());
						return null;
					}, problem -> null, done -> {
					});
				}
			} else if (written.zip() != null) {
				from.dismiss();
				share(written.zip());
			} else if (written.problem() != null) {
				from.again(written.problem());
			} else {
				from.again(null);
				List<String> unticked = new ArrayList<>();
				for (ShareList.Line line : list.others()) {
					unticked.addAll(line.files());
				}
				unticked.retainAll(new HashSet<>(lacks));
				lacks.removeAll(unticked);
				ask(lacks, unticked, () ->
						send(from, list, more, true, writing));
			}
		});
	}

	/** Keep what is being chosen from for the screen made again. */
	void save(@NonNull Bundle state) {
		if (asked != null) {
			state.putStringArray(CHOOSING, new String[]{asked.key(),
					asked.folder()});
			state.putStringArrayList(TICKED, sheet != null ? sheet.ticked()
					: new ArrayList<>(asked.ticked()));
		}
	}

	/** Go on as the screen before was left. */
	void restore(@NonNull Bundle state) {
		String[] choosing = state.getStringArray(CHOOSING);
		List<String> ticked = state.getStringArrayList(TICKED);
		if (choosing != null && ticked != null) {
			choose(new Asked(choosing[0], choosing[1], ticked));
		}
	}

	/** The screen is gone: no window is left behind. */
	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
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
			ask(shared.missing(), List.of(), send);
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

	// unticked: there, in the list, but not ticked.
	private void ask(@NonNull List<String> missing,
			@NonNull List<String> unticked, @NonNull Runnable send) {
		List<String> said = new ArrayList<>();
		if (!missing.isEmpty()) {
			said.add(activity.getString(R.string.share_missing_message,
					String.join("\n", missing)));
		}
		if (!unticked.isEmpty()) {
			said.add(activity.getString(R.string.share_unticked_message,
					String.join("\n", unticked)));
		}
		new MaterialAlertDialogBuilder(activity)
				.setTitle(missing.isEmpty() ? null
						: activity.getString(R.string.share_missing))
				.setMessage(String.join("\n\n", said))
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
			share(written.zip());
		});
	}

	private void share(@NonNull File zip) {
		navigation.shareArchive(FileProvider.getUriForFile(activity,
				BuildConfig.APPLICATION_ID + ".share", zip));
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
