package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The real ProjectLinks, made without its constructor, which needs Android.
public class BackKeyTest {
	private static final ProjectPath MAIN = path("main.frag");
	private static final ProjectPath LIB = path("lib.glsl");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final WayBack way = new WayBack();
	private OpenProject project;
	private String key;

	@Before
	public void setUp() throws Exception {
		ProjectOnDisk disk = new ProjectOnDisk(temp.getRoot(), "main.frag",
				"#include \"lib.glsl\"\n\n\n\nvoid main() {}\n",
				"lib.glsl", "float a;\n\n\nfloat b;\n");
		project = disk.project;
		for (ProjectPath path : new ProjectPath[]{MAIN, LIB}) {
			project.load(path, -1, problem -> {
			});
			disk.settle();
		}
	}

	// Sheet A3: a line jump in main.frag, then two files in turn. The strip
	// shows the file before only where showBack gets none.
	@Test
	public void anOldLineJumpDoesNotHideTheFileBefore() throws Exception {
		ProjectLinks links = links(MAIN);
		links.open(MAIN, 5, 0, null);
		assertEquals("Line 1", key);
		show(links, LIB);
		assertEquals("none", key);
		show(links, MAIN);
		assertEquals("none", key);
	}

	// Uses in main.frag led to lib.glsl; the screen is turned.
	@Test
	public void afterATurnTheKeyDoesNotCallAnotherFileALineOfThisOne()
			throws Exception {
		project.document(MAIN).select(20, 20);
		way.push(new Object(), MAIN, LIB, project.document(MAIN), 20,
				() -> {
				});
		ProjectLinks links = links(LIB);
		show(links, LIB);
		assertEquals("none", key);
	}

	// As anOldLineJumpDoesNotHideTheFileBefore, by a row of Uses.
	@Test
	public void anOldUsesJumpDoesNotHideTheFileBefore()
			throws Exception {
		ProjectLinks links = links(MAIN);
		usesTo(links, MAIN);
		show(links, LIB);
		assertEquals("none", key);
		show(links, MAIN);
		assertEquals("none", key);
	}

	@Test
	public void anOldUsesJumpToAnotherFileDoesNotHideTheFileBefore()
			throws Exception {
		ProjectLinks links = links(MAIN);
		usesTo(links, LIB);
		show(links, LIB);
		assertEquals("uses", key);
		show(links, MAIN);
		assertEquals("none", key);
		show(links, LIB);
		assertEquals("none", key);
	}

	@Test
	public void linesInsideAFileGoBackOneByOne() throws Exception {
		ProjectLinks links = links(MAIN);
		links.open(MAIN, 3, 0, null);
		project.document(MAIN).select(project.document(MAIN).text()
				.lineStart(2), project.document(MAIN).text().lineStart(2));
		links.open(MAIN, 5, 0, null);
		assertEquals("Line 3", key);
		links.back();
		assertEquals("Line 1", key);
		links.back();
		assertEquals("none", key);
	}

	private void usesTo(ProjectLinks links, ProjectPath to) throws Exception {
		way.push(links, MAIN, to, project.document(MAIN), 0, () -> {
		});
	}

	private void show(ProjectLinks links, ProjectPath file)
			throws Exception {
		set(links, "file", file);
		Method method = ProjectLinks.class.getDeclaredMethod("arrive");
		method.setAccessible(true);
		try {
			method.invoke(links);
		} catch (InvocationTargetException e) {
			// Only the word Uses asks the Context, which is none here.
			if (!(e.getCause() instanceof NullPointerException)) {
				throw e;
			}
			key = "uses";
		}
	}

	private ProjectLinks links(ProjectPath file) throws Exception {
		Field field = Class.forName("sun.misc.Unsafe")
				.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		Object unsafe = field.get(null);
		ProjectLinks links = (ProjectLinks) unsafe.getClass().getMethod(
				"allocateInstance", Class.class)
				.invoke(unsafe, ProjectLinks.class);
		set(links, "project", project);
		set(links, "file", file);
		set(links, "way", way);
		set(links, "renames", new ArrayList<>());
		set(links, "host", Proxy.newProxyInstance(
				ProjectLinks.class.getClassLoader(),
				new Class<?>[]{ProjectLinks.Host.class},
				(proxy, method, args) -> {
					if (method.getName().equals("showBack")) {
						key = args[2] == null ? "none"
								: args[0] != null ? (String) args[0]
								: "Line " + args[1];
					}
					return null;
				}));
		return links;
	}

	private static void set(Object of, String name, Object value)
			throws Exception {
		Field field = ProjectLinks.class.getDeclaredField(name);
		field.setAccessible(true);
		field.set(of, value);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
