package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.FloatingKeyboardTest;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// The release shows one shader of its database after the other.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = FloatingKeyboardTest.Release.class)
public class ReleaseErrorSaidTest {
	private static final ProjectDiagnostic FAULT = new ProjectDiagnostic(
			ProjectDiagnostic.Severity.ERROR, "no manifest", null, 0);

	@Rule
	public final Screens screens = new Screens();

	@Test
	public void anotherShaderIsToldItsError() {
		var shaders = Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().shader;
		long a = shaders.insertShader("void a() {}", "A", null, 1f);
		long b = shaders.insertShader("void b() {}", "B", null, 1f);
		var activity = screens.build(MainActivity.class).setup().get();
		DatabaseScreen shown = StateWorld.field(activity, "screen");
		ShaderManager manager = StateWorld.field(shown, "shaderManager");
		// The list, once read, shows one of them by itself: that comes first.
		Screens.until("a first shader", () -> {
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
			return manager.getSelectedShaderId() > 0;
		});
		select(manager, a);
		ErrorSaidOnceTest.report(activity, FAULT);
		ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
		select(manager, b);
		ErrorSaidOnceTest.report(activity, FAULT);
		assertEquals(1, ErrorSaidOnceTest.bars(activity));
	}

	private static void select(ShaderManager manager, long id) {
		manager.selectShader(id);
		Screens.until("shader", () -> {
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
			return manager.getSelectedShaderId() == id;
		});
	}
}
