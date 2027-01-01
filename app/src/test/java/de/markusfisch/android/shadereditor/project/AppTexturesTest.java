package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;

public class AppTexturesTest {
	private static final byte[] NOISE = {1, 2, 3};
	private static final byte[] OTHER = {4, 5, 6};
	private static final ProjectPath BARE =
			ProjectPath.parse("Shaders/St/bare.frag").value();

	// A folder that lists, and refuses writes when asked.
	private static final class Folder implements ProjectStore {
		final Map<ProjectPath, byte[]> files = new HashMap<>();
		final List<ProjectPath> written = new ArrayList<>();
		String refuses;
		// Every read fails, as of a folder that cannot be opened.
		String unreadable;
		// Names of folders, which list but do not read.
		final List<String> folders = new ArrayList<>();
		String unlisted;

		Folder put(String path, byte[] bytes) {
			files.put(ProjectPath.parse(path).value(), bytes);
			return this;
		}

		@Override
		public Read read(ProjectPath path) {
			if (unreadable != null || folders.contains(path.getFileName())) {
				return new Failed(unreadable != null
						? unreadable
						: "it is a folder");
			}
			byte[] bytes = files.get(path);
			return bytes != null ? new Content(bytes, "r") : null;
		}

		@Override
		public Listing list(ProjectPath folder) {
			if (unlisted != null) {
				return new Unlisted(unlisted);
			}
			List<Entry> entries = new ArrayList<>();
			for (String name : folders) {
				entries.add(new Entry(name, true));
			}
			for (ProjectPath path : files.keySet()) {
				entries.add(new Entry(path.getFileName(), false));
			}
			return new Entries(entries);
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expectedRevision) {
			if (refuses != null) {
				return new Refused(Refusal.FAILED, refuses);
			}
			files.put(path, bytes);
			written.add(path);
			return new Done("w");
		}
	}

	// The app's pictures by the path the conversion gives them.
	private static ProjectFiles app(String path, byte[] bytes) {
		return p -> p.toString().equals(path)
				? new ProjectFiles.Content(bytes, "a")
				: null;
	}

	private static LegacyShaderConverter.Result convert(String text,
			boolean atlas) {
		return LegacyShaderConverter.convert(text,
				name -> new LegacyShaderConverter.LibraryTexture(
						atlas, 64, 64), Set.of("time"));
	}

	private static AppTextures.Brought bring(String statement, Folder folder,
			ProjectPath edited) {
		LegacyShaderConverter.Result conversion = convert(statement, false);
		String path = conversion.textures().get(0).path().toString();
		return AppTextures.bring(conversion, app(path, NOISE), folder, edited,
				null, null);
	}

	@Test
	public void aFreeNameIsCopiedAndNamedFromTheFile() {
		Folder folder = new Folder();
		AppTextures.Brought brought = bring(
				"uniform sampler2D noise;///min:nearest", folder, BARE);
		assertNull(brought.problem());
		assertEquals(List.of(ProjectPath.parse("textures/noise.png").value()),
				folder.written);
		assertTrue(brought.text().startsWith(
				"#pragma se input \"../../textures/noise.png\""));
		assertTrue(brought.text().contains("min=nearest"));
		assertTrue(brought.text().endsWith("uniform sampler2D noise;"));
	}

	@Test
	public void theSameBytesAreUsedAsTheyAre() {
		Folder folder = new Folder().put("textures/noise.png", NOISE);
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertTrue(folder.written.isEmpty());
		assertTrue(brought.text().contains("\"../../textures/noise.png\""));
	}

	@Test
	public void otherBytesAreNeverWrittenOver() {
		Folder folder = new Folder().put("textures/noise.png", OTHER);
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertArrayEquals(OTHER, folder.files.get(
				ProjectPath.parse("textures/noise.png").value()));
		assertArrayEquals(NOISE, folder.files.get(
				ProjectPath.parse("textures/noise 2.png").value()));
		assertTrue(brought.text().contains(
				"\"../../textures/noise 2.png\""));
	}

	@Test
	public void twoChoicesOfOneTextureMakeOneFile() {
		Folder folder = new Folder().put("textures/noise.png", OTHER);
		bring("uniform sampler2D noise;", folder, BARE);
		AppTextures.Brought again = bring("uniform sampler2D noise;",
				folder, BARE);
		assertEquals(1, folder.written.size());
		assertTrue(again.text().contains("textures/noise 2.png"));
	}

	@Test
	public void aNameThatDiffersInCaseOnlyIsTaken() {
		Folder folder = new Folder().put("textures/Noise.png", OTHER);
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertEquals(2, folder.files.size());
		assertTrue(brought.text().contains("textures/noise 2.png"));
	}

	@Test
	public void aTextureNamedLikeABuiltinKeepsItsFileAndRenamesTheUniform() {
		Folder folder = new Folder();
		AppTextures.Brought brought = bring("uniform sampler2D time;",
				folder, BARE);
		assertTrue(folder.files.containsKey(
				ProjectPath.parse("textures/time.png").value()));
		assertTrue(brought.text().contains("uniform sampler2D time_texture;"));
	}

	@Test
	public void aFileAtTheRootReachesTheCopyWithoutDots() {
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				new Folder(), ProjectPath.parse("a.frag").value());
		assertTrue(brought.text().contains("\"textures/noise.png\""));
	}

	@Test
	public void aCubeMapIsCopiedAsItsStrip() {
		Folder folder = new Folder();
		LegacyShaderConverter.Result conversion = convert(
				"uniform samplerCube sky;///wrap:clamp", true);
		AppTextures.Brought brought = AppTextures.bring(conversion,
				app("textures/sky.png", NOISE), folder, BARE, null, null);
		assertTrue(folder.files.containsKey(
				ProjectPath.parse("textures/sky.png").value()));
		assertEquals("#pragma se input \"../../textures/sky.png\" " +
				"min=nearest mag=linear mipmap=linear\n" +
				"uniform samplerCube sky;", brought.text());
	}

	@Test
	public void aRefusedWriteSaysWhyAndPlacesNothing() {
		Folder folder = new Folder();
		folder.refuses = "the folder is read-only";
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertNull(brought.text());
		assertEquals("noise", brought.name());
		assertEquals("the folder is read-only", brought.problem().english());
		assertTrue(folder.files.isEmpty());
	}

	@Test
	public void aPictureThatCannotBeReadPlacesNothing() {
		Folder folder = new Folder();
		AppTextures.Brought brought = AppTextures.bring(
				convert("uniform sampler2D noise;", false),
				path -> new ProjectFiles.Failed("it was removed"), folder,
				BARE, null, null);
		assertNull(brought.text());
		assertEquals("it was removed", brought.problem().english());
		assertTrue(folder.files.isEmpty());
	}

	@Test
	public void windowsLineEndsMakeTheSameLines() {
		AppTextures.Brought brought = bring(
				"uniform sampler2D noise;\r\n", new Folder(), BARE);
		assertEquals("#pragma se input \"../../textures/noise.png\" " +
				"min=nearest mag=linear wrap=repeat\n" +
				"uniform sampler2D noise;\n", brought.text());
	}

	@Test
	public void aFolderThatCannotBeReadEndsWithItsReason() {
		Folder folder = new Folder();
		folder.unreadable = "it cannot be opened";
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertNull(brought.text());
		assertEquals("it cannot be opened", brought.problem().english());
	}

	@Test
	public void aFolderThatCannotBeListedEndsWithItsReason() {
		Folder folder = new Folder();
		folder.unlisted = "permission was lost";
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertNull(brought.text());
		assertEquals("permission was lost", brought.problem().english());
		assertTrue(folder.written.isEmpty());
	}

	@Test
	public void aFolderCalledLikeTheFileIsNotWrittenOver() {
		Folder folder = new Folder();
		folder.folders.add("noise.png");
		AppTextures.Brought brought = bring("uniform sampler2D noise;",
				folder, BARE);
		assertTrue(brought.text().contains("textures/noise 2.png"));
	}

	private static de.markusfisch.android.shadereditor.database.DataRecords
			.TextureInfo texture(long id, String name) {
		return new de.markusfisch.android.shadereditor.database.DataRecords
				.TextureInfo(id, name, 1, 1, null);
	}

	@Test
	public void aTextureWhoseCopyTheFolderListsIsLeftOutUntilTheCopyGoes() {
		Folder folder = new Folder().put("textures/noise.png", NOISE)
				.put("textures/other.png", OTHER);
		List<ProjectPath> pictures = new ArrayList<>(folder.files.keySet());
		var textures = List.of(texture(1, "noise"), texture(2, "other"),
				texture(3, "fresh"));
		AppTextures.Images stored = id ->
				id == 1 ? NOISE : id == 2 ? NOISE : null;

		// noise has its copy; other has the name but other bytes; fresh
		// was never moved.
		assertEquals(List.of(2L, 3L), ids(AppTextures.uncopied(textures,
				pictures, folder, null, stored)));
		// The copy renamed: the app's one is the way to get it again.
		folder.files.remove(ProjectPath.parse("textures/noise.png").value());
		folder.put("textures/renamed.png", NOISE);
		assertEquals(List.of(1L, 2L, 3L), ids(AppTextures.uncopied(textures,
				new ArrayList<>(folder.files.keySet()), folder, null,
				stored)));
	}

	// In the library a file is its texture whatever was done to it.
	@Test
	public void aTextureTheMoveWroteIsListedOnceWhateverBecameOfIt()
			throws java.io.IOException {
		java.io.File at = java.io.File.createTempFile("note", null);
		try {
			MoveNote note = new MoveNote(at);
			ProjectPath renamed = ProjectPath.parse("art/grain.png").value();
			assertTrue(note.noteTexture(1, renamed));
			assertTrue(note.noteTexture(2, null));
			assertEquals(List.of(2L), ids(AppTextures.uncopied(
					List.of(texture(1, "noise"), texture(2, "app")),
					List.of(renamed), new Folder(), note, id -> OTHER)));
			// Deleted, it can be had again.
			assertEquals(List.of(1L), ids(AppTextures.uncopied(
					List.of(texture(1, "noise")), List.of(), new Folder(),
					note, id -> OTHER)));
		} finally {
			at.delete();
		}
	}

	private static List<Long> ids(
			List<de.markusfisch.android.shadereditor.database.DataRecords
					.TextureInfo> textures) {
		List<Long> ids = new ArrayList<>();
		for (var texture : textures) {
			ids.add(texture.id());
		}
		return ids;
	}
}
