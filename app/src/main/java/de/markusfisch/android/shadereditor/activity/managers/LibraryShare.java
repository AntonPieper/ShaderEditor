package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Dialog;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShareList;
import de.markusfisch.android.shadereditor.project.Sharing;
import de.markusfisch.android.shadereditor.project.StoreProblem;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Shares a file of a folder with what it reads: one file as text, more
 * as an archive; of the shader that runs also its picture. Of one screen: what is ready once it is not started any
 * more is let go. Call it on the main thread.
 */
final class LibraryShare {
	// Below cacheDir, as res/xml/share_paths.xml says.
	static final String FOLDER = "share";
	private static final String CHOOSING = "share_choosing";
	private static final String TICKED = "share_ticked";
	private static final String CHOICE = "share_choice";
	private static final String AS_TEXT = "share_as_text";
	// An intent takes about 1 MB, and the text is in it twice.
	private static final int LONGEST_TEXT = 100000;

	// problem says why there is no archive.
	private record Written(@Nullable File zip, @Nullable Said problem) {
	}

	// What stood on the screen at the tap on Share; known on the main thread.
	private static final class Shot {
		@Nullable
		private byte[] png;
		private boolean known;
		@Nullable
		private Consumer<byte[]> waiting;

		Shot(@NonNull Consumer<ShaderEngine.ThumbnailCallback> camera) {
			Handler main = new Handler(Looper.getMainLooper());
			camera.accept(taken -> main.post(() -> {
				png = taken;
				known = true;
				if (waiting != null) {
					waiting.accept(taken);
				}
			}));
		}

		void then(@NonNull Consumer<byte[]> told) {
			if (known) {
				told.accept(png);
			} else {
				waiting = told;
			}
		}
	}

	// The choice between the picture, kept at picture, and the shader at
	// entry of the folder key, which goes out as text or in a ZIP.
	private record Choice(@NonNull String key, @NonNull String entry,
			@NonNull String picture, boolean text) {
	}

	private final AppCompatActivity activity;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Supplier<ProjectFile> open;
	private final NavigationManager navigation;
	private final StateSending sending;
	private final Consumer<ShaderEngine.ThumbnailCallback> camera;
	@Nullable
	private Choice choice;
	@Nullable
	private Dialog choosing;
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
			@NonNull Supplier<ProjectFile> open,
			@NonNull Consumer<ShaderEngine.ThumbnailCallback> camera) {
		this.camera = camera;
		this.activity = activity;
		this.holds = holds;
		projects = holds.projects();
		this.open = open;
		this.navigation = navigation;
		sending = new StateSending(activity, projects, this);
	}

	/** Share file of the folder key, unless something is being shared. */
	void share(@NonNull ProjectFile file, @Nullable String key) {
		share(file, key, file.getPath(), true);
	}

	// path: what of the project of file is shared. pictured: whether its
	// picture is offered where it is what runs.
	private void share(@NonNull ProjectFile file, @Nullable String key,
			@NonNull ProjectPath path, boolean pictured) {
		if (isBusy()) {
			return;
		}
		sharing = true;
		OpenProject project = file.getProject();
		boolean library = projects.isLibrary(key);
		float quality = file.getQuality();
		ProjectPath running = project.running();
		Shot shot = pictured && running != null ? new Shot(camera) : null;
		project.share(UniformTable.builtins(), path,
				projects.numbers(project, UniformTable.builtins()),
				(shared, problem) -> shared(shared, problem, project.id(), library ||
						file.isSingle() ? null : project.name(), library,
						// What another folder runs at is known of what runs.
						shared != null && shared.entry().equals(running)
								? quality
								: 1f, file.isSingle() ? null
								: more(key, shared),
						shared != null && shared.entry().equals(running)
								? shot : null));
	}

	/**
	 * Share what runs of file, the shader alone. False where something else
	 * is being shared, and nothing is done then.
	 */
	boolean shareRunning(@NonNull ProjectFile file, @Nullable String key) {
		ProjectPath running = file.getProject().running();
		if (isBusy()) {
			return false;
		} else if (running != null) {
			share(file, key, running, false);
		}
		return true;
	}

	/** The same with a state of it, which is to be told; null as above. */
	@Nullable
	StateSending.Job send(@NonNull ProjectFile file, @Nullable String key) {
		return isBusy() ? null : sending.begin(file, key);
	}

	private boolean isBusy() {
		return sharing || sending.isBusy();
	}

	/**
	 * Share what is at paths of the folder key, called name: one file as
	 * the sheet of an open one does, several in one ZIP, each at its place.
	 */
	void share(@NonNull String key, @NonNull List<ProjectPath> paths,
			@NonNull String name) {
		ProjectFile file = open.get();
		share(key, paths, name, paths.size() == 1 && file != null &&
				file.getProject().running() != null ? new Shot(camera) : null);
	}

	private void share(@NonNull String key, @NonNull List<ProjectPath> paths,
			@NonNull String name, @Nullable Shot shot) {
		if (isBusy()) {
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
									more(key, shared), shared != null &&
											runs(project, shared.entry())
											? shot : null);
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
									null);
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
		if (isBusy()) {
			return;
		}
		sharing = true;
		projects.share(whole, UniformTable.builtins(), (shared, problem) ->
				shared(shared, problem, whole.key(), whole.name(), false, 1f,
						whole.zip() == null ? more(whole.key(), shared) : null,
						null));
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
		if (isBusy() || sheet != null) {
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
				null, null);
	}

	// What another folder runs at is known of what runs in the editor.
	private float quality(@NonNull OpenProject project,
			@Nullable ProjectPath entry) {
		ProjectFile file = open.get();
		return file != null && runs(project, entry) ? file.getQuality() : 1f;
	}

	// Whether entry of project is what the preview runs.
	private boolean runs(@NonNull OpenProject project,
			@Nullable ProjectPath entry) {
		ProjectFile file = open.get();
		return file != null && file.getProject() == project &&
				entry != null && entry.equals(project.running());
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
		if (choice != null) {
			state.putStringArray(CHOICE, new String[]{choice.key(),
					choice.entry(), choice.picture()});
			state.putBoolean(AS_TEXT, choice.text());
		}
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
		// Any app's intent could name a file of ours, so only our own.
		String[] choice = own ? state.getStringArray(CHOICE) : null;
		if (choice != null && choice.length == 3 &&
				new File(choice[2]).isFile()) {
			Choice kept = new Choice(choice[0], choice[1], choice[2],
					state.getBoolean(AS_TEXT));
			ProjectPath entry = ProjectPath.of(kept.entry());
			choose(kept, () -> share(kept.key(), List.of(entry),
					entry.getFileName(), (Shot) null));
		}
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
		sending.destroy();
		if (sheet != null) {
			sheet.dismiss();
		}
		if (choosing != null) {
			choosing.dismiss();
		}
	}

	// root: the name of the folder of key, or null.
	private void shared(@Nullable Sharing shared, @Nullable Said problem,
			@NonNull String key, @Nullable String root, boolean library, float quality,
			@Nullable Bundle more, @Nullable Shot shot) {
		if (!answers()) {
			return;
		} else if (shared == null) {
			failed(problem);
			return;
		}
		String name = name(key, shared.entry(), root);
		Runnable send = () -> send(shared, name, root, library, quality,
				more);
		Runnable code = () -> {
			if (shared.missing().isEmpty()) {
				send.run();
			} else {
				ask(shared.missing(), List.of(), send);
			}
		};
		if (shot == null) {
			code.run();
			return;
		}
		sharing = true;
		shot.then(png -> {
			if (png == null) {
				if (answers()) {
					code.run();
				}
				return;
			}
			keep(png, name, file -> choose(new Choice(key,
					shared.entry().toString(), file.getPath(),
					isText(shared)), code));
		});
	}

	// Whether shared goes out as text, else as a file.
	private static boolean isText(@NonNull Sharing shared) {
		String text = shared.text();
		return text != null && NavigationManager.withTabs(text).length() <=
				LONGEST_TEXT;
	}

	// Writes png among what is shared and tells the file, unless the screen
	// is out of sight by then.
	private void keep(@NonNull byte[] png, @NonNull String name,
			@NonNull Consumer<File> told) {
		projects.onLibrary(files -> {
			try {
				return new Written(Sharing.picture(new File(
						activity.getCacheDir(), FOLDER), name, png,
						System.currentTimeMillis()), null);
			} catch (IOException e) {
				return new Written(null, StoreProblem.said(e));
			}
		}, problem -> new Written(null, Said.told(problem)), written -> {
			if (!answers()) {
				return;
			} else if (written.zip() == null) {
				failed(written.problem());
				return;
			}
			told.accept(written.zip());
		});
	}

	// code: share the shader itself, as without a picture.
	private void choose(@NonNull Choice of, @NonNull Runnable code) {
		File picture = new File(of.picture());
		Runnable discard = () -> {
			choice = null;
			Sharing.discard(picture);
		};
		CharSequence[] rows = {activity.getString(of.text()
				? R.string.share_as_code : R.string.share_as_zip),
				activity.getString(R.string.share_as_picture)};
		choice = of;
		choosing = new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.share_shader)
				.setItems(rows, (d, which) -> {
					if (which == 0) {
						discard.run();
						code.run();
					} else {
						choice = null;
						navigation.sharePicture(uri(picture));
					}
				})
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> discard.run())
				.setOnCancelListener(d -> discard.run())
				.show();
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
	Dialog ask(@NonNull List<String> missing,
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
		if (isText(shared)) {
			navigation.shareShader(Objects.requireNonNull(shared.text()), more);
			return;
		}
		sharing = true;
		pack(files -> shared.write(new File(activity.getCacheDir(), FOLDER),
				name, root, library ? files.settings() : null, quality,
				BuildConfig.VERSION_NAME, System.currentTimeMillis()),
				more);
	}

	private interface Packing {
		File pack(@NonNull Library files) throws IOException;
	}

	private void pack(@NonNull Packing packing, @Nullable Bundle more) {
		projects.onLibrary(files -> {
			try {
				return new Written(packing.pack(files), null);
			} catch (IOException e) {
				return new Written(null, StoreProblem.said(e));
			}
		}, problem -> new Written(null, Said.told(problem)), written -> {
			if (!answers()) {
				return;
			} else if (written.zip() == null) {
				failed(written.problem());
				return;
			}
			share(written.zip(), null, more);
		});
	}

	// says: what the sheet of apps says of it, or null.
	void share(@NonNull File zip, @Nullable String says,
			@Nullable Bundle more) {
		navigation.shareArchive(uri(zip), says, more);
	}

	@NonNull
	private Uri uri(@NonNull File file) {
		return FileProvider.getUriForFile(activity,
				BuildConfig.APPLICATION_ID + ".share", file);
	}

	// Nothing waits anymore; whether the screen is there to hear it.
	private boolean answers() {
		sharing = false;
		return activity.getLifecycle().getCurrentState().isAtLeast(
				Lifecycle.State.STARTED);
	}

	void failed(@Nullable Said problem) {
		Message.stay(activity, activity.getString(R.string.not_shared,
				problem != null ? SaidWords.of(activity, problem) : null));
	}
}
