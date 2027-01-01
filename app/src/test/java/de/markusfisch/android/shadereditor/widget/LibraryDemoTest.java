package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.res.AssetManager;
import android.os.Build;
import android.view.WindowManager;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
public class LibraryDemoTest {
	private static final String HEAD = "precision mediump float;\n";

	private static Preparation prepare(ProjectFiles files, String entry) {
		return Preparation.prepare(files, ProjectPath.of(entry),
				ProjectLimits.DEFAULT, UniformTable.builtins());
	}

	private static ProjectFiles files(Map<String, String> texts) {
		return path -> {
			String text = texts.get(path.toString());
			if (text == null) {
				return null;
			}
			byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
			return new ProjectFiles.Content(bytes,
					ProjectFiles.revision(bytes));
		};
	}

	// What the sheet of each library the app brings runs, and shows where
	// it cannot.
	@Test
	public void everyBundledLibraryHasADemoAndOnlySpectrumsAsks() {
		AssetManager assets = RuntimeEnvironment.getApplication().getAssets();
		String[] names = new File("src/debug/assets/" + LibraryAdding.BUNDLED)
				.list((folder, name) -> new File(folder, name).isDirectory());
		assertTrue(names.length > 0);
		for (String name : names) {
			Preparation preparation = prepare(
					LibraryDemo.bundledFiles(assets, name), "main.frag");
			assertEquals(name, List.of(), preparation.diagnostics());
			assertNotNull(name, preparation.plan());
			// spectrum's listens: its picture stays.
			assertEquals(name, name.equals("spectrum"),
					LibraryDemo.asks(preparation.plan()));
			assertTrue(name, new File("src/debug/assets/" +
					LibraryDemo.DEMOS + "/" + name + "/picture.webp")
					.length() > 0);
		}
	}

	private LibraryDemo demo() {
		return LibraryDemo.bundled(Robolectric.buildActivity(Activity.class)
				.get(), "noise");
	}

	// Before Android 7 a dialog's dim lies over a surface in it, and the
	// demo would look at night.
	@Test
	@Config(sdk = {23, 35})
	public void noDimLiesOverTheDemoInItsSheet() {
		Activity activity = Robolectric.buildActivity(Activity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		BottomSheetDialog dialog = new BottomSheetDialog(activity);
		dialog.setContentView(R.layout.sheet_library);
		LibrarySheet.demo(dialog, LibraryDemo.bundled(activity, "noise"));
		boolean dims = (dialog.getWindow().getAttributes().flags &
				WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0;
		assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N, dims);
	}

	// The engine tells a rate only when it changes.
	@Test
	public void aDemoThatIsSlowForTwoSecondsStands() {
		LibraryDemo demo = demo();
		demo.run(prepare(files(Map.of("main.frag", HEAD +
				"void main() { gl_FragColor = vec4(1.0); }\n")), "main.frag"));
		demo.live(false);
		demo.rate(8);
		ShadowLooper.idleMainLooper(1900, TimeUnit.MILLISECONDS);
		demo.rate(30);
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertTrue(demo.runs());
		demo.rate(8);
		demo.rate(9);
		ShadowLooper.idleMainLooper(1900, TimeUnit.MILLISECONDS);
		assertTrue(demo.runs());
		ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
		assertFalse(demo.runs());
	}

	@Test
	public void aDemoThatWouldBeHeardOnlyShowsItsPicture() {
		Preparation preparation = prepare(files(Map.of(
				"main.frag", "#pragma se sound \"Song.frag\"\n" + HEAD +
						"void main() { gl_FragColor = vec4(1.0); }\n",
				"Song.frag", HEAD +
						"void main() { gl_FragColor = vec4(0.0); }\n")),
				"main.frag");
		assertEquals(List.of(), preparation.diagnostics());
		assertTrue(LibraryDemo.asks(preparation.plan()));
	}

	// As a published library comes: its folder, with what it needs in lib/.
	@Test
	public void aPublishedDemoReadsTheLibrariesItNeeds() {
		Map<String, String> texts = new HashMap<>();
		texts.put("noise/shader-project.json",
				"{\"libraries\":{\"hash\":\"mira/hash@1\"}}");
		texts.put("noise/main.frag", HEAD + "#include \"noise.glsl\"\n" +
				"void main() { gl_FragColor = vec4(noise()); }\n");
		texts.put("noise/noise.glsl", "#include <hash/hash.glsl>\n" +
				"float noise() { return hash(); }\n");
		texts.put("noise/lib/hash/hash.glsl",
				"float hash() { return 0.5; }\n");
		Preparation preparation = prepare(files(texts), "noise/main.frag");
		assertEquals(List.of(), preparation.diagnostics());
		assertFalse(LibraryDemo.asks(preparation.plan()));
	}

	@Test
	public void aNameInACommentAsksForNothing() {
		Preparation preparation = prepare(files(Map.of("main.frag", HEAD +
				"// not micAmplitude\n" +
				"void main() { gl_FragColor = vec4(1.0); }\n")), "main.frag");
		assertFalse(LibraryDemo.asks(preparation.plan()));
	}

	@Test
	public void cameraAndMicrophoneAreSeen() {
		for (String reads : new String[]{
				"uniform float micAmplitude;\n",
				"uniform float time,\n\tmicAmplitude;\n",
				"uniform float time; uniform float micAmplitude;\n",
				"uniform int notificationCount;\n",
				"#extension GL_OES_EGL_image_external : require\n" +
						"uniform samplerExternalOES cameraBack;\n",
				"#pragma se input microphoneSamples filter=nearest\nuniform sampler2D heard;\n"}) {
			Preparation preparation = prepare(files(Map.of("main.frag",
					HEAD + reads + "void main() { gl_FragColor = vec4(1.0); }\n")),
					"main.frag");
			assertEquals(reads, List.of(), preparation.diagnostics());
			assertTrue(reads, LibraryDemo.asks(preparation.plan()));
		}
	}
}
