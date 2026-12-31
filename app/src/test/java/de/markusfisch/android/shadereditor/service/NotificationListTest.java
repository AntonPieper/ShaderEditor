package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.service.NotificationList.Standing;

public class NotificationListTest implements NotificationList.Listener {
	private final List<String> rows = new ArrayList<>();

	@Override
	public void row(int number, int what, int colour, boolean ongoing) {
		rows.add(number + ":" + what);
	}

	@Override
	public void changed() {
	}

	@Before
	public void listen() {
		NotificationList.sync(List.of(), null);
		NotificationList.add(this);
	}

	@After
	public void forget() {
		NotificationList.remove(this);
		NotificationList.sync(List.of(), null);
	}

	private static List<Standing> first(int count) {
		var all = new ArrayList<Standing>();
		for (int i = 0; i < count; ++i) {
			all.add(new Standing("key" + i, i, false));
		}
		return all;
	}

	@Test
	public void ofFortyThirtyTwoHaveANumberAndTheNextTakesAFreeOne() {
		var all = first(40);
		NotificationList.sync(all, null);
		assertEquals(32, rows.size());
		assertEquals("31:1", rows.get(31));
		rows.clear();
		all.remove(5);
		NotificationList.sync(all, null);
		// It goes, and the oldest that waited comes in its place.
		assertEquals(List.of("5:3", "5:1"), rows);
		rows.clear();
		// One that waits and goes was never listed.
		all.remove(all.size() - 1);
		NotificationList.sync(all, null);
		assertEquals(List.of(), rows);
	}

	@Test
	public void onlyThePostedOrChangedOnesAreSaidAgain() {
		NotificationList.sync(first(2), null);
		rows.clear();
		NotificationList.sync(first(2), "key1");
		assertEquals(List.of("1:2"), rows);
		rows.clear();
		NotificationList.sync(List.of(new Standing("key0", 0, true),
				first(2).get(1)), null);
		assertEquals(List.of("0:2"), rows);
	}

	@Test
	public void theNumberIsTheSmallestFree() {
		NotificationList.sync(first(3), null);
		var all = first(3);
		all.remove(0);
		NotificationList.sync(all, null);
		rows.clear();
		all.add(new Standing("new", 0, false));
		NotificationList.sync(all, "new");
		assertEquals(List.of("0:1"), rows);
	}
}
