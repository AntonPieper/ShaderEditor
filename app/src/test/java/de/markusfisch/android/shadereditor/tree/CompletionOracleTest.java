package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * {@link CompletionOracle} over the cases of {@link MeaningOracle}: at
 * every use of a name the text declares, cut to two letters, the name
 * is offered, but at the places recorded here.
 */
public class CompletionOracleTest {
	// Names the tree does not offer where they are used, and why.
	private static final List<String> MISSED = List.of();

	@Test
	public void everyNameUsedIsOffered() {
		CompletionOracle oracle = new CompletionOracle();
		oracle.run(MeaningOracle.cases(), false);
		assertEquals(MISSED, oracle.missed);
		assertTrue(oracle.totals.toString(),
				oracle.totals.get("places") > 2000);
	}
}
