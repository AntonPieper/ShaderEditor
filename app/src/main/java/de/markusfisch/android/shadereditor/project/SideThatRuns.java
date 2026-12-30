package de.markusfisch.android.shadereditor.project;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Files as what runs is made of them: one with conflicts that are open has
 * this side's lines alone, under the numbers they have.
 */
record SideThatRuns(ProjectStore files) implements ProjectFiles {
	/** What read, the file at path of files, is for a build. */
	static Read of(ProjectStore files, ProjectPath path, Read read) {
		String undecided = read instanceof Content
				? files.undecided(path)
				: null;
		if (undecided == null) {
			return read;
		}
		Text text = OpenProject.textOf(read);
		Conflicts conflicts = text != null
				? Conflicts.of(text, undecided)
				: Conflicts.NONE;
		return conflicts.count() > 0
				? ProjectFiles.content(conflicts.ours(text))
				: read;
	}

	@Override
	public ProjectFiles walk() {
		return new SideThatRuns(files.walk());
	}

	@Override
	public Read read(ProjectPath path) {
		return of(files, path, files.read(path));
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		return of(files, path, files.read(path, limit));
	}

	@Override
	public boolean exists(ProjectPath path) {
		return files.exists(path);
	}

	@Override
	public boolean marks(ProjectPath path) {
		return files.marks(path);
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		return files.head(path, count);
	}

	@Override
	public String noProject() {
		return files.noProject();
	}
}
