package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/** The order and the names of the files in the row over the code. */
public final class ProjectRow {
	private ProjectRow() {
	}

	/**
	 * The files of a project: main, its main shader, if it is there, then
	 * the other shaders, the rest of its code, whatever else is there, and
	 * the pictures, each from A to Z by the names shown.
	 */
	public static List<ProjectPath> order(List<ProjectPath> files,
			ProjectPath main) {
		List<String> names = names(files);
		Map<ProjectPath, String> shown = new HashMap<>();
		for (int i = 0; i < names.size(); ++i) {
			shown.put(files.get(i), names.get(i));
		}
		List<ProjectPath> ordered = NameOrder.sort(files, shown::get);
		// Those of one rank stay as they are.
		Collections.sort(ordered, (a, b) -> Integer.compare(rank(a, main),
				rank(b, main)));
		return ordered;
	}

	private static int rank(ProjectPath file, ProjectPath main) {
		String name = file.getFileName();
		return file.equals(main) ? 0
				: Naming.namesShader(name) ? 1
				: ShaderLanguage.listed(name) == ShaderLanguage.GLSL ? 2
				: FileKind.hint(name, null) != FileKind.PICTURE ? 3 : 4;
	}

	/**
	 * The names of the files, with as much of the folders above as tells
	 * two of one name apart. A file of an update that waits is called as the
	 * library's own (HalfUpdate).
	 */
	public static List<String> names(List<ProjectPath> files) {
		List<ProjectPath> paths = new ArrayList<>();
		for (ProjectPath file : files) {
			paths.add(named(file));
		}
		String[] names = new String[paths.size()];
		List<Integer> open = new ArrayList<>();
		for (int i = 0; i < names.length; ++i) {
			names[i] = paths.get(i).getFileName();
			open.add(i);
		}
		while (!open.isEmpty()) {
			Map<String, Integer> counts = new HashMap<>();
			for (int i : open) {
				Integer count = counts.get(names[i]);
				counts.put(names[i], count != null ? count + 1 : 1);
			}
			List<Integer> shared = new ArrayList<>();
			for (int i : open) {
				String path = paths.get(i).toString();
				int above = path.length() - names[i].length() - 1;
				if (counts.get(names[i]) > 1 && above > 0) {
					shared.add(i);
				}
			}
			for (int i : shared) {
				String path = paths.get(i).toString();
				names[i] = path.substring(path.lastIndexOf('/',
						path.length() - names[i].length() - 2) + 1);
			}
			open = shared;
		}
		for (int i = 0; i < names.length; ++i) {
			if (ProjectPath.isHidden(names[i]) &&
					HalfUpdate.copyOf(files.get(i)) != null) {
				names[i] = names[i].substring(names[i].indexOf('/') + 1);
			}
		}
		return List.of(names);
	}

	// A text of an update with the folder of its library below the hidden one,
	// which is cut from the name.
	private static ProjectPath named(ProjectPath file) {
		ProjectPath copy = HalfUpdate.copyOf(file);
		if (copy == null) {
			return file;
		}
		String in = copy.getFolder().isEmpty() ? "" : copy.getFolder() + "/";
		return ProjectPath.of(in + HalfUpdate.folder(copy).getFileName() +
				"/" + HalfUpdate.target(file).toString().substring(
						in.length()));
	}
}
