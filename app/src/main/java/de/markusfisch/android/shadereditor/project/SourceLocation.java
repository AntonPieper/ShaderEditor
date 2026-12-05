package de.markusfisch.android.shadereditor.project;

/**
 * The origin of one prepared line: a 1-based line of a project file,
 * reached through {@code includedFrom}, or {@link #GENERATED}.
 */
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
