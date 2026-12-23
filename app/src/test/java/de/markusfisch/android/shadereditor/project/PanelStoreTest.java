package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.tuning.Adjusting;

// The open panel with the store it keeps in: a line half typed loses
// nothing (FILES 5.1e), whenever the store was read.
public class PanelStoreTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final Adjusting.Shader SHADER = new Adjusting.Shader("a",
			MAIN);
	private static final String WIND = "#pragma se control min=0 max=1\n" +
			"const float WIND = 0.3;\n";
	private static final String INK = "#pragma se control\n" +
			"const vec3 INK = vec3(0.8, 0.4, 0.2);\n";
	private static final String LIGHTS = "#pragma se control " +
			"choices=\"Street, Neon\"\nconst int LIGHTS = 0;\n";
	private static final String TEXT = WIND + INK + LIGHTS +
			"void main() {}\n";
	private static final String NO_INK = TEXT.replace(INK, "//" + INK);
	private static final double[] BLUE = {0, 0, 1};

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final List<Integer> builds = new ArrayList<>();
	private PictureStore store;
	private Adjusting panel;
	// As while a rename is not followed yet.
	private boolean refuses;

	@Before
	public void setUp() throws IOException {
		store = Previews.store(temp.newFolder("store"));
		panel = new Adjusting(new Adjusting.Host() {
			@Override
			public void build(@NonNull Map<Control.Key, double[]> values,
					boolean open) {
				builds.add(values.size());
			}

			@Override
			public boolean set(@NonNull Control.Key key,
					@NonNull double[] value) {
				return true;
			}

			@Override
			public void setSpeed(float speed) {
			}

			@Override
			public void keep(@NonNull Adjusting.Shader shader,
					@NonNull List<Control> controls,
					@NonNull Map<Control.Key, double[]> values,
					@NonNull Runnable refused) {
				if (refuses) {
					refused.run();
					return;
				}
				assertNull(ChosenValues.keep(store, shader.path(), controls,
						values));
			}
		});
		read(TEXT).run();
		panel.open();
	}

	@Test
	public void aPragmaHalfTypedLosesNothing() {
		panel.choose(control("INK"), BLUE);
		panel.choose(control("WIND"), new double[]{0.8});
		read(NO_INK).run();
		read(TEXT).run();
		assertArrayEquals(BLUE, panel.value(control("INK")), 0);
	}

	@Test
	public void aWordHalfTypedLosesNothing() {
		panel.choose(control("LIGHTS"), new double[]{1});
		panel.choose(control("WIND"), new double[]{0.8});
		read(TEXT.replace("Neon", "Neo")).run();
		read(TEXT).run();
		assertArrayEquals(new double[]{1}, panel.value(control("LIGHTS")), 0);
	}

	@Test
	public void aStoreReadTooEarlyLosesNothing() {
		panel.choose(control("INK"), BLUE);
		Runnable early = read(NO_INK);
		panel.choose(control("WIND"), new double[]{0.8});
		early.run();
		assertArrayEquals(new double[]{0.8}, panel.value(control("WIND")), 0);
		read(TEXT).run();
		assertArrayEquals(BLUE, panel.value(control("INK")), 0);
		assertArrayEquals(new double[]{0.8}, panel.value(control("WIND")), 0);
	}

	// The build without its line comes while the finger is still down.
	@Test
	public void whatAFingerHoldsIsKeptAsItsLineGoes() {
		panel.move(control("INK"), BLUE);
		read(NO_INK).run();
		read(TEXT).run();
		assertArrayEquals(BLUE, panel.value(control("INK")), 0);
	}

	// Done, before a build that read the store too early runs.
	@Test
	public void aPanelJustClosedHandsItsValuesOn() {
		Runnable early = read(TEXT);
		panel.choose(control("INK"), BLUE);
		panel.close();
		builds.clear();
		early.run();
		assertArrayEquals(BLUE, panel.value(control("INK")), 0);
		assertEquals(List.of(1), builds);
		// What was read in time needs no other build.
		read(TEXT).run();
		assertEquals(List.of(1), builds);
	}

	// Typed over and back, and the build between read the store but was
	// replaced before the panel heard of it: what shows is kept.
	@Test
	public void aValueTheStoreDroppedUnheardIsKeptAgain() {
		panel.choose(control("WIND"), new double[]{0.8});
		read(TEXT.replace("0.3", "0.4"));
		read(TEXT).run();
		assertArrayEquals(new double[]{0.8}, panel.value(control("WIND")), 0);
		assertArrayEquals(new double[]{0.8}, kept("WIND"), 0);
	}

	@Test
	public void whatWasRefusedIsKeptWithTheNextChoice() {
		refuses = true;
		panel.choose(control("INK"), BLUE);
		refuses = false;
		panel.choose(control("WIND"), new double[]{0.8});
		assertArrayEquals(BLUE, kept("INK"), 0);
	}

	// What the store has for constant, else the author's.
	private double[] kept(String constant) {
		Control control = control(constant);
		return control.safe(ChosenValues.take(store, MAIN, panel.controls(),
				true, Set.of()).get(control.key()));
	}

	// Reads the store for a build of text; what it returns runs the build.
	private Runnable read(String text) {
		var file = new ProjectFiles.Content(text.getBytes(
				StandardCharsets.UTF_8), "r");
		var files = new HashMap<>(Map.of(MAIN, file));
		var controls = Preparation.prepare(files::get, MAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan().controls();
		var values = ChosenValues.take(store, MAIN, controls, true,
				Set.of(MAIN));
		return () -> panel = panel.runs(SHADER, controls, values);
	}

	private Control control(String constant) {
		for (Control control : panel.controls()) {
			if (control.constant().equals(constant)) {
				return control;
			}
		}
		throw new AssertionError(constant);
	}
}
