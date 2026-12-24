package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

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
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The sheet and its rail with many passes.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class PassesSheetManyPassesTest {
	@Rule
	public final Screens screens = new Screens();

	// Each pass reads the one above, its own last frame and the last frame
	// of the one below, so lanes run the whole way down.
	private static RunningPasses passes(int count) {
		var rows = new ArrayList<RunningPasses.Row>();
		for (int i = 0; i < count; ++i) {
			var reads = new ArrayList<RunningPasses.Read>();
			if (i > 0) {
				reads.add(new RunningPasses.Read(i - 1,
						RunningPasses.ReadKind.THIS_FRAME));
			}
			reads.add(new RunningPasses.Read(i,
					RunningPasses.ReadKind.LAST_FRAME));
			if (i < count - 1) {
				reads.add(new RunningPasses.Read(i + 1,
						RunningPasses.ReadKind.LAST_FRAME));
			}
			var file = ProjectPath.of("p" + i + ".frag");
			rows.add(new RunningPasses.Row(file, RunningPasses.Kind.PASS,
					i == count - 1, true, reads, List.of(), null, List.of(),
					new RunningPasses.SizeLine(file, 1, false, 1, 0, 0), 0, 1));
		}
		return new RunningPasses(rows);
	}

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

	@Test
	public void sixtyPassesAreListedWithTheirRail() {
		var controller = screens.build(AppCompatActivity.class);
		AppCompatActivity activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.create();
		var root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.activity_main, root);
		activity.setContentView(root);
		controller.start().resume().visible();
		new PassesSheet(activity,
				fake(PassesSheet.Engine.class, Map.of("passes", passes(60))),
				fake(PassesSheet.Code.class, Map.of()),
				fake(PassesSheet.Line.class, Map.of()),
				fake(PassesSheet.Host.class, Map.of("reads", List.of())))
				.toggle();
		ShadowLooper.idleMainLooper();

		ViewGroup list = activity.findViewById(R.id.passes_list);
		assertEquals(60, list.getChildCount());
		View last = list.getChildAt(59);
		assertEquals(View.VISIBLE, last.getVisibility());
	}
}
