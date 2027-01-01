package de.markusfisch.android.shadereditor.fragment;

import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import static org.junit.Assert.assertTrue;
import org.junit.rules.TemporaryFolder;
import org.junit.Rule;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.File;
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
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.CodeView;

/** What the error row offers for a file that is not there. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FileFixesTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private ProjectFiles files(String main) {
		try {
			File root = folder.newFolder();
			Files.write(new File(root, "main.frag").toPath(),
					main.getBytes(StandardCharsets.UTF_8));
			return new DirectoryProjectFiles(root);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static boolean ownPicture(Document document) {
		return ownPicture(document, Set.of(HostDirective.Format.RGBA8,
				HostDirective.Format.RGBA16F));
	}

	// Its own last picture, tapped on the row of iChannel0.
	private static boolean ownPicture(Document document,
			Set<HostDirective.Format> drawn) {
		FileLinks links = (FileLinks) Proxy.newProxyInstance(
				FileLinks.class.getClassLoader(), new Class<?>[]{FileLinks.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "canAttachInput" -> true;
					case "drawnFormats" -> drawn;
					default -> null;
				});
		return new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return links;
					}

					@Override
					public Document document() {
						return document;
					}
				}, null).applyToWarning("iChannel0 is not connected", 0);
	}

	@Test
	public void aLineThatMissesTheWeatherOffersWhatHelps() {
		assertEquals("Set place", ofWeather(Said.of(
				Said.Kind.WEATHER_NO_PLACE)));
		assertEquals("Set place", ofWeather(Said.of(
				Said.Kind.WEATHER_NO_PHONE)));
		assertEquals("Try again", ofWeather(Said.of(
				Said.Kind.WEATHER_NO_ANSWER)));
		assertEquals("Try again", ofWeather(Said.of(
				Said.Kind.WEATHER_OLD, "yesterday")));
	}

	private static String ofWeather(Said said) {
		return new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return null;
					}

					@Override
					public Said said(String message) {
						return said;
					}

					@Override
					public Document document() {
						return null;
					}
				}, null).fixes(0, List.of(said.english())).get(0).spoken();
	}

	// In the file that is built, also from a row of one it includes.
	@Test
	public void aWholeNumberWithoutHighpGetsItInTheFileThatIsBuilt() {
		ProjectPath main = ProjectPath.of("Trail/main.frag");
		ProjectPath hash = ProjectPath.of("Trail/lib/hash.glsl");
		String text = "#version 300 es\nprecision highp float;\n\n" +
				"#include \"lib/hash.glsl\"\n";
		String cured = text.replace("float;\n",
				"float;\nprecision highp int;\n");
		Said said = Said.of(Said.Kind.NARROW_HIGHP, "h", main.toString());
		for (ProjectPath shown : List.of(main, hash)) {
			Document built = new Document(Text.of(text));
			Document other = new Document(Text.of("uint h;\n"));
			List<Object> opened = new ArrayList<>();
			FileFixes fixes = highp(said, shown, main, built,
					shown == main ? built : other, opened);
			assertEquals("Add precision highp int",
					fixes.ofWarning(said.english()).get(0).spoken());
			assertEquals(shown == main,
					fixes.applyToWarning(said.english(), 0));
			assertEquals(cured, built.text().toString());
			assertEquals("uint h;\n", other.text().toString());
			assertEquals(shown == main ? List.of() : List.of(main), opened);
			// The row stays until the next build.
			assertEquals(List.of(), fixes.ofWarning(said.english()));
			built.undo();
			assertEquals(text, built.text().toString());
		}
		// Too low it cures nothing above it, and without a place none does.
		Document low = new Document(Text.of("#version 300 es\nuint h;\n" +
				"precision highp int;\n"));
		assertEquals(1, highp(said, main, main, low, low, new ArrayList<>())
				.ofWarning(said.english()).size());
		Document none = new Document(Text.of("uniform int h;\n" +
				"#extension GL_OES_x : enable\n"));
		assertEquals(List.of(), highp(said, main, main, none, none,
				new ArrayList<>()).ofWarning(said.english()));
		// Written mediump by hand, the line would not change it.
		Said byHand = Said.of(Said.Kind.NARROW_HIGHP, "h", "");
		Document built = new Document(Text.of(text));
		assertEquals(List.of(), highp(byHand, main, main, built, built,
				new ArrayList<>()).ofWarning(byHand.english()));
	}

	private static FileFixes highp(Said said, ProjectPath shown,
			ProjectPath main, Document built, Document document,
			List<Object> opened) {
		FileLinks links = (FileLinks) Proxy.newProxyInstance(
				FileLinks.class.getClassLoader(), new Class<?>[]{FileLinks.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "file" -> shown;
					case "document" -> args[0].equals(main) ? built : null;
					case "load" -> {
						((FileTexts.Callback<?>) args[1]).done(null);
						yield null;
					}
					case "open" -> {
						opened.add(args[0]);
						yield null;
					}
					default -> null;
				});
		return new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return links;
					}

					@Override
					public Said said(String message) {
						return said;
					}

					@Override
					public Document document() {
						return document;
					}
				}, null);
	}

	@Test
	public void quotesTheWholeNameOfASound() {
		assertEquals("#pragma se sound \"w3sound  sound.frag\" ",
				quoted("#pragma se sound w3sound  sound.frag "));
	}

	@Test
	public void quotesNoCommentIntoTheName() {
		assertEquals("#pragma se sound \"a b.frag\" // the tune",
				quoted("#pragma se sound a b.frag // the tune"));
		assertEquals("#pragma se sound \"a b.frag\" /* the tune */",
				quoted("#pragma se sound a b.frag /* the tune */"));
	}

	@Test
	public void aFileThatNamesItselfIsWrittenAsSelf() {
		assertEquals("#pragma se input self frame=previous // me",
				selfed("#pragma se input \"main.frag\" frame=previous // me"));
	}

	private static String selfed(String line) {
		Document document = new Document(Text.of(line + "\nvoid main() {}"));
		Said said = Said.of(Said.Kind.READS_ITSELF_PREVIOUS, "main.frag");
		FileFixes fixes = new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return null;
					}

					@Override
					public Said said(String message) {
						return said;
					}

					@Override
					public Document document() {
						return document;
					}
				}, new CodeView.RowFix() {
					@Override
					public List<CodeView.Fix> fixes(int at,
							List<String> messages) {
						return List.of();
					}

					@Override
					public void apply(int at, List<String> messages,
							int index) {
					}
				});
		List<String> messages = List.of(said.english());
		assertEquals("Use self",
				fixes.fixes(0, messages).get(0).spoken());
		fixes.apply(0, messages, 0);
		return document.text().line(0);
	}

	// The line after the fix that the row offers for it.
	private static String quoted(String line) {
		Document document = new Document(Text.of(line + "\nvoid main() {}"));
		Said said = Said.of(Said.Kind.SOUND_QUOTE_NAME, "a b.frag");
		FileFixes fixes = new FileFixes(RuntimeEnvironment.getApplication(),
				new FileFixes.Host() {
					@Override
					public FileLinks links() {
						return null;
					}

					@Override
					public Said said(String message) {
						return said;
					}

					@Override
					public Document document() {
						return document;
					}
				}, new CodeView.RowFix() {
					@Override
					public List<CodeView.Fix> fixes(int at,
							List<String> messages) {
						return List.of();
					}

					@Override
					public void apply(int at, List<String> messages,
							int index) {
					}
				});
		List<String> messages = List.of(said.english());
		assertEquals("Use \"a b.frag\"",
				fixes.fixes(0, messages).get(0).spoken());
		fixes.apply(0, messages, 0);
		return document.text().line(0);
	}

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

	// A value in alpha, a negative speed, a count above 1.
	@Test
	public void theOwnLastPictureKeepsWhatABufferKeeps() {
		for (String state : new String[]{
				"c = vec4(0.0, 0.0, 0.0, p.a * 0.99);",
				"c = vec4(p.x - 0.01);",
				"c = vec4(p.x + 1.0);"}) {
			String code = "void mainImage(out vec4 c, in vec2 f) {\n\tvec4 p = " +
					"texelFetch(iChannel0, ivec2(f), 0);\n\t" + state + "\n}\n";
			String tab = ShaderToyProject.tab(code, false, null).text();
			Document document = new Document(Text.of(tab));
			assertTrue(ownPicture(document));

			RenderPlan plan = Preparation.prepare(
					files(document.text().toString()),
					ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
					BuiltinNames.ALL).plan();
			RenderPlan.Pass pass = plan.passes().get(0);
			assertEquals(HostDirective.Format.RGBA16F,
					plan.format(0, 0));
			assertTrue(pass.inputs().toString(),
					pass.inputs().toString().contains("PREVIOUS"));
			assertTrue(document.text().toString().contains(
					"shaderToyColor = color;"));
			document.undo();
			assertEquals(tab, document.text().toString());
		}
	}

	// A file that is no longer as the conversion wrote it gets the input.
	@Test
	public void aChangedFileGetsOnlyItsOwnPictureAsInput() {
		String changed = ShaderToyProject.tab("void mainImage(out vec4 c, " +
				"in vec2 f) { c = texture(iChannel0, f); }\n", false, null)
				.text().replace("vec4(color.rgb, 1.0);", "color.bgra;");
		Document document = new Document(Text.of(changed));
		assertTrue(ownPicture(document));
		assertEquals(changed.replace("uniform sampler2D iChannel0;",
				"#pragma se input self frame=previous filter=linear\n" +
						"uniform sampler2D iChannel0;"),
				document.text().toString());
	}

	@Test
	public void whereHalfFloatsAreNotDrawnTheShaderStaysAsItWas() {
		String tab = ShaderToyProject.tab("void mainImage(out vec4 c, " +
				"in vec2 f) { c = texture(iChannel0, f); }\n", false, null)
				.text();
		Document document = new Document(Text.of(tab));
		assertTrue(ownPicture(document,
				Set.of(HostDirective.Format.RGBA8)));
		assertEquals(tab.replace("uniform sampler2D iChannel0;",
				"#pragma se input self frame=previous filter=linear\n" +
						"uniform sampler2D iChannel0;"),
				document.text().toString());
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
						asked.add(method.getName() + " " + (args[0]
								instanceof HostCompletion.Missing missing
								? missing.path() : args[0]));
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
