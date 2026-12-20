package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class AppIconChoiceTest {
	private static final List<String> NAMES = List.of("a", "b", "c", "d");

	private static List<AppIconChoice.Entry> entries(String... enabled) {
		var list = new ArrayList<AppIconChoice.Entry>();
		for (String name : NAMES) {
			list.add(new AppIconChoice.Entry(name,
					List.of(enabled).contains(name)));
		}
		return list;
	}

	private static List<AppIconChoice.Entry> apply(
			List<AppIconChoice.Entry> entries,
			List<AppIconChoice.Change> changes) {
		var state = new ArrayList<>(entries);
		for (AppIconChoice.Change change : changes) {
			state.replaceAll(e -> e.component().equals(change.component())
					? new AppIconChoice.Entry(e.component(), change.enabled())
					: e);
		}
		return state;
	}

	private static long enabled(List<AppIconChoice.Entry> entries) {
		return entries.stream().filter(AppIconChoice.Entry::enabled).count();
	}

	@Test
	public void theNewEntryIsEnabledBeforeTheOldOneIsDisabled() {
		assertEquals(List.of(
				new AppIconChoice.Change("c", true),
				new AppIconChoice.Change("a", false)),
				AppIconChoice.choose(entries("a"), "c"));
	}

	@Test
	public void choosingTheChosenOneChangesNothing() {
		assertTrue(AppIconChoice.choose(entries("b"), "b").isEmpty());
	}

	@Test
	public void anUnknownTargetChangesNothing() {
		assertTrue(AppIconChoice.choose(entries("a"), "x").isEmpty());
	}

	@Test
	public void everyChoiceFromEveryStateEndsWithOnlyTheTarget() {
		for (String from : NAMES) {
			for (String to : NAMES) {
				var result = apply(entries(from),
						AppIconChoice.choose(entries(from), to));
				assertEquals(entries(to), result);
			}
		}
	}

	@Test
	public void theAppIsNeverWithoutAnEntryWhileItChanges() {
		for (String from : NAMES) {
			for (String to : NAMES) {
				var changes = AppIconChoice.choose(entries(from), to);
				var state = entries(from);
				for (AppIconChoice.Change change : changes) {
					state = new ArrayList<>(apply(state, List.of(change)));
					assertTrue(from + " to " + to, enabled(state) >= 1);
				}
			}
		}
	}

	// The process died after any number of the changes.
	@Test
	public void aKillInTheMiddleIsRepairedToExactlyOneEntry() {
		for (String from : NAMES) {
			for (String to : NAMES) {
				var changes = AppIconChoice.choose(entries(from), to);
				for (int done = 0; done <= changes.size(); ++done) {
					var state = apply(entries(from),
							changes.subList(0, done));
					var repaired = apply(state,
							AppIconChoice.repair(state));
					assertEquals(from + " to " + to + " after " + done,
							1, enabled(repaired));
				}
			}
		}
	}

	@Test
	public void repairKeepsAHealthyStateAsItIs() {
		assertTrue(AppIconChoice.repair(entries("c")).isEmpty());
	}

	@Test
	public void repairEnablesTheDefaultWhenAnAliasWasRemoved() {
		assertEquals(List.of(new AppIconChoice.Change("a", true)),
				AppIconChoice.repair(entries()));
	}

	@Test
	public void repairKeepsTheFirstOfTwoEnabledEntries() {
		assertEquals("b", AppIconChoice.chosen(entries("d", "b")));
		assertEquals(List.of(new AppIconChoice.Change("d", false)),
				AppIconChoice.repair(entries("b", "d")));
	}
}
