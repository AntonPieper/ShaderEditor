package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;

// The names that output= completes: a pass read once, a pass that cannot
// be read not asked for again by its own end, a text scanned once.
public class PassNamesTest {
	private static final ProjectPath A = ProjectPath.parse("a.frag").value();

	private static final class Fake implements PassNames.Files {
		final Map<ProjectPath, PassNames.Text> texts = new HashMap<>();
		final List<ProjectPath> loads = new ArrayList<>();
		final List<Runnable> waiting = new ArrayList<>();
		int scanned;

		@Nullable
		@Override
		public PassNames.Text text(@NonNull ProjectPath path) {
			return texts.get(path);
		}

		@Override
		public void load(@NonNull ProjectPath path, @NonNull Runnable done) {
			loads.add(path);
			waiting.add(done);
		}

		void put(String text, int revision) {
			Object document = A;
			texts.put(A, new PassNames.Text(document, revision, () -> {
				++scanned;
				return text;
			}));
		}
	}

	@Test
	public void aPassThatCannotBeReadIsAskedForOnce() {
		var files = new Fake();
		var names = new PassNames(files);
		int[] changed = {0};
		assertEquals(List.of(), names.of(A, () -> ++changed[0]));
		// Its end: nothing is there, so nothing asks again.
		files.waiting.get(0).run();
		assertEquals(0, changed[0]);
		assertEquals(List.of(), names.of(A, () -> ++changed[0]));
		assertEquals(1, files.loads.size());
		// Until the project changes.
		names.forget();
		names.of(A, () -> ++changed[0]);
		assertEquals(2, files.loads.size());
	}

	@Test
	public void aPassThatWasReadTellsOnceAndIsThenThere() {
		var files = new Fake();
		var names = new PassNames(files);
		int[] changed = {0};
		names.of(A, () -> ++changed[0]);
		files.put("out vec4 ink;", 1);
		files.waiting.get(0).run();
		assertEquals(1, changed[0]);
		assertEquals(List.of("ink"), names.of(A, () -> ++changed[0]));
		assertEquals(1, files.loads.size());
	}

	@Test
	public void theTextIsScannedAgainOnlyWhenItChanged() {
		var files = new Fake();
		var names = new PassNames(files);
		files.put("out vec4 ink;", 1);
		for (int key = 0; key < 20; ++key) {
			assertEquals(List.of("ink"), names.of(A, () -> {
			}));
		}
		assertEquals(1, files.scanned);
		files.put("out vec4 flow;", 2);
		assertEquals(List.of("flow"), names.of(A, () -> {
		}));
		assertEquals(2, files.scanned);
	}
}
