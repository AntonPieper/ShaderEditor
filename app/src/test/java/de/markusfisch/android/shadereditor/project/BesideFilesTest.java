package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;

/** When the row of an undeclared name offers to include a file beside it. */
public class BesideFilesTest {
	private static final String COMMON = "#define TRAIL 0.97\n" +
			"const float SIZE = 2.0;\n" +
			"struct Ray { vec2 at; };\n" +
			"float loose;\n" +
			"vec2 spin(vec2 p, float a) { return p * a; }\n";
	private static final String HEAD = "precision highp float;\n" +
			"uniform vec2 resolution;\n";

	private final Map<String, String> folder = new TreeMap<>();
	private final List<String> read = new ArrayList<>();
	private final BesideFiles beside = new BesideFiles();

	@Test
	public void aConvertedTabIncludesCommonWhereTheImportDoes() {
		folder.put("common.glsl", COMMON);
		String tab = ShaderToyProject.tab("// Mine.\n" +
				"void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(spin(p / iResolution.xy, iTime), TRAIL, 1.0);\n}\n",
				true).text();
		folder.put("a.frag", tab);
		assertEquals(tab.replace("// Mine.", "#include \"common.glsl\"\n\n// Mine.")
				, tapped("a.frag", "a.frag"));
		assertEquals(Set.of(), offers("a.frag", "a.frag"));
	}

	@Test
	public void everyKindOfNameButAVariableIsOffered() {
		folder.put("common.glsl", COMMON);
		for (String use : List.of("spin(vec2(1.0), 1.0).x", "TRAIL", "SIZE",
				"Ray(vec2(1.0)).at.x")) {
			folder.put("a.frag", main(use));
			assertEquals(use, Set.of("common.glsl"), offers("a.frag", "a.frag"));
		}
		for (String use : List.of("loose", "nowhere", "resolution.x", "sin(1.0)")) {
			folder.put("a.frag", main(use));
			assertEquals(use, Set.of(), offers("a.frag", "a.frag"));
		}
	}

	@Test
	public void theLineGoesAboveAUniformThatUsesIt() {
		folder.put("common.glsl", "#define COUNT 4\n");
		folder.put("a.frag", "precision highp float;\nuniform float v[COUNT];\n" +
				"void main() { gl_FragColor = vec4(v[0]); }\n");
		assertEquals("precision highp float;\n#include \"common.glsl\"\n" +
				"uniform float v[COUNT];\n" +
				"void main() { gl_FragColor = vec4(v[0]); }\n",
				tapped("a.frag", "a.frag"));
	}

	@Test
	public void anIncludedFileGetsItToo() {
		folder.put("common.glsl", COMMON);
		folder.put("lib.glsl", "float lib() { return TRAIL; }\n");
		folder.put("a.frag", HEAD + "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(lib()); }\n");
		assertEquals("#include \"common.glsl\"\nfloat lib() { return TRAIL; }\n",
				tapped("a.frag", "lib.glsl"));
	}

	@Test
	public void noCircleAndNothingTwice() {
		folder.put("lib.glsl", "float lib() { return far(); }\n");
		folder.put("far.glsl", "#include \"lib.glsl\"\nfloat far() { return 1.0; }\n");
		folder.put("a.frag", HEAD + "#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(lib()); }\n");
		assertEquals(Set.of(), offers("a.frag", "lib.glsl"));
		folder.put("far.glsl", "float far() { return 1.0; }\n");
		assertEquals(Set.of("far.glsl"), offersAnew("a.frag", "lib.glsl"));
		folder.put("a.frag", HEAD + "#include \"lib.glsl\"\n#include \"far.glsl\"\n" +
				"void main() { gl_FragColor = vec4(lib()); }\n");
		assertEquals(Set.of(), offersAnew("a.frag", "lib.glsl"));
	}

	@Test
	public void ofSeveralAGlslFileElseNone() {
		folder.put("a.frag", main("TRAIL"));
		folder.put("other.frag", "#define TRAIL 1.0\n");
		assertEquals(Set.of("other.frag"), offers("a.frag", "a.frag"));
		folder.put("common.glsl", COMMON);
		assertEquals(Set.of("common.glsl"), offersAnew("a.frag", "a.frag"));
		folder.put("more.glsl", "#define TRAIL 1.0\n");
		assertEquals(Set.of(), offersAnew("a.frag", "a.frag"));
	}

	@Test
	public void aFileThatRunsOrHasAVersionIsNone() {
		folder.put("a.frag", main("TRAIL"));
		folder.put("b.frag", COMMON + "void main() {}\n");
		folder.put("c.glsl", "#version 300 es\n" + COMMON);
		folder.put("d.glsl", COMMON + "void mainImage(out vec4 c, in vec2 p) {}\n");
		assertEquals(Set.of(), offers("a.frag", "a.frag"));
	}

	@Test
	public void readsOnceAndOnlyWhenANameIsUndeclared() {
		folder.put("common.glsl", COMMON);
		folder.put("sub/far.glsl", COMMON);
		folder.put("a.frag", main("1.0"));
		offers("a.frag", "a.frag");
		assertFalse(read.contains("common.glsl"));
		folder.put("a.frag", main("TRAIL"));
		offers("a.frag", "a.frag");
		folder.put("a.frag", main("TRAIL + 1.0"));
		offers("a.frag", "a.frag");
		assertEquals(List.of("common.glsl"), read);
	}

	private static String main(String use) {
		return HEAD + "void main() {\n\tgl_FragColor = vec4(" + use + ");\n}\n";
	}

	private Set<String> offersAnew(String runs, String file) {
		return paths(find(new BesideFiles(), runs, file));
	}

	private Object offers(String runs, String file) {
		Map<Integer, AddUniform.Include> found = find(beside, runs, file);
		return paths(found);
	}

	private static Set<String> paths(Map<Integer, AddUniform.Include> found) {
		Set<String> paths = new HashSet<>();
		for (AddUniform.Include include : found.values()) {
			paths.add(include.path());
		}
		return paths;
	}

	// The text after the tap, which one Undo takes back.
	private String tapped(String runs, String file) {
		String before = folder.get(file);
		Document document = new Document(Text.of(before));
		find(beside, runs, file).values().iterator().next().apply(document);
		String after = document.text().toString();
		document.undo();
		assertEquals(before, document.text().toString());
		assertFalse(document.canUndo());
		folder.put(file, after);
		assertEquals(Map.of(), find(new BesideFiles(), runs, file));
		return after;
	}

	private Map<Integer, AddUniform.Include> find(BesideFiles beside,
			String runs, String file) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		for (Map.Entry<String, String> entry : folder.entrySet()) {
			files.put(entry.getKey(), entry.getValue());
		}
		Text text = Text.of(folder.get(file));
		Set<Integer> lines = new HashSet<>();
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(i);
		}
		BuiltTrees trees = BuiltTrees.of(Preparation.programs(files,
				path(runs), ProjectLimits.DEFAULT, BuiltinNames.ALL), null);
		files.readPaths.clear();
		Map<ProjectPath, Text> texts = new HashMap<>();
		texts.put(path(file), text);
		Map<Integer, AddUniform.Include> found = null;
		while (found == null) {
			found = beside.includes(listing(files), texts, trees, path(file), lines);
		}
		for (ProjectPath path : files.readPaths) {
			read.add(path.toString());
		}
		return found;
	}

	private ProjectStore listing(MemoryProjectFiles files) {
		return new ProjectStore() {
			@Override
			public Read read(ProjectPath path) {
				return files.read(path);
			}

			@Override
			public Listing list(ProjectPath of) {
				List<Entry> entries = new ArrayList<>();
				for (String name : folder.keySet()) {
					if (of == null && !name.contains("/")) {
						entries.add(new Entry(name, false, 0, 0));
					}
				}
				return new Entries(entries);
			}
		};
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
