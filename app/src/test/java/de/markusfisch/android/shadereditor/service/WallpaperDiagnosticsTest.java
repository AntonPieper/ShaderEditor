package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
public class WallpaperDiagnosticsTest {
	// An error is why the wallpaper shows the last shader that worked,
	// or nothing: it is said with where it is. A warning is not said.
	@Test
	public void onlyErrorsAreSaidWithTheirPlace() {
		Context context = RuntimeEnvironment.getApplication();
		var file = ProjectPath.parse("main.frag").value();
		assertEquals("main.frag:1: format=rgba16f needs a device",
				WallpaperDiagnostics.text(context, List.of(
						new ProjectDiagnostic(Severity.WARNING,
								"unused is unused", file, 3),
						new ProjectDiagnostic(Severity.ERROR,
								"format=rgba16f needs a device", file, 1))));
		assertEquals("", WallpaperDiagnostics.text(context, List.of(
				new ProjectDiagnostic(Severity.WARNING,
						"Discarded pixels are now opaque black", file, 4))));
		assertEquals("", WallpaperDiagnostics.text(context, List.of()));
	}
}
