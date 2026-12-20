package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class SharedTest {
	@Test
	public void livesFromTheFirstHolderToTheLast() {
		List<Object> made = new ArrayList<>();
		List<Object> ended = new ArrayList<>();
		var shared = new Shared<Object>() {
			@Override
			Object create() {
				var o = new Object();
				made.add(o);
				return o;
			}

			@Override
			void end(Object o) {
				ended.add(o);
			}
		};

		var first = shared.acquire();
		assertSame(first, shared.acquire());
		assertEquals(1, made.size());
		shared.release();
		assertEquals(0, ended.size());
		shared.release();
		assertEquals(List.of(first), ended);

		var again = shared.acquire();
		assertNotSame(first, again);
		assertEquals(2, made.size());
	}
}
