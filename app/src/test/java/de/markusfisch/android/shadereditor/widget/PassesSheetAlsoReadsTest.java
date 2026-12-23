package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.opengl.RunningPasses;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The files the running shader also reads, under its passes in the sheet.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class PassesSheetAlsoReadsTest {
	@Rule
	public final Screens screens = new Screens();

	private static final RunningPasses PASSES = new RunningPasses(List.of(
			new RunningPasses.Row(ProjectPath.of("main.frag"),
					RunningPasses.Kind.PASS, true, true, List.of(), List.of(),
					null, List.of(), new RunningPasses.SizeLine(
							ProjectPath.of("main.frag"), 1, false, 1, 0, 0),
					0, 1)));

	private AppCompatActivity activity;

	// Answers what a test does not name with nothing.
	private static <T> T fake(Class<T> type, Map<String, Object> answers) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> {
					Class<?> result = method.getReturnType();
					return answers.containsKey(method.getName())
							? answers.get(method.getName())
							: result == boolean.class ? (Object) false
							: result == int.class ? (Object) 0
							: result == float.class ? (Object) 1f : null;
				}));
	}

	// The open sheet of a shader that includes count files.
	private ViewGroup open(int count) {
		var controller = screens.build(AppCompatActivity.class);
		activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create();
		var root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.activity_main, root);
		activity.setContentView(root);
		controller.start().resume().visible();
		var reads = new ArrayList<OpenProject.Used>();
		for (int i = 0; i < count; ++i) {
			reads.add(new OpenProject.Used(
					ProjectPath.of("part" + i + ".glsl"), false));
		}
		new PassesSheet(activity,
				fake(PassesSheet.Engine.class, Map.of("passes", PASSES)),
				fake(PassesSheet.Code.class, Map.of()),
				fake(PassesSheet.Line.class, Map.of()),
				fake(PassesSheet.Host.class, Map.of("reads", reads))).toggle();
		ShadowLooper.idleMainLooper();
		return activity.findViewById(R.id.passes_also);
	}

	private static String name(View row) {
		return ((TextView) row.findViewById(R.id.navigation_name)).getText()
				.toString();
	}

	// A heading, six files, and the row that shows the others.
	@Test
	public void manyFilesEndInShowAll() {
		ViewGroup also = open(8);
		assertEquals(8, also.getChildCount());
		View all = also.getChildAt(7);
		assertEquals(activity.getString(R.string.passes_also_reads_all, 8),
				name(all));

		all.performClick();
		ShadowLooper.idleMainLooper();
		assertEquals(9, also.getChildCount());
		assertEquals("part7.glsl", name(also.getChildAt(8)));
	}

	// The picture's place is in the middle of a row of one line.
	@Test
	public void aRowOfOneLineIsCentred() {
		View row = open(1).getChildAt(1);
		View tile = row.findViewById(R.id.navigation_tile);
		assertEquals(row.getHeight() / 2f,
				(tile.getTop() + tile.getBottom()) / 2f, 1f);
	}
}
