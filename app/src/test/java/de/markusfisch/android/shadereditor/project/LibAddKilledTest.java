package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.provider.DocumentsContract;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

// The app is killed while a library is added.
public class LibAddKilledTest {
	private static final Set<String> CHANGES = Set.of("write",
			"createFolder", "rename", "delete");
	private static final String MANIFEST = "shader-project.json";
	// What an earlier copy, removed since, can have left in the manifest.
	private static final String STALE = "{\"libraries\": {\"glow\": " +
			"\"shadereditor/glow@1\", \"sdf\": \"shadereditor/sdf@1\"}}\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private static final class Killed extends Error {
	}

	private interface Storage {
		ProjectStore store(boolean renames) throws IOException;
	}

	private final Storage directory = renames -> {
		ProjectStore disk = new DirectoryProjectFiles(folder.newFolder());
		return renames ? disk : (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> {
					if (method.getName().equals("rename")) {
						throw new AssertionError("cannot rename");
					}
					return method.getName().equals("offers")
							? new ProjectStore.Offers(true, true, false,
							false, true)
							: method.invoke(disk, args);
				});
	};

	// A linked folder.
	private final Storage linked = renames -> {
		FakeDocuments documents = new FakeDocuments();
		if (!renames) {
			documents.folderFlags &=
					~DocumentsContract.Document.FLAG_SUPPORTS_RENAME;
			documents.root.flags = documents.folderFlags;
		}
		return new SafProjectFiles(documents, documents.root.id, true);
	};

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static void put(ProjectStore store, String... files) {
		for (int i = 0; i < files.length; i += 2) {
			ProjectPath path = ProjectPath.of(files[i]);
			ProjectFiles.Read read = store.read(path);
			assertTrue(files[i], store.write(path, bytes(files[i + 1]),
					read instanceof ProjectFiles.Content content
							? content.revision() : null)
					instanceof ProjectStore.Done);
		}
	}

	private LibraryAdding.Source library() throws IOException {
		ProjectStore store = new DirectoryProjectFiles(folder.newFolder());
		put(store, "glow/LICENSE", "MIT", "glow/glow.glsl",
				"#include <sdf/sdf.glsl>\n", "glow/demo/try.frag",
				"void main() {}\n", "glow/demo/" + MANIFEST,
				"{\"libraries\": {\"glow\": \"../glow\"}}\n",
				"glow/shader-project.json",
				"{\"libraries\": {\"sdf\": \"shadereditor/sdf@1\"}}",
				"glow/lib/sdf/sdf.glsl", "float disc;\n");
		return LibraryAdding.Source.bundled(store, "glow");
	}

	// Adds, and writes the lines into a manifest that was there, as the
	// editor does.
	private static void add(ProjectStore store, LibraryAdding.Source library)
			throws LibraryAdding.Refused {
		LibraryAdding.Added added = LibraryAdding.add(store,
				ProjectPath.of("main.frag"), path -> null, library,
				List.of("glow.glsl"));
		if (!added.names().isEmpty()) {
			ProjectFiles.Content there = (ProjectFiles.Content)
					store.read(added.manifest());
			put(store, MANIFEST, LibraryAdding.named(new String(
					there.bytes(), StandardCharsets.UTF_8), added.manifest(),
					added.names()));
		}
	}

	// The store until the app dies: after its change number last, or, half,
	// in the middle of writing it.
	private static ProjectStore dying(ProjectStore store, int last,
			boolean half) {
		int[] changes = {0};
		return (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class},
				(proxy, method, args) -> {
					boolean change = CHANGES.contains(method.getName());
					boolean dies = change && ++changes[0] == last;
					// The manifest is one small write, replaced whole in the
					// app's own storage.
					if (dies && half && method.getName().equals("write") &&
							!args[0].toString().equals(MANIFEST)) {
						byte[] whole = (byte[]) args[1];
						args[1] = Arrays.copyOf(whole, whole.length / 2);
					}
					Object result;
					try {
						result = method.invoke(store, args);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
					if (dies) {
						throw new Killed();
					}
					return result;
				});
	}

	// Every file and folder with its text, hidden ones too.
	private static Map<String, String> all(ProjectStore store,
			ProjectPath at) {
		Map<String, String> all = new TreeMap<>();
		for (ProjectStore.Entry entry :
				((ProjectStore.Entries) store.list(at)).entries()) {
			ProjectPath path = ProjectPath.of((at != null ? at + "/" : "") +
					entry.name());
			if (entry.folder()) {
				all.put(path + "/", "");
				all.putAll(all(store, path));
			} else {
				all.put(path.toString(), new String(((ProjectFiles.Content)
						store.read(path)).bytes(), StandardCharsets.UTF_8));
			}
		}
		return all;
	}

	private void wholeAfterEveryKill(Storage storage, boolean renames,
			boolean half, String manifest) throws Exception {
		LibraryAdding.Source library = library();
		Map<String, String> whole = null;
		for (int last = 0; ; ++last) {
			ProjectStore store = storage.store(renames);
			put(store, "main.frag", "");
			if (manifest != null) {
				put(store, MANIFEST, manifest);
			}
			if (last == 0) {
				add(store, library);
				whole = all(store, null);
				assertEquals("float disc;\n", whole.get("lib/sdf/sdf.glsl"));
				assertTrue(whole.get(MANIFEST).contains("shadereditor/glow@1"));
				continue;
			}
			try {
				add(dying(store, last, half), library);
				// There was no change number last.
				assertTrue(last > 7);
				return;
			} catch (Killed e) {
				// Opened again.
			}
			store.forgetListings();
			if (renames) {
				// There whole or not at all.
				for (String name : List.of("lib/glow/", "lib/sdf/")) {
					Map<String, String> now = all(store, null);
					if (now.containsKey(name)) {
						for (Map.Entry<String, String> file :
								whole.entrySet()) {
							if (file.getKey().startsWith(name)) {
								assertEquals("change " + last,
										file.getValue(),
										now.get(file.getKey()));
							}
						}
					}
				}
			}
			add(store, library);
			assertEquals("change " + last, whole, all(store, null));
		}
	}

	private void wholeAfterEveryKill(Storage storage) throws Exception {
		for (boolean renames : new boolean[]{true, false}) {
			for (boolean half : new boolean[]{false, true}) {
				for (String manifest : new String[]{null, "{}\n", STALE}) {
					// Half a file under a line is taken for the user's.
					if (!renames && half && STALE.equals(manifest)) {
						continue;
					}
					wholeAfterEveryKill(storage, renames, half, manifest);
				}
			}
		}
	}

	@Test
	public void addingAgainEndsWholeInTheAppsStorage() throws Exception {
		wholeAfterEveryKill(directory);
	}

	@Test
	public void addingAgainEndsWholeInALinkedFolder() throws Exception {
		wholeAfterEveryKill(linked);
	}

	@Test
	public void whatIsNotPartOfACopyIsNeverOverwritten() throws Exception {
		LibraryAdding.Source library = library();
		String[][] theirs = {
				{"lib/glow/glow.glsl", "float mine;\n"},
				{"lib/glow/own.glsl", ""},
				{"lib/glow/deeper/own.glsl", ""},
				{"lib/glow/LICENSE", "MIT and more"},
				{"lib/glow/LICENSE", "M", MANIFEST,
						"{\"libraries\": {\"glow\": \"anna/glow@2\"}}"},
		};
		for (String[] files : theirs) {
			ProjectStore store = new DirectoryProjectFiles(folder.newFolder());
			put(store, "main.frag", "");
			put(store, files);
			Map<String, String> before = all(store, null);
			try {
				add(store, library);
				fail(files[0]);
			} catch (LibraryAdding.Refused e) {
				assertEquals(before, all(store, null));
			}
		}
	}

	@Test
	public void aFileTheUserCutShortStays() throws Exception {
		LibraryAdding.Source library = library();
		ProjectStore store = new DirectoryProjectFiles(folder.newFolder());
		put(store, "main.frag", "");
		add(store, library);
		put(store, "lib/glow/LICENSE", "M");
		add(store, library);
		assertEquals("M", all(store, null).get("lib/glow/LICENSE"));
	}

	// What a kill left before this was so: offered to be added, not to be
	// removed, and taken back as a whole.
	@Test
	public void aPartLeftInPlaceIsNotSaidToBeThere() throws Exception {
		LibraryAdding.Source library = library();
		ProjectStore store = new DirectoryProjectFiles(folder.newFolder());
		put(store, "main.frag", "", "lib/glow/LICENSE", "MIT");
		LibraryAdding.Look look = LibraryAdding.look(store,
				ProjectPath.of("main.frag"), path -> null, library);
		assertNull(look.taken());
		assertNull(look.there());
		LibraryAdding.Added added = LibraryAdding.add(store,
				ProjectPath.of("main.frag"), path -> null, library,
				List.of("glow.glsl"));
		assertTrue(added.copied());
		assertNull(added.takeBack(store));
		// The folders were there before the adding.
		assertEquals(Set.of("main.frag", "lib/", "lib/glow/"),
				all(store, null).keySet());
	}
}
