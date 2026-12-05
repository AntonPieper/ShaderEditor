package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class RetryTest {
	private final List<String> attempts = new ArrayList<>();

	// A microphone without its permission: the user grants it, but
	// another app records; that recording ends, then it records.
	@Test
	public void triesOnEachEventUntilAnAttemptSucceeds() {
		var outcomes = new ArrayList<>(List.of(false, true));
		var retry = new Retry(() -> {
			attempts.add("attempt");
			return outcomes.remove(0);
		});
		assertFalse(retry.again());
		assertTrue(retry.again());
		// Another recording ends while it records.
		assertTrue(retry.again());
		assertEquals(2, attempts.size());
	}

	@Test
	public void noAttemptAfterStop() {
		var retry = new Retry(() -> {
			attempts.add("attempt");
			return false;
		});
		retry.stop();
		assertTrue(retry.again());
		assertEquals(List.of(), attempts);
	}

	@Test
	public void stopDuringAnAttemptEndsTrying() {
		var retry = new Retry[1];
		retry[0] = new Retry(() -> {
			attempts.add("attempt");
			retry[0].stop();
			return false;
		});
		retry[0].again();
		retry[0].again();
		assertEquals(1, attempts.size());
	}
}
