package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.tuning.ControlValues;

/**
 * A photo of one's own in the place of a picture of the author's (SPEC 3.3
 * rule 8): kept, built with, and in what leaves.
 */
public class PhotoValuesTest {
	private static final String MAIN = """
			#pragma se control "Outside"
			#pragma se input "city.frag" filter=linear mipmap=linear
			uniform sampler2D city;
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			precision mediump float;
			void main() { gl_FragColor = texture2D(city, vec2(SIZE)); }
			""";
	private static final String CITY = """
			precision mediump float;
			void main() { gl_FragColor = vec4(1.0); }
			""";
	private static final ProjectPath RAIN = ProjectPath.of("Rain/main.frag");
	private static final Control.Key OUTSIDE = new Control.Key(RAIN, "city");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final MemoryProjectFiles files = new MemoryProjectFiles();
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		store = Previews.store(temp.newFolder("store"));
		files.put("Rain/main.frag", MAIN).put("Rain/city.frag", CITY)
				.put("Sea/main.frag", MAIN).put("Sea/city.frag", CITY);
	}

	// A PNG of one pixel, with a text chunk that makes each another.
	private static byte[] photo(int n) {
		byte[] png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANS" +
				"UhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9" +
				"awAAAABJRU5ErkJggg==");
		byte[] other = java.util.Arrays.copyOf(png, png.length + 1);
		other[png.length] = (byte) n;
		return other;
	}

	private Control.Value keepPhoto(int n) {
		Control.Value value = ChosenValues.photo(store, photo(n), ".png");
		assertNotNull(value);
		return value;
	}

	private Preparation author(ProjectPath entry) {
		Preparation prepared = Preparation.prepare(files, entry,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(prepared.diagnostics().toString(), prepared.plan());
		return prepared;
	}

	private Said choose(ProjectPath shader, Control.Value value) {
		return ChosenValues.keep(store, shader,
				author(shader).plan().controls(),
				Map.of(new Control.Key(shader, "city"), value));
	}

	private Map<Control.Key, Control.Value> kept(ProjectPath shader) {
		return ChosenValues.take(store, shader,
				author(shader).plan().controls(), true, Set.of());
	}

	private Preparation built(ProjectPath shader) {
		return ControlValues.prepare(author(shader), shader, kept(shader),
				BuiltinNames.ALL);
	}

	private OwnNumbers leaves() {
		return OwnNumbers.of(store, files, RAIN, true, Set.of(),
				BuiltinNames.ALL);
	}

	private static String at(String folder, Control.Value photo) {
		return folder + "/textures/" + photo.photo().getName();
	}

	private static String with(Control.Value photo) {
		return MAIN.replace("city.frag",
				"textures/" + photo.photo().getName());
	}

	private File[] photos() {
		File[] photos = new File(store.folder(), ChosenValues.PHOTOS)
				.listFiles();
		return photos != null ? photos : new File[0];
	}

	private static void isOld(File photo) {
		assertTrue(photo.setLastModified(1));
	}

	private void sweep() {
		ChosenValues.sweep(store, System.currentTimeMillis());
	}

	@Test
	public void aBuildReadsThePhotoAndNotTheAuthors() {
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));

		Preparation built = built(RAIN);
		assertNotNull(built.diagnostics().toString(), built.plan());
		assertTrue(built.files().containsKey(
				ProjectPath.of(at("Rain", photo))));
		assertFalse(built.files().containsKey(
				ProjectPath.of("Rain/city.frag")));
		assertEquals(1, built.plan().programs().size());
		// Opened in the panel it stands in the text, too: no uniform.
		ControlValues.Made open = ControlValues.prepare(author(RAIN), RAIN,
				kept(RAIN), true, BuiltinNames.ALL);
		assertFalse(open.build().set(OUTSIDE, photo));
		assertTrue(open.preparation().files().containsKey(
				ProjectPath.of(at("Rain", photo))));
		// Nothing is written into the code.
		assertEquals(MAIN, files.text("Rain/main.frag"));
	}

	private static RenderPlan.Input input(Preparation built, String uniform) {
		for (RenderPlan.Pass pass : built.plan().passes()) {
			for (RenderPlan.Input input : pass.inputs()) {
				if (input.uniform().equals(uniform)) {
					return input;
				}
			}
		}
		throw new AssertionError(uniform);
	}

	// The engine makes the mipmaps of what an input reads by its sampling.
	@Test
	public void itIsSampledAsTheLineSaysWithItsMipmaps() {
		RenderPlan.Input author = input(author(RAIN), "city");
		assertEquals(RenderPlan.Source.Kind.PASS, author.source().kind());
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		RenderPlan.Input input = input(built(RAIN), "city");
		assertEquals(RenderPlan.Source.Kind.IMAGE, input.source().kind());
		assertEquals(at("Rain", photo), input.source().image().toString());
		assertEquals(HostDirective.Mipmap.LINEAR, input.sampling().mipmap());
		assertEquals(author.sampling(), input.sampling());
	}

	@Test
	public void aVertexFileReadsItAsAFragmentFileDoes() throws IOException {
		String vert = """
				#version 300 es
				#pragma se draw points vertices=4 blend=mix
				#pragma se control "Picture"
				#pragma se input "../Rain/city.frag" filter=linear mipmap=linear
				uniform sampler2D picture;
				void main() {
					gl_Position = textureLod(picture, vec2(0.5), 2.0);
					gl_PointSize = 1.0;
				}
				""";
		ProjectPath entry = ProjectPath.of("Oil/main.frag");
		files.put("Oil/main.vert", vert).put("Oil/main.frag", """
				#version 300 es
				precision mediump float;
				out vec4 color;
				void main() { color = vec4(1.0); }
				""");
		Control control = author(entry).plan().controls().get(0);
		assertEquals("Oil/main.vert", control.file().toString());
		Control.Value photo = keepPhoto(1);
		assertNull(ChosenValues.keep(store, entry, List.of(control),
				Map.of(control.key(), photo)));
		RenderPlan.Input input = input(built(entry), "picture");
		assertEquals(at("Oil", photo), input.source().image().toString());
		assertEquals(HostDirective.Mipmap.LINEAR, input.sampling().mipmap());

		Sharing shared = Sharing.of(files, entry, entry, BuiltinNames.ALL)
				.with(OwnNumbers.of(store, files, entry, true, Set.of(),
						BuiltinNames.ALL));
		assertEquals(vert.replace("../Rain/city.frag", "textures/" +
				photo.photo().getName()), new String(shared.files().get(
				"Oil/main.vert"), StandardCharsets.UTF_8));
		assertArrayEquals(photo(1), shared.files().get(at("Oil", photo)));
	}

	@Test
	public void oneInTwoShadersIsKeptOnceAndGoesWithTheLast() {
		ProjectPath sea = ProjectPath.of("Sea/main.frag");
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		assertNull(choose(sea, keepPhoto(1)));
		assertEquals(1, photos().length);

		isOld(photo.photo());
		assertNull(choose(RAIN, Control.Value.picture("city.frag")));
		sweep();
		assertEquals(1, photos().length);
		assertTrue(kept(RAIN).isEmpty());
		assertEquals(photo, kept(sea).values().iterator().next());

		assertNull(choose(sea, Control.Value.picture("city.frag")));
		sweep();
		assertEquals(0, photos().length);
	}

	// Chosen and not yet named, or taken back and still to be undone.
	@Test
	public void oneThatNothingNamesYetIsNotSwept() {
		Control.Value photo = keepPhoto(1);
		sweep();
		assertTrue(photo.photo().isFile());
		assertNull(choose(RAIN, photo));
		assertEquals(photo, kept(RAIN).get(OUTSIDE));
	}

	@Test
	public void whereWhatIsChosenCannotBeReadNothingIsSwept()
			throws IOException {
		Control.Value photo = keepPhoto(1);
		isOld(photo.photo());
		// A folder in its place is there and cannot be read.
		assertTrue(new File(store.folder(), ChosenValues.FILE).mkdir());
		sweep();
		assertTrue(photo.photo().isFile());
	}

	@Test
	public void onAFullDiskItIsNotKeptAndNothingIsLeft() throws IOException {
		// Nothing can be written below a file.
		Files.write(new File(store.folder(), ChosenValues.PHOTOS).toPath(),
				new byte[1]);
		assertNull(ChosenValues.photo(store, photo(1), ".png"));
		assertTrue(kept(RAIN).isEmpty());
	}

	@Test
	public void aPhotoThatIsGoneShowsTheAuthors() {
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		Map<Control.Key, Control.Value> before = kept(RAIN);
		assertTrue(photo.photo().delete());
		assertTrue(kept(RAIN).isEmpty());
		// Also where it went after it was asked for.
		assertEquals(author(RAIN).files().keySet(), ControlValues.prepare(
				author(RAIN), RAIN, before, BuiltinNames.ALL).files()
				.keySet());
	}

	@Test
	public void aNameThatIsNoPhotosIsNotFollowed() throws IOException {
		assertNull(choose(RAIN, keepPhoto(1)));
		File kept = new File(store.folder(), ChosenValues.FILE);
		String name = photos()[0].getName();
		String text = new String(Files.readAllBytes(kept.toPath()),
				StandardCharsets.UTF_8);
		Files.write(new File(store.folder(), "secret.png").toPath(), photo(2));
		for (String bad : new String[]{"../secret.png", "controls", "",
				name + ".tmp", "photo-1.png"}) {
			Files.write(kept.toPath(), text.replace(name, bad)
					.getBytes(StandardCharsets.UTF_8));
			assertTrue(bad, kept(RAIN).isEmpty());
		}
	}

	@Test
	public void theAuthorRenamesOrRemovesTheControl() {
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		// Another name of the row is no other control.
		files.put("Rain/main.frag", MAIN.replace("Outside", "View"));
		assertEquals(photo, kept(RAIN).get(OUTSIDE));
		// The sampler's name is what it is told by.
		files.put("Rain/main.frag", MAIN.replace("sampler2D city",
				"sampler2D view").replace("texture2D(city", "texture2D(view"));
		assertTrue(kept(RAIN).isEmpty());
		assertNotNull(built(RAIN).plan());
		files.put("Rain/main.frag", MAIN.replace(
				"#pragma se control \"Outside\"\n", ""));
		assertTrue(kept(RAIN).isEmpty());
		assertTrue(leaves().photos(null).isEmpty());
		// Back again, as with a line half typed.
		files.put("Rain/main.frag", MAIN);
		assertEquals(photo, kept(RAIN).get(OUTSIDE));
		// Another picture typed there since ends it, as a number does.
		files.put("Rain/main.frag", MAIN.replace("city.frag", "fog.frag"))
				.put("Rain/fog.frag", CITY);
		assertTrue(kept(RAIN).isEmpty());
	}

	@Test
	public void whatIsSharedNamesThePhotoAndHasIt() throws IOException {
		Control.Value photo = keepPhoto(1);
		assertEquals(0, Sharing.of(files, RAIN, RAIN, BuiltinNames.ALL)
				.with(leaves()).photos());
		assertNull(choose(RAIN, photo));
		Sharing shared = Sharing.of(files, RAIN, RAIN, BuiltinNames.ALL)
				.with(leaves());

		assertEquals(with(photo), new String(shared.files().get(
				"Rain/main.frag"), StandardCharsets.UTF_8));
		assertArrayEquals(photo(1), shared.files().get(at("Rain", photo)));
		assertEquals(photo(1).length, shared.photos());
		assertEquals(MAIN, files.text("Rain/main.frag"));
	}

	// The copy shows it by itself: nothing is kept beside it, and there is
	// nothing to take back.
	@Test
	public void inACopyThePhotoIsTheAuthors() throws IOException {
		Control.Value photo = keepPhoto(1);
		files.put("Copy/main.frag", with(photo))
				.put(at("Copy", photo), photo(1));
		ProjectPath copy = ProjectPath.of("Copy/main.frag");
		assertNull(choose(copy, photo));
		assertTrue(kept(copy).isEmpty());
		Control control = author(copy).plan().controls().get(0);
		assertEquals(photo, control.safe(null));
		assertNull(control.safe(null).photo());
	}

	@Test
	public void theWallpaperHasItsOwnWhateverIsChosenSince()
			throws IOException {
		WallpaperSnapshots snapshots = new WallpaperSnapshots(
				temp.newFolder("wallpaper"));
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		assertNull(snapshots.install(author(RAIN), RAIN, 1f, 0, RAIN, null,
				leaves()));
		WallpaperSnapshots.Snapshot set = snapshots.current();

		assertFalse(snapshots.differs(built(RAIN), Set.of(RAIN), RAIN,
				(read, entry) -> leaves()).reads());
		assertNull(choose(RAIN, Control.Value.picture("city.frag")));
		isOld(photo.photo());
		sweep();
		assertEquals(0, photos().length);
		assertTrue(snapshots.differs(author(RAIN), Set.of(RAIN), RAIN,
				(read, entry) -> leaves()).reads());
		assertArrayEquals(photo(1), Files.readAllBytes(new File(set.folder(),
				at("Rain", photo)).toPath()));

		// A number turned over the wallpaper leaves it there.
		assertNull(snapshots.turn(set, Map.of(new Control.Key(RAIN, "SIZE"),
				Control.Value.of(.25)), BuiltinNames.ALL));
		WallpaperSnapshots.Snapshot now = snapshots.current();
		assertArrayEquals(photo(1), Files.readAllBytes(new File(now.folder(),
				at("Rain", photo)).toPath()));
		Preparation shown = Preparation.prepare(now.files(), RAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(1, shown.plan().programs().size());
	}

	@Test
	public void aPhotoThatCannotBeReadInstallsNothing() throws IOException {
		WallpaperSnapshots snapshots = new WallpaperSnapshots(
				temp.newFolder("wallpaper"));
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		OwnNumbers numbers = leaves();
		assertTrue(photo.photo().delete());
		assertNotNull(snapshots.install(author(RAIN), RAIN, 1f, 0, RAIN, null,
				numbers));
		assertNull(snapshots.current());
	}

	@Test
	public void aSessionThatGoesOnUnderAnotherKeyTakesItAlong()
			throws IOException {
		ProjectSessions sessions = new ProjectSessions(temp.newFolder(
				"sessions"));
		String from = sessions.open(new Locator(Kind.EXAMPLES, "a"));
		String to = sessions.open(new Locator(Kind.COMMUNITY, "b"));
		store = Previews.store(sessions.folder(from));
		Control.Value photo = keepPhoto(1);
		assertNull(choose(RAIN, photo));
		ChosenValues.carry(sessions, from, RAIN, to, RAIN);
		assertTrue(sessions.remove(from));
		assertFalse(photo.photo().exists());
		store = Previews.store(sessions.folder(to));
		assertEquals(photo, kept(RAIN).get(OUTSIDE));
		assertEquals(List.of(photo.photo().getName()),
				List.of(photos()[0].getName()));
	}
}
