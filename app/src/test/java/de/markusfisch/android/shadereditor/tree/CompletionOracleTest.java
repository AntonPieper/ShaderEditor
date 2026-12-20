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
			"member examples/3D/Still_life/main.frag#0:main.frag#0:48@rg",
			"member examples/3D/Still_life/main.frag#0:main.frag#0:48@ba",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:97@xz",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:97@xz",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:105@xz",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:124@xyy",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:124@xyy",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:124@yyx",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:124@yyx",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:125@yxy",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:125@yxy",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:125@xxx",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:125@xxx",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:175@xz",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:189@rg",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:190@ba",
			"member examples/3D/Still_life/main.frag#1:main.frag#1:220@xz",
			"member examples/Patterns/Julia/main.frag#0:main.frag#0:70@rg",
			"member examples/Patterns/Julia/main.frag#0:main.frag#0:70@ba",
			"member examples/Patterns/Julia/main.frag#1:main.frag#1:121@rg",
			"member examples/Patterns/Julia/main.frag#1:main.frag#1:121@ba",
			"member examples/Wallpapers/Contours/main.frag#0:main.frag#0:97@yx",
			"member examples/Wallpapers/Contours/main.frag#0:main.frag#0:124@yz",
			"member examples/Wallpapers/Contours/main.frag#0:main.frag#0:127@yz",
			"member examples/Wallpapers/Ink/main.frag#0:main.frag#0:133@bgr",
			"member examples/Wallpapers/Rain/main.frag#1:main.frag#1:135@yx",
			"member examples/Wallpapers/Rain/main.frag#2:main.frag#2:73@rg",
			"member examples/Wallpapers/Silk/main.frag#0:main.frag#0:25@yx",
			"member examples/Wallpapers/Silk/main.frag#0:main.frag#0:26@yx",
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
