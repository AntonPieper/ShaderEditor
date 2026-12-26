package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.tuning.ControlValues;

// The controls of the Harp example: of its sound, and heard at once.
public class HarpControlsTest {
	private final ProjectPath entry = ProjectPath.of("main.frag");
	private final Preparation author = Preparation.prepare(
			new DirectoryProjectFiles(new File(ExamplesTest.folder(),
					"Touch & tilt/Harp")), entry, ProjectLimits.DEFAULT,
			BuiltinNames.ALL);

	@Test
	public void showUnderNamesAListenerKnows() {
		var names = new ArrayList<String>();
		for (Control control : author.plan().controls()) {
			names.add(control.name());
		}
		assertEquals(List.of("Tuning", "Ringing", "Brightness of tone"),
				names);
		// Untouched, the harp is as it was.
		assertArrayEquals(new double[]{0}, value(0), 0);
		assertArrayEquals(new double[]{1}, value(1), 0);
		assertArrayEquals(new double[]{1}, value(2), 0);
	}

	// While the panel is open each is a uniform, in the sound and, for the
	// tuning, in the pass that listens: a turn builds nothing, so neither
	// the picture nor the strings start anew.
	@Test
	public void turnWithoutABuild() {
		var open = ControlValues.prepare(author, entry, Map.of(), true,
				BuiltinNames.ALL);
		for (Control control : author.plan().controls()) {
			assertTrue(control.name(), open.build().set(control.key(),
					new double[]{control.max()}));
		}
		var plan = open.preparation().plan();
		String sound = source(plan.sound().plan().programs().get(0), open
				.build().tunings());
		for (String name : new String[]{"TUNING", "RINGING", "BRIGHT"}) {
			assertTrue(name, sound.contains("#define " + name + " se_"));
		}
		var listening = new StringBuilder();
		for (var program : plan.programs()) {
			listening.append(source(program, open.build().tunings()));
		}
		assertTrue(listening.toString().contains("#define TUNING se_"));
	}

	private double[] value(int control) {
		return new double[]{author.plan().controls().get(control).author()
				.get(0)};
	}

	private static String source(RenderPlan.Program program,
			List<Tuning> tunings) {
		var errors = new ArrayList<ProjectDiagnostic>();
		String fragment = PlanSource.of(program, 300, tunings, errors)
				.fragment();
		assertEquals(List.of(), errors);
		return fragment;
	}
}
