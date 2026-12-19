package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.MarkdownView;

/**
 * The page of the Markdown file in the editor: its text as it is there,
 * unsaved changes too, with the pictures of its folder.
 */
record MarkdownPage(@NonNull OpenProject project, @NonNull ProjectPath file,
		@NonNull Host host) implements EditorFragment.Page,
		MarkdownView.Files {
	interface Host {
		// As a tap on its row does.
		void open(@NonNull ProjectPath path);

		void showText();
	}

	// Its document is in memory while the editor shows it.
	@Override
	public void fill(@NonNull MarkdownView view) {
		Text text = project.document(file).text();
		// So many characters are at least as many bytes.
		int end = Math.min(text.length(), MarkdownRender.HEAD + 1);
		view.load(() -> MarkdownRender.read(text.substring(0, end).getBytes(
				StandardCharsets.UTF_8), file), file, this, host::showText);
	}

	@Override
	public void leave() {
		host.showText();
	}

	// A picture larger than limit is not read in part.
	@Override
	public byte[] read(@NonNull String path, int limit) throws IOException {
		if (project.files().read(ProjectPath.parse(path).value(), limit)
				instanceof ProjectFiles.Content content) {
			return content.bytes();
		}
		throw new IOException(path);
	}

	@Override
	public void open(@NonNull String path) {
		host.open(ProjectPath.parse(path).value());
	}
}
