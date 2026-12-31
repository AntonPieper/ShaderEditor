package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.NewPass;
import de.markusfisch.android.shadereditor.editor.NewVertex;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.resource.Resources;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Creates a shader, an empty file or a folder in a folder opened
 * before, through the New sheet: the names in the folder are read off
 * the main thread, the file is written on the queue of the projects,
 * and what was created is opened. Once it is written, it is opened
 * whatever became of the sheet: by the screen in front, also when that
 * is not the one that asked. Call it on the main thread.
 */
final class NewFile {
	/** What happens with what was created. */
	interface Created {
		/** A file was written; open it as a tap does. */
		void onFile(@NonNull String key, @NonNull ProjectPath path);

		/** A file was made without the sheet and is open: offer a name. */
		default void onHere(@NonNull String key, @NonNull ProjectPath path,
				@Nullable String unkept) {
		}

		/** A folder was made; show it. */
		void onFolder(@NonNull String key, @NonNull ProjectPath path);

		/** Tell message: what could not be made, or not be kept. */
		void onFailed(@NonNull String message);
	}

	// What was made: a file or a folder, whether its project has to learn
	// of it as of a file made elsewhere, and what runs then, null for what
	// opening the file decides.
	private record Made(@NonNull String key, @NonNull ProjectPath path,
			boolean folder, boolean learn, @Nullable ProjectPath runs,
			boolean here, @Nullable String unkept) {
		private Made(@NonNull String key, @NonNull ProjectPath path,
				boolean folder, boolean learn, @Nullable ProjectPath runs) {
			this(key, path, folder, learn, runs, false, null);
		}
	}

	/** What the library's root keeps for itself. */
	static final List<String> LIBRARY_NAMES = List.of("textures", "presets");

	// The one of the screen in front, and what was made, or why not,
	// while there was none.
	@Nullable
	private static NewFile current;
	@Nullable
	private static Made late;
	@Nullable
	private static String lateFailed;

	private final Context context;
	private final ProjectHolds holds;
	private final Executor listings;
	private final Handler handler;
	private final Created created;
	@Nullable
	private NewSheet sheet;
	@Nullable
	private OpenProject project;
	@Nullable
	private String key;
	@Nullable
	private ProjectPath folder;
	// The shader a pass is made for, until the sheet is gone; else null.
	@Nullable
	ProjectPath reads;
	// Counts the folders asked for; an answer for one before is void.
	private int asked;
	private boolean destroyed;

	NewFile(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull Created created) {
		this.context = context;
		this.holds = holds;
		this.listings = listings;
		this.handler = handler;
		this.created = created;
		current = this;
	}

	/**
	 * Hear what the screen before this one made, once this screen can
	 * show it.
	 */
	void resume() {
		String failed = lateFailed;
		Made made = late;
		lateFailed = null;
		late = null;
		if (failed != null) {
			created.onFailed(failed);
		}
		if (made != null) {
			show(made);
		}
	}

	/** The screen is gone. */
	void destroy() {
		destroyed = true;
		if (current == this) {
			current = null;
		}
	}

	/** Whether the sheet is open. */
	boolean isShowing() {
		return sheet != null;
	}

	/** The folder the sheet creates in, while it is open. */
	@NonNull
	Level level() {
		return Level.folder(key, folder != null ? folder.toString() : null);
	}

	/** Show the sheet for the folder of level. */
	void show(@NonNull NewSheet sheet, @NonNull Level level) {
		this.sheet = sheet;
		sheet.setAdvisor(name -> advise(sheet, name));
		sheet.showFolder();
		release();
		key = level.key();
		folder = level.path() != null
				? ProjectPath.parse(level.path()).value()
				: null;
		int ask = ++asked;
		holds.look(key, opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				fail(ask, opened.problem() != null
						? SaidWords.of(context, opened.problem()) : null);
				return;
			} else if (ask != asked || sheet == null) {
				holds.release(looked);
				return;
			}
			project = looked;
			readNames(ask, looked);
		});
	}

	// A vertex shader beside a shader of an older version makes that one
	// an error, and its text is the person's: they are told what it needs.
	private void advise(@NonNull NewSheet asking, @NonNull String name) {
		OpenProject in = project;
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(
				folder != null ? folder + "/" + name : name);
		if (in == null || !parsed.isSuccess() ||
				ShaderLanguage.passOf(name) == null) {
			return;
		}
		ProjectFiles files = in.edited();
		try {
			listings.execute(() -> {
				ProjectPath pass = NewVertex.olderPass(parsed.value(), files);
				if (pass != null) {
					handler.post(() -> asking.say(name, context.getString(
							R.string.nav_new_vertex_needs,
							pass.getFileName())));
				}
			});
		} catch (RejectedExecutionException e) {
			// The drawer is gone.
		}
	}

	/**
	 * Make a new shader in folder of key at once, under a free name, as
	 * New does but without its sheet.
	 */
	void here(@NonNull String key, @Nullable ProjectPath folder) {
		Context app = context.getApplicationContext();
		String untitled = context.getString(R.string.nav_untitled);
		String template;
		try {
			template = Resources.loadRawResource(app, R.raw.new_shader);
		} catch (IOException e) {
			return;
		}
		// The library's root copies the template chosen for new shaders.
		if (folder == null && holds.projects().isLibrary(key)) {
			holds.projects().newShader(null, untitled,
					template.getBytes(StandardCharsets.UTF_8), null, made -> {
				if (made.path() == null) {
					cannotHere(untitled, made.problem());
					return;
				}
				// One message: a second would take its place.
				made(new Made(key, made.path(), false, true, null, true,
						made.problem() == null ? null : context.getString(
								R.string.library_not_kept, SaidWords.of(
										context, made.problem()))));
			});
			return;
		}
		ProjectPath[] made = {null};
		holds.projects().change(key, files -> {
			if (!(files.list(folder) instanceof ProjectStore.Entries listed)) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						context.getString(R.string.nav_cannot_open_file));
			}
			List<String> names = new ArrayList<>();
			for (ProjectStore.Entry entry : listed.entries()) {
				names.add(entry.name());
			}
			String name = new Naming(names).unused(untitled,
					ShaderLanguage.PASS);
			made[0] = ProjectPath.of(folder != null
					? folder + "/" + name : name);
			return files.write(made[0], NewVertex.or(made[0], files,
					template).getBytes(StandardCharsets.UTF_8), null);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				cannotHere(untitled, refused.said());
			} else {
				made(new Made(key, made[0], false, false, null, true, null));
			}
		});
	}

	private void cannotHere(@NonNull String name, @Nullable Said why) {
		failed(null, context.getString(R.string.nav_cannot_create, name,
				SaidWords.of(context, why)));
	}

	void create(@NonNull NewSheet.Kind kind, @NonNull String name) {
		OpenProject in = project;
		String at = key;
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(
				folder != null ? folder + "/" + name : name);
		NewSheet asking = sheet;
		if (in == null || at == null || !parsed.isSuccess() ||
				asking == null) {
			return;
		}
		// One at a time: Create waits until this is made or failed.
		asking.setBusy(true);
		// The library names its copy of the template .frag: another ending,
		// as of a vertex shader or of code to include, is written as typed.
		if (kind == NewSheet.Kind.SHADER && folder == null && reads == null &&
				name.endsWith(ShaderLanguage.PASS) &&
				holds.projects().isLibrary(at)) {
			newShader(asking, in, at, name);
			return;
		}
		ProjectPath path = parsed.value();
		Context app = context.getApplicationContext();
		// X.vert reads no pass, it is part of one (NewVertex).
		ProjectPath pass = ShaderLanguage.passOf(name) == null ? reads : null;
		Document document = pass != null ? in.document(pass) : null;
		String unsaved = document != null ? document.text().toString() : null;
		holds.projects().change(at, files -> {
			if (pass != null) {
				return writePass(files, path, pass, unsaved);
			} else if (kind == NewSheet.Kind.FOLDER) {
				return files.createFolder(path);
			} else if (kind == NewSheet.Kind.LIBRARY) {
				try {
					return LibraryAdding.create(files, path,
							Resources.loadRawResource(app, R.raw.new_library),
							Resources.loadRawResource(app,
									R.raw.new_library_main).replace("%s",
									path.getFileName()));
				} catch (IOException e) {
					return new ProjectStore.Refused(
							ProjectStore.Refusal.FAILED, Said.caught(e));
				}
			}
			String text;
			try {
				text = kind == NewSheet.Kind.SHADER
						? Resources.loadRawResource(app, R.raw.new_shader)
						: "";
			} catch (IOException e) {
				return new ProjectStore.Refused(
						ProjectStore.Refusal.FAILED, Said.caught(e));
			}
			return files.write(path, NewVertex.or(path, files, text)
					.getBytes(StandardCharsets.UTF_8), null);
		}, change -> {
			// The sheet may be gone, with its screen or without.
			boolean waiting = sheet == asking;
			if (change instanceof ProjectStore.Refused refused) {
				failed(waiting ? asking : null, context.getString(
						R.string.nav_cannot_create, name, SaidWords.of(context, refused.said())));
				return;
			}
			if (waiting) {
				asking.dismiss();
			}
			if (pass != null && holds.projects().isLibrary(at)) {
				// Asked before it is shown, so its first run has them.
				holds.projects().copyLooks(pass, path, problem -> {
					if (problem != null) {
						failed(null, context.getString(
								R.string.library_not_kept,
								SaidWords.of(context, problem)));
					}
				});
			}
			// Of a library, its functions are what is written next, and
			// its small shader shows what they do.
			made(kind == NewSheet.Kind.LIBRARY
					? new Made(at, ProjectPath.of(path + "/" +
							path.getFileName() + ".glsl"), false, true,
							ProjectPath.of(path + "/" + ProjectManifest.MAIN))
					: new Made(at, path, kind == NewSheet.Kind.FOLDER, false,
							null));
		});
	}

	private ProjectStore.Change writePass(@NonNull ProjectStore files,
			@NonNull ProjectPath path, @NonNull ProjectPath pass,
			@Nullable String unsaved) {
		String text = unsaved == null &&
				files.read(pass) instanceof ProjectStore.Content content
				? SourceText.decode(content.bytes())
				: unsaved;
		return text == null
				? new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						context.getString(R.string.nav_cannot_open_file))
				: files.write(path, NewPass.of(path.toString(), pass.toString(),
						text, NewVertex.versionBeside(path, files))
						.getBytes(StandardCharsets.UTF_8), null);
	}

	// A shader in the library's root is copied from the one chosen as
	// the default for new shaders, else made from the built-in
	// template, with its quality and picture.
	// The template and its picture are read off the main thread.
	private void newShader(@NonNull NewSheet asking, @NonNull OpenProject in,
			@NonNull String at, @NonNull String name) {
		Context app = context.getApplicationContext();
		try {
			listings.execute(() -> {
				byte[] builtIn;
				try {
					builtIn = Resources.loadRawResource(app,
							R.raw.new_shader).getBytes(
							StandardCharsets.UTF_8);
				} catch (IOException e) {
					builtIn = new byte[0];
				}
				byte[] template = builtIn;
				// No picture until it runs: the list shows the file
				// icon for it, as for every file without one.
				handler.post(() -> newShader(asking, in, at, name,
						template, null));
			});
		} catch (RejectedExecutionException e) {
			// The drawer is gone.
		}
	}

	private void newShader(@NonNull NewSheet asking, @NonNull OpenProject in,
			@NonNull String at, @NonNull String name,
			@NonNull byte[] template, @Nullable byte[] picture) {
		if (sheet != asking) {
			// Not written yet: nothing is made.
			return;
		}
		holds.projects().newShader(name, context.getString(
				R.string.nav_untitled), template, picture, made -> {
			// The sheet may be gone, with its screen or without.
			boolean waiting = sheet == asking;
			if (made.path() == null) {
				failed(waiting ? asking : null, context.getString(
						R.string.nav_cannot_create, name,
						SaidWords.of(context, made.problem())));
				return;
			} else if (made.problem() != null) {
				// Its quality and picture once more; the file is there.
				holds.projects().dressNewShader(made.path(), template,
						picture, problem -> {
							if (problem != null) {
								failed(null, context.getString(
										R.string.library_not_kept,
										SaidWords.of(context, problem)));
							}
						});
			}
			Made shader = new Made(at, made.path(), false, true, null);
			if (!waiting) {
				made(shader);
				return;
			}
			// Held until it has looked again: the sheet lets it go when
			// dismissed, and nothing else may hold the library, as when
			// an example is open.
			holds.hold(in);
			asking.dismiss();
			// The library learns of the file as of one made elsewhere.
			in.refresh(reread -> {
				if (destroyed) {
					made(shader);
				} else {
					created.onFile(at, shader.path());
				}
				holds.release(in);
			});
		});
	}

	// It was made: the screen in front shows it, or the next.
	private void made(@NonNull Made made) {
		NewFile front = destroyed ? current : this;
		if (front != null) {
			front.show(made);
		} else {
			late = made;
		}
	}

	private void show(@NonNull Made made) {
		if (made.folder()) {
			created.onFolder(made.key(), made.path());
			return;
		} else if (!made.learn()) {
			opened(made);
			return;
		}
		holds.look(made.key(), opened -> {
			OpenProject looked = opened.project();
			if (looked == null) {
				failed(null, context.getString(R.string.nav_cannot_create,
						made.path().getFileName(),
						SaidWords.of(context, opened.problem())));
				return;
			}
			looked.refresh(reread -> {
				if (destroyed) {
					made(made);
				} else {
					if (made.runs() != null) {
						looked.runThisFile(made.runs());
					}
					opened(made);
				}
				holds.release(looked);
			});
		});
	}

	private void opened(@NonNull Made made) {
		created.onFile(made.key(), made.path());
		if (made.here()) {
			created.onHere(made.key(), made.path(), made.unkept());
		}
	}

	// Never dropped: the sheet says it while it waits; else the screen
	// in front does, or the next.
	private void failed(@Nullable NewSheet waiting, @NonNull String message) {
		NewFile front = destroyed ? current : this;
		if (waiting != null) {
			waiting.setBusy(false);
			waiting.fail(message);
		} else if (front != null) {
			front.created.onFailed(message);
		} else {
			lateFailed = message;
		}
	}

	/** The sheet is gone. */
	void dismissed() {
		sheet = null;
		reads = null;
		++asked;
		release();
	}

	private void readNames(int ask, @NonNull OpenProject looked) {
		ProjectPath in = folder;
		try {
			listings.execute(() -> {
				OpenProject.Folder items = looked.list(in);
				boolean creates = looked.offers(in).create();
				handler.post(() -> named(ask, looked, in, items, creates));
			});
		} catch (RejectedExecutionException e) {
			// Closed.
		}
	}

	private void named(int ask, @NonNull OpenProject looked,
			@Nullable ProjectPath in, @NonNull OpenProject.Folder items,
			boolean creates) {
		if (ask != asked || sheet == null) {
			return;
		} else if (items.problem() != null) {
			sheet.refuseFolder(SaidWords.of(context, items.said()));
			return;
		} else if (!creates) {
			sheet.refuseFolder(context.getString(R.string.nav_cannot_change_folder));
			return;
		}
		List<String> names = new ArrayList<>();
		for (OpenProject.Item item : items.items()) {
			names.add(item.path().getFileName());
		}
		// The library keeps the names of the folders its shaders share.
		if (in == null && holds.projects().isLibrary(key)) {
			names.addAll(LIBRARY_NAMES);
		}
		// Unsaved text of a file that is gone still has its name.
		String prefix = in != null ? in + "/" : "";
		for (ProjectPath path : looked.unsaved()) {
			String rest = path.toString();
			if (rest.startsWith(prefix) &&
					rest.indexOf('/', prefix.length()) < 0) {
				names.add(path.getFileName());
			}
		}
		sheet.setNames(new Naming(names));
	}

	private void fail(int ask, @Nullable String problem) {
		if (ask == asked && sheet != null) {
			sheet.refuseFolder(problem != null ? problem : "");
		}
	}

	private void release() {
		if (project != null) {
			holds.release(project);
			project = null;
		}
	}
}
