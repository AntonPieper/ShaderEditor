package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.EditorLanguage;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceText;

/**
 * The shaders a shader can read as a texture, and whether one of them
 * reads it already, so that it can only have that one's last frame.
 */
public final class ShaderInputs {
	private final ProjectFiles files;
	private final Map<ProjectPath, String> unsaved;
	// What a file reads of the same frame, and what it includes.
	private record Read(Set<ProjectPath> inputs, List<ProjectPath> includes) {
	}

	// Of each file read so far.
	private final Map<ProjectPath, Read> reads = new HashMap<>();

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
	 * The files of items, in their order, that a shader may read: those
	 * named as shaders that run, the shader itself among them (its last
	 * frame).
	 */
	public static List<ProjectPath> among(List<OpenProject.Item> items) {
		List<ProjectPath> shaders = new ArrayList<>();
		for (OpenProject.Item item : items) {
			if (!item.folder() &&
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
	 * circle (SPEC 6). What is read with frame=previous makes none. A
	 * vertex shader is its pass, which reads what either of its files does
	 * and what they include.
	 * Null where a file does not fit into memory, so it is not known. Reads
	 * files: off the main thread, by one thread at a time.
	 */
	public Boolean reads(ProjectPath file, ProjectPath edited) {
		Set<ProjectPath> seen = new HashSet<>();
		Deque<ProjectPath> next = new ArrayDeque<>();
		next.add(ShaderLanguage.passFile(file));
		ProjectPath self = ShaderLanguage.passFile(edited);
		boolean known = true;
		while (!next.isEmpty()) {
			ProjectPath at = next.remove();
			if (at.equals(self)) {
				return true;
			} else if (seen.add(at)) {
				String vertex = ShaderLanguage.vertexOf(at.toString());
				Deque<ProjectPath> sources = new ArrayDeque<>();
				if (Naming.namesShader(at.getFileName()) ||
						unsaved.containsKey(at)) {
					sources.add(at);
				}
				if (vertex != null) {
					sources.add(ProjectPath.parse(vertex).value());
				}
				Set<ProjectPath> included = new HashSet<>();
				while (!sources.isEmpty()) {
					ProjectPath source = sources.remove();
					if (!included.add(source)) {
						continue;
					}
					Read read = reads(source);
					if (read == null) {
						known = false;
						continue;
					}
					sources.addAll(read.includes());
					for (ProjectPath input : read.inputs()) {
						next.add(ShaderLanguage.passFile(input));
					}
				}
			}
		}
		return known ? false : null;
	}

	// Null where it does not fit into memory now.
	private Read reads(ProjectPath file) {
		Read read = reads.get(file);
		if (read == null) {
			read = Room.orElse(() -> read(file), null);
			if (read != null) {
				reads.put(file, read);
			}
		}
		return read;
	}

	private Read read(ProjectPath file) {
		String text = unsaved.get(file);
		if (text == null) {
			ProjectFiles.Read read = files.read(file, Document.MAX_BYTES);
			if (ProjectFiles.isNoMemory(read)) {
				return null;
			}
			text = read instanceof ProjectFiles.Content content
					? SourceText.decode(content.bytes())
					: null;
		}
		return text != null
				? new Read(InsertTexture.inputs(text, file, true),
						EditorLanguage.includes(file, Text.of(text), files))
				: new Read(Set.of(), List.of());
	}
}
