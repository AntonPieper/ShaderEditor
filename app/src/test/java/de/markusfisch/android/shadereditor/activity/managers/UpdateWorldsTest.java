package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.PublishedLibrary;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectInMemory;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;

/**
 * Small worlds of a library and its copy, where the app ends at each of its
 * writes, and a person does something before they look again: no text of
 * theirs is gone, none lies aside without a word, nothing asks for ever, and
 * an Undo brings all back (SPEC 8.1). The system property "worlds" makes that
 * many more of them.
 */
public class UpdateWorldsTest {
	private static final String COPY = "Sunset/lib/glow";
	private static final String MANIFEST = "Sunset/shader-project.json";
	private static final String HIDDEN = COPY + "/.shadereditor-update/";

	/** How the update is done: which side, and whether old files are kept. */
	private record World(String name, String side, boolean keep,
			Map<String, String> files, Map<String, String> site,
			Map<String, String> base) {
	}

	private enum Act {
		NOTHING, TYPE, SHORTEN, DELETE, EDITOR, DECIDE, VERSION, LIBRARY,
		RENAME, GIVE_UP
	}

	private static Map<String, String> files(String... files) {
		Map<String, String> map = new LinkedHashMap<>();
		for (int i = 0; i < files.length; i += 2) {
			map.put(files[i], files[i + 1]);
		}
		return map;
	}

	private static Map<String, String> own(String line) {
		return files("Sunset/main.frag",
				"#include <glow/glow.glsl>\nvoid main() {}\n",
				MANIFEST, "{\"libraries\": {\"glow\": \"" + line + "\"}}\n",
				COPY + "/glow.glsl", "float p01;\n",
				COPY + "/mine.glsl", "float p02;\nfloat p03;\n",
				COPY + "/in/mine.glsl", "float p04;\n",
				"glow/glow.glsl", "#include <noise/noise.glsl>\nfloat p05;\n",
				"glow/theirs.glsl", "float p06;\n",
				"glow/on/theirs.glsl", "float p07;\n",
				"glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n",
				"glow/lib/noise/noise.glsl", "float n;\n",
				"noise/noise.glsl", "float n;\n");
	}

	private static List<World> worlds() throws IOException {
		List<World> worlds = new ArrayList<>();
		worlds.add(new World("merge", "merge", true, own("../glow"), null,
				null));
		worlds.add(new World("take", "take", true, own("../glow"), null,
				null));
		worlds.add(new World("take, old go", "take", false, own("../glow"),
				null, null));
		worlds.add(new World("put", "put", true, own("../glow"), null, null));
		worlds.add(new World("chosen anew", "merge", false, own("../went"),
				null, null));
		Map<String, String> base = files("glow.glsl", "float a;\n",
				"rain.glsl", "float r;\n", "both.glsl",
				"float a;\n\n\n\nfloat b;\n", "goes.glsl", "float g;\n");
		Map<String, String> next = files("glow.glsl",
				"#include <noise/noise.glsl>\nfloat its;\n", "both.glsl",
				"float a;\n\n\n\nfloat c;\n", "in/new.glsl", "float new;\n",
				"shader-project.json",
				"{\"libraries\": {\"noise\": \"tim/noise@1\"}}\n",
				"lib/noise/noise.glsl", "float n;\n");
		Map<String, String> published = files("Sunset/main.frag",
				"#include <glow/glow.glsl>\nvoid main() {}\n",
				MANIFEST, "{\"libraries\": {\"glow\": \"mira/glow@3\"}}\n",
				COPY + "/glow.glsl", "float p01;\n",
				COPY + "/rain.glsl", "float p02;\n",
				COPY + "/both.glsl", "float p03;\n\n\n\nfloat b;\n",
				COPY + "/goes.glsl", "float g;\n",
				COPY + "/my/own.glsl", "float p04;\n");
		worlds.add(new World("published", "take", false, published, next,
				base));
		worlds.add(new World("published, no base", "take", true, published,
				next, null));
		String was = "library-old/drag/1/drag.glsl";
		worlds.add(new World("bundled", "take", false, files(
				"Sunset/main.frag", "void main() {}\n", MANIFEST,
				"{\"libraries\": {\"drag\": \"shadereditor/drag@1\"}}\n",
				"Sunset/lib/drag/drag.glsl", "float p01;\n" + asset(was),
				"Sunset/lib/drag/LICENSE", asset("libraries/drag/LICENSE"),
				"Sunset/lib/drag/mine.glsl", "float p02;\n"), null, null));
		return worlds;
	}

	private static String asset(String path) throws IOException {
		return new String(Files.readAllBytes(new File(ExamplesTest.folder()
				.getParentFile(), path).toPath()), StandardCharsets.UTF_8);
	}

	// Each file is here, there or both, the same or not.
	private static World random(int seed) {
		Random random = new Random(seed);
		Map<String, String> files = own("../glow");
		files.keySet().removeIf(file -> file.startsWith(COPY) ||
				file.startsWith("glow/"));
		int text = 1;
		for (String file : List.of("glow.glsl", "a.glsl", "in/b.glsl",
				"in/on/c.glsl")) {
			int is = file.equals("glow.glsl") ? 3 : random.nextInt(5);
			String here = "float p" + (10 + text++) + ";\n";
			if (is != 1) {
				files.put(COPY + "/" + file, here);
			}
			if (is != 2) {
				files.put("glow/" + file, is == 0 ? here
						: "float p" + (10 + text++) + ";\n");
			}
		}
		String[] sides = {"merge", "take", "put"};
		return new World("random " + seed, sides[random.nextInt(3)],
				random.nextBoolean(), files, null, null);
	}

	/** One app on one storage, which can be put back to where it was. */
	private static final class App {
		private final World world;
		private final ProjectPath copy;
		private final ProjectInMemory disk;
		private final ArrayDeque<Runnable> queue;
		private final List<String> told;
		private final Set<String> made;
		// What the person deleted, agreed to lose, or was told.
		private final Set<String> agreed;
		// What they made of a file while an update was half done.
		private String whole;
		private boolean gaveUp;
		private boolean working;
		private Runnable undo;
		private LibraryUpdate.Compared compared;
		private LibraryUpdateSheet.Chosen chosen;
		private UpdatingLibrary updating;
		// Runs once so many tasks of the queue are done.
		private int after = -1;
		private Runnable meanwhile;

		App(World world) {
			this.world = world;
			copy = ProjectPath.of(world.name().equals("bundled")
					? "Sunset/lib/drag" : COPY);
			disk = new ProjectInMemory(world.files());
			queue = new ArrayDeque<>();
			told = new ArrayList<>();
			made = new TreeSet<>();
			agreed = new TreeSet<>();
			updating = window();
		}

		// Another window of that one.
		App(App first) {
			world = first.world;
			copy = first.copy;
			disk = first.disk;
			queue = first.queue;
			told = first.told;
			made = first.made;
			agreed = first.agreed;
			updating = window();
		}

		private UpdatingLibrary window() {
			return new UpdatingLibrary(new AddingLibrary.Host() {
				@Override
				public void change(String key, Projects.Change change,
						FileTexts.Callback<ProjectStore.Change> done) {
					if (working) {
						done.done(change.make(disk.store()));
					} else {
						queue.add(() -> done.done(change.make(disk.store())));
					}
				}

				@Override
				public void hold(OpenProject project) {
				}

				@Override
				public void release(OpenProject project) {
				}

				@Override
				public boolean shows(OpenProject project, ProjectPath path) {
					return true;
				}

				@Override
				public void caret(int line, int column) {
				}

				@Override
				public void unsaved(String key,
						FileTexts.Callback<Set<ProjectPath>> done) {
					done.done(Set.of());
				}

				@Override
				public void changed(String key) {
				}

				@Override
				public void tell(int message, Runnable action,
						Object... args) {
					String says = message == R.string.library_half ? "half"
							: message == R.string.library_cannot_compare
							? "cannot" : message ==
							R.string.library_not_updated ? "not"
							: message == R.string.library_not_put_back
							? "not back" : "done";
					for (Object arg : args) {
						says += " " + (arg instanceof Said said
								? said.english() : arg);
					}
					told.add(says);
					undo = action != null ? action : undo;
				}
			}, (key, looked) -> looked.opened(disk.project, null),
					new UpdatingLibrary.Threads() {
				@Override
				public void work(Runnable task) {
					queue.add(() -> {
						working = true;
						try {
							task.run();
						} finally {
							working = false;
						}
					});
				}

				@Override
				public void main(Runnable task) {
					queue.add(task);
				}
			}, (id, above, base, done) -> {
				queue.add(() -> done.done(site(id, above, base), null));
				return () -> {
				};
			}, assets("libraries"), assets("library-old"), "%s old");
		}

		private static ProjectStore assets(String name) {
			return new DirectoryProjectFiles(new File(ExamplesTest.folder()
					.getParentFile(), name));
		}

		private PublishedLibrary site(String id, int above, int base) {
			return new PublishedLibrary(new Index.Library(id, "glow", "mira",
					"MIT", 5, null, Map.of(), false, null, Map.of(),
					List.of()), above >= 5 ? null : source(5), null,
					base == 3 && world.base() != null ? source(3)
							: null);
		}

		private LibraryAdding.Source source(int version) {
			Map<String, String> files = new LinkedHashMap<>();
			for (Map.Entry<String, String> file : (version == 3
					? world.base() : world.site() != null ? world.site()
					: files("glow.glsl", "float its;\n")).entrySet()) {
				files.put("glow/" + file.getKey(), file.getValue());
			}
			return new LibraryAdding.Source(new ProjectInMemory(files).store(),
					ProjectPath.of("glow"), "glow", "mira/glow@" + version,
					false, Set.of());
		}

		private final UpdatingLibrary.Asker asker =
				new UpdatingLibrary.Asker() {
			@Override
			public void compares(ProjectPath of, ProjectPath library,
					Runnable end) {
			}

			@Override
			public void ended() {
			}

			@Override
			public void show(LibraryUpdate.Compared found, String project,
					LibraryUpdateSheet.Chosen then) {
				compared = found;
				chosen = then;
			}

			@Override
			public boolean isHalf() {
				return false;
			}

			@Override
			public void whereIs(ProjectPath of, String path) {
				updating.compare("key", of, "key", disk.files
						.containsKey("light") ? "light" : "glow", this);
			}

			@Override
			public void abandon(ProjectPath of, int version, Said because,
					Runnable yes) {
				told.add("abandon " + (because != null ? because.english()
						: version));
				gaveUp = true;
				yes.run();
			}

			@Override
			public void edit(String key, ProjectPath path) {
			}

			@Override
			public void leave(String key, ProjectPath of) {
			}
		};

		void run() {
			disk.settle();
			while (!queue.isEmpty()) {
				if (after == 0) {
					after = -1;
					meanwhile.run();
				}
				if (after > 0) {
					--after;
				}
				queue.poll().run();
				disk.settle();
			}
		}

		void compare() {
			compared = null;
			updating.compare("key", copy, asker);
			run();
		}

		private LibraryUpdate.Side side() {
			return compared == null ? null : compared.merges() ||
					world.side().equals("take") ? compared.take()
					: world.side().equals("put") ? compared.put()
					: compared.merge() != null ? compared.merge().take()
					: null;
		}

		// All that is open is decided, with something new.
		private void decide(String text) {
			for (int i = 0; i < 9 && side() != null && side().isOpen(); ++i) {
				for (HalfUpdate.Clash clash : side().clashes()) {
					if (clash.open() == 0) {
						continue;
					} else if (!clash.isText()) {
						chosen.choose(clash, HalfUpdate.Choice.YOURS);
						run();
						break;
					}
					chosen.decide(clash.file());
					run();
					if (draft(clash.file(), text, true)) {
						compare();
					}
					break;
				}
			}
		}

		private static String text(byte[] bytes) {
			return new String(bytes, StandardCharsets.UTF_8);
		}

		// Type text in what is decided of file; all: no conflict is left.
		boolean draft(String file, String text, boolean all) {
			ProjectStore files = disk.store();
			ProjectPath path = ProjectPath.of(copy +
					HIDDEN.substring(COPY.length()) + file);
			if (!(files.read(path) instanceof ProjectFiles.Content is)) {
				return false;
			}
			String now = text + text(is.bytes());
			if (all) {
				now = now.replaceAll("(?m)^[<=>|]{7}.*\n", "");
			}
			if (!(files.write(path, now.getBytes(StandardCharsets.UTF_8),
					is.revision()) instanceof ProjectStore.Done)) {
				return false;
			}
			tokens(text, made);
			return true;
		}

		void apply() {
			LibraryUpdate.Side side = side();
			if (side != null && side.refused() == null && !side.isOpen()) {
				apply(side, world.keep() || compared.merges() ||
						compared.unknown());
			}
		}

		// The sheet says which files go, and where the old ones are.
		private void apply(LibraryUpdate.Side side, boolean keep) {
			for (String file : side.dropped()) {
				tokens(waiting(file), agreed);
			}
			for (Map.Entry<String, LibraryUpdate.State> file :
					side.files().entrySet()) {
				if (!keep && (side.lost() == null || side == compared.put() ||
						side.lost().contains(file.getKey())) &&
						file.getValue() != LibraryUpdate.State.NEW) {
					tokens(disk.text(side.target() + "/" + file.getKey()),
							agreed);
				}
			}
			if (keep) {
				agreed.add("keeps " + side.keep());
			}
			chosen.apply(side, keep);
			run();
		}

		private String waiting(String file) {
			return disk.store().read(ProjectPath.of(copy + HIDDEN.substring(
					COPY.length()) + file)) instanceof
					ProjectFiles.Content is ? text(is.bytes()) : "";
		}

		// Return what is there before the update writes.
		ProjectInMemory.Moment update() {
			compare();
			decide("float p90;\n");
			ProjectInMemory.Moment before = disk.moment();
			apply();
			return before;
		}

		void kill() {
			queue.clear();
			after = -1;
			disk.kill();
			updating = window();
			told.clear();
			undo = null;
		}

		private static void tokens(String text, Set<String> into) {
			java.util.regex.Matcher found = java.util.regex.Pattern.compile(
					"p\\d\\d").matcher(text);
			while (found.find()) {
				into.add(found.group());
			}
		}

		// The texts of a person, by where they are: a path, or "waits".
		Map<String, Set<String>> texts() {
			Map<String, Set<String>> texts = new TreeMap<>();
			Map<String, byte[]> all = disk.files;
			for (Map.Entry<String, byte[]> file : all.entrySet()) {
				if (file.getValue() != null) {
					put(texts, text(file.getValue()), file.getKey());
				}
			}
			for (String name : List.of("glow.glsl", "both.glsl", "rain.glsl",
					"drag.glsl", "a.glsl", "in/b.glsl", "in/on/c.glsl")) {
				put(texts, waiting(name), "waits");
			}
			for (ProjectPath path : disk.project.unsaved()) {
				put(texts, load(path).text().toString(), "waits");
			}
			return texts;
		}

		private Document load(ProjectPath path) {
			disk.project.load(path, ProjectStore.UNKNOWN, problem -> {
			});
			disk.settle();
			return disk.project.document(path);
		}

		private static void put(Map<String, Set<String>> texts, String text,
				String at) {
			Set<String> tokens = new TreeSet<>();
			tokens(text, tokens);
			for (String token : tokens) {
				texts.computeIfAbsent(token, t -> new TreeSet<>()).add(at);
			}
		}

		// What a person does to what they find; false where there is nothing.
		boolean act(Act act, String file) {
			String text = file != null ? disk.text(file) : "";
			switch (act) {
				case NOTHING -> {
				}
				case TYPE -> disk.write(file, text + "float p80;\n");
				case SHORTEN -> {
					disk.write(file, text.substring(0, text.length() / 2));
					tokens(text, agreed);
				}
				case DELETE -> {
					disk.files.remove(file);
					tokens(text, agreed);
				}
				case EDITOR -> {
					ProjectPath at = ProjectPath.of(file);
					load(at).replace(0, 0, Text.of("float p81;\n"));
				}
				case DECIDE -> {
					return draft("glow.glsl", "float p82;\n", false);
				}
				case VERSION -> disk.write(MANIFEST,
						"{\"libraries\": {\"" + copy.getFileName() +
								"\": \"mira/glow@4\"}}\n");
				case LIBRARY -> disk.write(MANIFEST,
						"{\"libraries\": {\"" + copy.getFileName() +
								"\": \"../other\"}}\n");
				case RENAME -> {
					if (!disk.files.containsKey("glow")) {
						return false;
					}
					disk.rename("glow", "light");
				}
				case GIVE_UP -> {
					if (compared != null && compared.canAbort()) {
						chosen.abort();
						run();
						return true;
					}
					compare();
					if (compared == null || !compared.canAbort()) {
						return false;
					}
					chosen.abort();
					run();
				}
			}
			if (isCut() && (act == Act.TYPE || act == Act.SHORTEN)) {
				whole = disk.text(file);
			}
			if (act == Act.TYPE || act == Act.EDITOR) {
				made.add(act == Act.TYPE ? "p80" : "p81");
			}
			return true;
		}

		boolean isThere(String whole) {
			for (byte[] bytes : disk.files.values()) {
				if (bytes != null && whole.equals(text(bytes))) {
					return true;
				}
			}
			return false;
		}

		boolean isCut() {
			for (String path : disk.files.keySet()) {
				if (path.endsWith("/.updating")) {
					return true;
				}
			}
			return false;
		}

		// The editor asks where another app wrote what is not saved: the half
		// of a file is not what they take.
		private boolean resolve() {
			boolean any = false;
			for (ProjectPath path : new ArrayList<>(
					disk.project.conflicts().keySet())) {
				any = true;
				String stored = disk.text(path.toString());
				disk.project.resolve(path, stored != null &&
						stored.endsWith("}\n") ? OpenProject.Choice.RELOAD
						: OpenProject.Choice.KEEP, disk.project.seen(path));
				disk.settle();
			}
			return any;
		}

		// Look again until nothing is half done; why that is for ever.
		String goOn() {
			for (int i = 0; i < 6; ++i) {
				int before = told.size();
				compare();
				String last = told.size() > before
						? told.get(told.size() - 1) : "";
				if (resolve()) {
					continue;
				} else if (compared != null && compared.cut()) {
					// Nobody knows how: one takes the other's place.
					LibraryUpdate.Side side = compared.take().refused() == null
							&& compared.take().changes() ? compared.take()
							: compared.put();
					apply(side, true);
				} else if (!isCut() && !last.startsWith("half")) {
					return null;
				}
			}
			return "for ever: " + told;
		}
	}

	/** What is wrong once app went on. */
	private static void check(App app, String where,
			List<String> wrong) {
		if (where.equals(System.getProperty("show"))) {
			System.out.println(where + " " + app.told);
			app.disk.files.forEach((path, bytes) -> System.out.println(path +
					": " + (bytes != null ? App.text(bytes) : "/")));
		}
		Map<String, Set<String>> texts = app.texts();
		for (String token : app.made) {
			Set<String> at = texts.get(token);
			if (at == null) {
				if (!app.agreed.contains(token) && !(app.gaveUp &&
						token.compareTo("p82") >= 0)) {
					wrong.add(where + ": " + token + " is lost, " + app.told);
				}
				continue;
			}
			boolean named = false;
			for (String path : at) {
				int old = path.indexOf(" old");
				int end = old < 0 ? -1 : path.indexOf('/', old);
				String folder = end < 0 ? null : path.substring(0, end);
				named |= folder == null || (app.told + "" + app.agreed)
						.contains(folder.substring(
								folder.lastIndexOf('/') + 1));
			}
			if (!named) {
				wrong.add(where + ": nobody said where " + token + " is, " +
						at + " " + app.told);
			}
		}
	}

	private static int through(World world, List<String> wrong) {
		App app = new App(world);
		ProjectInMemory.Moment start = app.disk.moment();
		Set<String> seen = new HashSet<>();
		int states = 0;
		for (String text : world.files().values()) {
			App.tokens(text, app.made);
		}
		Set<String> first = new TreeSet<>(app.made);
		ProjectInMemory.Moment before = app.update();
		undo(app, before, world.name(), wrong);
		for (boolean back : new boolean[]{false, true}) {
			for (int step = 1; ; ++step) {
				boolean ended = false;
				for (boolean part : new boolean[]{false, true}) {
					app.disk.restore(start);
					app.kill();
					app.made.clear();
					app.made.addAll(first);
					app.gaveUp = false;
					app.agreed.clear();
					if (back) {
						app.update();
					}
					app.disk.endAt(step, part);
					try {
						if (back) {
							app.undo.run();
							app.run();
						} else {
							app.update();
						}
						ended = true;
					} catch (ProjectInMemory.Death e) {
						// As it was to be.
					}
					String where = world.name() + (back ? ", undone" : "") +
							", " + (ended ? "whole" : (part ? "in " : "at ") +
							step);
					app.kill();
					ProjectInMemory.Moment is = app.disk.moment();
					Set<String> made = new TreeSet<>(app.made);
					Set<String> agreed = new TreeSet<>(app.agreed);
					if (seen.add(is.tells() + "" + made)) {
						states += after(app, is, made, agreed, before, where, wrong);
					}
				}
				if (ended) {
					break;
				}
			}
		}
		return states;
	}

	private static void undo(App app, ProjectInMemory.Moment before,
			String where, List<String> wrong) {
		if (app.undo == null) {
			wrong.add(where + ": no Undo " + app.told);
			return;
		}
		app.undo.run();
		app.run();
		Set<String> is = app.disk.moment().tells();
		// What nobody knew stays aside.
		is.removeIf(one -> one.contains(" old") && (app.told + "").contains(
				" old"));
		Set<String> was = before.tells();
		Set<String> more = new TreeSet<>(is);
		more.removeAll(was);
		was.removeAll(is);
		// A ZIP says when it was made.
		more.removeIf(one -> one.contains("/zip "));
		was.removeIf(one -> one.contains("/zip "));
		if (!more.isEmpty() || !was.isEmpty()) {
			wrong.add(where + ": undone, there is " + more + ", but was " +
					was + " " + app.told);
		}
	}

	private static int after(App app, ProjectInMemory.Moment is,
			Set<String> made, Set<String> agreed,
			ProjectInMemory.Moment before, String where,
			List<String> wrong) {
		int states = 0;
		List<String> files = new ArrayList<>();
		for (Map.Entry<String, byte[]> file : is.files().entrySet()) {
			if (file.getValue() != null && file.getKey().endsWith(".glsl") &&
					file.getKey().startsWith(app.world.side().equals("put")
							? "glow/" : app.copy + "/")) {
				files.add(file.getKey());
			}
		}
		for (Act act : Act.values()) {
			boolean each = act == Act.TYPE || act == Act.SHORTEN ||
					act == Act.DELETE || act == Act.EDITOR;
			for (String file : each ? files
					: Collections.singletonList((String) null)) {
				app.disk.restore(is);
				app.kill();
				app.made.clear();
				app.made.addAll(made);
				app.gaveUp = false;
				app.whole = null;
				app.agreed.clear();
				app.agreed.addAll(agreed);
				String at = where + ", " + act + (file != null ? " " + file
						: "");
				try {
					if (!app.act(act, file)) {
						continue;
					}
					++states;
					String ever = app.goOn();
					if (ever != null) {
						wrong.add(at + ": " + ever);
					}
					if (app.whole != null && !app.whole.isEmpty() &&
							!app.isThere(app.whole)) {
						wrong.add(at + ": it is not whole, " + app.told);
					}
					check(app, at, wrong);
					if (act == Act.NOTHING && app.undo != null) {
						undo(app, before, at, wrong);
						continue;
					}
					if (app.compared == null) {
						// The look before finished what was cut off.
						app.compare();
					}
					app.decide("float p91;\n");
					if (app.compared != null && app.compared.merges() ||
							app.world.site() != null) {
						app.apply();
						ever = app.goOn();
						if (ever != null || HalfUpdate.waits(app.disk.store(),
								app.copy)) {
							wrong.add(at + ": it still waits, " + ever + " " +
									app.told);
						}
						check(app, at + ", then", wrong);
					}
				} catch (RuntimeException | Error e) {
					wrong.add(at + ": " + e + " " + Arrays.stream(
							e.getStackTrace()).limit(5).toList());
				}
			}
		}
		return states;
	}

	// Another window acts on what its sheet showed before, or looks, at each
	// moment while the first one writes.
	private static int windows(World world, List<String> wrong) {
		App app = new App(world);
		ProjectInMemory.Moment start = app.disk.moment();
		int states = 0;
		for (String act : List.of("apply", "abort", "decide", "look",
				"undo", "type")) {
			boolean ran = true;
			for (int step = 0; ran; ++step) {
				app.disk.restore(start);
				app.kill();
				app.made.clear();
				app.agreed.clear();
				app.gaveUp = false;
				for (String text : world.files().values()) {
					App.tokens(text, app.made);
				}
				app.compare();
				app.decide("float p90;\n");
				App other = new App(app);
				other.compare();
				if (other.side() == null || act.equals("abort") &&
						!other.compared.canAbort() || act.equals("decide") &&
						other.side().clashes().isEmpty()) {
					break;
				}
				app.meanwhile = () -> {
					switch (act) {
						case "apply" -> other.chosen.apply(other.side(), true);
						case "abort" -> other.chosen.abort();
						case "decide" -> other.chosen.choose(
								other.side().clashes().get(0),
								HalfUpdate.Choice.THEIRS);
						case "type" -> {
							for (HalfUpdate.Clash clash :
									other.side().clashes()) {
								other.draft(clash.file(), "float p83;\n",
										false);
							}
						}
						case "undo" -> {
							if (app.undo != null) {
								app.undo.run();
							}
						}
						default -> other.updating.compare("key", other.copy,
								other.asker);
					}
				};
				app.after = step;
				String at = world.name() + ", other window: " + act + " " +
						step;
				try {
					app.apply();
					ran = app.after < 0;
					app.after = -1;
					other.run();
					++states;
					String ever = app.goOn();
					if (ever != null) {
						wrong.add(at + ": " + ever);
					}
					app.gaveUp |= other.gaveUp;
					check(app, at, wrong);
				} catch (RuntimeException | Error e) {
					wrong.add(at + ": " + e + " " + Arrays.stream(
							e.getStackTrace()).limit(5).toList());
				}
			}
		}
		return states;
	}

	@Test
	public void nothingIsLostWhereverTheAppEnds() throws Exception {
		List<World> worlds = worlds();
		int more = Integer.getInteger("worlds", 4);
		for (int seed = 1; seed <= more; ++seed) {
			worlds.add(random(seed));
		}
		ExecutorService threads = Executors.newFixedThreadPool(Math.min(4,
				Runtime.getRuntime().availableProcessors()));
		List<Future<Integer>> all = new ArrayList<>();
		List<String> wrong = Collections.synchronizedList(new ArrayList<>());
		for (World world : worlds) {
			all.add(threads.submit(() -> through(world, wrong) +
					windows(world, wrong)));
		}
		threads.shutdown();
		int states = 0;
		for (Future<Integer> one : all) {
			states += one.get();
		}
		System.out.println("worlds: " + worlds.size() + ", ways: " + states +
				", wrong: " + wrong.size());
		assertTrue(wrong.size() + " of " + states + "\n" + String.join("\n",
				wrong.subList(0, Math.min(more > 4 ? 9999 : 40,
						wrong.size()))),
				wrong.isEmpty());
	}
}
