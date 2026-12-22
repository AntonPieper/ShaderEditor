package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.activity.managers.AboutMenu.Entry;

// What the site does not have is left out, never grey; an example of the
// app's own is neither hidden nor reported.
public class AboutMenuTest {
	@Test
	public void itOffersWhatThereIsOnly() {
		assertEquals(List.of(Entry.WALLPAPER, Entry.SHARE,
						Entry.FILES, Entry.APART),
				AboutMenu.entries(false, false));
		assertEquals(List.of(Entry.WALLPAPER, Entry.SHARE,
						Entry.FILES, Entry.LIKE, Entry.APART),
				AboutMenu.entries(false, true));
		assertEquals(List.of(Entry.WALLPAPER, Entry.SHARE,
				Entry.FILES), AboutMenu.entries(true, false));
		assertEquals(List.of(Entry.REPORT, Entry.HIDE, Entry.HIDE_AUTHOR),
				AboutMenu.apart(true));
		assertEquals(List.of(Entry.HIDE, Entry.HIDE_AUTHOR),
				AboutMenu.apart(false));
	}
}
