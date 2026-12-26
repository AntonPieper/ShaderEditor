package de.markusfisch.android.shadereditor.project;

public record ProjectParseResult<T>(T value, ProjectDiagnostic diagnostic) {
	static <T> ProjectParseResult<T> success(T value) {
		return new ProjectParseResult<>(value, null);
	}

	static <T> ProjectParseResult<T> error(
			String message,
			ProjectPath file,
			int line) {
		return new ProjectParseResult<>(null, new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, message, file, line));
	}

	static <T> ProjectParseResult<T> error(
			Said said,
			ProjectPath file,
			int line) {
		return new ProjectParseResult<>(null, new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, said, file, line));
	}

	public boolean isSuccess() {
		return diagnostic == null;
	}
}
