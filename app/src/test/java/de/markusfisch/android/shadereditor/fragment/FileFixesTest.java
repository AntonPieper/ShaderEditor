package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;

/** What the error row offers for a file that is not there. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FileFixesTest {
	@Test
	public void cutsTheNameButNotUseOrTheExtension() {
		CodeView.Fix fix = FileFixes.use("Use lib/sdf_shapes.glsl",
				"lib/sdf_shapes.glsl");
		assertEquals("Use lib/sdf_shapes.glsl", fix.spoken());
		assertEquals(4, fix.cutStart());
		assertEquals("Use lib/sdf_shapes".length(), fix.cutEnd());
	}

	@Test
	public void aNameWithoutAnExtensionIsCutWhole() {
		CodeView.Fix fix = FileFixes.use("Use noise", "noise");
		assertEquals(4, fix.cutStart());
		assertEquals("Use noise".length(), fix.cutEnd());
		// A dot that starts a name is no extension.
		CodeView.Fix hidden = FileFixes.use("Use .hidden", ".hidden");
		assertEquals("Use .hidden".length(), hidden.cutEnd());
	}

	@Test
	public void aLibraryThatIsNotThereIsAddedAndNotCreated() {
		String[] library = {"clouds"};
		List<String> asked = new ArrayList<>();
		FileLinks links = (FileLinks) Proxy.newProxyInstance(
				FileLinks.class.getClassLoader(), new Class<?>[]{FileLinks.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "file", "place" -> ProjectPath.of("Sun/main.frag");
					case "list" -> "Sun".equals(String.valueOf(args[0]))
							? List.of(new HostCompletion.Entry("main.frag",
									false)) : List.of();
					case "missingLibrary" -> library[0];
					case "bringLibrary", "create" -> {
						asked.add(method.getName() + " " + args[0]);
						yield null;
					}
					default -> null;
				});
		Document document = new Document(Text.of(
				"#include <clouds/clouds.glsl>\n"));
		FileFixes fixes = new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return links;
					}

					@Override
					public Document document() {
						return document;
					}
				}, new CodeView.RowFix() {
					@Override
					public List<CodeView.Fix> fixes(int line,
							List<String> messages) {
						return List.of();
					}

					@Override
					public void apply(int line, List<String> messages,
							int index) {
						asked.add("other " + index);
					}

					@Override
					public List<String> shown(int line,
							List<String> messages) {
						return messages;
					}
				});
		List<String> messages = List.of(
				"File not found: Sun/lib/clouds/clouds.glsl");
		assertEquals("Add clouds", fixes.fixes(0, messages).get(0).spoken());
		assertEquals(1, fixes.fixes(0, messages).size());
		fixes.apply(0, messages, 0);
		// One no source is known of is a file to create, as before.
		library[0] = null;
		assertEquals("Create", fixes.fixes(0, messages).get(0).spoken());
		fixes.apply(0, messages, 0);
		assertEquals(List.of("bringLibrary Sun/lib/clouds/clouds.glsl",
				"create Sun/lib/clouds/clouds.glsl"), asked);
	}
}
