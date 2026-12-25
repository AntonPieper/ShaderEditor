package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.opengl.GLSurfaceView;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowGLSurfaceView;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// What a person sees while typing a statement letter by letter, on the
// whole screen with a driven clock and a driver that refuses half a
// statement.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h823dp-port-xhdpi", shadows = {
		TypingCalmTest.EventsRun.class, TypingCalmTest.Keyboard.class})
public class TypingCalmTest {
	@Implements(GLSurfaceView.class)
	public static class EventsRun extends ShadowGLSurfaceView {
		@Implementation
		protected void queueEvent(Runnable event) {
			event.run();
		}
	}

	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open = true;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private static final String TEXT = """
			precision mediump float;
			uniform vec2 resolution;

			void main() {
				vec2 uv = gl_FragCoord.xy / resolution;
			\t
				gl_FragColor = vec4(uv, 0.5, 1.0);
			}
			""";
	private static final String STATEMENT =
			"float glow = smoothstep(0.1, 0.4, length(uv));";

	// As glslang words them: a word it does not know where it stands,
	// else what a missing end makes of the next line.
	private static final class Driver extends FakeGlDevice {
		// Builds asked of the driver, and the last one's line.
		// Whose lines its errors are.
		String file = "glow.frag";
		int asked;
		String built = "";

		@NonNull
		@Override
		GlProgramBuildResult createProgram(@NonNull String vertexSource,
				@Nullable SourceMap vertexSourceMap,
				@NonNull String fragmentSource,
				@Nullable SourceMap fragmentSourceMap,
				@NonNull List<String> caught) {
			Matcher typed = Pattern.compile(
					"resolution;\n\t([^\n]*)\n").matcher(fragmentSource);
			String line = typed.find() ? typed.group(1).trim() : "";
			long open = line.chars().filter(c -> c == '(').count() -
					line.chars().filter(c -> c == ')').count();
			++asked;
			built = line;
			if (line.isEmpty() || line.endsWith(";") && open == 0) {
				return super.createProgram(vertexSource, vertexSourceMap,
						fragmentSource, fragmentSourceMap, caught);
			}
			Matcher word = Pattern.compile("[A-Za-z_]+$").matcher(line);
			boolean unknown = word.find() && !word.group().matches(
					"float|glow|smoothstep|length|uv");
			return GlProgramBuildResult.failure(List.of(
					new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
							unknown
									? "'" + word.group() +
											"' : undeclared identifier"
									: "'gl_FragColor' : syntax error",
							ProjectPath.of(file),
							unknown ? 6 : 7)));
		}
	}

	// One thing on the screen: how often it came, and when first.
	private static final class Seen {
		int came;
		int went;
		// Letters typed when it came first.
		int letter = -1;
		private String now = "";
		// How often it said something else while it stayed.
		int changed;

		void see(String text, int letters) {
			if (now.isEmpty() && !text.isEmpty()) {
				++came;
				if (letter < 0) {
					letter = letters;
				}
			} else if (!now.isEmpty() && text.isEmpty()) {
				++went;
			} else if (!now.equals(text)) {
				++changed;
			}
			now = text;
		}

		@NonNull
		@Override
		public String toString() {
			return came == 0 ? "-" : came + "x at " + letter +
					(changed > 0 ? ", " + changed + " new texts" : "") +
					", gone " + went;
		}
	}

	private record Run(Seen row, Seen line, Seen fails, Seen message,
			int pictures, long pictureAfter) {
		@NonNull
		@Override
		public String toString() {
			return row + " | " + line + " | " + fails + " | " + message +
					" | " + pictures + " at +" + pictureAfter + " ms";
		}
	}

	@After
	public void keyboardIsBack() {
		Keyboard.open = true;
	}

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private ShaderEngine engine;
	private Driver driver;
	private int drawn;

	// Pauses between letters, or between words with 100 ms between letters.
	@Test
	public void halfAStatementShowsAsMuchAsWithTheDelayOfBefore()
			throws Exception {
		start();
		for (boolean words : new boolean[]{false, true}) {
			for (int pause : new int[]{150, 300, 500, 800, 1200}) {
				Run before = type(1000, pause, words);
				Run now = type(400, pause, words);
				String at = (words ? "words " : "letters ") + pause;
				// "TABLE" rows, for who reads the report of the test.
				System.out.println("| " + at + " | 1000 | " + before +
						" |\n| " + at + " | 400 | " + now + " |");
				// Under the rest nothing shows at all, over it the error
				// comes once and goes once, at both.
				for (Run run : new Run[]{before, now}) {
					for (Seen seen : new Seen[]{run.row, run.line,
							run.fails, run.message}) {
						assertEquals(at, pause > 1000 ? 1 : 0, seen.came);
						assertEquals(at, seen.came, seen.went);
					}
				}
				assertEquals(at, 1000, before.pictureAfter);
				assertEquals(at, 400, now.pictureAfter);
			}
		}
	}

	@Test
	public void anErrorThatIsThereChangesAtOnce() throws Exception {
		start();
		type(400, 100, false);
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.commitText("x", 1);
		pass(950);
		assertEquals("", row());
		pass(100);
		String first = row();
		assertTrue(first, first.contains("'x' : undeclared"));
		// Its words change 400 ms after a letter, its success too.
		keyboard.commitText("y", 1);
		pass(450);
		assertTrue(row(), row().contains("'xy' : undeclared"));
		keyboard.deleteSurroundingText(2, 0);
		pass(450);
		assertEquals("", row());
		// The next one is new again, and waits.
		keyboard.commitText("x", 1);
		pass(450);
		assertEquals("", row());
	}

	// An unused global: the engine reads that warning after the picture, and
	// a build that fails does not. While its error waits, the last one read
	// still stands.
	private static final String WARNED = TEXT.replace(
			"uniform vec2 resolution;\n",
			"uniform vec2 resolution; float open_;\n")
			.replace("0.5, 1.0", "open_, 1.0");

	@Test
	public void aWarningStandsWhileHalfAStatementFailsUnseen()
			throws Exception {
		start();
		InputConnection keyboard = put(WARNED);
		LineMarks marks = ReflectionHelpers.getField(editor(), "marks");
		assertEquals(ProjectDiagnostic.Severity.WARNING, marks.severity(1));
		code().openRow(1);
		for (char letter : STATEMENT.toCharArray()) {
			keyboard.commitText(String.valueOf(letter), 1);
			for (int ms = 0; ms < 500; ms += 50) {
				pass(50);
				assertEquals(ProjectDiagnostic.Severity.WARNING,
						marks.severity(1));
				assertEquals(1, marks.open());
			}
		}
	}

	// Of a file that is read, so that only a message says it.
	@Test
	public void aWarningIsNotToldAgainAfterHalfAStatement() throws Exception {
		// With a keyboard of its own the bar stands while one types.
		Keyboard.open = false;
		start();
		write("lib.glsl", "float open_;\n");
		InputConnection keyboard = put(TEXT.replace(
				"uniform vec2 resolution;\n",
				"uniform vec2 resolution;\n#include \"lib.glsl\"\n")
				.replace("0.5, 1.0", "open_, 1.0"));
		int told = 0;
		boolean shows = !shown("open_").isEmpty();
		for (int n = 0; n < 3; ++n) {
			for (char letter : ("float g" + n + " = 1.0;").toCharArray()) {
				keyboard.commitText(String.valueOf(letter), 1);
				int wait = letter == ' ' ? 500 : letter == ';' ? 6000 : 200;
				for (int ms = 0; ms < wait; ms += 50) {
					pass(50);
					boolean now = !shown("open_").isEmpty();
					told += now && !shows ? 1 : 0;
					shows = now;
				}
			}
		}
		assertEquals(0, told);
	}

	// Typed in place of the text, built and at rest, with the caret in the
	// empty line.
	private InputConnection put(String text) {
		setDelay("400");
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(0, code().getDocument().text().length());
		keyboard.commitText(text, 1);
		keyboard.setSelection(text.indexOf("\t\n") + 1,
				text.indexOf("\t\n") + 1);
		for (int i = 0; i < 40; ++i) {
			pass(250);
		}
		return keyboard;
	}

	// The error that waits is of the shader left, and so is the one told
	// before: neither holds for the shader opened, whose own error is told
	// without a wait, as nobody typed in it.
	@Test
	public void anotherShaderHasNothingOfTheOneBefore() throws Exception {
		start();
		write("other.frag", TEXT.replace("\t\n", "\tother\n"));
		write("clean.frag", TEXT);
		type(400, 100, false);
		code().onCreateInputConnection(new EditorInfo()).commitText("x", 1);
		pass(450);
		assertEquals("", row());

		open("other.frag");
		int waited = 0;
		while (row().isEmpty() && waited < 500) {
			pass(10);
			waited += 10;
		}
		assertTrue(waited + " ms: " + row(),
				row().contains("'other' : undeclared"));
		for (int ms = 0; ms < 2000; ms += 50) {
			pass(50);
			assertTrue(row(), row().contains("'other'"));
			assertFalse(shown("'x'"), shown("'x'").length() > 0);
		}

		// An error told there is not one of the next, also while that one
		// still builds: its first is new, and waits.
		open("clean.frag");
		for (int ms = 0; ms < 500; ms += 50) {
			prepare(50);
		}
		assertEquals(TEXT, code().getDocument().text().toString());
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(TEXT.indexOf("\t\n") + 1,
				TEXT.indexOf("\t\n") + 1);
		keyboard.commitText("x", 1);
		for (int ms = 0; ms < 500; ms += 50) {
			prepare(50);
		}
		pass(50);
		assertEquals("", row());
		pass(500);
		assertTrue(row(), row().contains("'x' : undeclared"));
	}

	// Back and a turn pause the screen first.
	@Test
	public void anErrorThatWaitsDoesNotReachAScreenThatIsGone()
			throws Exception {
		start();
		setDelay("400");
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(TEXT.indexOf("\t\n") + 1,
				TEXT.indexOf("\t\n") + 1);
		pass(5000);
		keyboard.commitText("x", 1);
		pass(450);
		LineMarks marks = ReflectionHelpers.getField(editor(), "marks");
		screen.pause();
		prepare(2000);
		assertEquals(0, marks.errorLines().length);
		assertEquals("", shown("Line "));
	}

	// Where only Run builds, what it brings is told at once.
	@Test
	public void afterRunTheErrorIsToldAtOnce() throws Exception {
		start();
		setDelay(Preferences.ONLY_WITH_RUN);
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(TEXT.indexOf("\t\n") + 1,
				TEXT.indexOf("\t\n") + 1);
		keyboard.commitText("x", 1);
		pass(100);
		ReflectionHelpers.callInstanceMethod((Object) ReflectionHelpers
				.getField(screen.get(), "screen"), "run");
		pass(50);
		assertTrue(row(), row().contains("'x' : undeclared"));
	}

	private static void write(String name, String text) throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private void open(String name) {
		driver.file = name;
		Object library = ReflectionHelpers.getField(screen.get(), "screen");
		ReflectionHelpers.callInstanceMethod((Object) ReflectionHelpers
				.getField(library, "files"), "open",
				ReflectionHelpers.ClassParameter.from(String.class,
						new Projects(screen.get()).libraryKey()),
				ReflectionHelpers.ClassParameter.from(ProjectPath.class,
						ProjectPath.of(name)),
				ReflectionHelpers.ClassParameter.from(boolean.class, false));
	}

	private void setDelay(String delay) {
		PreferenceManager.getDefaultSharedPreferences(screen.get()).edit()
				.putString(Preferences.RUN, delay)
				.commit();
		ShaderEditorApp.preferences.update(screen.get());
		ReflectionHelpers.callInstanceMethod(editor(), "applySettings",
				ReflectionHelpers.ClassParameter.from(Preferences.class,
						ShaderEditorApp.preferences));
	}

	private String row() {
		LineMarks marks = ReflectionHelpers.getField(editor(), "marks");
		int open = marks.open();
		return open < 0 ? "" : open + " " + marks.messages(open);
	}

	private Run type(int delay, int pause, boolean words) {
		setDelay(String.valueOf(delay));
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(0, code().getDocument().text().length());
		keyboard.commitText(TEXT, 1);
		int at = TEXT.indexOf("\t\n") + 1;
		keyboard.setSelection(at, at);
		pass(10_000);

		var row = new Seen();
		var line = new Seen();
		var fails = new Seen();
		var message = new Seen();
		int program = program();
		int pictures = 0;
		long pictureAfter = -1;
		int last = STATEMENT.length() - 1;
		for (int i = 0; i <= last; ++i) {
			keyboard.commitText(String.valueOf(STATEMENT.charAt(i)), 1);
			int wait = i == last ? 5000
					: !words ? pause
					: " (,".indexOf(STATEMENT.charAt(i)) >= 0 ? pause : 100;
			for (int ms = 0; ms < wait; ms += 50) {
				pass(50);
				row.see(row(), i + 1);
				int[] lines = ((LineMarks) ReflectionHelpers.getField(
						editor(), "marks")).errorLines();
				line.see(lines.length == 0 ? "" : String.valueOf(lines[0]),
						i + 1);
				fails.see(shown(screen.get().getString(R.string.bar_fails)),
						i + 1);
				message.see(shown("Line "), i + 1);
				if (program() != program) {
					program = program();
					++pictures;
					pictureAfter = i == last ? ms + 50 : -1;
				}
			}
		}
		assertTrue(code().getDocument().text().toString(),
				code().getDocument().text().toString()
						.contains("\t" + STATEMENT + "\n"));
		return new Run(row, line, fails, message, pictures, pictureAfter);
	}

	// A shader slower than the pauses keeps the thread that draws busy: what
	// waits for it is replaced, so it builds once, the newest.
	@Test
	public void buildsDoNotPileUpBehindASlowOne() throws Exception {
		start();
		setDelay("400");
		InputConnection keyboard = code().onCreateInputConnection(
				new EditorInfo());
		keyboard.setSelection(TEXT.indexOf("\t\n") + 1,
				TEXT.indexOf("\t\n") + 1);
		pass(5000);
		int asked = driver.asked;
		for (String letter : new String[]{"a", "b", "c", "d"}) {
			keyboard.commitText(letter, 1);
			// The delay passes and the build is offered, but not taken.
			for (int ms = 0; ms < 500; ms += 50) {
				prepare(50);
			}
		}
		assertEquals(asked, driver.asked);
		pass(50);
		assertEquals(asked + 1, driver.asked);
		assertEquals("abcd", driver.built);
	}

	// The clock goes on, and every thread does what it was given.
	private void pass(long millis) {
		prepare(millis);
		var main = Shadows.shadowOf(Looper.getMainLooper());
		for (int i = 0; i < 2; ++i) {
			engine.drawFrame();
			main.idle();
			Screens.finish(queue());
			main.idle();
		}
	}

	// All but the thread that draws.
	private void prepare(long millis) {
		var main = Shadows.shadowOf(Looper.getMainLooper());
		main.idleFor(Duration.ofMillis(millis));
		for (int i = 0; i < 2; ++i) {
			Screens.finish(queue());
			main.idle();
		}
	}

	private static ExecutorService queue() {
		return ReflectionHelpers.getStaticField(Projects.class, "QUEUE");
	}

	// The newest program that drew: names only go up.
	private int program() {
		for (FakeGlDevice.Draw draw : driver.draws) {
			drawn = Math.max(drawn, draw.program());
		}
		driver.draws.clear();
		return drawn;
	}

	// The text in sight that starts with or holds what, "" for none.
	private String shown(String what) {
		var found = new ArrayList<String>();
		find(screen.get().getWindow().getDecorView(), what, found);
		return String.join(",", found);
	}

	private static void find(View view, String what, List<String> found) {
		if (view.getVisibility() != View.VISIBLE) {
			return;
		}
		if (view instanceof TextView text &&
				text.getText().toString().contains(what)) {
			found.add(text.getText().toString());
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				find(group.getChildAt(i), what, found);
			}
		}
	}

	private Object editor() {
		Object fragment = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		return ReflectionHelpers.getField(fragment, "editor");
	}

	private CodeView code() {
		EditorFragment editor = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		return editor.findableCode();
	}

	private void start() throws Exception {
		write("glow.frag", TEXT);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		ShaderView view = screen.get().findViewById(R.id.preview);
		driver = new Driver();
		engine = new ShaderEngine(ReflectionHelpers.getField(view.getEngine(),
				"host"), driver);
		ReflectionHelpers.setField(engine, "listener", ReflectionHelpers
				.getField(view.getEngine(), "listener"));
		ReflectionHelpers.setField(view, "engine", engine);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		Projects projects = new Projects(screen.get());
		Screens.until("the library", () -> projects.libraryKey() != null);
		open("glow.frag");
		Screens.until("the file is shown", () -> code() != null &&
				code().getDocument().text().toString().equals(TEXT));
		code().requestFocus();
	}
}
