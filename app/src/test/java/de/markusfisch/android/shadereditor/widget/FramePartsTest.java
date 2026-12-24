package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class FramePartsTest {
	private static final int SMALL = FrameParts.SMALL;
	private static final int NONE = FrameParts.NONE;

	private final FrameParts.Colors colors = new FrameParts.Colors();

	@Test
	public void theSmallOnesAreOnePartAtTheEnd() {
		var parts = of(100, 1, 50, 0, 2, 20, -1);
		assertArrayEquals(new int[]{SMALL, 0, NONE, SMALL, 1, NONE},
				parts.slots());
		assertEquals(List.of(new FrameParts.Part(1, 0, 0, .5f),
				new FrameParts.Part(4, 1, .5f, .7f),
				new FrameParts.Part(-1, SMALL, .7f, .73f)), parts.parts());
		assertEquals(1, parts.budget(), 0);
		assertEquals(parts.parts().get(2), parts.part(3));
		assertNull(parts.part(2));
		assertNull(parts.part(-1));
		assertNull(parts.part(6));
	}

	@Test
	public void overTheBudgetTheBarIsTheSum() {
		var parts = of(100, 150, 50);
		assertEquals(.75f, parts.parts().get(0).end(), 0);
		assertEquals(1, parts.parts().get(1).end(), 0);
		assertEquals(.5f, parts.budget(), 0);
	}

	@Test
	public void nothingKnownIsAnEmptyBar() {
		assertEquals(List.of(), of(100, 0, -1).parts());
		assertEquals(List.of(), of(100).parts());
		assertEquals(1, of(0, 5).parts().size());
	}

	@Test
	public void aColourStaysWithItsPass() {
		assertArrayEquals(new int[]{SMALL, 0, 1},
				of(100, 1, 30, 10).slots());
		// Another order, a newcomer, and a time that wavers about 4 %.
		assertArrayEquals(new int[]{2, 0, 1}, of(100, 40, 10, 3).slots());
		assertArrayEquals(new int[]{2, 0, SMALL}, of(100, 40, 10, 1).slots());
		assertArrayEquals(new int[]{2, 0, 1}, of(100, 40, 10, 5).slots());
	}

	@Test
	public void theSixLongestHaveAColour() {
		assertArrayEquals(new int[]{0, SMALL, 1, 2, 3, SMALL, 4, 5},
				of(100, 10, 5, 11, 12, 13, 6, 14, 15).slots());
		// One of the six is short now: its colour goes to the longest
		// without one, the others keep theirs.
		assertArrayEquals(new int[]{SMALL, SMALL, 1, 2, 3, 0, 4, 5},
				of(100, 1, 5, 11, 12, 13, 6, 14, 15).slots());
	}

	@Test
	public void aTapFindsAPartNearIt() {
		var parts = of(100, 4, 50, 3);
		assertEquals(0, parts.passAt(-.02f, .03f));
		assertEquals(0, parts.passAt(.02f, .03f));
		assertEquals(1, parts.passAt(.3f, .03f));
		// The last part is of no one pass, nor is what is free.
		assertEquals(-1, parts.passAt(.56f, .03f));
		assertEquals(-1, parts.passAt(.9f, .03f));
	}

	private FrameParts of(long budget, long... costs) {
		var files = new ArrayList<ProjectPath>();
		for (int i = 0; i < costs.length; ++i) {
			files.add(ProjectPath.of("p" + i + ".frag"));
		}
		return FrameParts.of(files, costs, budget, colors);
	}
}
