package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Reading;

public class NavigationAdapterTest {
	private static final Level LEVEL = Level.root("abcd1234");

	@Test
	public void theNoticeStandsUnderTheRowsOfAFolderThatEndsThere() {
		List<Item> items = items(3);
		assertEquals(3, items.size());
		assertEquals(3, NavigationAdapter.noticeAt(items));
	}

	@Test
	public void theNoticeStandsOverShowMoreWhereTheRowsShownEnd() {
		// A folder read again keeps its rows, and Show more under them.
		List<Item> items = items(Reading.PAGE + 1);
		assertEquals(Reading.PAGE + 1, items.size());
		assertEquals(Reading.PAGE, NavigationAdapter.noticeAt(items));
	}

	@Test
	public void theNoticeAloneIsFirst() {
		assertEquals(0, NavigationAdapter.noticeAt(List.of()));
	}

	// Tab and TalkBack sort lines that overlap as one, from the left: the
	// heading "All" came between two lines of folders.
	@Test
	public void aHeadingDoesNotReachIntoTheLineAbove() {
		NavigationAdapter.HeadingPlace place =
				NavigationAdapter.headingPlace(6, 4, 0);

		assertEquals(0, place.top());
		// It is still no higher in the list than without its order.
		assertEquals(-12, place.top() + place.bottom());
	}

	private static List<Item> items(int files) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < files; ++i) {
			entries.add(new Reading.Entry("f" + i + ".frag", false));
		}
		Reading reading = Reading.started().listed(entries).again();
		Listing listing = new Listing("many", null, false, true,
				Listing.Bar.NEW, List.of(new Listing.Section(null,
						reading.rows(LEVEL, "Show more", "%1$d of %2$d",
						Order.BY_NAME, null, Set.of()))),
				reading.notice());
		return Item.of(listing, LEVEL, null, null, Set.of());
	}
}
