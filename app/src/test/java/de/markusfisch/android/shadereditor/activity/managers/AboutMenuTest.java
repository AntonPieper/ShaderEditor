package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.activity.managers.AboutMenu.Entry;

// What the site does not have is left out, never grey; an example of the
// app's own is neither hidden nor reported.
public class AboutMenuTest {
	@Test
	public void itOffersWhatThereIsOnly() {
		assertEquals(List.of(Entry.WALLPAPER, Entry.COPY, Entry.SHARE,
						Entry.FILES, Entry.APART),
				AboutMenu.entries(false, false, false));
		assertEquals(List.of(Entry.WALLPAPER, Entry.COPY, Entry.SHARE,
						Entry.FILES, Entry.LIKE, Entry.APART),
				AboutMenu.entries(false, false, true));
		assertEquals(List.of(Entry.WALLPAPER, Entry.COPY, Entry.SHARE,
				Entry.FILES), AboutMenu.entries(true, false, false));
		assertEquals(List.of(Entry.APART),
				AboutMenu.entries(false, true, false));
		assertEquals(List.of(Entry.REPORT, Entry.HIDE, Entry.HIDE_AUTHOR),
				AboutMenu.apart(true));
		assertEquals(List.of(Entry.HIDE, Entry.HIDE_AUTHOR),
				AboutMenu.apart(false));
	}

	// The toolbar's About of the shader that is open: Save a copy is the
	// editor's, of its unsaved text, as the snackbar's; every other entry
	// is the menu's as for any shader.
	@Test
	public void theCopyOfTheOneOpenIsTheEditors() {
		List<String> done = new ArrayList<>();
		AboutMenu.Chosen chosen = AboutMenu.ofOpen(() -> done.add("editor"),
				(entry, answer) -> done.add("menu " + entry));
		chosen.chosen(Entry.COPY, answer(done, true));
		assertEquals(List.of("answered", "editor"), done);
		done.clear();
		chosen.chosen(Entry.WALLPAPER, answer(done, true));
		chosen.chosen(Entry.FILES, answer(done, true));
		assertEquals(List.of("menu WALLPAPER", "menu FILES"), done);
		done.clear();
		// A menu closed meanwhile wants nothing.
		chosen.chosen(Entry.COPY, answer(done, false));
		assertEquals(List.of("answered"), done);
	}

	private static AboutMenu.Answer answer(@NonNull List<String> done,
			boolean open) {
		return new AboutMenu.Answer() {
			@Override
			public void loading() {
				done.add("loading");
			}

			@Override
			public boolean answered() {
				done.add("answered");
				return open;
			}
		};
	}
}
