package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

// The uniform covered: what the host tells, in the pixels of the pass.
@RunWith(RobolectricTestRunner.class)
public class CoveredTest {
	private static final class Host implements EngineHost {
		int[] covered = {0, 0, 0, 0};
		Runnable changed;

		@NonNull
		@Override
		public int[] covered() {
			return covered;
		}

		@NonNull
		@Override
		public Runnable watchCovered(@NonNull Runnable changed) {
			this.changed = changed;
			return () -> this.changed = null;
		}

		@NonNull
		@Override
		public Context context() {
			return RuntimeEnvironment.getApplication();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}
	}

	@Test
	public void isToldOnceForEachChange() {
		var host = new Host();
		host.covered = new int[]{0, 100, 0, 60};
		var sources = new UniformSources(host);
		var changes = new int[1];
		sources.setOnChange(change -> ++changes[0]);
		var cover = sources.start(SystemSources.Cover.KEY);
		assertArrayEquals(new int[]{0, 100, 0, 60}, cover.covered);

		host.covered = new int[]{0, 100, 0, 60};
		host.changed.run();
		assertEquals(0, changes[0]);
		host.covered = new int[]{40, 0, 0, 0};
		host.changed.run();
		assertEquals(1, changes[0]);
		assertArrayEquals(new int[]{40, 0, 0, 0}, cover.covered);

		sources.stop();
		assertEquals(null, host.changed);
	}

	@Test
	public void isInThePixelsOfThePassThatReadsIt() {
		var host = new Host();
		host.covered = new int[]{100, 200, 40, 80};
		var cover = new UniformSources(host).start(SystemSources.Cover.KEY);
		// Half quality: a 1000 by 2000 surface drawn at 500 by 1000.
		assertValue(cover, 500, 1000, 50, 100, 20, 40);
		// A pass a tenth of that.
		assertValue(cover, 50, 100, 5, 10, 2, 4);
		// Not drawn on a surface.
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get("coveredEdges").write(new FrameInputs(), cover, out);
		assertArrayEquals(new float[4], out.values.get(0), 0f);
	}

	private static void assertValue(SystemSources.Cover cover, int width,
			int height, float left, float bottom, float right, float top) {
		var in = new FrameInputs();
		in.surfaceWidth = 1000;
		in.surfaceHeight = 2000;
		in.width = width;
		in.height = height;
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get("coveredEdges").write(in, cover, out);
		assertArrayEquals(new float[]{left, bottom, right, top},
				out.values.get(0), 1e-4f);
	}
}
