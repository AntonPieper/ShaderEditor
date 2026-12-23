package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// A speed dragged while the text is built again is what the clock has in
// the end, and the open panel's build follows the text's, whether the
// runner answers at once or, as for a shader of the library, later.
public class RunOrderTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final Control SPEED = new Control(MAIN, 1, 2,
			Control.TIME, "Speed", Control.Kind.SPEED, 0, 2, List.of(),
			List.of(1.0), null, null);

	private final List<String> engine = new ArrayList<>();
	private final Queue<Runnable> answers = new ArrayDeque<>();
	private final ProjectFileManager.Runner elsewhere =
			(preparation, nothingRuns, quality, speed, given) -> {
				engine.add("speed " + speed);
				engine.add("plan");
				given.run();
			};
	private final ProjectFileManager.Runner library =
			(preparation, nothingRuns, quality, speed, given) ->
					answers.add(() -> elsewhere.run(preparation, nothingRuns,
							quality, speed, given));
	private Adjusting panel = new Adjusting(new Adjusting.Host() {
		@Override
		public void build(@NonNull Map<Control.Key, double[]> values,
				boolean open) {
			engine.add("panel's plan");
		}

		@Override
		public boolean set(@NonNull Control.Key key,
				@NonNull double[] value) {
			return true;
		}

		@Override
		public void setSpeed(float speed) {
			engine.add("speed " + speed);
		}

		@Override
		public void keep(@NonNull Adjusting.Shader shader,
				@NonNull List<Control> controls,
				@NonNull Map<Control.Key, double[]> values,
				@NonNull Runnable refused) {
		}
	});

	@Test
	public void theLibraryAnswersAfterTheDrag() {
		open();
		run(library);
		panel.choose(SPEED, new double[]{2});
		answers.remove().run();
		assertEquals(List.of("speed 2.0", "speed 1.0", "plan", "speed 2.0",
				"panel's plan"), engine);
	}

	@Test
	public void anyOtherFolderAnswersAtOnce() {
		open();
		panel.choose(SPEED, new double[]{2});
		run(elsewhere);
		assertEquals(List.of("speed 2.0", "speed 1.0", "plan", "speed 2.0",
				"panel's plan"), engine);
	}

	// After a return: what was set for a control does not count.
	@Test
	public void aReturnGoesOnWhereTheFilesAreAsBefore() {
		var before = chosen("a", 1f);
		assertTrue(ProjectFileManager.unchanged(before, chosen("a", 2f)));
		assertFalse(ProjectFileManager.unchanged(before, chosen("b", 1f)));
		assertFalse(ProjectFileManager.unchanged(null, before));
	}

	// The start of every screen tells the library, before or after its file
	// runs. After a turn the process knows it already, and a second run
	// would start the shader anew.
	@Test
	public void afterATurnTheFileRunsOnceInEitherOrder() {
		for (boolean fileFirst : new boolean[]{true, false}) {
			assertEquals(1, runs("library", fileFirst));
		}
	}

	// In a new process the first run could not read the library's quality.
	@Test
	public void aFileThatRanBeforeTheLibraryWasKnownRunsAgain() {
		assertEquals(2, runs(null, true));
		assertEquals(1, runs(null, false));
	}

	@Test
	public void aFileOfAnotherFolderDoesNotRunAgain() {
		var run = new LibraryLooks.LastRun();
		run.asked(null);
		assertFalse(run.missed("library", "folder"));
		assertFalse(run.missed("library", null));
	}

	// How often a new screen runs its file of the library; known is the
	// library as the process knows it before.
	private static int runs(String known, boolean fileFirst) {
		var run = new LibraryLooks.LastRun();
		int runs = 0;
		if (fileFirst) {
			run.asked(known);
			++runs;
		}
		if (run.missed("library", fileFirst ? "library" : null)) {
			run.asked("library");
			++runs;
		}
		if (!fileFirst) {
			run.asked("library");
			++runs;
		}
		return runs;
	}

	private static ProjectFileManager.Chosen chosen(String text, float speed) {
		var files = Map.of(MAIN, new ProjectFiles.Content(
				text.getBytes(StandardCharsets.UTF_8), text));
		var author = new Preparation(null, List.of(), List.of(), files);
		return new ProjectFileManager.Chosen(MAIN, author, author, speed,
				Map.of());
	}

	private void open() {
		run(elsewhere);
		panel.open();
		engine.clear();
	}

	// A build that read the store before anything was chosen.
	private void run(ProjectFileManager.Runner runner) {
		ProjectFileManager.run(runner, null, new ProjectFileManager.Chosen(
				MAIN, null, null, 1f, Map.of()), List.of(), 1f, null,
				() -> panel = panel.runs(new Adjusting.Shader("a", MAIN),
						List.of(SPEED), Map.of()));
	}
}
