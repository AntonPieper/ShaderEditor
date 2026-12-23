package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.syntax.BundledShaders;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.syntax.Tokens;

public class AnalysisTest {
	private static final Syntax GLSL = GlslSyntax.INSTANCE;

	@Test
	public void analysesTheWholeTextForItsRevision() {
		Analysis analysis = Analysis.of(GLSL, Text.of(
				"struct Ray { vec3 o; };\nRay\nr;\nfloat f() { return 1.; }"),
				7, Analysis.NONE);
		assertEquals(7, analysis.revision());
		assertEquals(Map.of("Ray", Style.TYPE), analysis.names());
		assertEquals(List.of("Ray", "r", "f"), names(analysis));
	}

	@Test
	public void readsLineByLineAsTheWholeTextWouldBeRead()
			throws IOException {
		List<String> texts = new ArrayList<>(BundledShaders.read().values());
		String[] fragments = {"#if 0\n", "#else\n", "#endif\n", "#define ",
				"struct ", "uniform ", "float ", "Ray ", "x", "(", ")", "{",
				"}", "[", "]", ";", ",", "=", "/*", "*/", "//", "\n", "\r\n",
				"\\\n", " "};
		Random random = new Random(5);
		for (int n = 0; n < 5000; ++n) {
			StringBuilder sb = new StringBuilder();
			for (int i = random.nextInt(40); i-- > 0; ) {
				sb.append(fragments[random.nextInt(fragments.length)]);
			}
			texts.add(sb.toString());
		}
		for (String text : texts) {
			Text document = Text.of(text);
			Analysis analysis = Analysis.of(GLSL, document, 0, Analysis.NONE);
			// The text as the document holds it, with its line ends.
			text = document.toString();
			List<Knowledge.Symbol> declarations =
					GlslKnowledge.of(text).symbols();
			assertEquals(text, declarations,
					analysis.knowledge().symbols());
			assertEquals(text, GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE).colours(),
					analysis.names());
		}
	}

	@Test
	public void keepsNeitherTheTextNorItsTokens() {
		for (Field field : Analysis.class.getDeclaredFields()) {
			Class<?> type = field.getType();
			assertFalse(field.getName(), type.isArray() ||
					CharSequence.class.isAssignableFrom(type) ||
					Text.class.isAssignableFrom(type) ||
					Tokens.class.isAssignableFrom(type));
		}
	}

	@Test
	public void aLineOfAnyLengthCostsNoNameOfTheOthers() {
		String text = "uniform float a;\nfloat y = 1.0" +
				" + 1.0".repeat(30_000) + ";\n" + "\n".repeat(20_000) + "/*" + " ".repeat(200_000) + "*/" +
				"struct A { int b; };\n";
		Analysis analysis = Analysis.of(GLSL, Text.of(text), 1,
				Analysis.NONE);
		assertEquals(List.of("a", "y", "A"), names(analysis));
		assertEquals(Map.of("A", Style.TYPE), analysis.names());
	}

	@Test
	public void aTextInOneLineDeclaresWhatItDoesInMany() {
		String lines = "struct A { int b; };\n" +
				"uniform float a; /* of a */\nA c;\n".repeat(2000);
		Analysis many = Analysis.of(GLSL, Text.of(lines), 0, Analysis.NONE);
		Analysis one = Analysis.of(GLSL, Text.of(lines.replace('\n', ' ')),
				0, Analysis.NONE);
		assertEquals(4001, names(one).size());
		assertEquals(names(many), names(one));
		assertEquals(many.names(), one.names());
		assertEquals("of a", one.knowledge().symbols().get(3).documentation());
	}

	@Test
	public void keepsTheNamesWhileTheyStayTheSame() {
		Analysis first = Analysis.of(GLSL, Text.of("struct A { int a; };"), 0,
				Analysis.NONE);
		Analysis second = Analysis.of(GLSL, Text.of("struct A { int b; };"), 1,
				first);
		assertSame(first.names(), second.names());
		Analysis third = Analysis.of(GLSL, Text.of("struct B { int b; };"), 2,
				second);
		assertEquals(Map.of("B", Style.TYPE), third.names());
	}

	@Test
	public void analysesAfterTheDelaySinceTheLastChange() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		List<Analysis> results = new ArrayList<>();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, 50,
				Runnable::run, main, results::add, () -> main.now,
				AnalysisTest::analyse);
		main.advance(0);
		assertEquals(1, results.size());
		document.replace(0, 0, Text.of("x"));
		main.advance(40);
		document.replace(0, 0, Text.of("y"));
		main.advance(40);
		assertEquals(1, results.size());
		main.advance(10);
		assertEquals(2, results.size());
		assertEquals(2, results.get(1).revision());
		assertEquals(results.get(1), scheduler.latest());
		document.select(1, 1);
		main.advance(100);
		assertEquals(2, results.size());
	}

	// A version that is news reads the text again, and an edit after it
	// keeps it.
	@Test
	public void readsAgainInTheVersionToldAndKeepsIt() {
		Document document = new Document(Text.of(
				"void f(int i) { switch (i) { case 0: break; } }"));
		Main main = new Main();
		List<Analysis> results = new ArrayList<>();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, 50,
				Runnable::run, main, results::add, () -> main.now,
				AnalysisTest::analyse);
		main.advance(0);
		assertNotNull(GlslSyntax.tree(scheduler.latest().reading())
				.firstError());
		scheduler.setVersion(300);
		main.advance(0);
		assertEquals(2, results.size());
		assertNull(GlslSyntax.tree(scheduler.latest().reading())
				.firstError());
		scheduler.setVersion(300);
		main.advance(100);
		assertEquals(2, results.size());
		document.replace(0, 0, Text.of("float a;\n"));
		main.advance(50);
		assertEquals(3, results.size());
		assertNull(GlslSyntax.tree(scheduler.latest().reading())
				.firstError());
	}

	// How much of the text the latest analysis's text begins with,
	// while the two differ in characters that open or close no scope or
	// the caret is before the difference.
	@Test
	public void tellsWhereTheTextStoppedBeingTheAnalysedOne() {
		Document document = new Document(Text.of("float a;\nfloat b;"));
		Main main = new Main();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, 50,
				Runnable::run, main, analysis -> {
		}, () -> main.now, AnalysisTest::analyse);
		main.advance(0);
		assertEquals(Syntax.CURRENT, scheduler.alike());
		document.replace(4, 5, Text.of("o"));
		document.replace(3, 3, Text.of("x"));
		document.replace(5, 5, Text.of("_9"));
		document.select(7, 7);
		assertEquals(3, scheduler.alike());
		// Back to the text that was analysed.
		document.replace(3, 8, Text.of("at"));
		assertEquals(Syntax.CURRENT, scheduler.alike());
		document.replace(3, 3, Text.of("x"));
		document.replace(16, 16, Text.of("y"));
		document.select(17, 17);
		assertEquals(-1, scheduler.alike());
		// What lies between two changes counts as changed.
		document.replace(16, 17, Text.of(""));
		assertEquals(-1, scheduler.alike());
		main.advance(50);
		assertEquals(Syntax.CURRENT, scheduler.alike());
		// Blanks before a word count too.
		document.replace(8, 8, Text.of("\n z"));
		document.select(11, 11);
		assertEquals(8, scheduler.alike());
		// Before the change the texts are alike, whatever it holds.
		document.select(0, 0);
		assertEquals(8, scheduler.alike());
		document.replace(8, 8, Text.of(";"));
		assertEquals(8, scheduler.alike());
		document.select(12, 12);
		assertEquals(-1, scheduler.alike());
		// A parenthesis opens no scope there.
		document.replace(8, 9, Text.of("("));
		assertEquals(8, scheduler.alike());
	}

	@Test
	public void dropsResultsForRevisionsNoLongerCurrent() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		Background background = new Background();
		List<Analysis> results = new ArrayList<>();
		new AnalysisScheduler(document, 50, background, main, results::add,
				() -> main.now, AnalysisTest::analyse);
		main.advance(0);
		background.runAll();
		// Done, not yet delivered when the next change comes.
		document.replace(0, 0, Text.of("x"));
		main.advance(0);
		assertEquals(List.of(), results);
		main.advance(50);
		document.replace(0, 0, Text.of("y"));
		main.advance(50);
		// The pass for "x" sees the change and skips its work.
		assertEquals(1, background.tasks.size());
		background.runAll();
		main.advance(0);
		background.runAll();
		main.advance(0);
		assertEquals(1, results.size());
		assertEquals(2, results.get(0).revision());
	}

	// The text stays editable, and is analysed again once it changed.
	@Test
	public void aPassWithoutTheMemoryForItIsGivenUp() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		List<Analysis> results = new ArrayList<>();
		boolean[] full = {true};
		AnalysisScheduler scheduler = new AnalysisScheduler(document, 50,
				Runnable::run, main,
				results::add, () -> main.now,
				(text, revision, previous, cancel) -> {
			if (full[0]) {
				throw new OutOfMemoryError();
			}
			return Analysis.of(GLSL, text, revision, previous);
		});
		// In the version told, so that it is not asked for again.
		scheduler.setVersion(300);
		main.advance(50);
		assertEquals(1, results.size());
		assertTrue(results.get(0).isGivenUp());
		assertEquals(Map.of(), results.get(0).names());

		full[0] = false;
		document.replace(0, 0, Text.of(" "));
		main.advance(50);
		assertEquals(2, results.size());
		assertFalse(results.get(1).isGivenUp());
	}

	@Test
	public void givesUpBeforeReadingWhenCancelled() {
		int[] asked = new int[1];
		assertNull(Analysis.of(GLSL, Text.of("float a;\n".repeat(10)), 0,
				Analysis.NONE, () -> ++asked[0] == 1));
		assertEquals(1, asked[0]);
	}

	@Test
	public void pacesPassesByHowLongTheLastOneTook() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		Background background = new Background();
		int[] passes = new int[1];
		List<Analysis> results = new ArrayList<>();
		new AnalysisScheduler(document, 50, background, main, results::add,
				() -> main.now, (text, revision, previous, cancel) -> {
			++passes[0];
			main.now += 150;
			return Analysis.of(GLSL, text, revision, previous);
		});
		// A key every 100 ms for a minute.
		typeUntil(document, main, background, 60_000, 100);
		assertTrue(passes[0] <= 60_000 / (150 * 9) + 1);
		int during = passes[0];
		int resultsDuring = results.size();
		assertTrue(resultsDuring > 10);
		// Exactly one more once the keys stop, delivered within the
		// spacing.
		typeUntil(document, main, background, main.now + 10_000, 0);
		assertEquals(during + 1, passes[0]);
		assertEquals(resultsDuring + 1, results.size());
		assertEquals(document.revision(), results.get(results.size() - 1)
				.revision());
	}

	@Test
	public void abandonsAPassOnceTheDocumentChanges() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		Background background = new Background();
		List<Boolean> cancelled = new ArrayList<>();
		List<Analysis> results = new ArrayList<>();
		new AnalysisScheduler(document, 50, background, main, results::add,
				() -> main.now, (text, revision, previous, cancel) -> {
			if (cancelled.isEmpty()) {
				// A key arrives while the pass runs.
				document.replace(0, 0, Text.of("x"));
			}
			cancelled.add(cancel.cancelled());
			return cancel.cancelled()
					? null
					: Analysis.of(GLSL, text, revision, previous);
		});
		main.advance(0);
		background.runAll();
		main.advance(0);
		assertEquals(List.of(true), cancelled);
		assertEquals(List.of(), results);
		main.advance(50);
		background.runAll();
		main.advance(0);
		assertEquals(List.of(true, false), cancelled);
		assertEquals(1, results.size());
		assertEquals(document.revision(), results.get(0).revision());
	}

	@Test
	public void keepsTheShortDelayForAFastDocument() {
		Document document = new Document(Text.of("float a;\n".repeat(500)));
		Main main = new Main();
		Background background = new Background();
		List<Analysis> results = new ArrayList<>();
		new AnalysisScheduler(document, 50, background, main, results::add,
				() -> main.now, (text, revision, previous, cancel) -> {
			main.now += 5;
			return Analysis.of(GLSL, text, revision, previous);
		});
		for (int i = 0; i < 3; ++i) {
			typeUntil(document, main, background, main.now + 1000, 100);
			document.replace(0, 0, Text.of("x"));
			typeUntil(document, main, background, main.now + 49, 0);
			int before = results.size();
			typeUntil(document, main, background, main.now + 1, 0);
			assertEquals(before + 1, results.size());
			assertEquals(document.revision(), results.get(before).revision());
		}
	}

	// Types a key every keyMillis, or none if 0, and runs the background
	// work as it comes.
	private static void typeUntil(Document document, Main main,
			Background background, long until, long keyMillis) {
		long next = main.now;
		while (main.now < until) {
			if (keyMillis > 0 && main.now >= next) {
				document.replace(0, 0, Text.of("x"));
				next += keyMillis;
			}
			main.advance(1);
			background.runAll();
			main.advance(0);
		}
	}

	@Test
	public void deliversNothingAfterClose() {
		Document document = new Document(Text.of("float a;"));
		Main main = new Main();
		Background background = new Background();
		List<Analysis> results = new ArrayList<>();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, 50,
				background, main, results::add, () -> main.now,
				AnalysisTest::analyse);
		main.advance(0);
		scheduler.close();
		background.runAll();
		document.replace(0, 0, Text.of("x"));
		main.advance(100);
		background.runAll();
		main.advance(0);
		assertEquals(List.of(), results);
		assertEquals(0, background.tasks.size());
	}

	private static List<String> names(Analysis analysis) {
		List<String> names = new ArrayList<>();
		analysis.knowledge().symbols().forEach(d -> names.add(d.name()));
		return names;
	}

	// A main thread with a clock that only moves when told to.
	private static final class Main implements AnalysisScheduler.MainThread {
		private final List<Object[]> tasks = new ArrayList<>();
		private long now;

		@Override
		public void post(Runnable task, long delayMillis) {
			tasks.add(new Object[]{now + delayMillis, task});
		}

		@Override
		public void cancel(Runnable task) {
			tasks.removeIf(t -> t[1] == task);
		}

		void advance(long millis) {
			now += millis;
			for (Object[] due; (due = next()) != null; ) {
				tasks.remove(due);
				((Runnable) due[1]).run();
			}
		}

		private Object[] next() {
			Object[] next = null;
			for (Object[] task : tasks) {
				if ((long) task[0] <= now &&
						(next == null || (long) task[0] < (long) next[0])) {
					next = task;
				}
			}
			return next;
		}
	}

	private static final class Background implements Executor {
		private final List<Runnable> tasks = new ArrayList<>();

		@Override
		public void execute(Runnable task) {
			tasks.add(task);
		}

		void runAll() {
			List<Runnable> run = new ArrayList<>(tasks);
			tasks.clear();
			run.forEach(Runnable::run);
		}
	}

	private static Analysis analyse(Text text, int revision,
			Analysis previous, Analysis.Cancel cancel) {
		return Analysis.of(GLSL, text, revision, previous,
				cancel);
	}
}
