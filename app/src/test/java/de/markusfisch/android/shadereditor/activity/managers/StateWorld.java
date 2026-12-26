package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Looper;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Consumer;

import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
import de.markusfisch.android.shadereditor.project.BeforeStates;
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

	// A view whose shader has settled and remembers.
	public static final class View extends ShaderViewManager {
		// The constructor does not run: see fake().
		List<StateListener> asked;
		boolean remembers;
		byte[] thumbnail;
		// The picture cannot be read back; a change of the state ends when
		// done runs; the thumbnail comes when callback is told.
		boolean fail;
		boolean hold;
		boolean late;
		Runnable done;
		ShaderEngine.ThumbnailCallback callback;
		List<ShaderState> from;
		List<ShaderEngine.Started> started;
		int undone;
		// What keep=yes marks in what runs.
		Set<String> marked;

		private View() {
			super(null, null, null, null);
		}

		@Override
		public void takeState(@NonNull StateListener listener) {
			asked.add(listener);
		}

		@Override
		public void startFrom(@NonNull ShaderState state,
				@NonNull ShaderEngine.Started listener) {
			from.add(state);
			started.add(listener);
		}

		@NonNull
		@Override
		Set<String> keptNames(@NonNull Keep keep) {
			return marked;
		}

		@Override
		void undoRestart() {
			++undone;
		}

		@Override
		void onKept(@NonNull Keep keep, @NonNull KeptWork work,
				@NonNull Consumer<IOException> done) {
			IOException problem = null;
			try {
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
			return new RunningPasses(List.of(), remembers);
		}

		// The frame that was waited for is drawn.
		void gives(@Nullable ShaderState state) {
			asked.get(asked.size() - 1).onState(state, null, null);
		}

		void refuses(@NonNull StateRefused refused) {
			asked.get(asked.size() - 1).onState(null, refused, null);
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
		view.asked = new ArrayList<>();
		view.remembers = true;
		view.from = new ArrayList<>();
		view.started = new ArrayList<>();
		view.marked = Set.of();
		ReflectionHelpers.setField(states(), "view", view);
		ReflectionHelpers.setField(opening(), "view", view);
		ReflectionHelpers.setField(field(library(), "keptStates"), "view",
				view);
	}

	// What Save a copy asks for is counted and not done: how a copy is made
	// is another test's.
	int[] copies() {
		int[] copies = {0};
		ReflectionHelpers.setField(file(), "listener",
				Proxy.newProxyInstance(getClass().getClassLoader(),
						new Class<?>[]{ProjectFile.Listener.class},
						(proxy, method, args) -> {
							if (method.getName().equals("onSaveCopy")) {
								++copies[0];
							}
							return null;
						}));
		return copies;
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

	LibraryScreen library() {
		return field(screen.get(), "screen");
	}

	StateActions states() {
		return field(library(), "states");
	}

	StateOpening opening() {
		return field(states(), "opening");
	}

	// The states of the shader that runs, the one opened in last and all.
	BeforeStates kept() {
		return new Projects(screen.get()).before(
				file().getProject().id());
	}

	// What the dialog over the screen says, or null.
	String refusal() {
		AlertDialog says = field(opening(), "says");
		return says != null && says.isShowing()
				? says.<TextView>findViewById(android.R.id.message).getText()
						.toString() : null;
	}

	String said() {
		return states().answer();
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

	// The key of dir, opened as a folder from elsewhere.
	String openFolder(File dir) {
		Projects.Opened[] got = {null};
		new Projects(screen.get()).openDirectory(dir, opened ->
				got[0] = opened);
		until(() -> got[0] != null);
		String key = got[0].project().id();
		got[0].project().close();
		work();
		return key;
	}

	void write(String path, String text) throws IOException {
		write(path, text.getBytes(StandardCharsets.UTF_8));
	}

	void write(String path, byte[] bytes) throws IOException {
		File file = new File(library, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), bytes);
	}

	// The names in a folder of the library that end so.
	List<String> named(String folder, String end) {
		List<String> names = new ArrayList<>();
		String[] all = new File(library, folder).list();
		for (String name : all != null ? all : new String[0]) {
			if (name.endsWith(end)) {
				names.add(name);
			}
		}
		Collections.sort(names);
		return names;
	}

	byte[] read(String path) throws IOException {
		return Files.readAllBytes(new File(library, path).toPath());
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
