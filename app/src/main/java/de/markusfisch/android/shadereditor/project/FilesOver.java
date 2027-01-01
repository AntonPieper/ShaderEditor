package de.markusfisch.android.shadereditor.project;

import java.util.Set;

/** Files with some of them, paths, read from own; null there is none. */
final class FilesOver implements ProjectFiles {
	interface Own {
		Read read(ProjectPath path);
	}

	private final Set<ProjectPath> paths;
	private final Own own;
	private final ProjectFiles below;
	private final Set<ProjectPath> gone;

	/** gone are those of paths where no file is. */
	FilesOver(Set<ProjectPath> paths, Set<ProjectPath> gone, Own own,
			ProjectFiles below) {
		this.paths = paths;
		this.gone = gone;
		this.own = own;
		this.below = below;
	}

	@Override
	public ProjectFiles walk() {
		return new FilesOver(paths, gone, own, below.walk());
	}

	@Override
	public Read read(ProjectPath path) {
		return gone.contains(path) ? null : paths.contains(path)
				? own.read(path) : below.read(path);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		return paths.contains(path)
				? ProjectFiles.super.read(path, limit)
				: below.read(path, limit);
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		return paths.contains(path)
				? ProjectFiles.super.head(path, count)
				: below.head(path, count);
	}

	@Override
	public String digest(ProjectPath path) {
		return paths.contains(path)
				? ProjectFiles.super.digest(path)
				: below.digest(path);
	}

	@Override
	public String noProject() {
		return below.noProject();
	}

	@Override
	public boolean exists(ProjectPath path) {
		return paths.contains(path) ? !gone.contains(path)
				: below.exists(path);
	}
}
