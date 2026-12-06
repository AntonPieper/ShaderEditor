package de.markusfisch.android.shadereditor.project;

/** A line of a project file, from 1, or {@link #GENERATED}. */
public record SourceLocation(
		ProjectPath file,
		int line,
		SourceLocation includedFrom) {
	/** Lines the engine adds that no user file contains. */
	public static final SourceLocation GENERATED =
			new SourceLocation(null, 0, null);

	public boolean isGenerated() {
		return file == null;
	}

	@Override
	public String toString() {
		return isGenerated() ? "<generated>" : file + ":" + line;
	}
}
