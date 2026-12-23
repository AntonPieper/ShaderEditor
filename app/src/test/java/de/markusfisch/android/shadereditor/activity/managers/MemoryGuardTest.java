package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class MemoryGuardTest {
	private static class Kept implements MemoryGuard.Store {
		String ended = "";

		@NonNull
		@Override
		public String ended() {
			return ended;
		}

		@Override
		public void setEnded(@NonNull String file) {
			ended = file;
		}
	}

	private final Kept kept = new Kept();
	private final List<Throwable> passedOn = new ArrayList<>();

	@NonNull
	private MemoryGuard start() {
		return new MemoryGuard(kept, (thread, thrown) -> passedOn.add(thrown));
	}

	private void end(@NonNull MemoryGuard guard, @NonNull Throwable thrown) {
		guard.uncaughtException(Thread.currentThread(), thrown);
		assertEquals(thrown, passedOn.get(passedOn.size() - 1));
	}

	@Test
	public void theFileTheAppRanOutOfMemoryOnIsHeldUntilItIsOpened() {
		MemoryGuard guard = start();
		guard.open("lib", "Big.frag", MemoryGuard.LARGE);
		end(guard, new RuntimeException(new OutOfMemoryError()));

		// Also at the start after the next, as nothing opened it.
		for (int i = 0; i < 2; ++i) {
			MemoryGuard next = start();
			assertTrue(next.holds("lib", "Big.frag"));
			assertFalse(next.holds("lib", "Other.frag"));
			assertFalse(next.holds("other", "Big.frag"));
		}
		start().open("lib", "Big.frag", MemoryGuard.LARGE);
		assertFalse(start().holds("lib", "Big.frag"));
	}

	@Test
	public void anotherEndHoldsNothing() {
		MemoryGuard guard = start();
		guard.open("lib", "Good.frag", MemoryGuard.LARGE);
		end(guard, new IllegalStateException());
		guard.close();
		end(guard, new OutOfMemoryError());

		assertEquals("", kept.ended);
	}

	// Left for a small one, the large file may still take the memory.
	@Test
	public void aSmallFileIsNotBlamed() {
		MemoryGuard guard = start();
		guard.open("lib", "Big.frag", MemoryGuard.LARGE);
		guard.open("lib", "Small.frag", MemoryGuard.LARGE - 1);
		end(guard, new OutOfMemoryError());

		assertEquals("", kept.ended);
	}

	@Test
	public void anEndIsPassedOnWhenNotEvenTheNoteFits() {
		MemoryGuard guard = new MemoryGuard(new Kept() {
			@Override
			public void setEnded(@NonNull String file) {
				throw new OutOfMemoryError();
			}
		}, (thread, thrown) -> passedOn.add(thrown));
		guard.open("lib", "Big.frag", MemoryGuard.LARGE);

		end(guard, new OutOfMemoryError());
	}
}
