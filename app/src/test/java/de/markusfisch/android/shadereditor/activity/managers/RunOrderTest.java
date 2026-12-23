package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import de.markusfisch.android.shadereditor.project.Control;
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
