package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

public class LookUpOracleTest {
	// In the files of the examples, Look up shows the declaration Go to
	// definition goes to, or that of the included file it goes to: any
	// other class is a defect.
	@Test
	public void lookUpGoesWhereGoToDefinitionGoes() throws IOException {
		Map<String, Integer> totals = LookUpOracle.totals();
		Map<String, Integer> defects = new TreeMap<>(totals);
		defects.keySet().removeIf(name -> !name.startsWith("defect") &&
				!name.equals("include: other"));
		assertEquals(Map.of(), defects);
		assertTrue(totals.toString(), totals.getOrDefault("alike", 0) > 1000);
		assertTrue(totals.toString(), totals.containsKey(
				"include: alike, from the included file"));
	}

	// With a file an example is made of gone, a name the whole program
	// declares is never said to be declared nowhere.
	@Test
	public void aNameIsNotDeclaredNowhereWhileAFileIsGone()
			throws IOException {
		Map<String, Integer> totals = LookUpOracle.unread();
		Map<String, Integer> defects = new TreeMap<>(totals);
		defects.keySet().removeIf(name -> !name.startsWith("defect"));
		assertEquals(Map.of(), defects);
		assertTrue(totals.toString(), totals.getOrDefault("unread: alike",
				0) > 100);
		assertTrue(totals.toString(), totals.containsKey(
				"unread: may be declared in the file gone"));
	}
}
