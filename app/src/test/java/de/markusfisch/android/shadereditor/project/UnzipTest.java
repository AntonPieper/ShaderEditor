package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A ZIP opened like a folder: into a new one, whole or not at all, in
 * the app's own storage and in a provider's.
 */
public class UnzipTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final FakeDocuments documents = new FakeDocuments();
	private File staging;
	private File root;
	private File note;
	private ProjectStore own;
	private ProjectStore granted;

	@Before
	public void setUp() throws IOException {
		staging = new File(temp.getRoot(), "staging");
		note = new File(temp.getRoot(), "note");
		root = temp.newFolder("root");
		own = new DirectoryProjectFiles(root);
		granted = new SafProjectFiles(documents, documents.root.id, true);
	}

	// Refused before it is read, with the room it needs; one that lies is
	// held to half of the room as it unpacks.
	@Test
	public void aStateThatDoesNotFitIsRefusedByWhatItSays() throws IOException {
		File file = temp.newFile();
		Files.write(file.toPath(), new Zips().add("main.frag", "x")
				.add(SharedState.LIST, "y".repeat(3_000_000)).end());
		try (var in = new FileInputStream(file)) {
			assertNull(Unzip.lacksRoom(in.getChannel(), 7_000_000));
			assertEquals("it needs 7 MB of free space",
					Unzip.lacksRoom(in.getChannel(), 5_000_000).english());
		}
	}

	private boolean noted() {
		return !Unzip.Unfinished.notes(note).isEmpty();
	}

	// As the next process does.
	private List<String> sweep(Unzip.Unfinished.Stores stores) {
		List<String> told = new ArrayList<>();
		for (File each : Unzip.Unfinished.notes(note)) {
			Said why = Unzip.Unfinished.sweep(each, stores);
			if (why != null) {
				told.add(why.english());
			}
		}
		return told;
	}

	private static byte[] tide() {
		return new Zips().add("Low tide/", "")
				.add("Low tide/main.frag", "main")
				.add("Low tide/lib/a.glsl", "a")
				.add("Low tide/ideas/", "")
				.add("__MACOSX/Low tide/._main.frag", "mac").end();
	}

	private Unzip unzip(byte[] zip, String file) {
		Unzip unzip = new Unzip(staging);
		assertNull(unzip.read(new ByteArrayInputStream(zip), file,
				"Untitled"));
		return unzip;
	}

	private String refusal(byte[] zip) {
		String problem = new Unzip(staging).read(
				new ByteArrayInputStream(zip), "a.zip", "Untitled").english();
		assertFalse(staging.exists());
		return problem;
	}

	private Unzip.Writing into(Unzip unzip, ProjectStore store, String in) {
		return unzip.into(store, in != null ? ProjectPath.of(in) : null,
				List.of(), () -> null, null,
				new Unzip.Unfinished(note, "key"));
	}

	private static Unzip.Result run(Unzip.Writing writing) {
		for (Unzip.Result result; ; ) {
			if ((result = step(writing)) != null) {
				return result;
			}
		}
	}

	private static Unzip.Result step(Unzip.Writing writing) {
		Unzip.Result result = writing.step();
		return writing.isFailed() ? writing.undone() : result;
	}

	// What store holds, by path; a folder with null.
	private static Map<String, String> all(ProjectStore store) {
		Map<String, String> all = new TreeMap<>();
		all(store, null, all);
		return all;
	}

	private static void all(ProjectStore store, ProjectPath folder,
			Map<String, String> all) {
		for (ProjectStore.Entry entry : ((ProjectStore.Entries)
				store.list(folder)).entries()) {
			ProjectPath path = ProjectPath.of(folder != null
					? folder + "/" + entry.name()
					: entry.name());
			if (entry.folder()) {
				all.put(path.toString(), null);
				all(store, path, all);
			} else {
				all.put(path.toString(), new String(((ProjectFiles.Content)
						store.read(path)).bytes(), StandardCharsets.UTF_8));
			}
		}
	}

	private static Map<String, String> with(Map<String, String> before,
			String... more) {
		Map<String, String> all = new TreeMap<>(before);
		for (int i = 0; i < more.length; i += 2) {
			all.put(more[i], more[i + 1]);
		}
		return all;
	}

	// The provider of the app lets anybody make a folder that is named
	// like where a ZIP is unpacked.
	@Test
	public void onlyItsOwnFolderIsDeleted() {
		assertTrue(new File(root, ".shadereditor-unpacking-0").mkdir());
		run(into(unzip(tide(), "x.zip"), own, null));
		assertTrue(new File(root, ".shadereditor-unpacking-0").isDirectory());
	}

	@Test
	public void whatOthersPutIntoTheNewFolderStaysOnCancel() {
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, granted, null);
		assertNull(step(writing));
		assertNull(step(writing));
		assertNull(step(writing));
		documents.put("Low tide/lib/mine.frag", "mine");
		unzip.cancel();
		assertEquals("Low tide could not be removed: mine.frag exists",
				step(writing).problem().english());
		assertEquals(with(Map.of(), "Low tide", null, "Low tide/lib", null,
				"Low tide/lib/mine.frag", "mine"), all(granted));
	}

	// The next process knows what was to be made by the note.
	@Test
	public void whatOthersPutIntoTheNewFolderStaysAfterAnEnd() {
		Unzip.Writing writing = into(unzip(tide(), "x.zip"), granted, null);
		assertNull(step(writing));
		assertNull(step(writing));
		documents.put("Low tide/lib/mine.frag", "mine");

		sweep(key -> granted);
		sweep(key -> granted);
		assertEquals(with(Map.of(), "Low tide", null, "Low tide/lib", null,
				"Low tide/lib/mine.frag", "mine"), all(granted));
		assertFalse(noted());
	}

	// Made, and then it cannot be asked about.
	@Test
	public void whatCannotBeAskedAboutIsDeletedOrTold() {
		for (boolean stuck : new boolean[]{false, true}) {
			for (String name : new String[]{"Low tide", "main.frag"}) {
				FakeDocuments storage = new FakeDocuments() {
					@Override
					public Document document(String id) throws IOException {
						if (nodes.containsKey(id) &&
								nodes.get(id).name.equals(name)) {
							throw new IOException("cannot be asked");
						}
						return super.document(id);
					}

					@Override
					public void delete(String id) throws IOException {
						if (stuck && nodes.get(id).name.equals(name)) {
							throw new IOException("busy");
						}
						super.delete(id);
					}
				};
				Unzip.Result result = run(into(unzip(tide(), "x.zip"),
						new SafProjectFiles(storage, storage.root.id, true),
						null));
				assertEquals(stuck, result.problem().english().contains(
						name + " could not be removed"));
				assertEquals(stuck, !storage.children(storage.root)
						.isEmpty());
			}
		}
	}

	// Kept until it is gone, also by the next process that cannot do it.
	@Test
	public void whatCannotBeRemovedStaysNoted() {
		boolean[] stuck = {true};
		FakeDocuments storage = new FakeDocuments() {
			@Override
			public void delete(String id) throws IOException {
				if (stuck[0]) {
					throw new IOException("busy");
				}
				super.delete(id);
			}
		};
		ProjectStore store = new SafProjectFiles(storage, storage.root.id,
				true);
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, store, null);
		assertNull(step(writing));
		assertNull(step(writing));
		unzip.cancel();
		assertTrue(step(writing).problem().english().startsWith(
				"Low tide could not be removed: "));
		assertTrue(noted());
		// The next ZIP has a note of its own.
		Unzip second = new Unzip(new File(temp.getRoot(), "second"));
		assertNull(second.read(new ByteArrayInputStream(tide()), "x.zip",
				"Untitled"));
		assertEquals("Low tide 2", run(into(second, store, null)).folder()
				.toString());
		sweep(key -> store);
		assertTrue(noted());

		stuck[0] = false;
		sweep(key -> store);
		assertFalse(noted());
		assertEquals(List.of("Low tide 2"), storage.children(storage.root)
				.stream().map(node -> node.name).toList());
	}

	// Edited or replaced where it was half made: the same document, for a
	// provider whose ids are paths. The time, where there is one, may be an
	// old one that a copy kept.
	@Test
	public void whatOthersChangedInTheNewFolderStays() {
		for (long time : new long[]{ProjectStore.UNKNOWN, 1000,
				System.currentTimeMillis()}) {
			for (boolean ended : new boolean[]{false, true}) {
				FakeDocuments storage = new FakeDocuments();
				ProjectStore store = new SafProjectFiles(storage,
						storage.root.id, true);
				Unzip unzip = unzip(tide(), "x.zip");
				Unzip.Writing writing = into(unzip, store, null);
				assertNull(step(writing));
				assertNull(step(writing));
				assertNull(step(writing));
				FakeDocuments.Node edited = storage.children(storage.folder(
						"Low tide")).stream().filter(node ->
						node.name.equals("main.frag")).findFirst().get();
				edited.bytes = "MINE".getBytes(StandardCharsets.UTF_8);
				edited.modified = time;

				String told = "Low tide could not be removed: " +
						"main.frag exists";
				if (ended) {
					assertEquals(List.of(told), sweep(key -> store));
				} else {
					unzip.cancel();
					assertEquals(told, step(writing).problem().english());
				}
				assertEquals(with(Map.of(), "Low tide", null,
						"Low tide/main.frag", "MINE"), all(store));
				assertEquals(List.of(), sweep(key -> store));
				assertFalse(noted());
			}
		}
	}

	// Where the process ended before it wrote that file.
	@Test
	public void aFileNamedLikeOneOfTheZipStays() {
		assertNull(step(into(unzip(tide(), "x.zip"), granted, null)));
		documents.put("Low tide/main.frag", "mine");
		assertEquals(List.of("Low tide could not be removed: " +
				"main.frag exists"), sweep(key -> granted));
		assertEquals("mine", all(granted).get("Low tide/main.frag"));
	}

	// The process ends within a file. Nothing in it is nobody's; a part
	// cannot be told from what somebody else put there.
	@Test
	public void aFileThatWasBeingWrittenGoesWhereItIsEmpty() {
		for (String part : new String[]{"", "ma"}) {
			FakeDocuments storage = new FakeDocuments() {
				@Override
				public void write(String id, byte[] bytes) {
					nodes.get(id).bytes = part.getBytes(
							StandardCharsets.UTF_8);
					throw new ThreadDeath();
				}
			};
			ProjectStore store = new SafProjectFiles(storage,
					storage.root.id, true);
			Unzip.Writing writing = into(unzip(tide(), "x.zip"), store, null);
			assertNull(step(writing));
			assertThrows(ThreadDeath.class, () -> step(writing));

			assertEquals(part.isEmpty() ? List.of() : List.of(
							"Low tide could not be removed: main.frag exists"),
					sweep(key -> store));
			assertEquals(part.isEmpty(), storage.children(storage.root)
					.isEmpty());
		}
	}

	// The process ended, the half folder was removed by hand, and the ZIP
	// is unpacked again while what is left of the first is looked for.
	@Test
	public void aNoteFindsNoLaterFolderOfTheSameName() {
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing first = into(unzip, granted, null);
		assertNull(step(first));
		assertNull(step(first));
		granted.delete(ProjectPath.of("Low tide"));
		List<File> before = Unzip.Unfinished.notes(note);
		Unzip.Writing next = into(unzip, granted, null);
		assertNull(step(next));
		assertNull(step(next));

		for (File each : before) {
			Unzip.Unfinished.sweep(each, key -> granted);
		}
		assertEquals("Low tide", run(next).folder().toString());
		assertEquals("main", all(granted).get("Low tide/main.frag"));
	}

	// The provider stops after the first file, which is the one that marks
	// the folder.
	@Test
	public void aDeletionThatStopsHalfwayIsTakenUpAgain() {
		boolean[] stops = {true};
		FakeDocuments storage = new FakeDocuments() {
			@Override
			public void delete(String id) throws IOException {
				if (stops[0] && nodes.get(id).folder) {
					super.delete(children(nodes.get(id)).get(0).id);
					throw new IOException("busy");
				}
				super.delete(id);
			}
		};
		ProjectStore store = new SafProjectFiles(storage, storage.root.id,
				true);
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, store, null);
		assertNull(step(writing));
		assertNull(step(writing));
		unzip.cancel();
		assertTrue(step(writing).problem().english().startsWith(
				"Low tide could not be removed: "));
		stops[0] = false;
		sweep(key -> store);
		assertEquals(List.of(), storage.children(storage.root));
		assertFalse(noted());
	}

	// The process ends as soon as the folder is there.
	@Test
	public void whatWasOnlyBegunIsRemoved() {
		ProjectStore dies = new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return own.read(path);
			}

			@Override
			public Listing list(ProjectPath folder) {
				return own.list(folder);
			}

			@Override
			public NewFolder newFolder(ProjectPath folder) {
				NewFolder real = own.newFolder(folder);
				return new NewFolder() {
					@Override
					public Change begin() {
						real.begin();
						throw new ThreadDeath();
					}

					@Override
					public ProjectPath at() {
						return real.at();
					}

					@Override
					public Change write(ProjectPath inside, Source source,
							long modified) {
						return real.write(inside, source, modified);
					}

					@Override
					public Change createFolder(ProjectPath inside) {
						return real.createFolder(inside);
					}

					@Override
					public Change end() {
						return real.end();
					}

					@Override
					public Change undo() {
						return real.undo();
					}
				};
			}
		};
		assertThrows(ThreadDeath.class, () -> into(unzip(tide(), "x.zip"),
				dies, null).step());
		assertEquals(1, root.list().length);
		sweep(key -> own);
		assertEquals(0, root.list().length);
	}

	// Once, though it is tried again by every process.
	@Test
	public void whatCannotBeRemovedAfterAnEndIsToldOnce() {
		boolean[] stuck = {true};
		FakeDocuments storage = new FakeDocuments() {
			@Override
			public void delete(String id) throws IOException {
				if (stuck[0]) {
					throw new IOException("busy");
				}
				super.delete(id);
			}
		};
		ProjectStore store = new SafProjectFiles(storage, storage.root.id,
				true);
		Unzip.Writing writing = into(unzip(tide(), "x.zip"), store, null);
		assertNull(step(writing));
		assertNull(step(writing));
		List<String> told = sweep(key -> store);
		assertEquals(1, told.size());
		assertTrue(told.get(0), told.get(0).startsWith(
				"Low tide could not be removed: "));
		assertEquals(List.of(), sweep(key -> store));
		assertTrue(noted());
		stuck[0] = false;
		assertEquals(List.of(), sweep(key -> store));
		assertEquals(List.of(), storage.children(storage.root));
		assertFalse(noted());
	}

	@Test
	public void aFolderDeletedByHandIsNotToldAsLeft() {
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, granted, null);
		assertNull(step(writing));
		assertNull(step(writing));
		granted.delete(ProjectPath.of("Low tide"));
		unzip.cancel();
		assertEquals(new Unzip.Result(null, null, false), step(writing));
		assertFalse(noted());
	}

	// The hidden file was removed by hand, or no listing has it yet.
	@Test
	public void cancelNeedsNoMarkInTheListing() {
		for (boolean removed : new boolean[]{false, true}) {
			FakeDocuments storage = new FakeDocuments() {
				@Override
				public List<Document> children(String id)
						throws IOException {
					return super.children(id).stream().filter(document ->
							!document.name().startsWith(".")).toList();
				}
			};
			Unzip unzip = unzip(tide(), "x.zip");
			Unzip.Writing writing = into(unzip, new SafProjectFiles(storage,
					storage.root.id, true), null);
			assertNull(step(writing));
			assertNull(step(writing));
			if (removed) {
				storage.nodes.values().removeIf(node ->
						node.name.startsWith("."));
			}
			unzip.cancel();
			assertEquals(new Unzip.Result(null, null, false),
					step(writing));
			assertEquals(List.of(), storage.children(storage.root));
		}
	}

	// Cancelled before its first file, of the mark alone.
	@Test
	public void anEmptyFolderWithItsMarkGoes() {
		for (boolean renamed : new boolean[]{false, true}) {
			boolean[] fails = {false};
			FakeDocuments storage = new FakeDocuments() {
				@Override
				public Document document(String id) throws IOException {
					if (fails[0] && nodes.get(id).name.startsWith(".")) {
						throw new IOException("no answer");
					}
					return super.document(id);
				}
			};
			Unzip unzip = unzip(tide(), "x.zip");
			Unzip.Writing writing = into(unzip, new SafProjectFiles(storage,
					storage.root.id, true), null);
			assertNull(step(writing));
			if (renamed) {
				FakeDocuments.Node folder = storage.folder("Low tide");
				FakeDocuments.Node mark = storage.children(folder).get(0);
				storage.nodes.remove(mark.id);
				storage.add(folder, mark.name, false);
			} else {
				fails[0] = true;
			}
			unzip.cancel();
			assertEquals(new Unzip.Result(null, null, false),
					step(writing));
			assertEquals(List.of(), storage.children(storage.root));
		}
	}

	// While a provider is loading, only who waits gets a listing.
	@Test
	public void whatIsStillLoadingIsWaitedFor() {
		for (boolean ended : new boolean[]{false, true}) {
			boolean[] loading = {false};
			FakeDocuments storage = new FakeDocuments() {
				@Override
				public List<Document> children(String id)
						throws IOException {
					if (loading[0]) {
						throw new IOException("still loading");
					}
					return super.children(id);
				}

				@Override
				public List<Document> loadedChildren(String id)
						throws IOException {
					return super.children(id);
				}
			};
			ProjectStore store = new SafProjectFiles(storage,
					storage.root.id, true);
			Unzip unzip = unzip(tide(), "x.zip");
			Unzip.Writing writing = into(unzip, store, null);
			assertNull(step(writing));
			assertNull(step(writing));
			storage.put("Low tide/notes.txt", "mine");
			loading[0] = true;
			String told = "Low tide could not be removed: notes.txt exists";
			if (ended) {
				assertEquals(List.of(told), sweep(key -> store));
			} else {
				unzip.cancel();
				assertEquals(told, step(writing).problem().english());
			}
			assertEquals(List.of("notes.txt"), storage.children(
					storage.folder("Low tide")).stream().map(node ->
					node.name).toList());
		}
	}

	// As one may once it has uploaded it.
	@Test
	public void aProviderMayGiveAFileAnotherId() {
		FakeDocuments storage = new FakeDocuments() {
			@Override
			public void write(String id, byte[] bytes) throws IOException {
				super.write(id, bytes);
				Node old = nodes.remove(id);
				add(old.parent, old.name, false).bytes = bytes;
			}
		};
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, new SafProjectFiles(storage,
				storage.root.id, true), null);
		assertNull(step(writing));
		assertNull(step(writing));
		unzip.cancel();
		assertEquals(new Unzip.Result(null, null, false), step(writing));
		assertEquals(List.of(), storage.children(storage.root));
	}

	// A ZIP from a time zone ahead: nobody changed its files since.
	@Test
	public void aTimeToComeIsNoChange() {
		ProjectStore.NewFolder made = own.newFolder(ProjectPath.of("sea"));
		made.begin();
		made.write(ProjectPath.of("a.frag"), out -> out.write(1),
				System.currentTimeMillis() + 3 * 3600_000L);
		made.end();
		assertTrue(made.undo() instanceof ProjectStore.Done);
		assertEquals(0, root.list().length);
	}

	// For a provider whose ids are paths it has the id of the first one.
	@Test
	public void anEmptyFolderOfTheUserInItsPlaceStays() {
		Unzip unzip = unzip(tide(), "x.zip");
		Unzip.Writing writing = into(unzip, granted, null);
		assertNull(step(writing));
		FakeDocuments.Node folder = documents.folder("Low tide");
		documents.nodes.remove(documents.children(folder).get(0).id);
		unzip.cancel();
		assertEquals(new Unzip.Result(null, null, false), step(writing));
		assertEquals(with(Map.of(), "Low tide", null), all(granted));
	}

	@Test
	public void theNoteOfASessionThatIsGoneGoes() {
		assertNull(into(unzip(tide(), "x.zip"), granted, null).step());
		assertEquals(List.of(), sweep(key -> null));
		assertFalse(noted());
	}

	// The device went down while the note was written.
	@Test
	public void aNoteThatWasCutShortNamesNothing() throws IOException {
		assertTrue(new File(root, ".shadereditor-unpacking-").mkdir());
		assertTrue(note.mkdir());
		Files.write(new File(note, "a.tmp").toPath(),
				"key\0.shadereditor-unpacking-".getBytes(
						StandardCharsets.UTF_8));
		assertEquals(List.of(), sweep(key -> own));
		assertFalse(noted());
		assertEquals(1, root.list().length);
	}

	// Cancelled while the folder was made, of which the provider can then
	// tell nothing.
	@Test
	public void whatStaysOfTheFolderIsToldAlsoWhenCancelled() {
		Unzip unzip = unzip(tide(), "x.zip");
		FakeDocuments storage = new FakeDocuments() {
			@Override
			public Document document(String id) throws IOException {
				if (nodes.get(id) != root) {
					unzip.cancel();
					throw new IOException("cannot be asked");
				}
				return super.document(id);
			}

			@Override
			public void delete(String id) throws IOException {
				throw new IOException("busy");
			}
		};
		assertTrue(run(into(unzip, new SafProjectFiles(storage,
				storage.root.id, true), null)).problem().english()
				.contains("Low tide could not be removed"));
	}

	// A provider may allow it.
	@Test
	public void aLineBreakInTheFolderAboveHidesNothing() {
		documents.folder("a\nb");
		Unzip.Writing writing = into(unzip(tide(), "x.zip"), granted,
				"a\nb");
		assertNull(step(writing));
		assertNull(step(writing));
		sweep(key -> granted);
		assertEquals(with(Map.of(), "a\nb", null), all(granted));
	}

	// Cancelled after its last step.
	@Test
	public void takenBackWholeItLeavesWhatOthersPutThere() {
		Unzip unzip = unzip(tide(), "x.zip");
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			run(into(unzip, store, null));
			assertTrue(unzip.undo() instanceof ProjectStore.Done);
			assertEquals(Map.of(), all(store));
		}
		run(into(unzip, own, null));
		File mine = new File(root, "Low tide/lib/a.glsl");
		assertTrue(mine.setLastModified(System.currentTimeMillis() + 5000));
		assertTrue(unzip.undo() instanceof ProjectStore.Refused);
		assertTrue(mine.exists());

		run(into(unzip, granted, null));
		documents.put("Low tide/lib/mine.frag", "mine");
		assertTrue(unzip.undo() instanceof ProjectStore.Refused);
		assertEquals(with(Map.of(), "Low tide", null, "Low tide/lib", null,
				"Low tide/lib/mine.frag", "mine"), all(granted));
	}

	@Test
	public void theOneFolderAroundEverythingIsTheNewFolder() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.createFolder(ProjectPath.of("sea"));
			Unzip.Result result = run(into(unzip(tide(), "x.zip"), store,
					"sea"));
			assertEquals(new Unzip.Result(ProjectPath.of("sea/Low tide"),
					null, false), result);
			assertEquals(with(Map.of(), "sea", null, "sea/Low tide", null,
					"sea/Low tide/main.frag", "main",
					"sea/Low tide/lib", null, "sea/Low tide/lib/a.glsl", "a",
					"sea/Low tide/ideas", null), all(store));
			assertFalse(noted());
		}
	}

	@Test
	public void withoutOneItIsNamedAsTheZip() {
		byte[] zip = new Zips().add("a.frag", "a").add("b/c.png", "c").end();
		for (String[] name : new String[][]{{"Sea.ZIP", "Sea"},
				{"a:b.zip", "a_b"}, {"../x.zip", "_x"}, {".zip", "Untitled"},
				{null, "Untitled"}}) {
			assertEquals(name[1], run(into(unzip(zip, name[0]), own, null))
					.folder().toString());
			assertEquals("a", all(own).get(name[1] + "/a.frag"));
			own.delete(ProjectPath.of(name[1]));
		}
	}

	@Test
	public void nothingThatIsThereIsWrittenOver() {
		documents.foldsCase = true;
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("low TIDE/main.frag"),
					"mine".getBytes(StandardCharsets.UTF_8), null);
			Map<String, String> before = all(store);
			Unzip unzip = unzip(tide(), "x.zip");
			assertEquals("Low tide 2", run(into(unzip, store, null))
					.folder().toString());
			Map<String, String> after = all(store);
			assertEquals("main", after.get("Low tide 2/main.frag"));
			after.keySet().removeIf(path -> path.startsWith("Low tide 2"));
			assertEquals(before, after);
		}
	}

	@Test
	public void aReservedNameIsNotTaken() {
		byte[] zip = new Zips().add("textures/a.frag", "a").end();
		assertEquals("textures 2", run(unzip(zip, "x.zip").into(own, null,
				List.of("textures"), () -> null, null,
				new Unzip.Unfinished(note, "key"))).folder().toString());
	}

	@Test
	public void theQualitiesGoToWhereTheFilesAre() {
		byte[] zip = new Zips().add(LibraryArchive.FACTS,
						"format\t1\nquality\t0.5\tInk/main.frag\n")
				.add("Ink/main.frag", "ink").add("Ink/b.frag", "b").end();
		Unzip.Result result = run(unzip(zip, "x.zip").into(own, null,
				List.of(), () -> null, kept -> {
					assertEquals(Map.of(ProjectPath.of("Ink/main.frag"), .5f,
							ProjectPath.of("Ink/b.frag"), 1f), kept);
					return false;
				}, new Unzip.Unfinished(note, "key")));
		assertTrue(result.unkept());
	}

	@Test
	public void whatIsNoProjectIsRefused() {
		assertEquals("there is no shader in it", refusal(new Zips()
				.add("holiday.jpg", "sea").end()));
		assertEquals("there is no shader in it", refusal(new Zips()
				.add("a/", "").end()));
		// A manifest alone is one, whatever it says.
		assertNull(new Unzip(staging).read(new ByteArrayInputStream(
				new Zips().add("shader-project.json", "?").end()), "a", "b"));
	}

	@Test
	public void whatAnImportRefusesIsRefused() {
		Zips zips = new Zips().add("a.frag", "a");
		assertTrue(refusal(zips.cut()).contains("cut off or damaged"));
		byte[] name = "b.frag".getBytes(StandardCharsets.UTF_8);
		assertTrue(refusal(new Zips().add(name, name, 0x801, 0, -1).end())
				.contains("cannot be read as a zip file"));
		assertTrue(refusal(new Zips().add("a.frag", "a")
				.add("../b.frag", "b").end()).contains("not a name inside"));
		assertTrue(refusal(new Zips().add("a.frag", "a")
				.add("A.frag", "b").end()).contains("differ only by case"));
	}

	@Test
	public void aFailureHalfwayLeavesNothingAndAnotherFolderCanBeChosen()
			throws IOException {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("mine.frag"), new byte[0], null);
			Map<String, String> before = all(store);
			Unzip unzip = unzip(tide(), "x.zip");
			// The last file cannot be copied.
			File last = new File(staging, "1");
			byte[] bytes = Files.readAllBytes(last.toPath());
			assertTrue(last.delete());
			Unzip.Result result = run(into(unzip, store, null));
			assertNull(result.folder());
			assertTrue(result.problem().english(), result.problem().english().startsWith(
					"Low tide/lib/a.glsl cannot be written: "));
			assertEquals(before, all(store));
			assertFalse(noted());

			Files.write(last.toPath(), bytes);
			assertEquals("Low tide", run(into(unzip, store, null)).folder()
					.toString());
			unzip.discard();
		}
	}

	@Test
	public void cancelledAtAnyStepItLeavesNothing() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			for (int steps = 0; steps < 4; ++steps) {
				Unzip unzip = unzip(tide(), "x.zip");
				Unzip.Writing writing = into(unzip, store, null);
				for (int i = 0; i < steps; ++i) {
					assertNull(step(writing));
				}
				unzip.cancel();
				assertEquals(new Unzip.Result(null, null, false),
						step(writing));
				assertEquals(Map.of(), all(store));
				assertFalse(noted());
				unzip.discard();
			}
		}
	}

	@Test
	public void cancelledWhileItIsReadItLeavesNothing() {
		Unzip unzip = new Unzip(staging);
		unzip.cancel();
		assertTrue(unzip.read(new ByteArrayInputStream(tide()), "x.zip", "u")
				.english().contains("cancelled"));
		assertFalse(staging.exists());
	}

	// The next process removes it, and only it, and only once.
	@Test
	public void whatAProcessThatEndedLeftIsRemoved() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			store.write(ProjectPath.of("Low tide/main.frag"),
					"mine".getBytes(StandardCharsets.UTF_8), null);
			Map<String, String> before = all(store);
			Unzip.Writing writing = into(unzip(tide(), "x.zip"), store, null);
			assertNull(step(writing));
			assertNull(step(writing));
			assertFalse(before.equals(all(store)));

			sweep(key -> {
				assertEquals("key", key);
				return store;
			});
			assertEquals(before, all(store));
			assertFalse(noted());
			sweep(key -> {
				throw new AssertionError();
			});
		}
	}

	// The process ended, and before the next one the user removed the half
	// folder and put one of their own there.
	@Test
	public void aFolderTheUserMadeMeanwhileStays() {
		Unzip.Writing writing = into(unzip(tide(), "x.zip"), granted, null);
		assertNull(step(writing));
		assertNull(step(writing));
		granted.delete(ProjectPath.of("Low tide"));
		documents.put("Low tide/mine.frag", "mine");

		sweep(key -> granted);
		assertEquals(with(Map.of(), "Low tide", null,
				"Low tide/mine.frag", "mine"), all(granted));
		assertFalse(noted());
	}

	// What marks the half folder is hidden, and goes with the last step;
	// a storage that keeps it or takes no such name unpacks all the same.
	@Test
	public void whatMarksTheHalfFolderIsNeverSeen() {
		for (String refuses : new String[]{"", "delete", "create"}) {
			FakeDocuments storage = new FakeDocuments() {
				@Override
				public void delete(String id) throws IOException {
					if (refuses.equals("delete") &&
							nodes.get(id).name.startsWith(".")) {
						throw new IOException("busy");
					}
					super.delete(id);
				}

				@Override
				public String create(String in, String name, boolean folder)
						throws IOException {
					if (refuses.equals("create") && name.startsWith(".")) {
						throw new IOException("no such name");
					}
					return super.create(in, name, folder);
				}
			};
			ProjectStore store = new SafProjectFiles(storage,
					storage.root.id, true);
			Unzip.Writing writing = into(unzip(tide(), "x.zip"), store, null);
			assertNull(step(writing));
			List<FakeDocuments.Node> marks = storage.children(
					storage.folder("Low tide"));
			assertEquals(refuses.equals("create") ? 0 : 1, marks.size());
			for (FakeDocuments.Node mark : marks) {
				// The drawer's rule.
				assertTrue(ProjectPath.isHidden(mark.name));
			}

			assertEquals(new Unzip.Result(ProjectPath.of("Low tide"), null,
					false), run(writing));
			Map<String, byte[]> shared = new TreeMap<>();
			Sharing.add(store, null, shared, new ArrayList<>(), 99, null);
			assertEquals(Set.of("Low tide/main.frag", "Low tide/lib/a.glsl"),
					shared.keySet());
			assertEquals(refuses.equals("delete"), !storage.children(
					storage.folder("Low tide")).stream().filter(node ->
					node.name.startsWith(".")).toList().isEmpty());
			assertFalse(noted());
		}
	}

	// Cancelled while a step ran, so the next one begins before the
	// cancelled one has cleaned up.
	@Test
	public void aCancelledOneLeavesTheNextAlone() {
		for (ProjectStore store : new ProjectStore[]{own, granted}) {
			Unzip first = unzip(tide(), "x.zip");
			Unzip.Writing cancelled = into(first, store, null);
			assertNull(step(cancelled));
			assertNull(step(cancelled));
			first.cancel();
			Unzip second = new Unzip(new File(temp.getRoot(), "second"));
			assertNull(second.read(new ByteArrayInputStream(new Zips()
					.add("Ebb/main.frag", "main").add("Ebb/b.frag", "b")
					.end()), "y.zip", "Untitled"));
			Unzip.Writing next = into(second, store, null);
			assertNull(step(next));
			assertNull(step(next));

			assertEquals(new Unzip.Result(null, null, false),
					step(cancelled));
			boolean noted = noted();
			assertEquals("Ebb", run(next).folder().toString());
			assertEquals(with(Map.of(), "Ebb", null, "Ebb/main.frag", "main",
					"Ebb/b.frag", "b"), all(store));
			assertTrue("nothing named the half folder", noted);
			assertFalse(noted());
			first.discard();
			second.discard();
		}
	}

	@Test
	public void cancelledWithinAFileItStopsThere() {
		Unzip[] unzip = {null};
		int[] written = {0};
		FakeDocuments slow = new FakeDocuments() {
			@Override
			public void write(String id, ProjectStore.Source source)
					throws IOException {
				source.writeTo(new OutputStream() {
					@Override
					public void write(int b) {
						++written[0];
					}

					@Override
					public void write(byte[] bytes, int offset, int count) {
						written[0] += count;
						unzip[0].cancel();
					}
				});
			}
		};
		unzip[0] = unzip(new Zips().add("sea/main.frag",
				"/".repeat(1 << 20)).end(), "x.zip");
		Unzip.Writing writing = into(unzip[0], new SafProjectFiles(slow,
				slow.root.id, true), null);
		assertNull(step(writing));
		assertEquals(new Unzip.Result(null, null, false), step(writing));
		assertTrue("wrote " + written[0], written[0] < 1 << 16);
		assertEquals(List.of(), slow.children(slow.root));
	}

	// In one folder: nothing may look through it again for each file.
	@Test
	public void fiveThousandFilesTakeAFewCallsEach() throws IOException {
		int count = 5000;
		Zips zips = new Zips();
		for (int i = 0; i < count; ++i) {
			zips.add("big/" + i + ".frag", "" + i);
		}
		Unzip unzip = unzip(zips.end(), "x.zip");
		assertEquals(count, unzip.files());
		assertEquals("big", run(into(unzip, own, null)).folder().toString());
		assertEquals(count, new File(root, "big").list().length);
		assertArrayEquals("4999".getBytes(StandardCharsets.UTF_8),
				Files.readAllBytes(new File(root, "big/4999.frag").toPath()));

		assertEquals("big", run(into(unzip, granted, null)).folder()
				.toString());
		assertTrue("" + documents.calls.size(),
				documents.calls.size() < 3 * count + 20);
	}
}
