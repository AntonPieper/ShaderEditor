package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Dialog;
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
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShareList;
import de.markusfisch.android.shadereditor.project.SharedState;
import de.markusfisch.android.shadereditor.project.Sharing;
import de.markusfisch.android.shadereditor.project.StoreProblem;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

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
	private record Written(@Nullable File zip, @Nullable Said problem) {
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

	// folder, or that of the project of entry where that is not null.
	private record Asked(@NonNull String key, @Nullable String folder,
			@Nullable String entry, @NonNull List<String> ticked) {
		Bundle save(@NonNull List<String> ticked) {
			Bundle state = new Bundle();
			state.putStringArray(CHOOSING, new String[]{key, folder, entry});
			state.putStringArrayList(TICKED, new ArrayList<>(ticked));
			return state;
		}
	}

	// To choose more than entry needs, or null where its folder is the top
	// of the library, which is no one's.
	@Nullable
	private Bundle more(@Nullable String key, @Nullable Sharing shared) {
		return key == null || shared == null || projects.isLibrary(key) &&
				shared.entry().getFolder().isEmpty() ? null
				: new Asked(key, null, shared.entry().toString(), List.of())
						.save(List.of());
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
		share(file, key, file.getPath());
	}

	// path: what of the project of file is shared.
	private void share(@NonNull ProjectFile file, @Nullable String key,
			@NonNull ProjectPath path) {
		if (sharing) {
			return;
		}
		sharing = true;
		OpenProject project = file.getProject();
		boolean library = projects.isLibrary(key);
		float quality = file.getQuality();
		ProjectPath running = project.running();
		project.share(UniformTable.builtins(), path,
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> shared(shared, problem, project.id(), library ||
						file.isSingle() ? null : project.name(), library,
						// What another folder runs at is known of what runs.
						shared != null && shared.entry().equals(running)
								? quality
								: 1f, file.isSingle() ? null
								: more(key, shared)));
	}

	/**
	 * Share what runs of file with one state of it, which is discarded once
	 * it was sent or could not be. Null for the shader alone. False where
	 * something else is being shared, and nothing is done then. waits is the
	 * wait for a state that was begun.
	 */
	boolean share(@NonNull ProjectFile file, @Nullable String key,
			@Nullable SharedState.Outgoing state, @Nullable LongWait waits) {
		OpenProject project = file.getProject();
		ProjectPath running = project.running();
		if (sharing || running == null) {
			if (waits != null) {
				waits.end();
			}
			if (state != null) {
				state.discard();
			}
			return !sharing;
		} else if (state == null) {
			share(file, key, running);
			return true;
		}
		sharing = true;
		boolean library = projects.isLibrary(key);
		float quality = file.getQuality();
		project.share(UniformTable.builtins(), running,
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> {
					if (!answers() || shared == null || waits.isCancelled()) {
						waits.end();
						if (shared == null && !waits.isCancelled()) {
							failed(problem);
						}
						state.discard();
						return;
					}
					String root = library || file.isSingle()
							? null : project.name();
					String name = name(project.id(), shared.entry(), root);
					boolean[] sent = {false};
					Runnable send = () -> {
						sent[0] = true;
						sharing = true;
						waits.show();
						pack(files -> {
							try {
								return shared.write(new File(
										activity.getCacheDir(), FOLDER),
										name, root,
										library ? files.settings() : null,
										quality, BuildConfig.VERSION_NAME,
										System.currentTimeMillis(), state,
										() -> !waits.isCancelled());
							} finally {
								state.discard();
							}
						}, activity.getString(R.string.share_with_state,
								state.name()), null, waits);
					};
					if (shared.missing().isEmpty()) {
						send.run();
					} else {
						// The question stands in its place.
						waits.end();
						ask(shared.missing(), List.of(), send)
								.setOnDismissListener(d -> {
									if (!sent[0]) {
										state.discard();
									}
								});
					}
				});
		return true;
	}

	/**
	 * Share what is at paths of the folder key, called name: one file as
	 * the sheet of an open one does, several in one ZIP, each at its place.
	 */
	void share(@NonNull String key, @NonNull List<ProjectPath> paths,
			@NonNull String name) {
		if (sharing) {
			return;
		}
		sharing = true;
		// Its texts are read until it is sent.
		holds.look(key, opened -> {
			OpenProject project = opened.project();
			if (project == null) {
				if (answers()) {
					failed(opened.problem());
				}
				return;
			}
			boolean library = projects.isLibrary(key);
			String root = library ? null : project.name();
			var numbers = projects.numbers(project, UniformTable.builtins());
			if (paths.size() == 1) {
				project.share(UniformTable.builtins(), paths.get(0), numbers,
						(shared, problem) -> {
							holds.release(project);
							shared(shared, problem, key, root, library, shared != null
									? quality(project, shared.entry()) : 1f,
									more(key, shared));
						});
				return;
			}
			project.shareAll(UniformTable.builtins(), paths, numbers,
					(list, problem) -> {
						if (!answers() || list == null) {
							holds.release(project);
							if (list == null) {
								failed(problem);
							}
							return;
						}
						Runnable pack = () -> {
							sharing = true;
							pack(files -> list.write(
									list.others().get(0).files(),
									new File(activity.getCacheDir(), FOLDER),
									Naming.stem(name, "Shader"), root,
									library ? files.settings() : null, 1f,
									BuildConfig.VERSION_NAME,
									System.currentTimeMillis(), () -> true),
									null, null, null);
							// Once that is through the same queue.
							holds.hold(project);
							projects.onLibrary(files -> null, why -> null,
									done -> holds.release(project));
						};
						if (list.needed().missing().isEmpty()) {
							pack.run();
							holds.release(project);
						} else {
							ask(list.needed().missing(), List.of(), pack)
									.setOnDismissListener(
											d -> holds.release(project));
						}
					});
		});
	}

	/** Share whole, a shader somebody else made or an example, as it is. */
	void share(@NonNull Projects.Whole whole) {
		if (sharing) {
			return;
		}
		sharing = true;
		projects.share(whole, UniformTable.builtins(), (shared, problem) ->
				shared(shared, problem, whole.key(), whole.name(), false, 1f,
						whole.zip() == null ? more(whole.key(), shared) : null));
	}

	/**
	 * Choose what to share of folder of the folder key, null for all of
	 * it. Where all of it is needed it is shared at once.
	 */
	void choose(@NonNull String key, @Nullable ProjectPath folder) {
		choose(new Asked(key, folder != null ? folder.toString() : null,
				null, List.of()));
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
					failed(opened.problem() != null
							? opened.problem()
							: null);
				}
				return;
			}
			project.shareList(UniformTable.builtins(), folder,
					asks.entry() != null ? ProjectPath.of(asks.entry()) : null,
					projects.numbers(project, UniformTable.builtins()),
					(list, problem) -> {
						if (!answers() || list == null ||
								list.others().isEmpty() && asks.entry() == null) {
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

	private void shared(@Nullable Sharing needed, @Nullable Said problem,
			@NonNull OpenProject project, @NonNull String key) {
		if (needed != null && needed.files().isEmpty()) {
			needed = null;
			problem = Said.of(Said.Kind.NO_FILES_TO_SEND);
		}
		boolean library = projects.isLibrary(key);
		shared(needed, problem, key, library ? null : project.name(), library,
				needed != null ? quality(project, needed.entry()) : 1f,
				null);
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
		String folder = !list.folder().isEmpty()
				? ProjectPath.of(list.folder()).getFileName()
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
						Bundle again = asks.save(sheet.ticked());
						if (more.isEmpty()) {
							sheet.dismiss();
							send(needed, name(asks.key(),
									needed.entry(), root), root,
									library, quality, again);
							return;
						}
						String name = Naming.stem(title, "Shader");
						ShareSheet from = sheet;
						send(from, list, more, again, false, (shared, files) ->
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
			@NonNull List<String> more, @NonNull Bundle again, boolean agreed,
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
				return new Written(null, StoreProblem.said(e));
			}
		}, problem -> new Written(null, Said.told(problem)), written -> {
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
				share(written.zip(), null, again);
			} else if (written.problem() != null) {
				from.again(SaidWords.of(activity, written.problem()));
			} else {
				from.again(null);
				List<String> unticked = new ArrayList<>();
				for (ShareList.Line line : list.others()) {
					unticked.addAll(line.files());
				}
				unticked.retainAll(new HashSet<>(lacks));
				lacks.removeAll(unticked);
				ask(lacks, unticked, () ->
						send(from, list, more, again, true,
								writing));
			}
		});
	}

	/** Keep what is being chosen from for the screen made again. */
	void save(@NonNull Bundle state) {
		if (asked != null) {
			state.putAll(asked.save(sheet != null ? sheet.ticked()
					: asked.ticked()));
		}
	}

	/**
	 * Go on as the screen before was left, or, not own, as an intent asks.
	 * Any app can send one, so it ticks nothing hidden.
	 */
	void restore(@NonNull Bundle state, boolean own) {
		String[] choosing = state.getStringArray(CHOOSING);
		List<String> ticked = state.getStringArrayList(TICKED);
		if (choosing != null && choosing.length == 3 &&
				choosing[0] != null && ticked != null) {
			if (!own) {
				String in = "/" + choosing[1] + "/" + choosing[2] + "/";
				for (int i = ticked.size(); i-- > 0; ) {
					if ((in + ticked.get(i)).contains("/.")) {
						ticked.remove(i);
					}
				}
			}
			choose(new Asked(choosing[0], choosing[1], choosing[2],
					ticked));
		}
	}

	/** The screen is gone: no window is left behind. */
	void close() {
		if (sheet != null) {
			sheet.dismiss();
		}
	}

	// root: the name of the folder of key, or null.
	private void shared(@Nullable Sharing shared, @Nullable Said problem,
			@NonNull String key, @Nullable String root, boolean library, float quality,
			@Nullable Bundle more) {
		if (!answers()) {
			return;
		} else if (shared == null) {
			failed(problem);
			return;
		}
		String name = name(key, shared.entry(), root);
		Runnable send = () -> send(shared, name, root, library, quality,
				more);
		if (shared.missing().isEmpty()) {
			send.run();
		} else {
			ask(shared.missing(), List.of(), send);
		}
	}

	// As the drawer calls it; root is the name of the project's folder of
	// key, or null.
	@NonNull
	static String name(@NonNull String key, @NonNull ProjectPath entry,
			@Nullable String root) {
		return Naming.stem(Kept.of(key).called(entry.toString(), root),
				"Shader");
	}

	// unticked: there, in the list, but not ticked.
	private Dialog ask(@NonNull List<String> missing,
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
		return new MaterialAlertDialogBuilder(activity)
				.setTitle(missing.isEmpty() ? null
						: activity.getString(R.string.share_missing))
				.setMessage(String.join("\n\n", said))
				.setPositiveButton(R.string.share_anyway,
						(d, w) -> send.run())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void send(@NonNull Sharing shared, @NonNull String name,
			@Nullable String root, boolean library, float quality,
			@Nullable Bundle more) {
		String text = shared.text();
		if (text != null && NavigationManager.withTabs(text).length() <=
				LONGEST_TEXT) {
			navigation.shareShader(text, more);
			return;
		}
		sharing = true;
		pack(files -> shared.write(new File(activity.getCacheDir(), FOLDER),
				name, root, library ? files.settings() : null, quality,
				BuildConfig.VERSION_NAME, System.currentTimeMillis()),
				null, more, null);
	}

	private interface Packing {
		File pack(@NonNull Library files) throws IOException;
	}

	// says: what the sheet of apps says of it, or null. waits: where it is
	// a wait that can be given up, or null.
	private void pack(@NonNull Packing packing, @Nullable String says,
			@Nullable Bundle more, @Nullable LongWait waits) {
		projects.onLibrary(files -> {
			try {
				return new Written(packing.pack(files), null);
			} catch (IOException e) {
				return new Written(null, StoreProblem.said(e));
			}
		}, problem -> new Written(null, Said.told(problem)), written -> {
			boolean answers = answers();
			if (waits != null) {
				waits.end();
				if (waits.isCancelled()) {
					// It was whole just then.
					if (written.zip() != null) {
						projects.onLibrary(files -> {
							Sharing.discard(written.zip());
							return null;
						}, problem -> null, done -> {
						});
					}
					return;
				}
			}
			if (!answers) {
				return;
			} else if (written.zip() == null) {
				failed(written.problem());
				return;
			}
			share(written.zip(), says, more);
		});
	}

	private void share(@NonNull File zip, @Nullable String says,
			@Nullable Bundle more) {
		navigation.shareArchive(FileProvider.getUriForFile(activity,
				BuildConfig.APPLICATION_ID + ".share", zip), says, more);
	}

	// Nothing waits anymore; whether the screen is there to hear it.
	private boolean answers() {
		sharing = false;
		return activity.getLifecycle().getCurrentState().isAtLeast(
				Lifecycle.State.STARTED);
	}

	private void failed(@Nullable Said problem) {
		Message.show(activity, activity.getString(R.string.not_shared,
				problem != null ? SaidWords.of(activity, problem) : null));
	}
}
