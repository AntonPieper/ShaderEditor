package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.project.ProjectPath;

// What the tiles of outputs of one name are called.
public class OutputStripNamesTest {
	private static OutputStrip.Output output(String file, String name) {
		return new OutputStrip.Output(ProjectPath.of(file), 0, false, name);
	}

	private static List<String> told(OutputStrip.Output... outputs) {
		return OutputStrip.told(List.of(outputs)).stream()
				.map(OutputStrip.Output::name).collect(Collectors.toList());
	}

	@Test
	public void aFileBesideAnOutputOfItsNameKeepsItsName() {
		assertEquals(List.of("swim \u00b7 fish", "fish"), told(
				output("Simulations/Shoal/swim.frag", "fish"),
				output("Simulations/Shoal/fish.frag", "fish")));
	}

	@Test
	public void filesOfOneNameGetAsMuchOfThePathAsTellsThemApart() {
		assertEquals(List.of("Shoal/fish", "Reef/fish", "sea \u00b7 fish", "a/x/b",
				"c/x/b"), told(
				output("Simulations/Shoal/fish.frag", "fish"),
				output("Simulations/Reef/fish.frag", "fish"),
				output("sea.frag", "fish"),
				output("a/x/b.frag", "b"),
				output("c/x/b.frag", "b")));
	}
}
