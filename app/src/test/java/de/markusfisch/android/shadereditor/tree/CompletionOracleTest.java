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
			"new editor probes/example-long.frag#0:example-long.frag#0:1998@f247",
			// A macro that makes the declarator, behind a type: there a
			// name is declared and the strip keeps the keys.
			"old editor definition/t12_macro_around_name_es100.frag:t12_macro_around_name_es100.frag:3@NAME",
			"new editor definition/t12_macro_around_name_es100.frag:t12_macro_around_name_es100.frag:3@NAME");

	// Members the strip does not offer where they are written, and
	// arguments whose type is not the parameter's, by class:
	private static final List<String> MEMBERS_MISSED = List.of(
			// A swizzle of components in an order the strip does not
			// list: it lists each component, and xy, xyz and rgb.
			"member examples/Campfire/main.frag#1:main.frag#1:80@yx",
			"member examples/Colour_meter/main.frag#1:main.frag#1:81@rg",
			"member examples/Colour_meter/main.frag#2:main.frag#2:179@rg",
			"member examples/Contours.frag#0:Contours.frag#0:97@yx",
			"member examples/Contours.frag#0:Contours.frag#0:124@yz",
			"member examples/Contours.frag#0:Contours.frag#0:127@yz",
			"member examples/Ink/main.frag#0:main.frag#0:133@bgr",
			"member examples/Julia/main.frag#0:main.frag#0:87@rg",
			"member examples/Julia/main.frag#0:main.frag#0:87@ba",
			"member examples/Julia/main.frag#1:main.frag#1:138@rg",
			"member examples/Julia/main.frag#1:main.frag#1:138@ba",
			"member examples/Kaleidoscope/main.frag#0:main.frag#0:68@rg",
			"member examples/Kaleidoscope/main.frag#0:main.frag#0:69@ba",
			"member examples/Kaleidoscope/main.frag#1:main.frag#1:130@rg",
			"member examples/Kaleidoscope/main.frag#1:main.frag#1:149@yz",
			"member examples/Level/main.frag#0:main.frag#0:69@rg",
			"member examples/Level/main.frag#1:main.frag#1:252@rg",
			"member examples/Level/main.frag#1:main.frag#1:263@gbr",
			"member examples/Moon/main.frag#0:main.frag#0:108@yx",
			"member examples/Pond/main.frag#3:main.frag#3:79@rg",
			"member examples/Pond/main.frag#3:main.frag#3:84@rg",
			"member examples/Pond/main.frag#3:main.frag#3:85@ba",
			"member examples/Pond/main.frag#3:main.frag#3:112@rg",
			"member examples/Pond/main.frag#4:main.frag#4:29@rg",
			"member examples/Rain/main.frag#1:main.frag#1:135@yx",
			"member examples/Rain/main.frag#2:main.frag#2:73@rg",
			"member examples/Silk/main.frag#0:main.frag#0:25@yx",
			"member examples/Silk/main.frag#0:main.frag#0:26@yx",
			"member examples/Snow/main.frag#1:main.frag#1:102@yx",
			"member examples/Snow/main.frag#5:main.frag#5:107@rg",
			"member examples/Still_life/main.frag#0:main.frag#0:65@rg",
			"member examples/Still_life/main.frag#0:main.frag#0:65@ba",
			"member examples/Still_life/main.frag#1:main.frag#1:114@xz",
			"member examples/Still_life/main.frag#1:main.frag#1:114@xz",
			"member examples/Still_life/main.frag#1:main.frag#1:122@xz",
			"member examples/Still_life/main.frag#1:main.frag#1:141@xyy",
			"member examples/Still_life/main.frag#1:main.frag#1:141@xyy",
			"member examples/Still_life/main.frag#1:main.frag#1:141@yyx",
			"member examples/Still_life/main.frag#1:main.frag#1:141@yyx",
			"member examples/Still_life/main.frag#1:main.frag#1:142@yxy",
			"member examples/Still_life/main.frag#1:main.frag#1:142@yxy",
			"member examples/Still_life/main.frag#1:main.frag#1:142@xxx",
			"member examples/Still_life/main.frag#1:main.frag#1:142@xxx",
			"member examples/Still_life/main.frag#1:main.frag#1:192@xz",
			"member examples/Still_life/main.frag#1:main.frag#1:206@rg",
			"member examples/Still_life/main.frag#1:main.frag#1:207@ba",
			"member examples/Still_life/main.frag#1:main.frag#1:237@xz",
			"member shadertoy/pace.json#0:pace.json#0:60@zw",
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
		assertEquals(MEMBERS_MISSED, oracle.missed);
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
