package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Tuner;

// The real ProjectFileManager and ProjectFile, made without their
// constructors, which need Android.
public class LeaveKeepsPlaceTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// An image or another shader is shown in the file's place.
	@Test
	public void leavingKeepsTheScrollOfTheFile() throws Exception {
		ProjectPath main = ProjectPath.parse("main.frag").value();
		ProjectOnDisk disk = new ProjectOnDisk(temp.getRoot(), "main.frag",
				"void main() {}\n");
		disk.project.load(main, -1, problem -> {
		});
		disk.settle();
		ProjectFile file = allocate(ProjectFile.class);
		set(ProjectFile.class, file, "project", disk.project);
		set(ProjectFile.class, file, "path", main);
		ProjectFileManager files = allocate(ProjectFileManager.class);
		set(ProjectFileManager.class, files, "file", file);
		set(ProjectFileManager.class, files, "editor",
				allocate(Scrolled.class));
		set(ProjectFileManager.class, files, "memory",
				allocate(MemoryGuard.class));
		set(ProjectFileManager.class, files, "tuner", allocate(Tuner.class));
		set(ProjectFileManager.class, files, "holds",
				new ProjectHolds(new ProjectHolds.Shared(null, 0)));

		set(ProjectFileManager.class, files, "listener", Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{ProjectFileManager.Listener.class},
				(proxy, method, args) -> null));

		MergeWithStored merge = allocate(MergeWithStored.class);
		set(MergeWithStored.class, merge, "deciding",
				allocate(Deciding.class));
		set(ProjectFileManager.class, files, "merge", merge);

		files.leave();

		assertArrayEquals(new int[]{3, 40, 1}, disk.project.scroll(main));
	}

	public static class Scrolled extends EditorFragment {
		@Override
		public int[] getDocumentState() {
			return new int[]{3, 40, 1};
		}
	}

	private static <T> T allocate(Class<T> type) throws Exception {
		Field field = Class.forName("sun.misc.Unsafe")
				.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		Object unsafe = field.get(null);
		return type.cast(unsafe.getClass()
				.getMethod("allocateInstance", Class.class)
				.invoke(unsafe, type));
	}

	private static void set(Class<?> type, Object of, String name,
			Object value) throws Exception {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		field.set(of, value);
	}
}
