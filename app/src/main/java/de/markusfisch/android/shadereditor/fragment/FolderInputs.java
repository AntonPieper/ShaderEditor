package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * What the pages of Add uniform/texture that list files of the folder
 * share: the file edited, and the files beside and below it, then
 * beside and below its folder's parent and so on to the root, each
 * once, found with a bound, off the main thread. What is known of a
 * file is read only when its row is on screen, on {@link #reader}.
 * Created in a view, closed with it; every callback is on the main
 * thread and only while it is open.
 */
final class FolderInputs {
	/** As Go to file: more names fill a small heap. */
	private static final int MOST = 50_000;

	/** Picks the files a page lists from a folder's listing. */
	interface Choose {
		List<ProjectPath> from(List<OpenProject.Item> items);
	}

	interface Running {
		/** The shader that runs, and its text now. */
		void onRunning(@NonNull OpenProject project,
				@NonNull ProjectPath running, @NonNull String text);
	}

	/** What the walk finds. */
	interface Listener {
		/** More files of the folder, as the page chose them. */
		void onFound(@NonNull List<ProjectPath> files);

		/**
		 * Nothing more will come, or none can: why, in the user's words,
		 * when no file was found.
		 */
		void onNone(@NonNull String why);
	}

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Context context;
	private final Projects projects;
	private final String key;
	private final ProjectPath file;
	// Where the paths in its text start.
	private final ProjectPath edited;
	// The sampler that gets the input, null for a new one.
	@Nullable
	private final String sampler;
	private final ExecutorService walk = Executors.newSingleThreadExecutor();
	private final ExecutorService reader = Executors.newSingleThreadExecutor();
	// Known once the file is loaded.
	private String text;
	private Set<ProjectPath> already = Set.of();
	private ShaderInputs inputs;
	private OpenProject project;
	// What was handed out, each to be closed: the screen below may go first.
	private final List<OpenProject> held = new ArrayList<>();

	/** Whether intent is of a file of a folder: then there is a walk. */
	static boolean of(@NonNull Intent intent) {
		return intent.hasExtra(AddUniformActivity.PROJECT);
	}

	FolderInputs(@NonNull Context context, @NonNull Intent intent) {
		this.context = context;
		key = intent.getStringExtra(AddUniformActivity.PROJECT);
		file = ProjectPath.of(intent.getStringExtra(
				AddUniformActivity.FILE));
		edited = HalfUpdate.place(file);
		sampler = intent.getStringExtra(AddUniformActivity.INPUT_FOR);
		projects = new Projects(context);
	}

	/** The library, where its textures became files; null elsewhere. */
	@Nullable
	Library library() {
		return projects.isLibrary(key) ? projects.library() : null;
	}

	/**
	 * Load the file edited and walk the rings of its folder outward to
	 * the root; choose picks, off the main thread, which files of a
	 * folder's listing the page lists. With no choose the page lists no
	 * file: once the file edited is known to be a shader of a folder,
	 * the listener is told of none at all and there is no walk.
	 */
	void open(@Nullable Choose choose, @NonNull Listener listener) {
		ExecutorService walk = this.walk;
		look(found -> {
			if (found != null && !walk.isShutdown()) {
				found.load(file, ProjectStore.UNKNOWN, problem -> {
					if (!walk.isShutdown()) {
						list(found, choose, listener);
					}
				});
			} else if (!walk.isShutdown()) {
				listener.onNone(context.getString(R.string.inputs_unread));
			}
		});
	}

	/** Tell done of the shader that runs, if the folder has one. */
	void running(@NonNull Running done) {
		ExecutorService walk = this.walk;
		look(found -> {
			ProjectPath running = found != null ? found.running() : null;
			if (running == null || walk.isShutdown()) {
				return;
			}
			found.load(running, ProjectStore.UNKNOWN, problem -> {
				Document document = found.document(running);
				if (document != null && !walk.isShutdown()) {
					done.onRunning(found, running,
							document.text().toString());
				}
			});
		});
	}

	// then gets the project, open until close(), or null.
	private void look(@NonNull Consumer<OpenProject> then) {
		projects.look(key, opened -> {
			OpenProject found = opened.project();
			if (found != null) {
				found.hold();
				held.add(found);
			}
			then.accept(found);
			if (walk.isShutdown()) {
				letGo();
			}
		});
	}

	private void letGo() {
		for (OpenProject one : held) {
			one.close();
		}
		held.clear();
	}

	private void list(@NonNull OpenProject project,
			@NonNull Choose choose,
			@NonNull Listener listener) {
		Document document = project.document(file);
		if (document == null) {
			listener.onNone(context.getString(R.string.inputs_unread));
			return;
		}
		text = document.text().toString();
		String name = edited.getFileName();
		if (!InsertTexture.Target.of(project, file, text).isShader()) {
			listener.onNone(context.getString(R.string.inputs_not_shader,
					name));
			return;
		} else if (project.isSingleFile()) {
			listener.onNone(context.getString(R.string.inputs_single_file,
					name));
			return;
		}
		this.project = project;
		// Replace: what another input reads can be read here too, as when
		// two are swapped.
		String replaced = sampler != null
				? AttachInput.path(text, sampler)
				: null;
		ProjectPath now = replaced != null
				? ProjectPath.resolve(edited, replaced).value()
				: null;
		already = now != null
				? Set.of(now)
				: InsertTexture.inputs(text, edited, false);
		inputs = ShaderInputs.of(project);
		if (choose == null) {
			listener.onFound(List.of());
			return;
		}
		ProjectPath folder = ShaderInputs.folder(edited);
		String in = folder != null
				? folder.getFileName()
				: project.name() != null
				? project.name()
				: UserFilesProvider.TITLE;
		ExecutorService walk = this.walk;
		walk.execute(() -> {
			int[] read = {0};
			boolean[] unread = {false};
			project.walkOutward(folder, listed -> {
				List<ProjectPath> files = choose.from(listed.items());
				post(walk, () -> listener.onFound(files));
				unread[0] |= listed.problem() != null;
				read[0] += listed.items().size();
				return read[0] < MOST && !walk.isShutdown();
			});
			post(walk, () -> listener.onNone(unread[0]
					? context.getString(R.string.inputs_unread)
					: context.getString(R.string.inputs_none, in)));
		});
	}

	/** Run task on the main thread, while executor's view is there. */
	void post(@NonNull ExecutorService executor, @NonNull Runnable task) {
		handler.post(() -> {
			if (!executor.isShutdown()) {
				task.run();
			}
		});
	}

	/** Reads what a row on screen shows, one task at a time. */
	ExecutorService reader() {
		return reader;
	}

	ProjectPath edited() {
		return edited;
	}

	/** The text of the file edited when the page opened. */
	String text() {
		return text;
	}

	/** The files the file edited reads already; in Replace the one replaced. */
	Set<ProjectPath> already() {
		return already;
	}

	/** Null until the file edited is known to be a shader of a folder. */
	@Nullable
	ShaderInputs inputs() {
		return inputs;
	}

	/** Null until the file edited is known to be a shader of a folder. */
	@Nullable
	OpenProject project() {
		return project;
	}

	ProjectSessions sessions() {
		return projects.sessions();
	}

	@Nullable
	Previews previews() {
		return projects.previews(key);
	}

	void close() {
		walk.shutdownNow();
		reader.shutdownNow();
		letGo();
	}
}
