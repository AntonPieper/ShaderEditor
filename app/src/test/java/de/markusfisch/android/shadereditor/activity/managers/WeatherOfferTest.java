package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.View;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;

// The offer to set a place, among what the main screen reports.
@RunWith(RobolectricTestRunner.class)
public class WeatherOfferTest {
	private static final ProjectDiagnostic LACK = new ProjectDiagnostic(
			ProjectDiagnostic.Severity.WARNING,
			Said.of(Said.Kind.WEATHER_NO_PLACE), null, 0);

	@Rule
	public final StateWorld world = new StateWorld();

	private String bar() {
		View text = world.activity().getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null && text.isShown()
				? ((TextView) text).getText().toString() : null;
	}

	private void start() throws Exception {
		world.write("Grey/main.frag", "void main() { }\n");
		world.start("Grey/main.frag");
		ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
		ErrorSaidOnceTest.report(world.activity(), LACK);
		assertEquals("This shader shows the weather", bar());
	}

	@Test
	public void itGoesOnceAPlaceIsSet() throws Exception {
		start();
		ErrorSaidOnceTest.report(world.activity());
		assertNull(bar());
	}

	@Test
	public void itGoesWithAnotherShader() throws Exception {
		start();
		world.open("Pond/main.frag");
		ErrorSaidOnceTest.report(world.activity());
		assertNull(bar());
	}

	@Test
	public void itComesOnceAScreenAlsoOverATurn() throws Exception {
		start();
		ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
		assertNull(bar());
		world.turn();
		world.work();
		ErrorSaidOnceTest.report(world.activity(), LACK);
		assertNull(bar());
	}
}
