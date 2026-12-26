package de.markusfisch.android.shadereditor.git;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import org.junit.rules.ExternalResource;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Forgets what the lines under the paths read in the tests before, which the
 * process keeps: what a test left being read is never read again, as the
 * looper it was posted to is gone. For tests whose folders have one name.
 */
final class FreshLines extends ExternalResource {
	@Override
	protected void before() throws Throwable {
		ExecutorService reader = ReflectionHelpers.getStaticField(
				RepoLines.class, "READER");
		// A count still running would come back into the maps cleared, and
		// one that comes back can ask for another.
		for (int i = 0; i < 2; ++i) {
			reader.submit(() -> {
			}).get();
			shadowOf(Looper.getMainLooper()).idle();
		}
		for (String name : List.of("KNOWN", "COUNTS", "COUNTING")) {
			((Map<?, ?>) ReflectionHelpers.getStaticField(RepoLines.class,
					name)).clear();
		}
		((Set<?>) ReflectionHelpers.getStaticField(RepoLines.class,
				"READING")).clear();
	}
}
