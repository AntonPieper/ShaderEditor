package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// The main screen with shaders that remember, for tests of their states. No
// shader draws here: what the view is asked for, the test answers.
final class StateWorld extends ExternalResource {
	// More than any chain of the app's work is long.
	private static final int ROUNDS = 100;
	static final String PAST = "#pragma se input self frame=previous\n" +
			"uniform sampler2D self;\n" +
			"void main() { gl_FragColor = texture2D(self, vec2(0.0)); }\n";

	// A view whose shader has settled.
	public static final class View extends ShaderViewManager {
		// The constructor does not run: see fake().
		byte[] thumbnail;
		// The picture cannot be read back; a change of the state ends when
		// done runs; the thumbnail comes when callback is told.
		boolean fail;
		// What cannot be written for lack of room takes so many bytes.
		long noRoom;
		boolean hold;
		boolean late;
		Runnable done;
		ShaderEngine.ThumbnailCallback callback;
		int undone;
		int restarted;
		// What the way back asked to see last.
		Map<String, byte[]> previewed;
		// What keep=yes marks in what runs.
		Set<String> marked;

		private View() {
			super(null, null, null, null);
		}

		@NonNull
		@Override
		Set<String> keptNames(@NonNull Keep keep) {
			return marked;
		}

		// The way back holds the picture, and what it shows is only noted:
		// nothing draws here.
		@Override
		void setHeld(boolean held) {
		}

		@Override
		void preview(@NonNull Keep keep, @Nullable Map<String, byte[]> picture,
				@NonNull Runnable done, @NonNull Runnable ended) {
			previewed = picture;
			done.run();
		}

		@Override
		void endPreview() {
		}

		@Override
		void undoRestart() {
			++undone;
		}

		@Override
		void restartAnyway() {
			++restarted;
		}

		@Override
		void onKept(@NonNull Keep keep, @NonNull KeptWork work,
				@NonNull Consumer<IOException> done) {
			IOException problem = null;
			try {
				if (noRoom > 0) {
					throw new KeptStore.NoRoom(noRoom);
				}
				if (fail) {
					throw new IOException("cannot be read back");
				}
				work.run();
			} catch (IOException e) {
				problem = e;
			}
			IOException why = problem;
			if (hold) {
				this.done = () -> done.accept(why);
				return;
			}
			done.accept(why);
		}

		@Override
		public void requestThumbnail(
				@NonNull ShaderEngine.ThumbnailCallback callback) {
			if (late) {
				this.callback = callback;
				return;
			}
			callback.onThumbnail(thumbnail);
		}

		@Override
		public boolean showsPicture() {
			return true;
		}

		@Override
		public boolean hasShaderSettled() {
			return true;
		}

		@NonNull
		@Override
		public RunningPasses passes() {
			return new RunningPasses(List.of());
		}
	}

	private final Screens screens = new Screens();
	private ActivityController<MainActivity> screen;
	File library;
	View view;

	@Override
	protected void before() throws IOException {
		ReflectionHelpers.callInstanceMethod(screens, "before");
		library = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		write("Pond/main.frag", PAST);
		write("Sea/main.frag", PAST);
	}

	@Override
	protected void after() {
		ReflectionHelpers.callInstanceMethod(screens, "after");
	}

	// Shows the shader at path of the library, which runs.
	void start(String path) {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		fake();
		open(path);
	}

	// The bar says no longer that it builds.
	void built() {
		Screens.built(screen);
	}

	void turn() {
		screen.recreate();
		fake();
	}

	private void fake() {
		try {
			var unsafe = Class.forName("sun.misc.Unsafe")
					.getDeclaredField("theUnsafe");
			unsafe.setAccessible(true);
			Object made = unsafe.get(null);
			view = (View) made.getClass().getMethod("allocateInstance",
					Class.class).invoke(made, View.class);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
		view.marked = Set.of();
		ReflectionHelpers.setField(undo(), "view", view);
		ReflectionHelpers.setField(field(library(), "keptStates"), "view",
				view);
	}

	// Android ends the process and brings the screen back from what it saved.
	void restore() {
		var saved = new android.os.Bundle();
		screen.pause().stop().saveInstanceState(saved).destroy();
		screen = screens.build(MainActivity.class).create(saved).start()
				.restoreInstanceState(saved).postCreate(saved).resume()
				.visible();
		fake();
		work();
	}

	// Behind another app, and in front again.
	void leave() {
		screen.pause().stop();
	}

	void comeBack() {
		screen.restart().start().resume();
	}

	MainActivity activity() {
		return screen.get();
	}

	RestartUndo undo() {
		return field(library(), "undo");
	}

	LibraryScreen library() {
		return field(screen.get(), "screen");
	}

	ProjectFile file() {
		return library().open() instanceof ProjectFile file ? file : null;
	}

	String shown() {
		return file() != null ? file().getPath().toString() : null;
	}

	void open(String name) {
		open(file().getProject().id(), name);
	}

	void open(String key, String name) {
		ProjectPath path = ProjectPath.of(name);
		ProjectFileManager files = field(library(), "files");
		files.open(key, path, false);
		until(() -> key.equals(files.key()) && name.equals(shown()) &&
				path.equals(file().getProject().running()));
		work();
	}

	void write(String path, String text) throws IOException {
		write(path, text.getBytes(StandardCharsets.UTF_8));
	}

	void write(String path, byte[] bytes) throws IOException {
		File file = new File(library, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), bytes);
	}

	void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
	}

	// Waits for what is wanted: not all of the app's work is done by the
	// threads a round waits for, so a count of rounds would not do.
	void until(BooleanSupplier done) {
		Screens.until("the screen", () -> {
			round();
			return done.getAsBoolean();
		});
	}

	private static void round() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}
}
