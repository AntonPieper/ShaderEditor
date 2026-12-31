package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What can be shared of a folder: what its shader needs, which always
 * goes along, and the other files, each there to be chosen. Hidden ones
 * are among them. Read as the texts were when it was made.
 *
 * @param folder its path, "" for the root
 * @param needed what the shader takes; its entry is null where the folder
 *               has none
 * @param needs  the lines of it, that of the shader first
 * @param others the files and folders right in the folder, by name, with
 *               what is not needed of them; each hidden one further down
 *               has a line of its own and is not of its folder's
 * @param plain  needed as it was read
 * @param source of the numbers chosen, which depend on what goes along;
 *               those of the shared shaders as first read
 * @param chosen the shaders that are shared, which win in what they read
 */
public record ShareList(ProjectStore files, String folder, Sharing needed,
		List<Line> needs, List<Line> others, Sharing plain,
		OwnNumbers.Source source, Set<ProjectPath> chosen) {
	/** The most bytes that are sent with chosen files: a mail takes less. */
	public static final long MOST_BYTES = 100_000_000;
	/** The most files; the archive keeps its own beside them. */
	public static final int MOST_FILES =
			LibraryArchive.Limits.DEFAULT.entries() - 1;

	private static final String OWN = ProjectPath.of(LibraryArchive.FACTS)
			.getFolder();

	/**
	 * A line of the list.
	 *
	 * @param name    from the folder on
	 * @param files   the paths it stands for, an empty folder's with a slash
	 *                at its end; none where it is missing
	 * @param folder  whether it stands for a folder
	 * @param bytes   of the files, or {@link ProjectStore#UNKNOWN}
	 * @param problem why it, a manifest, is not valid, or null
	 */
	public record Line(String name, List<String> files, boolean folder,
			long bytes, Said problem) {
		/** How many files, without the empty folders. */
		public int count() {
			int count = 0;
			for (String file : files) {
				if (!file.endsWith("/")) {
					++count;
				}
			}
			return count;
		}
	}

	/**
	 * Of folder, null for the root of files.
	 *
	 * @param entry   the shader, whose project's folder is listed then, else
	 *                the one it is in; or null for the one folder is of
	 * @param running what runs, or null: the shader of a folder it is in
	 *                that is no project
	 * @param edited  the files whose text is not the one stored
	 */
	static ShareList of(ProjectStore files, ProjectPath folder,
			ProjectPath entry, ProjectPath running, Set<ProjectPath> edited,
			OwnNumbers.Source numbers, Builtins builtins) throws IOException {
		ProjectStore walk = files.walk();
		if (entry != null) {
			ProjectPath marker = ProjectManifest.marker(entry,
					walk.noProject(), walk::exists);
			String of = (marker != null ? marker : entry).getFolder();
			folder = of.isEmpty() ? null : ProjectPath.of(of);
		}
		String in = folder != null ? folder + "/" : "";
		if (entry == null) {
			entry = entry(walk, in);
		}
		if (entry == null && running != null &&
				running.toString().startsWith(in)) {
			entry = running;
		}
		Sharing plain;
		Sharing needed;
		Set<ProjectPath> chosen = new HashSet<>();
		numbers = once(numbers, chosen);
		if (entry != null && walk.exists(entry)) {
			chosen.add(entry);
			plain = Sharing.of(files, null, entry, builtins);
			// It reads all of it, and so wins in all of it.
			needed = plain.with(numbers.of(files, entry));
		} else {
			plain = needed = new Sharing(entry, new TreeMap<>(), entry != null
					? List.of(entry.toString()) : List.of());
		}
		ProjectStore.Listing listing = walk.list(folder);
		if (!(listing instanceof ProjectStore.Entries entries)) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					listing instanceof ProjectStore.Unlisted not
							? not.said()
							: Said.of(Said.Kind.FOLDER_GONE));
		}
		Set<String> taken = new HashSet<>(needed.files().keySet());
		taken.addAll(needed.missing());
		Map<String, Line> others = new TreeMap<>((a, b) -> {
			int order = a.compareToIgnoreCase(b);
			return order != 0 ? order : a.compareTo(b);
		});
		Collecting collecting = new Collecting(walk, in, taken, edited, others);
		for (ProjectStore.Entry each : entries.entries()) {
			// The archive has the app's own.
			if (!(in + each.name()).equals(OWN)) {
				collecting.line(in, each);
			}
		}
		return new ShareList(files, folder != null ? folder.toString() : "",
				needed, needs(needed, in),
				List.copyOf(others.values()), plain, numbers, chosen);
	}

	/**
	 * Of the files and folders at paths, which lie anywhere in files: they
	 * and what the shaders among them read all go along, as needed and as
	 * the one line of others.
	 */
	static ShareList ofAll(ProjectStore files, List<ProjectPath> paths,
			OwnNumbers.Source numbers, Builtins builtins) throws IOException {
		Sharing needed = new Sharing(null, new TreeMap<>(),
				new ArrayList<>());
		Map<String, byte[]> more = new TreeMap<>();
		ProjectStore walk = files.walk();
		Set<ProjectPath> chosen = new HashSet<>();
		numbers = once(numbers, chosen);
		for (ProjectPath path : paths) {
			if (walk.list(path) instanceof ProjectStore.Entries) {
				Sharing.add(walk, path, more, needed.missing(), MOST_FILES,
						null);
			} else if (Naming.namesShader(path.getFileName()) &&
					walk.exists(path)) {
				chosen.add(path);
				Sharing one = Sharing.of(files, null, path, builtins);
				needed.files().putAll(one.files());
				needed.missing().addAll(one.missing());
			} else {
				more.put(path.toString(), null);
			}
		}
		more.keySet().removeAll(needed.files().keySet());
		ShareList list = new ShareList(files, "", needed, List.of(),
				List.of(), needed, numbers, chosen);
		// What the shaders in the folders read elsewhere.
		for (String path : list.lacks(more.keySet(), builtins, () -> true)) {
			if (walk.exists(ProjectPath.of(path))) {
				more.put(path, null);
			} else {
				needed.missing().add(path);
			}
		}
		if (more.size() + needed.files().size() > MOST_FILES) {
			throw new StoreProblem(ProjectStore.Refusal.FAILED,
					Said.Kind.TOO_MANY_TO_SEND, String.valueOf(MOST_FILES));
		}
		Set<String> going = new LinkedHashSet<>(needed.files().keySet());
		going.addAll(more.keySet());
		return new ShareList(files, "", needed.with(OwnNumbers.among(numbers,
				files, chosen, going, builtins, () -> true)), List.of(),
				List.of(new Line("", new ArrayList<>(more.keySet()), true,
						ProjectStore.UNKNOWN, null)), needed, numbers, chosen);
	}

	// The numbers of a shared shader belong to the texts read with them:
	// what writes later must not read them again.
	private static OwnNumbers.Source once(OwnNumbers.Source source,
			Set<ProjectPath> shared) {
		Map<ProjectPath, OwnNumbers> read = new HashMap<>();
		return (files, entry) -> {
			OwnNumbers numbers = read.get(entry);
			if (numbers == null) {
				numbers = source.of(files, entry);
				if (shared.contains(entry)) {
					read.put(entry, numbers);
				}
			}
			return numbers;
		};
	}

	// The shader of the project in, null where it is none or names none.
	private static ProjectPath entry(ProjectStore files, String in) {
		String folder = ProjectPath.of(in + ProjectManifest.FILE).getFolder();
		OpenProject.Manifest manifest = OpenProject.manifest(folder, files);
		ProjectPath named = manifest != null ? manifest.entry() : null;
		ProjectPath main = ProjectManifest.mainShader(folder, named,
				files::isFile);
		return main != null || named == null || named.toString().equals(
				in + ProjectManifest.MAIN) ? main : named;
	}

	// from: the folder listed, with its slash.
	private record Collecting(ProjectStore files, String from,
			Set<String> taken, Set<ProjectPath> edited,
			Map<String, Line> lines) {
		// Adds the line of entry, right in the folder in.
		void line(String in, ProjectStore.Entry entry) {
			if (entry.name().equals(LibraryUpdate.ASIDE)) {
				return;
			}
			List<String> paths = new ArrayList<>();
			long bytes = collect(in, entry, ProjectPath.isHidden(entry.name()),
					paths);
			if (!paths.isEmpty()) {
				String name = (in + entry.name()).substring(from.length());
				lines.put(name, new Line(name, paths, entry.folder(), bytes,
						entry.folder() ? null : problem(paths.get(0), files)));
			}
		}

		// Adds the files of entry that are not taken; returns how many
		// bytes they have. hidden: also the hidden ones, as they are in a
		// folder that is.
		private long collect(String in, ProjectStore.Entry entry,
				boolean hidden, List<String> paths) {
			String name = in + entry.name();
			ProjectPath path = ProjectPath.of(name);
			if (!entry.folder()) {
				if (taken.contains(name)) {
					return 0;
				}
				paths.add(name);
				return edited.contains(path) && files.read(path)
						instanceof ProjectFiles.Content content
						? content.bytes().length
						: entry.size();
			}
			if (!(files.list(path) instanceof
					ProjectStore.Entries entries)) {
				// Fails, by its name, if it is chosen.
				paths.add(name);
				return ProjectStore.UNKNOWN;
			}
			if (entries.entries().isEmpty()) {
				paths.add(name + "/");
			}
			long sum = 0;
			for (ProjectStore.Entry each : entries.entries()) {
				if (!hidden && ProjectPath.isHidden(each.name())) {
					line(name + "/", each);
				} else if (paths.size() <= MOST_FILES) {
					// More are never sent.
					sum = sum(sum, collect(name + "/", each, hidden, paths));
				}
			}
			return sum;
		}
	}

	private static long sum(long a, long b) {
		return a < 0 || b < 0 ? ProjectStore.UNKNOWN : a + b;
	}

	// The files of lib/ are one line.
	private static List<Line> needs(Sharing needed, String in) {
		List<Line> lines = new ArrayList<>();
		ProjectPath from = ProjectPath.of(in + "-");
		Line lib = null;
		for (Map.Entry<String, byte[]> file : needed.files().entrySet()) {
			String path = file.getKey();
			long bytes = file.getValue().length;
			if (path.startsWith(in + "lib/")) {
				List<String> paths = lib != null ? lib.files()
						: new ArrayList<>();
				paths.add(path);
				Line line = new Line("lib", paths, true,
						bytes + (lib != null ? lib.bytes() : 0), null);
				if (lib == null) {
					lines.add(line);
				} else {
					lines.set(lines.indexOf(lib), line);
				}
				lib = line;
				continue;
			}
			Line line = new Line(from.relative(ProjectPath.of(path)),
					List.of(path), false, bytes, Sharing.isManifest(path)
					? problem(file.getValue()) : null);
			lines.add(path.equals(needed.entry().toString()) ? 0
					: lines.size(), line);
		}
		for (String path : needed.missing()) {
			lines.add(new Line(from.relative(ProjectPath.of(path)), List.of(),
					false, 0, null));
		}
		return lines;
	}

	private static Said problem(String path, ProjectStore files) {
		return Sharing.isManifest(path) &&
				files.read(ProjectPath.of(path))
						instanceof ProjectFiles.Content content
				? problem(content.bytes()) : null;
	}

	private static Said problem(byte[] manifest) {
		String text = SourceText.decode(manifest);
		if (text == null) {
			return Said.of(Said.Kind.NOT_UTF8,
					ProjectManifest.FILE.toString());
		}
		ProjectDiagnostic problem = ProjectManifest.parse(text).diagnostic();
		return problem == null ? null : problem.words();
	}

	/**
	 * What the shaders among more read that would not go along. On the
	 * projects' queue, as {@link #write}; both stop soon once wanted says
	 * no.
	 */
	public List<String> lacks(Collection<String> more, Builtins builtins,
			Wanted wanted) {
		Set<String> known = new HashSet<>(needed.files().keySet());
		known.addAll(needed.missing());
		known.addAll(more);
		List<String> lacks = new ArrayList<>();
		ProjectStore walk = files.walk();
		for (String path : more) {
			// A path in a hidden folder may be none that a line can name.
			if (!wanted.still() || !Naming.namesShader(path) ||
					("/" + path).contains("/.") ||
					!ProjectPath.parse(path).isSuccess()) {
				continue;
			}
			for (SourceAssembly.Dependency used : Sharing.read(walk,
					ProjectPath.of(path), builtins).dependencies()) {
				String name = used.path().toString();
				if (!used.marks() && known.add(name)) {
					lacks.add(name);
				}
			}
		}
		return lacks;
	}

	/** Asked off the main thread. */
	public interface Wanted {
		boolean still();
	}

	/**
	 * As {@link Sharing#write}, with more of the files of others, all with
	 * the numbers that what goes then has.
	 */
	public File write(Collection<String> more, File shared, String name,
			String project, LibrarySettings library, float quality,
			String app, long time, Wanted wanted, Builtins builtins)
			throws IOException {
		Set<String> going = new LinkedHashSet<>(plain.files().keySet());
		going.addAll(more);
		OwnNumbers numbers = OwnNumbers.among(source, files, chosen, going,
				builtins, wanted);
		return plain.with(numbers).write(files.walk(), more, numbers, wanted,
				shared, name, project, library, quality, app, time);
	}
}
