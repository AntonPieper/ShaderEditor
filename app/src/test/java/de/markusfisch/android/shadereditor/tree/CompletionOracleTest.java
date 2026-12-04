package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * {@link CompletionOracle} over the cases of {@link MeaningOracle}: at
 * every use of a name the text declares, cut to two letters, the strip
 * of each editor offers the name, but at the places recorded here.
 */
public class CompletionOracleTest {
	// Names a strip does not offer where they are used: the new editor
	// offers 50 words, and here more than 50 start with the letters.
	private static final List<String> MISSED = List.of(
			"new editor probes/example-long.frag#0:example-long.frag#0:1998@f247");

	@Test
	public void everyNameUsedIsOffered() {
		CompletionOracle oracle = new CompletionOracle();
		oracle.run(MeaningOracle.cases(), false);
		assertEquals(MISSED, oracle.missed);
		assertTrue(oracle.totals.toString(),
				oracle.totals.get("places") > 2000);
	}
}
