package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.syntax.ShaderStage.FRAGMENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostCompletion.Choice;
import de.markusfisch.android.shadereditor.project.HostCompletion.Entry;

// What the editor knows of #include <...>, SPEC 8, beside "...".
public class LibEditorTest {
	private static final ProjectPath MAIN = path("Rain/main.frag");
	private static final ProjectPath BLUR = path("Rain/passes/blur.frag");
	private static final Map<String, List<Entry>> FOLDERS = Map.of(
			"", List.of(new Entry("Rain", true), new Entry("main.frag", false),
					new Entry("lib", true)),
			"lib", List.of(new Entry("top", true)),
			"Rain", List.of(new Entry("main.frag", false),
					new Entry("lib", true), new Entry("passes", true)),
			"Rain/passes", List.of(new Entry("blur.frag", false),
					new Entry("near.glsl", false)),
			"Rain/lib", List.of(new Entry("noise", true),
					new Entry("color", true), new Entry("one.glsl", false)),
			"Rain/lib/noise", List.of(new Entry("LICENSE", false),
					new Entry("simplex.glsl", false),
					new Entry("tile.png", false)));

	@Test
	public void completesTheLibrariesThenTheirFiles() {
		for (ProjectPath file : new ProjectPath[]{MAIN, BLUR,
				path("Rain/lib/noise/simplex.glsl")}) {
			assertEquals(List.of("color/", "noise/", "one.glsl"),
					sorted(words("#include <|", file)));
		}
		assertEquals(List.of("simplex.glsl", "LICENSE"),
				words("#include <noise/|", BLUR));
		assertEquals("#include <noise/simplex.glsl>|",
				choose("#include <noise/s|", "simplex.glsl", BLUR));
		assertEquals("#include <noise/|",
				choose("#include <no|", "noise/", MAIN));
		// Quoted paths look beside the file, as before.
		assertEquals(List.of("near.glsl", "blur.frag", "../"),
				words("#include \"|", BLUR));
	}

	@Test
	public void theNearestMarkerAndNoMarker() {
		Map<String, List<Entry>> nearer = new java.util.HashMap<>(FOLDERS);
		nearer.put("Rain/passes", List.of(new Entry("main.frag", false),
				new Entry("blur.frag", false)));
		assertEquals(List.of(), words("#include <|", BLUR, listing(nearer,
				null)));
		// The app's own top is no project.
		assertEquals(List.of(), words("#include <|", path("loose.frag"),
				listing(FOLDERS, ProjectManifest.NONE)));
		// Nothing is offered while a nearer folder is not listed.
		Map<String, List<Entry>> unlisted = new java.util.HashMap<>(FOLDERS);
		unlisted.remove("Rain/passes");
		assertEquals(List.of(), words("#include <|", BLUR, listing(unlisted,
				null)));
	}

	@Test
	public void namesTheFileAndSaysWhatIsMissing() {
		String line = "#include <noise/simplex.glsl> // \"x\"";
		HostCompletion.Named named = HostCompletion.named(line, 15, BLUR,
				listing(FOLDERS, null));
		assertEquals(path("Rain/lib/noise/simplex.glsl"), named.path());
		assertEquals(named, HostCompletion.namedOn(line, BLUR,
				listing(FOLDERS, null)));
		String missing = "#include <noise/simpex.glsl>";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Rain/main.frag", "")
				.put("Rain/passes/blur.frag", missing + "\n");
		String message = SourceAssembly.assemble(files, BLUR,
				ProjectLimits.DEFAULT).diagnostics().get(0).message();
		HostCompletion.Missing row = HostCompletion.missing(missing, BLUR,
				message, listing(FOLDERS, null));
		assertEquals(path("Rain/lib/noise/simpex.glsl"), row.path());
		assertEquals("simplex.glsl", row.near());
		assertEquals("#include <noise/simplex.glsl>",
				apply(missing, row.use()));
	}

	@Test
	public void followsRenamesAndMoves() {
		// Inside lib/.
		assertEquals("#include <noise/s.glsl> // c", retarget(
				"#include <noise/simplex.glsl> // c", BLUR,
				"Rain/lib/noise/simplex.glsl", "Rain/lib/noise/s.glsl",
				"Rain/lib/noise/simplex.glsl"));
		assertEquals("#include <snoise/simplex.glsl>", retarget(
				"#include <noise/simplex.glsl>", MAIN, "Rain/lib/noise",
				"Rain/lib/snoise", "Rain/lib/noise/simplex.glsl"));
		// Out of lib/: a quoted path from where the file is.
		assertEquals("#include \"../simplex.glsl\"", retarget(
				"#include <noise/simplex.glsl>", BLUR,
				"Rain/lib/noise/simplex.glsl", "Rain/simplex.glsl",
				"Rain/lib/noise/simplex.glsl"));
		// The project folder moves along, or the file does: unchanged.
		assertNull(retarget("#include <noise/simplex.glsl>", MAIN, "Rain",
				"Snow", "Rain/lib/noise/simplex.glsl"));
		assertNull(retarget("#include <noise/simplex.glsl>", BLUR, "Rain/passes",
				"Other/passes", "Rain/lib/noise/simplex.glsl"));
		assertNull(retarget("#include <noise/simplex.glsl>", MAIN, "Rain/x.frag",
				"Rain/y.frag", "Rain/lib/noise/simplex.glsl"));
		// Quoted, as before.
		assertEquals("#include \"n.glsl\"", retarget(
				"#include \"near.glsl\"", BLUR, "Rain/passes/near.glsl",
				"Rain/passes/n.glsl", "Rain/passes/near.glsl"));
	}

	@Test
	public void usesAreThoseOfTheCompiledText() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Rain/main.frag", "")
				.put("Rain/lib/noise/x.glsl", "");
		assertEquals(List.of(path("Rain/lib/noise/x.glsl"),
				path("Rain/passes/near.glsl")), EditorLanguage.named(
				ShaderLanguage.GLSL, BLUR, Text.of("#include <noise/x.glsl>\n" +
						"#include \"near.glsl\"\n"), files));
	}

	private static String retarget(String line, ProjectPath file, String from,
			String to, String named) {
		Choice choice = HostCompletion.retarget(line, file, path(from),
				path(to), path(named));
		return choice == null ? null : apply(line, choice);
	}

	private static String apply(String line, Choice choice) {
		return line.substring(0, choice.start()) + choice.text() +
				line.substring(choice.end());
	}

	private static List<String> sorted(List<String> words) {
		List<String> sorted = new ArrayList<>(words);
		sorted.sort(null);
		return sorted;
	}

	private static List<String> words(String marked, ProjectPath file) {
		return words(marked, file, listing(FOLDERS, null));
	}

	private static List<String> words(String marked, ProjectPath file,
			HostCompletion.Listing listing) {
		return HostCompletion.offer(marked.replace("|", ""),
				marked.indexOf('|'), file, listing,
				EnumSet.of(HostDirective.Format.RGBA8), FRAGMENT, false).words();
	}

	private static String choose(String marked, String word,
			ProjectPath file) {
		String line = marked.replace("|", "");
		Choice choice = HostCompletion.offer(line, marked.indexOf('|'), file,
				listing(FOLDERS, null),
				EnumSet.of(HostDirective.Format.RGBA8), FRAGMENT, false).choice(word);
		String chosen = apply(line, choice);
		return chosen.substring(0, choice.caret()) + "|" +
				chosen.substring(choice.caret());
	}

	private static HostCompletion.Listing listing(
			Map<String, List<Entry>> folders, String noProject) {
		return new HostCompletion.Listing() {
			@Override
			public List<Entry> list(ProjectPath folder) {
				return folders.get(folder == null ? "" : folder.toString());
			}

			@Override
			public String noProject() {
				return noProject;
			}
		};
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
