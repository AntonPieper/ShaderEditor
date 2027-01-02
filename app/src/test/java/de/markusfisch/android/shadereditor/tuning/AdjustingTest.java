package de.markusfisch.android.shadereditor.tuning;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What the open panel of a shader's controls builds and keeps (SPEC 3.3,
// ENGINE 2.6): a build to open and one to close, none for a drag.
public class AdjustingTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final Control DROPS = control("DROPS",
			Control.Kind.FLOAT, 0, 1, List.of(), 0.5);
	private static final Control LIGHTS = control("LIGHTS",
			Control.Kind.CHOICE, 0, 2, List.of("Street", "Neon", "Harbour"),
			0);
	private static final Control COUNT = control("COUNT", Control.Kind.INT,
			1, 8, List.of(), 4);
	private static final Control SPEED = control(Control.TIME,
			Control.Kind.SPEED, 0, 2, List.of(), 1);
	private static final Adjusting.Shader RAIN = new Adjusting.Shader("a",
			MAIN);
	private static final Adjusting.Shader SNOW = new Adjusting.Shader("a",
			ProjectPath.of("snow.frag"));
	private static final List<Control> ALL = List.of(DROPS, LIGHTS, COUNT,
			SPEED);

	// What the panel asked for, in order.
	private final List<String> asked = new ArrayList<>();
	private final List<Map<Control.Key, Control.Value>> kept = new ArrayList<>();
	private final List<Adjusting.Shader> keptFor = new ArrayList<>();
	// GLSL needs these as constants: no uniform takes them.
	private final Set<Control.Key> constants = new HashSet<>();
	private final List<Float> speeds = new ArrayList<>();

	private final Adjusting.Host host = new Adjusting.Host() {
		@Override
		public void build(@NonNull Map<Control.Key, Control.Value> values,
				boolean open) {
			asked.add((open ? "uniforms " : "text ") + text(values));
		}

		@Override
		public boolean set(@NonNull Control.Key key,
				@NonNull Control.Value value) {
			return !constants.contains(key);
		}

		@Override
		public void setSpeed(float speed) {
			speeds.add(speed);
		}

		@Override
		public void keep(@NonNull Adjusting.Shader shader,
				@NonNull List<Control> controls,
				@NonNull Map<Control.Key, Control.Value> values,
				@NonNull Runnable refused) {
			keptFor.add(shader);
			kept.add(values);
		}
	};

	@Test
	public void openingAndClosingBuildOnceEach() {
		var panel = panel(ALL, Map.of(DROPS.key(),
				Control.Value.of(0.85)));
		panel.open();
		panel.open();
		assertEquals(List.of("uniforms DROPS=0.85"), asked);
		assertFalse(panel.close());
		assertFalse(panel.close());
		assertEquals(List.of("uniforms DROPS=0.85", "text DROPS=0.85"),
				asked);
		// Nothing changed, nothing is kept.
		assertTrue(kept.isEmpty());
	}

	@Test
	public void aDragBuildsNothingAndIsKeptWhenTheFingerLifts() {
		var panel = panel(ALL, Map.of());
		panel.open();
		for (int i = 1; i <= 50; ++i) {
			panel.move(DROPS, Control.Value.of(0.5 + i / 100.0));
		}
		assertEquals(1, asked.size());
		assertTrue(kept.isEmpty());
		panel.rest();
		assertEquals(1, asked.size());
		assertEquals(1, kept.size());
		assertEquals("DROPS=1.0", text(kept.get(0)));
		// A rest without a move keeps nothing more.
		panel.rest();
		assertEquals(1, kept.size());
		assertTrue(panel.close());
		assertEquals("text DROPS=1.0", asked.get(1));
	}

	@Test
	public void aConstantIsBuiltWhenTheFingerRests() {
		constants.add(COUNT.key());
		var panel = panel(ALL, Map.of());
		panel.open();
		panel.move(COUNT, Control.Value.of(5));
		panel.move(COUNT, Control.Value.of(6));
		assertEquals(1, asked.size());
		panel.rest();
		assertEquals(List.of("uniforms ", "uniforms COUNT=6.0"), asked);
		// A choice is moved and at rest at once.
		panel.choose(LIGHTS, Control.Value.of(2));
		assertEquals(2, asked.size());
		assertEquals("LIGHTS=2.0 COUNT=6.0", text(kept.get(1)));
	}

	@Test
	public void theSpeedGoesToTheClockAndBuildsNothing() {
		var panel = panel(ALL, Map.of());
		panel.open();
		panel.choose(SPEED, Control.Value.of(0.25));
		assertEquals(List.of(0.25f), speeds);
		assertEquals(1, asked.size());
		assertEquals("time=0.25", text(kept.get(0)));
	}

	@Test
	public void aChangedRowHasItsArrowUntilItIsReset() {
		var panel = panel(ALL, Map.of(LIGHTS.key(),
				Control.Value.of(1)));
		assertTrue(panel.isChanged(LIGHTS));
		assertFalse(panel.isChanged(DROPS));
		assertTrue(panel.anyChanged());
		panel.open();
		panel.reset(LIGHTS);
		assertFalse(panel.isChanged(LIGHTS));
		assertFalse(panel.anyChanged());
		assertEquals("", text(kept.get(0)));
		// Back at the author's by a drag: no arrow either.
		panel.move(DROPS, Control.Value.of(0.7));
		assertTrue(panel.isChanged(DROPS));
		panel.move(DROPS, Control.Value.of(0.5));
		assertFalse(panel.isChanged(DROPS));
	}

	@Test
	public void resetAllAndItsUndo() {
		var panel = panel(ALL, Map.of(DROPS.key(),
				Control.Value.of(0.85), LIGHTS.key(), Control.Value.of(1)));
		panel.open();
		assertFalse(panel.canUndoReset());
		panel.resetAll();
		assertFalse(panel.anyChanged());
		assertTrue(panel.canUndoReset());
		assertEquals("", text(kept.get(0)));
		panel.undoReset();
		assertFalse(panel.canUndoReset());
		assertEquals(Control.Value.of(0.85), panel.value(DROPS));
		assertEquals(Control.Value.of(1), panel.value(LIGHTS));
		assertEquals("DROPS=0.85 LIGHTS=1.0", text(kept.get(1)));
		// Another change ends what can be undone.
		panel.resetAll();
		panel.choose(LIGHTS, Control.Value.of(2));
		assertFalse(panel.canUndoReset());
		// Nothing to reset: Reset all does nothing.
		panel.resetAll();
		panel.resetAll();
		assertTrue(panel.canUndoReset());
		assertEquals(1, asked.size());
	}

	@Test
	public void closingSaysWhetherSomethingChangedWhileOpen() {
		var panel = panel(ALL, Map.of(DROPS.key(),
				Control.Value.of(0.85)));
		panel.open();
		assertFalse(panel.close());
		panel.open();
		panel.move(DROPS, Control.Value.of(0.6));
		// Done keeps what a finger still holds.
		assertTrue(panel.close());
		assertEquals("DROPS=0.6", text(kept.get(0)));
		// Closed, nothing moves.
		panel.move(DROPS, Control.Value.of(0.1));
		assertEquals(Control.Value.of(0.6), panel.value(DROPS));
	}

	@Test
	public void valuesHandedInAreMadeSafe() {
		var panel = panel(ALL, Map.of(DROPS.key(),
				Control.Value.of(7), COUNT.key(), Control.Value.of(Double.NaN)));
		assertEquals(Control.Value.of(1), panel.value(DROPS));
		assertFalse(panel.isChanged(COUNT));
		panel.open();
		panel.move(COUNT, Control.Value.of(4.6));
		assertEquals(Control.Value.of(5), panel.value(COUNT));
	}

	@Test
	public void aBuildOfTheTextWhileOpenIsFollowedByThePanels() {
		var panel = panel(ALL, Map.of());
		assertFalse(panel.runs(RAIN, ALL, Map.of()).isOpen());
		assertTrue(asked.isEmpty());
		panel.open();
		panel.move(DROPS, Control.Value.of(0.6));
		// What a finger moved and nothing has kept yet stays.
		assertSame(panel, panel.runs(RAIN, ALL, Map.of()));
		assertTrue(panel.isOpen());
		assertEquals(List.of("uniforms ", "uniforms DROPS=0.6"), asked);
		panel.rest();
		assertEquals("DROPS=0.6", text(kept.get(0)));
	}

	// Two shaders may have the very same controls, those of an include.
	@Test
	public void anotherShaderHasItsOwnPanelAndClosesThisOne() {
		var panel = panel(ALL, Map.of());
		panel.open();
		panel.move(DROPS, Control.Value.of(0.6));
		var other = panel.runs(SNOW, ALL, Map.of(DROPS.key(),
				Control.Value.of(0.1)));
		assertFalse(panel.isOpen());
		assertFalse(other.isOpen());
		// The old one is over: it builds and keeps nothing any more.
		assertFalse(panel.close());
		panel.rest();
		assertEquals(List.of("uniforms "), asked);
		assertTrue(kept.isEmpty());
		other.open();
		other.choose(LIGHTS, Control.Value.of(1));
		assertEquals(List.of(SNOW), keptFor);
		assertEquals("DROPS=0.1 LIGHTS=1.0", text(kept.get(0)));
	}

	// The build that replaced it has read what is chosen: a value that was
	// discarded because its constant is gone never comes back.
	@Test
	public void otherControlsOfTheShaderComeWithTheValuesOfTheirBuild() {
		var panel = panel(ALL, Map.of(DROPS.key(), Control.Value.of(0.85),
				LIGHTS.key(), Control.Value.of(1)));
		panel.open();
		var next = panel.runs(RAIN, List.of(LIGHTS), Map.of(LIGHTS.key(),
				Control.Value.of(1)));
		assertFalse(panel.isOpen());
		assertTrue(next.isOpen());
		assertEquals(List.of("uniforms DROPS=0.85 LIGHTS=1.0",
				"uniforms LIGHTS=1.0"), asked);
		assertTrue(kept.isEmpty());
		// Without controls nothing is left to be open.
		assertFalse(next.runs(RAIN, List.of(), Map.of()).isOpen());
		assertEquals(2, asked.size());
	}

	// A line typed above them: the same controls, of another line. The
	// store may have been read before the finger lifted, too.
	@Test
	public void whatAFingerMovedGoesOverToTheNextBuildAndIsKept() {
		var panel = panel(ALL, Map.of(LIGHTS.key(), Control.Value.of(2)));
		panel.open();
		panel.move(DROPS, Control.Value.of(0.8));
		panel.move(SPEED, Control.Value.of(2));
		var next = panel.runs(RAIN, moved(ALL), Map.of(LIGHTS.key(),
				Control.Value.of(2)));
		assertEquals(Control.Value.of(0.8), next.value(DROPS));
		assertEquals("DROPS=0.8 LIGHTS=2.0 time=2.0", text(kept.get(0)));
		assertEquals("uniforms DROPS=0.8 LIGHTS=2.0 time=2.0", asked.get(1));
		assertEquals(List.of(2f, 2f), speeds);
		// Kept by the build, and again as the store lacks it.
		assertEquals(2, kept.size());
		next.reset(DROPS);
		var read = Map.of(DROPS.key(), Control.Value.of(0.8), LIGHTS.key(),
				Control.Value.of(2), SPEED.key(), Control.Value.of(2));
		next = next.runs(RAIN, ALL, read);
		assertFalse(next.isChanged(DROPS));
		// The reset, and again as the store was read before it.
		assertEquals(4, kept.size());
		assertEquals("LIGHTS=2.0 time=2.0", text(kept.get(3)));
		// What the store has is not written again.
		next.runs(RAIN, ALL, Map.of(LIGHTS.key(), Control.Value.of(2),
				SPEED.key(), Control.Value.of(2)));
		assertEquals(4, kept.size());
	}

	// Typed after it was chosen: the author's new number, as the store has
	// it, and a word that is a choice no more.
	@Test
	public void whatTheTextChangedUnderAFingerIsTheTexts() {
		var panel = panel(ALL, Map.of());
		panel.open();
		panel.choose(DROPS, Control.Value.of(0.8));
		panel.choose(LIGHTS, Control.Value.of(1));
		var drops = control("DROPS", Control.Kind.FLOAT, 0, 1, List.of(),
				0.25);
		var next = panel.runs(RAIN, List.of(drops, control("LIGHTS",
				Control.Kind.CHOICE, 0, 1, List.of("Street", "Harbour"), 0)),
				Map.of());
		assertFalse(next.anyChanged());
		panel = panel(ALL, Map.of());
		panel.open();
		panel.choose(LIGHTS, Control.Value.of(1));
		next = panel.runs(RAIN, List.of(control("LIGHTS",
				Control.Kind.CHOICE, 0, 2,
				List.of("Street", "Harbour", "Neon"), 0)), Map.of());
		assertEquals(Control.Value.of(2), next.value(LIGHTS));
	}

	@Test
	public void whatClosingBuiltIsNotBuiltAgain() {
		constants.add(COUNT.key());
		var panel = panel(ALL, Map.of());
		panel.open();
		panel.move(COUNT, Control.Value.of(5));
		panel.close();
		panel.open();
		assertEquals(3, asked.size());
		panel.rest();
		assertEquals(3, asked.size());
	}

	private static List<Control> moved(List<Control> controls) {
		var moved = new ArrayList<Control>();
		for (Control c : controls) {
			moved.add(new Control(c.file(), c.pragma() + 1, c.line() + 1,
					c.constant(), c.name(), c.kind(), c.min(), c.max(),
					c.choices(), c.author(), c.statement(), c.value()));
		}
		return moved;
	}

	private Adjusting panel(List<Control> controls,
			Map<Control.Key, Control.Value> values) {
		return new Adjusting(host).runs(RAIN, controls, values);
	}

	private static String text(Map<Control.Key, Control.Value> values) {
		StringBuilder text = new StringBuilder();
		for (Control control : ALL) {
			Control.Value value = values.get(control.key());
			if (value != null) {
				text.append(text.length() > 0 ? " " : "")
						.append(control.constant()).append('=')
						.append(value.number());
			}
		}
		return text.toString();
	}

	private static Control control(String constant, Control.Kind kind,
			double min, double max, List<String> choices, double author) {
		return new Control(MAIN, 1, 2, constant, constant, kind, min, max,
				choices, Control.Value.of(author), null, null);
	}
}
