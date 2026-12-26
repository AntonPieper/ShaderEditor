package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// The ending of the open file says how it is coloured and whether it wraps,
// also when a rename gives it another.
@RunWith(RobolectricTestRunner.class)
public class RenameChangesSyntaxTest {
	@Rule
	public final Screens screens = new Screens();

	private Object library;

	private Syntax syntax() {
		Object fragment = ReflectionHelpers.getField(library,
				"editorFragment");
		Object editor = ReflectionHelpers.getField(fragment, "editor");
		LineStyles styles = ReflectionHelpers.getField(editor, "styles");
		return styles.syntax();
	}

	private boolean isOpen(String path) {
		return ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile file &&
				file.getPath().toString().equals(path);
	}

	@Test
	public void theOpenFileTakesTheSyntaxOfItsNewEnding() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(ProjectPath.of("Notes.md"), "# Notes\n".getBytes(
					StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the file", () -> written[0]);
		NavigationDrawer drawer = ReflectionHelpers.getField(library,
				"drawer");
		NavigationDrawer.Host host = ReflectionHelpers.getField(drawer,
				"host");
		host.onOpenFile(key, ProjectPath.of("Notes.md"), false, null, null);
		until("Notes.md", () -> isOpen("Notes.md"));
		assertSame(MarkdownSyntax.INSTANCE, syntax());
		var project = ((ProjectFile) ReflectionHelpers.getField(library,
				"open")).getProject();
		Document document = project.document(ProjectPath.of("Notes.md"));
		document.replace(0, 1, Text.of("//"));
		document.select(4, 4);

		project.rename(ProjectPath.of("Notes.md"), ProjectPath.of(
				"Notes.frag"), moved -> {
		});
		until("Notes.frag", () -> isOpen("Notes.frag"));
		assertSame(GlslSyntax.INSTANCE, syntax());
		assertSame(document, project.document(ProjectPath.of("Notes.frag")));
		assertEquals(4, document.selection().head());
		document.undo();
		assertEquals("# Notes\n", document.text().toString());

		project.rename(ProjectPath.of("Notes.frag"), ProjectPath.of(
				"Notes.md"), moved -> {
		});
		until("Notes.md again", () -> isOpen("Notes.md"));
		assertSame(MarkdownSyntax.INSTANCE, syntax());
	}

	// What the person says the file is colours it at once, both ways.
	@Test
	public void theOpenFileTakesTheSyntaxOfTheChosenLanguage() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(ProjectPath.of("notes.txt"), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the file", () -> written[0]);
		NavigationDrawer drawer = ReflectionHelpers.getField(library,
				"drawer");
		NavigationDrawer.Host host = ReflectionHelpers.getField(drawer,
				"host");
		host.onOpenFile(key, ProjectPath.of("notes.txt"), false, null, null);
		until("notes.txt", () -> isOpen("notes.txt"));
		var project = ((ProjectFile) ReflectionHelpers.getField(library,
				"open")).getProject();
		// What the opening still says is heard before the choice.
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertSame(PlainSyntax.INSTANCE, syntax());

		project.chooseLanguage(ProjectPath.of("notes.txt"),
				ShaderLanguage.GLSL);
		ShadowLooper.idleMainLooper();
		assertSame(GlslSyntax.INSTANCE, syntax());

		project.chooseLanguage(ProjectPath.of("notes.txt"),
				ShaderLanguage.TEXT);
		ShadowLooper.idleMainLooper();
		assertSame(PlainSyntax.INSTANCE, syntax());
	}
}
