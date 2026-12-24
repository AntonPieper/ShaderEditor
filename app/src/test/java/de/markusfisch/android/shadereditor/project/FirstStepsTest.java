package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class FirstStepsTest {
	private static final Locale[] LANGUAGES = {Locale.ENGLISH,
			Locale.GERMAN, new Locale("ru"), new Locale("uk"),
			Locale.SIMPLIFIED_CHINESE, Locale.TRADITIONAL_CHINESE};

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	// The words differ, the code does not, and each builds with two
	// sliders that are named in its language.
	@Test
	public void everyLanguageBuildsTheSameCode() throws IOException {
		List<String> english = null;
		for (Locale language : LANGUAGES) {
			Context context = in(language);
			String text = FirstSteps.text(context);
			List<String> code = new ArrayList<>();
			for (String line : text.split("\n")) {
				if (!line.startsWith("//") && !line.startsWith("#pragma")) {
					assertTrue(language + ": " + line,
							line.matches("\\p{ASCII}*"));
					code.add(line);
				}
			}
			if (english == null) {
				english = code;
			}
			assertEquals(language.toString(), english, code);

			File directory = folder.newFolder();
			Files.write(new File(directory, "a.frag").toPath(),
					text.getBytes(StandardCharsets.UTF_8));
			Preparation preparation = Preparation.prepare(
					DirectoryProjectFiles.own(directory),
					ProjectPath.parse("a.frag").value(),
					ProjectLimits.DEFAULT, BuiltinNames.ALL);
			assertEquals(language.toString(), List.of(),
					preparation.diagnostics());
			assertNotNull(preparation.plan());
			assertTrue(text, text.contains("#pragma se control \"" +
					context.getString(
							R.string.first_steps_rings) + "\""));
		}
	}

	@Test
	public void theWordsAreTheButtonsOwn() throws IOException {
		assertEquals("/// # First steps\n" +
				"/// This code paints the picture\n" +
				"/// behind it, dot by dot.\n" +
				"/// 1. Tap **Code** below, then\n" +
				"///    stroke the rings: they bend.\n" +
				"/// 2. Tap the **5** after RINGS,\n" +
				"///    then **Tune** and drag\n" +
				"///    sideways: more or fewer rings.\n" +
				"/// 3. Tap **First steps.frag** below,\n" +
				"///    then **Wallpaper** and confirm:\n" +
				"///    it is your phone's background.",
				FirstSteps.text(in(Locale.ENGLISH)).split("\n\n")[0]);
	}

	// As source: short lines, few of them, and no bold word broken. Read
	// as Markdown: the heading, the sentence and three items, each with
	// what to tap in bold.
	@Test
	public void itReadsAsSourceAndAsMarkdown() throws IOException {
		for (Locale language : LANGUAGES) {
			Context context = in(language);
			String[] lines = FirstSteps.text(context).split("\n\n")[0]
					.split("\n");
			assertTrue(language.toString(), lines.length <= 12);
			StringBuilder markdown = new StringBuilder();
			for (String line : lines) {
				assertTrue(line, line.startsWith("/// "));
				assertTrue(language + ": " + line, columns(line) <= 38);
				assertEquals(line, 0, (line.split("\\*\\*", -1).length - 1)
						% 2);
				markdown.append(line.substring(4)).append('\n');
			}
			List<MarkdownRender.Block> blocks = MarkdownRender.blocks(
					markdown.toString(),
					ProjectPath.parse("a.md").value());
			assertEquals(language.toString(), 5, blocks.size());
			assertEquals(MarkdownRender.Kind.HEADING, blocks.get(0).kind());
			assertEquals(1, blocks.get(0).level());
			assertEquals(FirstSteps.title(context),
					blocks.get(0).text().text());
			assertEquals(MarkdownRender.Kind.PARAGRAPH,
					blocks.get(1).kind());
			List<List<String>> bold = new ArrayList<>();
			for (int i = 2; i < 5; ++i) {
				MarkdownRender.Block item = blocks.get(i);
				assertEquals(MarkdownRender.Kind.ITEM, item.kind());
				assertEquals(i - 1 + ".", item.marker());
				List<String> words = new ArrayList<>();
				for (MarkdownRender.Mark mark : item.text().marks()) {
					assertEquals(MarkdownRender.Style.STRONG, mark.style());
					words.add(item.text().text().substring(mark.start(),
							mark.end()));
				}
				bold.add(words);
			}
			assertEquals(language.toString(), List.of(
					List.of(context.getString(R.string.code)),
					List.of("5", context.getString(R.string.tune_offer)),
					List.of(FirstSteps.title(context) + ".frag",
							context.getString(R.string.wallpaper))), bold);
		}
	}

	// Chinese characters and their punctuation take two columns.
	private static int columns(String text) {
		int columns = 0;
		for (int i = 0; i < text.length(); ++i) {
			columns += text.charAt(i) >= 0x2e80 ? 2 : 1;
		}
		return columns;
	}

	// Somebody's own file of that name stays as it is.
	@Test
	public void aFileThatIsThereStays() throws IOException {
		Library library = new Library(folder.newFolder(), folder.newFolder());
		Context context = in(Locale.ENGLISH);
		Library.Created first = FirstSteps.write(context, library);
		assertEquals("First steps.frag", first.path().toString());
		File file = new File(library.folder(), "First steps.frag");
		assertEquals(FirstSteps.text(context), read(file));
		Files.write(file.toPath(), "mine".getBytes(StandardCharsets.UTF_8));
		assertEquals(first.path(),
				FirstSteps.write(context, library).path());
		assertEquals("mine", read(file));
		assertTrue(file.delete());
		assertEquals(first.path(),
				FirstSteps.write(context, library).path());
		assertEquals(FirstSteps.text(context), read(file));
		assertEquals(1, library.rootFiles().size());
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}

	private static Context in(Locale language) {
		Context context = RuntimeEnvironment.getApplication();
		Configuration configuration = new Configuration(
				context.getResources().getConfiguration());
		configuration.setLocale(language);
		return context.createConfigurationContext(configuration);
	}
}
