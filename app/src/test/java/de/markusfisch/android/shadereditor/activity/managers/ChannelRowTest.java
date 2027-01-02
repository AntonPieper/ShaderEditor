package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.shadertoy.Fixtures;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.widget.CodeView;

// The row of a channel nobody wired: what it says and the five things it
// offers, on a tab written as the import writes one.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h760dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ChannelRowTest extends DrawerOnScreen {
	private static final String TOY = "void mainImage(out vec4 c, " +
			"in vec2 p) {\n\tc = texture(iChannel0, p / iResolution.xy);\n}\n";

	@Test
	public void itsOwnLastPictureIsOneUndo() throws IOException {
		String file = ShaderToyProject.tab(TOY, false, null).text();
		int line = channelLine(file);
		CodeView view = view();
		assertEquals(List.of(text(R.string.fix_own_picture),
				text(R.string.fix_picture), text(R.string.fix_shader),
				text(R.string.passes_microphone), text(R.string.passes_playback)),
				labels(view.fixesOf(line - 1)));
		picture();

		// There is no context here; a device that draws half floats.
		Object shown = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(ReflectionHelpers.<Object>getField(screen,
						"screen"), "shaderViewManager"), "shaderView");
		ReflectionHelpers.setField(ReflectionHelpers.<Object>getField(shown,
				"engine"), "drawn", Set.of(HostDirective.Format.RGBA8,
				HostDirective.Format.RGBA16F));
		view.applyFixOf(line - 1, 0);
		work();
		assertEquals(file.replace("uniform sampler2D iChannel0;",
				"#pragma se input self frame=previous filter=linear\n" +
						"uniform sampler2D iChannel0;")
				.replace("out vec4 shaderToyColor;",
						"#pragma se output format=rgba16f\n" +
								"out vec4 shaderToyColor;")
				.replace("vec4(color.rgb, 1.0);", "color;"),
				editor().getText());
		editor().undo();
		work();
		assertEquals(file, editor().getText());
	}

	// Each is one tap and one Undo, and nothing but its line comes.
	@Test
	public void soundIsConnectedByOneTap() throws IOException {
		String file = ShaderToyProject.tab(TOY, false, null).text();
		int line = channelLine(file);
		String[] words = {"microphoneSamples", "playbackSamples"};
		for (int i = 0; i < words.length; ++i) {
			view().applyFixOf(line - 1, 3 + i);
			work();
			assertEquals(file.replace("uniform sampler2D iChannel0;",
					"#pragma se input " + words[i] +
							" form=shadertoy filter=linear\n" +
							"uniform sampler2D iChannel0;"),
					editor().getText());
			editor().undo();
			work();
			assertEquals(file, editor().getText());
			warn(line);
		}
	}

	// The import writes no line that listens, for no kind of channel.
	@Test
	public void theImportAloneNeverListens() {
		for (var file : ShaderToyProject.ofJson(Fixtures.text("media.json"))
				.files().entrySet()) {
			assertFalse(file.getKey(), file.getValue().contains("Samples"));
		}
	}

	// A service's node of the line does what the card offers, all of it.
	@Test
	public void aServiceHasAnActionForEveryFix() throws IOException {
		int line = channelLine(ShaderToyProject.tab(TOY, false, null).text());
		CodeView view = view();
		int at = view.getDocument().text().lineStart(line - 1);
		view.getDocument().select(at, at);
		List<String> fixes = labels(view.fixesOf(line - 1));
		assertEquals(5, fixes.size());
		AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain();
		view.onInitializeAccessibilityNodeInfo(node);
		for (String fix : fixes) {
			AccessibilityNodeInfo.AccessibilityAction action = null;
			for (var offered : node.getActionList()) {
				if (fix.contentEquals(String.valueOf(offered.getLabel()))) {
					action = offered;
				}
			}
			assertNotNull(fix, action);
		}
		// As many as a card may offer.
		assertEquals(CodeView.MAX_FIXES, ReflectionHelpers.<int[]>getStaticField(
				ReflectionHelpers.loadClass(getClass().getClassLoader(),
						CodeView.class.getPackage().getName() +
								".CodeAccessibility"), "FIXES").length);
		for (var offered : node.getActionList()) {
			if (fixes.get(2).contentEquals(
					String.valueOf(offered.getLabel()))) {
				assertTrue(view.performAccessibilityAction(offered.getId(),
						null));
			}
		}
	}

	// Opens a file of text, with the row of the unwired channel on its line.
	private int channelLine(String file) throws IOException {
		start();
		file("Meins.frag", file, 0);
		drawer.openFile(new Projects(screen).libraryKey(),
				ProjectPath.of("Meins.frag"), null);
		Screens.until("open", () -> ReflectionHelpers.<Object>getField(
				ReflectionHelpers.<Object>getField(screen, "screen"),
				"open") instanceof ProjectFile);
		work();
		int line = file.substring(0,
				file.indexOf("uniform sampler2D iChannel0"))
				.split("\n", -1).length;
		warn(line);
				return line;
	}

	private void warn(int line) {
		Object editor = ReflectionHelpers.getField(editor(), "editor");
		List<ProjectDiagnostic> errors = List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING,
				Said.of(Said.Kind.CHANNEL_UNWIRED, "iChannel0"), null, line));
		ReflectionHelpers.callInstanceMethod(editor, "setErrors",
				ReflectionHelpers.ClassParameter.from(List.class, errors));
		ReflectionHelpers.callInstanceMethod(editor, "markErrors");
		CodeView view = view();
		view.openRow(line - 1);
		work();
	}

	// For the report, only where asked for.
	private void picture() throws IOException {
		String folder = System.getenv("PASTE_TOY_PICTURES");
		// Android 6 draws nothing here.
		if (folder == null || android.os.Build.VERSION.SDK_INT < 30) {
			return;
		}
		View root = screen.getWindow().getDecorView();
		Bitmap bitmap = Bitmap.createBitmap(root.getWidth(),
				root.getHeight(), Bitmap.Config.ARGB_8888);
		root.draw(new Canvas(bitmap));
		try (FileOutputStream out = new FileOutputStream(new File(folder,
				"row-" + android.os.Build.VERSION.SDK_INT + ".png"))) {
			bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}

	private static List<String> labels(List<CodeView.Fix> fixes) {
		List<String> labels = new ArrayList<>();
		for (CodeView.Fix fix : fixes) {
			labels.add(fix.spoken());
		}
		return labels;
	}

	private String text(int id) {
		return RuntimeEnvironment.getApplication().getString(id);
	}

	private EditorFragment editor() {
		return ReflectionHelpers.getField(ReflectionHelpers.<Object>getField(
				screen, "screen"), "editorFragment");
	}

	private CodeView view() {
		return ReflectionHelpers.getField(ReflectionHelpers.<Object>getField(
				editor(), "editor"), "view");
	}
}
