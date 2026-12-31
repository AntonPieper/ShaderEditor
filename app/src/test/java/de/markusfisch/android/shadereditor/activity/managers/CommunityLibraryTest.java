package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.ViewModelStore;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteLibrary;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.fragment.FileLinks;
import de.markusfisch.android.shadereditor.fragment.UniformLibraryPageFragment;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// The libraries of Community on the screens. The site's files are on the
// phone and new, so that nothing here asks for them.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class CommunityLibraryTest {
	private static final String CODE =
			"void main() { gl_FragColor = vec4(1.0); }\n";
	private static final String CLOUDS = "// Soft clouds that drift.\n" +
			"#include <mist/mist.glsl>\n" +
			"float clouds(vec2 p) { return mist(p); }\n";
	private static final String MIST = "float mist(vec2 p) { return p.x; }\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		Projects projects = new Projects(RuntimeEnvironment.getApplication());
		Shelf shelf = projects.shelf();
		store(shelf, "index.json", "{\"version\":1}");
		store(shelf, "all.json", "{\"version\":1,\"fields\":[\"id\"," +
				"\"entry\"],\"shaders\":[],\"libraries\":[" +
				"{\"id\":\"ada/bad\",\"line\":\"Hidden\",\"author\":\"ada\"," +
				"\"was\":[]},{\"id\":\"mira/clouds\",\"line\":\"Soft clouds\"," +
				"\"author\":\"mira\",\"was\":[]}]}");
		shelf.hide("ada");
		for (SiteLibrary library : List.of(new SiteLibrary("mira/clouds", 3,
				Map.of("mist", "tim/mist@1"), "clouds.glsl", CLOUDS,
				"LICENSE", "MIT\n"), new SiteLibrary("tim/mist", 1, Map.of(),
				"mist.glsl", MIST, "LICENSE", "MIT\n"))) {
			for (Map.Entry<String, byte[]> file : library.files.entrySet()) {
				shelf.write(CommunityHold.HOME.resolve(file.getKey())
						.toString(), file.getValue(), null);
			}
		}
		folder = ReflectionHelpers.callInstanceMethod(projects.library(),
				"folder");
		write("Sun/main.frag", CODE);
		write("Sun/shader-project.json", "{}\n");
	}

	private static void store(Shelf shelf, String file, String text)
			throws IOException {
		shelf.write(CommunityHold.HOME.resolve(file).toString(),
				text.getBytes(StandardCharsets.UTF_8), null);
	}

	private void write(String file, String text) throws IOException {
		File to = new File(folder, file);
		to.getParentFile().mkdirs();
		Files.write(to.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private String read(String file) throws IOException {
		return new String(Files.readAllBytes(new File(folder, file).toPath()),
				StandardCharsets.UTF_8);
	}

	private void open() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		show("Sun/main.frag");
	}

	private void show(String path) {
		until("the library", () -> files().key() != null);
		files().open(files().key(), ProjectPath.of(path), false);
		until(path + " open", () -> files().file() != null &&
				files().file().getPath().toString().equals(path));
		idle();
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(library(), "files");
	}

	private LibraryPicking picking() {
		return ReflectionHelpers.getField(library(), "libraryPicking");
	}

	private String text() {
		return files().file().getProject().document(
				files().file().getPath()).text().toString();
	}

	// Of the sheet that shows, or null.
	private static TextView from() {
		Dialog dialog = ShadowDialog.getLatestDialog();
		return dialog != null && dialog.isShowing()
				? dialog.findViewById(R.id.library_from) : null;
	}

	// The site does not answer until the test says so.
	private Runnable[] hold() {
		Runnable[] answer = {null};
		CommunityLibraries.Fetcher real = CommunityLibraries.of(screen.get(),
				new Projects(screen.get()));
		ReflectionHelpers.setField(picking(), "community",
				(CommunityLibraries.Fetcher) (id, above, base, done) -> {
					answer[0] = () -> real.fetch(id, above, base, done);
					return () -> answer[0] = null;
				});
		return answer;
	}

	// The other pages have a list of the same id.
	private static View pageOf(FragmentManager fragments) {
		for (Fragment fragment : fragments.getFragments()) {
			View found = fragment instanceof UniformLibraryPageFragment
					? fragment.getView()
					: pageOf(fragment.getChildFragmentManager());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	@Test
	public void thePageListsThoseOnThePhoneAndAsksNobody() {
		ActivityController<AddUniformActivity> page = screens.build(
				AddUniformActivity.class, new Intent()
						.putExtra(AddUniformActivity.PROJECT, "key")
						.putExtra(AddUniformActivity.FILE, "Sun/main.frag")
						.putExtra(AddUniformActivity.COPIES, true)
						.putExtra(AddUniformActivity.LIBRARIES, true)).setup();
		ListView[] list = {null};
		List<String> rows = new ArrayList<>();
		until("the published ones", () -> {
			View shown = pageOf(page.get().getSupportFragmentManager());
			list[0] = shown != null ? shown.findViewById(R.id.uniforms) : null;
			rows.clear();
			for (int i = 0; list[0] != null &&
					i < list[0].getAdapter().getCount(); ++i) {
				View row = list[0].getAdapter().getView(i, null, list[0]);
				TextView title = row.findViewById(R.id.name);
				rows.add(String.valueOf((title != null ? title
						: (TextView) row).getText()));
			}
			return rows.contains("clouds");
		});
		assertFalse(rows.toString(), rows.contains("bad"));
		int at = rows.indexOf("clouds");
		assertEquals(page.get().getString(R.string.library_community),
				rows.get(at - 1));
		assertFalse(list[0].getAdapter().isEnabled(at - 1));
		assertEquals(page.get().getString(R.string.library_community_look),
				rows.get(rows.size() - 1));
		View row = list[0].getAdapter().getView(at, null, list[0]);
		TextView name = row.findViewById(R.id.name);
		// The description starts under the name, beside the picture.
		assertSame(name.getParent(),
				row.findViewById(R.id.rationale).getParent());
		list[0].performItemClick(list[0], at, at);
		assertEquals(Activity.RESULT_OK,
				Shadows.shadowOf(page.get()).getResultCode());
		assertEquals("mira/clouds", Shadows.shadowOf(page.get())
				.getResultIntent().getStringExtra(AddUniformActivity.LIBRARY));
	}

	private static List<String> rows(ActivityController<?> page) {
		View shown = pageOf(((AddUniformActivity) page.get())
				.getSupportFragmentManager());
		ListView list = shown != null ? shown.findViewById(R.id.uniforms)
				: null;
		List<String> rows = new ArrayList<>();
		for (int i = 0; list != null && i < list.getAdapter().getCount();
				++i) {
			View row = list.getAdapter().getView(i, null, list);
			TextView title = row.findViewById(R.id.name);
			rows.add(title == null ? ((TextView) row).getText().toString()
					: title.getText() + ": " + ((TextView) row.findViewById(
							R.id.rationale)).getText());
		}
		return rows;
	}

	// A JVM test has none of the certificates of Android, so the site ends in
	// a failure before anything connects.
	@Test
	public void theAnswerToALookIsSaidAfterATurnToo() {
		String site = "https://a.test/";
		Projects projects = new Projects(RuntimeEnvironment.getApplication());
		List<Runnable> held = new ArrayList<>();
		boolean[] holds = {false};
		Executor threads = task -> {
			if (holds[0]) {
				held.add(task);
			} else {
				task.run();
			}
		};
		ActivityController<AddUniformActivity> page = screens.build(
				AddUniformActivity.class, new Intent()
						.putExtra(AddUniformActivity.PROJECT, "key")
						.putExtra(AddUniformActivity.FILE, "Sun/main.frag")
						.putExtra(AddUniformActivity.COPIES, true)
						.putExtra(AddUniformActivity.LIBRARIES, true));
		ReflectionHelpers.setField(new ViewModelProvider(page.get())
				.get(CommunityHold.class), "catalog", new Catalog(() ->
				new Catalog.Opened(new Site(URI.create(site),
						projects.shelf(), threads, new SiteTrust(
						page.get().getResources())), projects.shelf(),
						Map::of), () -> true, threads,
				new Handler(Looper.getMainLooper())::post));
		page.setup();
		String look = page.get().getString(R.string.library_community_look);
		until("the page", () -> rows(page).contains(look + ": "));
		holds[0] = true;
		ListView list = pageOf(page.get().getSupportFragmentManager())
				.findViewById(R.id.uniforms);
		int last = list.getAdapter().getCount() - 1;
		list.performItemClick(list, last, last);
		String loading = look + ": " + page.get().getString(
				R.string.nav_others_loading);
		assertTrue(rows(page).toString(), rows(page).contains(loading));
		page.recreate();
		until("the page after a turn", () -> rows(page).contains(loading));
		holds[0] = false;
		held.get(0).run();
		idle();
		assertTrue(rows(page).toString(), rows(page).contains(look + ": " +
				page.get().getString(R.string.nav_other_failed,
						page.get().getString(R.string.nav_community))));
	}

	// Its threads are gone, and an answer still asks for the next file.
	@Test
	public void leavingWhileTheSiteIsAskedIsNoError() {
		ViewModelStore store = new ViewModelStore();
		Catalog catalog = new ViewModelProvider(store,
				new ViewModelProvider.NewInstanceFactory())
				.get(CommunityHold.class)
				.catalog(RuntimeEnvironment.getApplication(),
						new Projects(RuntimeEnvironment.getApplication()));
		boolean[] read = {false};
		catalog.read(() -> read[0] = true);
		until("what is stored", () -> read[0]);
		store.clear();
		catalog.reload((fresh, updates) -> {
		});
		assertTrue(catalog.isAsking());
	}

	@Test
	public void oneIsAddedFromItsSheetWithWhatItNeeds() throws IOException {
		open();
		picking().pick(files().key(), "mira/clouds");
		until("the sheet", () -> from() != null);
		assertEquals("by mira · version 3 · MIT licence",
				from().getText().toString());
		assertFalse(new File(folder, "Sun/lib").exists());
		ShadowDialog.getLatestDialog().findViewById(R.id.library_add)
				.performClick();
		until("the line", () -> text().startsWith(
				"#include <clouds/clouds.glsl>"));
		assertEquals(CLOUDS, read("Sun/lib/clouds/clouds.glsl"));
		assertEquals(MIST, read("Sun/lib/mist/mist.glsl"));
	}

	@Test
	@Config(sdk = 35, qualifiers = "de")
	public void whyOneCannotBeAddedIsSaidInGerman() throws IOException {
		Shelf shelf = new Projects(RuntimeEnvironment.getApplication())
				.shelf();
		for (SiteLibrary library : List.of(new SiteLibrary("tim/mist", 1,
				Map.of("mist", "ada/mist@1"), "mist.glsl", MIST, "LICENSE",
				"MIT\n"), new SiteLibrary("ada/mist", 1, Map.of(),
				"mist.glsl", MIST, "LICENSE", "MIT\n"))) {
			for (Map.Entry<String, byte[]> file : library.files.entrySet()) {
				shelf.write(CommunityHold.HOME.resolve(file.getKey())
						.toString(), file.getValue(), null);
			}
		}
		open();
		picking().pick(files().key(), "mira/clouds");
		until("the message", () -> message() != null);
		assertEquals("clouds lässt sich nicht hinzufügen: dafür braucht es " +
				"tim/mist und ada/mist, aber in lib/ ist nur Platz für ein " +
				"mist", message().getText().toString());
	}

	private TextView message() {
		return screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
	}

	@Test
	public void aTurnWhileItLoadsAsksAgain() {
		open();
		hold();
		picking().pick(files().key(), "mira/clouds");
		idle();
		assertNull(from());
		for (int i = 0; i < 2; ++i) {
			Bundle state = new Bundle();
			screen.pause().stop().saveInstanceState(state).destroy();
			screen = screens.build(MainActivity.class).create(state).start()
					.restoreInstanceState(state).postCreate(state).resume()
					.visible();
		}
		until("the sheet", () -> from() != null);
	}

	@Test
	public void nothingComesUpOverAnotherFile() throws IOException {
		write("Moon/main.frag", CODE);
		open();
		Runnable[] answer = hold();
		picking().pick(files().key(), "mira/clouds");
		idle();
		assertNotNull(answer[0]);
		show("Moon/main.frag");
		assertNull("the site is still asked", answer[0]);
		// Nor when the file is shown again.
		show("Sun/main.frag");
		assertNull(from());
	}

	@Test
	public void theDrawerSaysItsVersionAndOffersToLook() throws IOException {
		write("Sun/shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@2\"," +
						"\"color\": \"shadereditor/color@1\"}}\n");
		write("Sun/lib/clouds/clouds.glsl", CLOUDS);
		write("Sun/lib/color/color.glsl", MIST);
		open();
		FolderBrowser browser = ReflectionHelpers.getField(
				ReflectionHelpers.getField(library(), "drawer"), "browser");
		browser.go(Level.folder(files().key(), "Sun/lib/clouds"));
		until("the version", () -> browser.listing() != null &&
				browser.listing().intro() != null);
		assertTrue(browser.listing().intro().published());
		assertEquals("by mira · version 2", browser.listing().intro().text());
		// The app's own is on no site, and updates from the app.
		browser.go(Level.folder(files().key(), "Sun/lib/color"));
		until("its version", () -> browser.listing() != null &&
				browser.listing().intro() != null &&
				browser.listing().intro().key().equals("Sun/lib/color"));
		assertTrue(browser.listing().intro().published());
	}

	private FileLinks missing(ProjectPath path) {
		open();
		FileLinks links = ReflectionHelpers.getField(library(), "links");
		until("the offer", () -> links.missingLibrary(path) != null);
		return links;
	}

	// What is there may be the user's: it is named, and kept if wished.
	@Test
	public void ofAHalfOneTheFilesThatChangeAreNamedFirst()
			throws IOException {
		write("Sun/main.frag", "#include <clouds/clouds.glsl>\n" + CODE);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@3\"}}\n");
		write("Sun/lib/clouds/LICENSE", "mine\n");
		ProjectPath path = ProjectPath.of("Sun/lib/clouds/clouds.glsl");
		missing(path).bringLibrary(path);
		until("the sheet", () -> from() != null);
		// It is put back, not made newer.
		assertEquals("by mira · version 3", from().getText().toString());
		Dialog sheet = ShadowDialog.getLatestDialog();
		LinearLayout files = sheet.findViewById(R.id.library_files);
		StringBuilder named = new StringBuilder();
		for (int i = 0; i < files.getChildCount(); ++i) {
			named.append(((TextView) files.getChildAt(i)).getText())
					.append('\n');
		}
		assertTrue(named.toString(), named.toString().contains("LICENSE") &&
				named.toString().contains("clouds.glsl"));
		assertEquals("mine\n", read("Sun/lib/clouds/LICENSE"));
		sheet.findViewById(R.id.library_apply).performClick();
		until("the files", () ->
				new File(folder, "Sun/lib/clouds/clouds.glsl").isFile() &&
						new File(folder, "Sun/lib/mist/mist.glsl").isFile());
		assertEquals("mine\n", read("Sun/lib/clouds old/LICENSE"));
	}

	// Also of one the app brings.
	@Test
	public void ofAHalfOneOfTheAppTheSheetComesToo() throws IOException {
		write("Sun/main.frag", "#include <drag/drag.glsl>\n" + CODE);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"drag\": \"shadereditor/drag@2\"}}\n");
		write("Sun/lib/drag/drag.frag", "// mine\n");
		ProjectPath path = ProjectPath.of("Sun/lib/drag/drag.glsl");
		missing(path).bringLibrary(path);
		until("the sheet", () -> from() != null);
		ShadowDialog.getLatestDialog().findViewById(R.id.library_apply)
				.performClick();
		until("the files", () ->
				new File(folder, "Sun/lib/drag/read.glsl").isFile() &&
						new File(folder, "Sun/lib/drag/drag.glsl").isFile());
		assertEquals("// mine\n", read("Sun/lib/drag/drag.frag"));
	}

	@Test
	public void anEmptyFolderOfAnotherNameGetsItsFiles() throws IOException {
		write("Sun/main.frag", "#include <sky/clouds.glsl>\n" + CODE);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"sky\": \"mira/clouds@2\"}}\n");
		assertTrue(new File(folder, "Sun/lib/sky").mkdirs());
		ProjectPath path = ProjectPath.of("Sun/lib/sky/clouds.glsl");
		missing(path).bringLibrary(path);
		until("the files", () ->
				new File(folder, "Sun/lib/mist/mist.glsl").isFile() &&
						new File(folder, "Sun/lib/sky/clouds.glsl").isFile());
		assertFalse(new File(folder, "Sun/lib/clouds").exists());
	}

	// "Add color" would bring color.glsl; the line asks for hues.glsl.
	@Test
	public void noneOfTheAppIsOfferedThatLacksTheFile() throws IOException {
		write("Sun/main.frag", "#include <color/hues.glsl>\n" + CODE);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"color\": \"shadereditor/color@1\"}}\n");
		ProjectPath path = ProjectPath.of("Sun/lib/color/color.glsl");
		FileLinks links = missing(path);
		ProjectPath hues = ProjectPath.of("Sun/lib/color/hues.glsl");
		assertNull(links.missingLibrary(hues));
		assertEquals("color", links.lackingLibrary(hues));
		assertNull(links.lackingLibrary(path));
	}

	// A published one is only known once it is here.
	@Test
	public void aPublishedOneThatLacksTheFileIsNotAdded()
			throws IOException {
		write("Sun/main.frag", "#include <clouds/fog.glsl>\n" + CODE);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@3\"}}\n");
		ProjectPath path = ProjectPath.of("Sun/lib/clouds/fog.glsl");
		missing(path).bringLibrary(path);
		String said = screen.get().getString(R.string.library_lacks_file,
				"clouds", "fog.glsl");
		until("the message", () -> {
			View view = screen.get().findViewById(
					com.google.android.material.R.id.snackbar_text);
			return view instanceof TextView text &&
					said.contentEquals(text.getText());
		});
		assertFalse(new File(folder, "Sun/lib/clouds").exists());
	}

	@Test
	public void oneTheManifestNamesComesBackWithoutItsLine()
			throws IOException {
		String code = "#include <clouds/clouds.glsl>\n" + CODE;
		write("Sun/main.frag", code);
		write("Sun/shader-project.json",
				"{\"libraries\": {\"clouds\": \"mira/clouds@2\"}}\n");
		open();
		FileLinks links = ReflectionHelpers.getField(library(), "links");
		ProjectPath missing = ProjectPath.of("Sun/lib/clouds/clouds.glsl");
		assertNull(links.missingLibrary(ProjectPath.of("Sun/fog.glsl")));
		until("the offer", () ->
				"clouds".equals(links.missingLibrary(missing)));
		links.bringLibrary(missing);
		until("the files", () ->
				new File(folder, "Sun/lib/mist/mist.glsl").isFile() &&
						new File(folder, "Sun/lib/clouds/clouds.glsl").isFile());
		assertEquals(code, text());
		until("the manifest", () -> {
			var document = files().file().getProject().document(
					ProjectPath.of("Sun/shader-project.json"));
			return document != null && document.text().toString()
					.contains("\"mira/clouds@3\"");
		});
	}
}
