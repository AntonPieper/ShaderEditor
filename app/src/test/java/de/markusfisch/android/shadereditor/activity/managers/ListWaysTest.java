package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

import de.markusfisch.android.shadereditor.R;

// The ways out of the list where it stands beside the shader.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w891dp-h411dp-land-xhdpi")
public class ListWaysTest extends DrawerOnScreen {
	private void tapShaders() {
		screen.findViewById(R.id.bar_shaders).performClick();
		work();
	}

	private boolean open() {
		return ReflectionHelpers.<ShaderSheet>getField(
				ReflectionHelpers.<BarFrame>getField(screen, "frame"),
				"sheet").isOpen();
	}

	@Test
	public void shadersClosesTheListThatItOpened() throws IOException {
		start();
		tapShaders();
		assertTrue(open());
		tapShaders();
		assertFalse(open());
		tapShaders();
		assertTrue(open());
	}
}
