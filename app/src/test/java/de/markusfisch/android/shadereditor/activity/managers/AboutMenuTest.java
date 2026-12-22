package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.activity.managers.AboutMenu.Entry;

// What the site does not have is left out, never grey.
public class AboutMenuTest {
	@Test
	public void itOffersWhatThereIsOnly() {
		assertEquals(List.of(Entry.WALLPAPER, Entry.SHARE, Entry.FILES),
				AboutMenu.entries(false));
		assertEquals(List.of(Entry.WALLPAPER, Entry.SHARE, Entry.FILES,
				Entry.LIKE), AboutMenu.entries(true));
	}
}
