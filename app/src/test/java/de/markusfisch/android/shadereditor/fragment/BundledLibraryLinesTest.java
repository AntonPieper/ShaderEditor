package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Intent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.navigation.Readme;

// What the list of libraries says of each the app brings.
@RunWith(RobolectricTestRunner.class)
public class BundledLibraryLinesTest {
	private static final String FOLDER = "src/debug/assets/libraries";

	@Rule
	public final Screens screens = new Screens();

	private final Locale before = Locale.getDefault();

	@After
	public void speakAsBefore() {
		Locale.setDefault(before);
	}

	@Test
	public void eachHasALineInEveryLanguage() throws IOException {
		Set<String> libraries = new TreeSet<>();
		Set<String> readmes = new TreeSet<>();
		for (File file : new File(FOLDER).listFiles()) {
			(file.isDirectory() ? libraries : readmes).add(file.getName());
		}
		assertEquals(Set.of("README.md", "README.de.md", "README.ru.md",
				"README.uk.md", "README.zh.md", "README.zh-TW.md"), readmes);
		for (String readme : readmes) {
			Set<String> said = new TreeSet<>();
			for (Readme.Linked linked : Readme.linked(new String(
					Files.readAllBytes(new File(FOLDER, readme).toPath()),
					StandardCharsets.UTF_8), libraries)) {
				assertNotNull(readme + " " + linked.name(), linked.line());
				said.add(linked.name());
			}
			assertEquals(readme, libraries, said);
		}
		assertEquals(libraries, UniformLibraryPageFragment.bundled(
				RuntimeEnvironment.getApplication(), Locale.GERMANY).keySet());
	}

	@Test
	public void theSheetBeginsWithTheListsLine() {
		var context = RuntimeEnvironment.getApplication();
		assertEquals("Lässt Helles in die Umgebung leuchten. Read on.",
				UniformLibraryPageFragment.said(context, "glow",
						"Light that spills. Read on.", Locale.GERMANY));
		assertEquals("Own words.", UniformLibraryPageFragment.said(context,
				"renamed", "Own words.", Locale.GERMANY));
	}

	@Test
	public void aGermanListIsSearchedInBothLanguages() {
		RuntimeEnvironment.setQualifiers("de");
		Locale.setDefault(Locale.GERMANY);
		var page = screens.build(AddUniformActivity.class, new Intent()
				.putExtra(AddUniformActivity.PROJECT, "key")
				.putExtra(AddUniformActivity.FILE, "Sun/main.frag")
				.putExtra(AddUniformActivity.COPIES, true)
				.putExtra(AddUniformActivity.LIBRARIES, true)).setup();
		Screens.until("the page", () -> find(
				page.get().getSupportFragmentManager()) != null);
		UniformLibraryPageFragment libraries =
				find(page.get().getSupportFragmentManager());
		String glow = "glow: Lässt Helles in die Umgebung leuchten.";
		for (String query : new String[]{"umgebung", "surroundings"}) {
			libraries.onSearch(query);
			assertEquals(query, List.of(glow), rows(libraries));
		}
		libraries.onSearch("README");
		assertEquals(List.of(), rows(libraries));
	}

	private static UniformLibraryPageFragment find(FragmentManager in) {
		for (Fragment fragment : in.getFragments()) {
			UniformLibraryPageFragment found =
					fragment instanceof UniformLibraryPageFragment page &&
							page.getView() != null
							? page
							: find(fragment.getChildFragmentManager());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	// The libraries shown, without the headings.
	private static List<String> rows(Fragment libraries) {
		ListView list = libraries.requireView().findViewById(
				de.markusfisch.android.shadereditor.R.id.uniforms);
		List<String> rows = new ArrayList<>();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			View row = list.getAdapter().getView(i, null, list);
			TextView name = row.findViewById(
					de.markusfisch.android.shadereditor.R.id.name);
			if (name != null) {
				TextView line = row.findViewById(
						de.markusfisch.android.shadereditor.R.id.rationale);
				rows.add(name.getText() + ": " + line.getText());
			}
		}
		return rows;
	}
}
