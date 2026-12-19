package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceText;

/**
 * The shaders a shader can read as a texture, and whether one of them
 * reads it already, so that it can only have that one's last frame.
 */
public final class ShaderInputs {
	private final ProjectFiles files;
	private final Map<ProjectPath, String> unsaved;
	// What each file read so far reads of the same frame.
	private final Map<ProjectPath, Set<ProjectPath>> inputs =
			new HashMap<>();

	ShaderInputs(ProjectFiles files,
			Map<ProjectPath, String> unsaved) {
		this.files = files;
		this.unsaved = unsaved;
	}

	/** Of the texts project has now. Call it on the main thread. */
	public static ShaderInputs of(OpenProject project) {
		Map<ProjectPath, String> unsaved = new HashMap<>();
		for (ProjectPath path : project.unsaved()) {
			Document document = project.document(path);
			if (document != null) {
				unsaved.put(path, document.text().toString());
			}
		}
		return new ShaderInputs(project.files(), unsaved);
	}

	/** The folder of file, null for the root. */
	public static ProjectPath folder(ProjectPath file) {
		String path = file.toString();
		int slash = path.lastIndexOf('/');
		return slash < 0
				? null
				: ProjectPath.parse(path.substring(0, slash)).value();
	}

	/**
	 * The files of items, in their order, that edited may read: those
	 * named as shaders that run, but edited itself.
	 */
	public static List<ProjectPath> among(List<OpenProject.Item> items,
			ProjectPath edited) {
		List<ProjectPath> shaders = new ArrayList<>();
		for (OpenProject.Item item : items) {
			if (!item.folder() && !item.path().equals(edited) &&
					Naming.namesShader(item.path().getFileName())) {
				shaders.add(item.path());
			}
		}
		return shaders;
	}

	/**
	 * The files of items, in their order, that look like pictures by
	 * their names: what edited may read as a texture, from its own
	 * folder and below.
	 */
	public static List<ProjectPath> picturesAmong(
			List<OpenProject.Item> items) {
		List<ProjectPath> pictures = new ArrayList<>();
		for (OpenProject.Item item : items) {
			if (!item.folder() && FileKind.hint(item.path().getFileName(),
					null) == FileKind.PICTURE) {
				pictures.add(item.path());
			}
		}
		return pictures;
	}

	/**
	 * Whether file needs edited drawn first, as it or a file it reads
	 * reads edited: read by edited in the same frame it would make a
	 * circle (SPEC 6). What is read with frame=previous makes none.
	 * Reads files: off the main thread, by one thread at a time.
	 */
	public boolean reads(ProjectPath file, ProjectPath edited) {
		Set<ProjectPath> seen = new HashSet<>();
		Deque<ProjectPath> next = new ArrayDeque<>();
		next.add(file);
		while (!next.isEmpty()) {
			ProjectPath at = next.remove();
			if (at.equals(edited)) {
				return true;
			} else if (seen.add(at)) {
				next.addAll(inputs(at));
			}
		}
		return false;
	}

	private Set<ProjectPath> inputs(ProjectPath file) {
		Set<ProjectPath> read = inputs.get(file);
		if (read == null) {
			String text = unsaved.get(file);
			if (text == null && Naming.namesShader(file.getFileName()) &&
					files.read(file, Document.MAX_BYTES) instanceof
							ProjectFiles.Content content) {
				text = SourceText.decode(content.bytes());
			}
			read = text != null
					? InsertTexture.inputs(text, file, true)
					: Set.of();
			inputs.put(file, read);
		}
		return read;
	}
}
