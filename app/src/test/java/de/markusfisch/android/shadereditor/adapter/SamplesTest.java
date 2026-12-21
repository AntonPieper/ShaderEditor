package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class SamplesTest {
	@Test
	public void everySampleHasASection() {
		for (Samples.Sample sample : Samples.ALL) {
			assertNotNull(sample.section());
		}
	}

	@Test
	public void everyBundledSampleIsListedOnce() throws IllegalAccessException {
		Set<Integer> bundled = new HashSet<>();
		for (Field field : R.raw.class.getFields()) {
			if (field.getName().startsWith("sample_")) {
				bundled.add(field.getInt(null));
			}
		}
		Set<Integer> listed = new HashSet<>();
		int count = 0;
		for (Samples.Sample sample : Samples.ALL) {
			listed.add(sample.resId());
			++count;
		}
		assertEquals(count, listed.size());
		assertEquals(bundled, listed);
	}

	@Test
	public void everySampleIsAnExampleThatRuns() {
		Set<String> files = new HashSet<>();
		for (ProjectPath path : ExamplesTest.shaders()) {
			files.add(path.toString());
		}
		Set<String> listed = new HashSet<>();
		for (Samples.Sample sample : Samples.ALL) {
			listed.add(sample.path());
		}
		assertEquals(Samples.ALL.size(), listed.size());
		assertTrue(files.containsAll(listed));
	}

	@Test
	public void samplesAreInLearningOrder() {
		assertEquals(List.of(
				"First steps/Shapes/main.frag",
				"First steps/Loop/main.frag",
				"First steps/Touch/main.frag",
				"First steps/Texture/main.frag",
				"Touch & tilt/Tilt/main.frag",
				"Touch & tilt/Compass/main.frag",
				"3D/Shadow box/main.frag",
				"Touch & tilt/Meters/main.frag",
				"Touch & tilt/Battery/main.frag",
				"Touch & tilt/Clock/main.frag",
				"Touch & tilt/Sound/main.frag",
				"Touch & tilt/Notifications/main.frag",
				"Touch & tilt/Back camera/main.frag",
				"Touch & tilt/Mirror/main.frag",
				"Touch & tilt/Trails/main.frag",
				"Simulations/Game of Life/main.frag",
				"Simulations/Electric Fade/main.frag",
				"Patterns/Swirl/main.frag",
				"First steps/GLES 3/main.frag",
				"Wallpapers/Horizon/main.frag"), paths());
	}

	@Test
	public void samplesAreInTheirSections() {
		List<Samples.Section> sections = new ArrayList<>();
		for (Samples.Sample sample : Samples.ALL) {
			sections.add(sample.section());
		}
		assertEquals(List.of(
				Samples.Section.START_HERE,
				Samples.Section.START_HERE,
				Samples.Section.START_HERE,
				Samples.Section.START_HERE,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.DEVICE_INPUTS,
				Samples.Section.TECHNIQUES,
				Samples.Section.TECHNIQUES,
				Samples.Section.TECHNIQUES,
				Samples.Section.TECHNIQUES,
				Samples.Section.TECHNIQUES,
				Samples.Section.WALLPAPERS), sections);
	}

	private static List<String> paths() {
		List<String> paths = new ArrayList<>();
		for (Samples.Sample sample : Samples.ALL) {
			paths.add(sample.path());
		}
		return paths;
	}
}
