package de.markusfisch.android.shadereditor.fragment;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.LookSheet;

/**
 * The files around the file of a folder the editor shows: what the lines
 * naming files complete with. Project mode only; the listings come from
 * memory, and a folder not listed yet is listed off the main thread.
 * Main thread only.
 */
public interface FileLinks extends HostCompletion.Listing {
	@NonNull
	ProjectPath file();

	// Where the paths in the file shown start.
	@NonNull
	default ProjectPath place() {
		return HalfUpdate.place(file());
	}

	// Whether a link in a description of self is offered name beside it.
	static boolean isTarget(@NonNull String name, @NonNull String self) {
		return !name.equals(self) && !name.startsWith(".") &&
				!name.equals(ProjectManifest.FILE.getFileName()) &&
				!name.matches("(?i)readme.*\\.md");
	}

	// What a link in the file shown is offered, as far as it is listed.
	@NonNull
	default List<String> targets() {
		List<String> targets = new ArrayList<>();
		String folder = place().getFolder();
		// Shaders at the top of a root are not each other's files.
		List<HostCompletion.Entry> entries = folder.isEmpty() ? null
				: list(ProjectPath.of(folder));
		if (entries != null) {
			for (HostCompletion.Entry entry : entries) {
				if (!entry.folder() && isTarget(entry.name(),
						file().getFileName())) {
					targets.add(entry.name());
				}
			}
			Collections.sort(targets);
		}
		return targets;
	}

	// The formats the picture's context draws into.
	Set<HostDirective.Format> drawnFormats();

	// Whether an include of a library is being typed: then one can be
	// added from the strip.
	void offerLibrary(boolean typing);

	// The caret rests in a path that names a file, or in none when null:
	// the strip shows that file in place of completions; line is where.
	void point(@Nullable HostCompletion.Named named, int line);

	// Whether the file shown is a shader of a folder that can be changed,
	// to which an input can be attached; Add to shader for sampler of it,
	// on the page of what it reads now, or on the page Shaders when shaders.
	boolean canAttachInput();

	void attachInput(@NonNull String sampler, boolean shaders);

	// The file as its line, from 0, asks for it (NewText); then build what
	// runs again. A file included is shown, with the way back to that line.
	void create(@NonNull HostCompletion.Missing missing, int line);

	/**
	 * Return the name of the library the manifest names for path that does
	 * not have that file, or null.
	 */
	@Nullable
	default String lackingLibrary(@NonNull ProjectPath path) {
		return null;
	}

	// The folder in lib/ that path, which is not there, would be in, where
	// the manifest says a source to have it from.
	@Nullable
	default String missingLibrary(@NonNull ProjectPath path) {
		return null;
	}

	// Add the library path would be in, as above.
	default void bringLibrary(@NonNull ProjectPath path) {
	}

	// While the project is open; null when it was not.
	@Nullable
	ProjectPath renamed(@NonNull ProjectPath path);

	// The caret entered a path: list the folders asked for from now on
	// again, off the main thread, as files may have been made since.
	void refresh();

	// At line, from 1, or where its caret is when 0: the one way a file is
	// opened from a line; where the caret was goes on the way back.
	default void open(@NonNull ProjectPath path, int line) {
		open(path, line, -1, null);
	}

	// column from 0, -1 as above; the key back has the name of the list from,
	// when that is not null, and shows it again after leading back.
	void open(@NonNull ProjectPath path, int line, int column,
			@Nullable LookSheet.Origin from);

	// Another file asked for from a name or a path in the code: shown over
	// the one in the editor, with line, from 1, marked and the caret Edit
	// goes to at column, or from its top for 0. note is said with it, unless
	// null. In the file shown the caret goes there, as open does.
	default void look(@NonNull ProjectPath path, int line, int column,
			@Nullable String note) {
		look(path, line, column, note, null);
	}

	// As above, asked from the list of from, which its arrow leads back to,
	// and the key back after Edit.
	void look(@NonNull ProjectPath path, int line, int column,
			@Nullable String note, @Nullable LookSheet.Origin from);

	// link: an action on the files.
	default void undo(@NonNull Document.Link link) {
	}

	// As its key does; returns whether there was one.
	default boolean back() {
		return false;
	}

	// As its key says it, or null.
	@Nullable
	default String wayBack() {
		return null;
	}

	// As the editor has them, read off the main thread while wanted.
	void folderTexts(@NonNull OpenProject.Wanted wanted,
			@NonNull FileTexts.Callback<OpenProject.FolderTexts> done);

	// line and column from 0, see OpenProject.definition: null when what
	// runs cannot be put together, nothing when a text changes first.
	void definition(int line, int column,
			@NonNull FileTexts.Callback<BuiltTrees.Definition> done);

	// See OpenProject.uses; null when that cannot be told.
	void uses(@NonNull OpenProject.Wanted wanted,
			@NonNull OpenProject.FolderTexts folder,
			@NonNull Map<ProjectPath, Text> texts,
			@NonNull List<BuiltTrees.Place> places, int anchor,
			@NonNull FileTexts.Callback<BuiltTrees.Uses> done);

	// To rename a name in them: done gets null once all are, or why one cannot
	// be opened or is not changed from here.
	void load(@NonNull List<ProjectPath> paths,
			@NonNull FileTexts.Callback<String> done);

	// The name from became to in the text of files: what is kept by a
	// constant's name follows.
	default void nameChanged(@NonNull Collection<ProjectPath> files,
			@NonNull String from, @NonNull String to) {
	}

	@Nullable
	Document document(@NonNull ProjectPath path);

	// From the texts as they are now.
	boolean builtWithoutErrors();

	// Once built from the texts as they are now; nothing when they change
	// before.
	void afterBuild(@NonNull FileTexts.Callback<Boolean> done);

	// When a folder asked for is listed.
	void setListener(@Nullable Runnable changed);
}
