package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// An app left and returned to builds again, and finds the same fault.
@RunWith(RobolectricTestRunner.class)
public class ErrorSaidOnceTest {
	private static final ProjectDiagnostic FAULT = new ProjectDiagnostic(
			ProjectDiagnostic.Severity.ERROR, "no manifest", null, 0);

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void aBarIsNotMadeAgainForTheSameFault() throws IOException {
		world.write("Grey/main.frag", "void main() { }\n");
		world.start("Grey/main.frag");
		report(FAULT);
		assertEquals(1, bars());
		// The bar's time is up.
		ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
		assertEquals(0, bars());
		report(FAULT);
		assertEquals(0, bars());
		// Gone and back, it is a new one.
		report();
		report(FAULT);
		assertEquals(1, bars());
	}

	@Test
	public void runByHandIsAnswered() throws IOException {
		world.write("Grey/main.frag", "void main() { }\n");
		world.start("Grey/main.frag");
		report(FAULT);
		ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
		world.library().run();
		world.work();
		report(FAULT);
		assertEquals(1, bars());
	}

	private void report(ProjectDiagnostic... said) {
		report(world.activity(), said);
	}

	private int bars() {
		return bars(world.activity());
	}

	static void report(MainActivity activity, ProjectDiagnostic... said) {
		ShaderViewManager manager =
				StateWorld.field(activity, "shaderViewManager");
		ShaderViewManager.Listener screen =
				ReflectionHelpers.getField(manager, "listener");
		screen.onInfoLog(List.of(said));
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}

	static int bars(MainActivity activity) {
		return count(activity.getWindow().getDecorView());
	}

	private static int count(View view) {
		if (view instanceof TextView text) {
			return text.getText().toString().contains("no manifest") &&
					text.getId() == com.google.android.material.R.id
							.snackbar_text ? 1 : 0;
		}
		int found = 0;
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				found += count(group.getChildAt(i));
			}
		}
		return found;
	}
}
