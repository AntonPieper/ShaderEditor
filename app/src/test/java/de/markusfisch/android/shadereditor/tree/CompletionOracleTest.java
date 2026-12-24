package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link CompletionOracle} over the cases of {@link MeaningOracle}: at
 * every use of a name the text declares, cut to two letters, the strip
 * offers the name, but at the places recorded here.
 */
public class CompletionOracleTest {
	// Names the strip does not offer where they are used: it offers 50
	// words, and here more than 50 start with the letters.
	private static final List<String> MISSED = List.of(
			"name probes/example-long.frag#0:example-long.frag#0:1998@f247",
			// A macro that makes the declarator, behind a type: there a
			// name is declared and the strip keeps the keys.
			"name definition/t12_macro_around_name_es100.frag:t12_macro_around_name_es100.frag:3@NAME");

	// The swizzles the strip lists, beside each component; it offers no
	// other order, wherever one is written.
	private static final List<String> SWIZZLES = List.of("xy", "xyz", "rgb");
	private static final Pattern SWIZZLE =
			Pattern.compile(".*@([xyzw]{2,4}|[rgba]{2,4}|[stpq]{2,4})");

	// The other members the strip does not offer where they are written,
	// and arguments whose type is not the parameter's, by class:
	private static final List<String> MEMBERS_MISSED = List.of(
			// A struct declared twice, which the compiler refuses: the
			// fields are those of the last one.
			"member definition/d01_global_redeclared_es300.frag:d01_global_redeclared_es300.frag:8@a",
			// A field of a struct without a name, whose variables have
			// no type word.
			"member definition/e09_struct_variable_names_es300.frag:e09_struct_variable_names_es300.frag:11@v",
			"member definition/e09_struct_variable_names_es300.frag:e09_struct_variable_names_es300.frag:12@v");

	@Test
	public void everyMemberUsedIsOffered() {
		CompletionOracle oracle = new CompletionOracle();
		oracle.members(MeaningOracle.cases());
		List<String> missed = new ArrayList<>();
		for (String place : oracle.missed) {
			Matcher m = SWIZZLE.matcher(place);
			if (!m.matches() || SWIZZLES.contains(m.group(1))) {
				missed.add(place);
			}
		}
		assertEquals(MEMBERS_MISSED, missed);
		assertTrue(oracle.totals.toString(), oracle.totals.get(
				"members: offered, of a type of the language") > 500 &&
				oracle.totals.get("arguments: the parameter's type") > 400);
	}

	@Test
	public void everyNameUsedIsOffered() {
		CompletionOracle oracle = new CompletionOracle();
		oracle.run(MeaningOracle.cases(), false);
		assertEquals(MISSED, oracle.missed);
		assertTrue(oracle.totals.toString(),
				oracle.totals.get("places") > 2000);
	}
}
