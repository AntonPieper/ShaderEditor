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
							de.markusfisch.android.shadereditor.R.string
									.first_steps_rings) + "\""));
		}
	}

	@Test
	public void theWordsAreTheButtonsOwn() throws IOException {
		assertTrue(FirstSteps.text(in(Locale.ENGLISH)).startsWith(
				"/// # First steps\n" +
						"/// A shader paints\n/// every pixel.\n" +
						"/// 1. Tap a number:\n///    **Tune**\n" +
						"/// 2. Camera:\n///    tap the name,\n" +
						"///    then \u22ee,\n///    **Add to**\n///    **shader**\n" +
						"/// 3. Tap the name:\n///    **Wallpaper**\n\n"));
		// Three deeds end in a colon, also one that needs two lines.
		for (Locale language : LANGUAGES) {
			int deeds = 0;
			for (String line : FirstSteps.text(in(language)).split("\n")) {
				if (line.startsWith("//") && (line.endsWith(":") ||
						line.endsWith("\uff1a"))) {
					++deeds;
				}
			}
			assertEquals(language.toString(), 3, deeds);
		}
		// A button too long for the line goes on in the next, bold on
		// each.
		assertTrue(FirstSteps.text(in(Locale.GERMAN)).contains(
				"///    **Zum Shader**\n///    **hinzufügen**\n"));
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
