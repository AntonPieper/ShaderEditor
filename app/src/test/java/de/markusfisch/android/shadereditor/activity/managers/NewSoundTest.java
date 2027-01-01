package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ConfigurationInfo;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.MediaCodec;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewpager2.widget.ViewPager2;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaMuxer;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.editor.NewText;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.film.SmallerSongTest;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// New sound and Song, from the page Sound of Add to shader and back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h1000dp")
public class NewSoundTest extends DrawerOnScreen {
	private static final String HEAD = "#ifdef GL_ES\nprecision mediump float;\n#endif\n";
	private static final String SHADER = HEAD + "uniform float time;\n" +
			"void main() {\n\tgl_FragColor = vec4(time);\n}\n";
	private static final String LINE = "#pragma se sound \"Meins sound.frag\"";

	// Robolectric says nothing of the device's OpenGL ES.
	@Before
	public void es3() {
		ConfigurationInfo info = new ConfigurationInfo();
		info.reqGlEsVersion = 0x30000;
		Shadows.shadowOf((ActivityManager) RuntimeEnvironment
				.getApplication().getSystemService(Context.ACTIVITY_SERVICE))
				.setDeviceConfigurationInfo(info);
	}

	@Test
	public void aTapMakesTheSoundAndOpensIt() throws Exception {
		open("Meins.frag", SHADER);
		tapRow("New sound");
		until("Meins sound.frag");
		assertEquals(NewText.SOUND, read("Meins sound.frag"));
		assertEquals(NewText.SOUND, text());
		// The shader goes on running, and reads the sound without a fault.
		var project = open().getProject();
		assertEquals(ProjectPath.of("Meins.frag"), project.running());
		assertTrue(project.used().toString(), project.used().stream()
				.anyMatch(use -> use.path().equals(
						ProjectPath.of("Meins sound.frag"))));
		openFile(ProjectPath.of("Meins.frag"));
		assertTrue(text(), text().contains("uniform float time;\n" + LINE +
				"\n"));
		editor().undo();
		work();
		assertEquals(SHADER, text());
		assertTrue(new File(library, "Meins sound.frag").isFile());
	}

	@Test
	public void aShaderWithASoundIsOfferedIt() throws Exception {
		start();
		file("Song.frag", NewText.SOUND, 0);
		show("Meins.frag", "#pragma se sound \"Song.frag\"\n" + SHADER);
		tapRow("Open the sound");
		until("Song.frag");
		openFile(ProjectPath.of("Meins.frag"));
		assertEquals("#pragma se sound \"Song.frag\"\n" + SHADER, text());
		assertFalse(new File(library, "Meins sound.frag").exists());
	}

	@Test
	public void aTakenNameIsLeftAlone() throws Exception {
		start();
		file("Meins sound.frag", "// mine\n", 0);
		show("Meins.frag", SHADER);
		tapRow("New sound");
		until("Meins sound 2.frag");
		assertEquals("// mine\n", read("Meins sound.frag"));
	}

	@Test
	public void unsavedTextStaysAndAMicrophoneIsNoHindrance()
			throws Exception {
		open("Meins.frag", "uniform sampler2D microphoneSamples;\n" + SHADER);
		open().getProject().document(open().getPath())
				.replace(0, 0, Text.of("// new\n"));
		tapRow("New sound");
		until("Meins sound.frag");
		for (ProjectDiagnostic found : open().getProject().diagnostics()) {
			assertFalse(found.toString(), found.severity() ==
					ProjectDiagnostic.Severity.ERROR);
		}
		openFile(ProjectPath.of("Meins.frag"));
		assertTrue(text(), text().startsWith("// new\n"));
		assertTrue(text(), text().contains(LINE));
	}

	// From a file the running shader includes, it goes to that shader.
	@Test
	public void fromAnIncludeItGoesToTheShaderThatRuns() throws Exception {
		start();
		file("Sun/shader-project.json", "{}\n", 0);
		file("Sun/glow.glsl", "float glow() { return 1.0; }\n", 0);
		show("Sun/main.frag", "#include \"glow.glsl\"\n" + SHADER);
		openFile(ProjectPath.of("Sun/glow.glsl"));
		tapRow("New sound");
		until("Sun/Sun sound.frag");
		openFile(ProjectPath.of("Sun/main.frag"));
		assertTrue(text(), text().contains(
				"#pragma se sound \"Sun sound.frag\""));
		assertEquals("float glow() { return 1.0; }\n",
				read("Sun/glow.glsl"));
	}

	@Test
	public void anExampleSaysItIsReadOnly() throws Exception {
		start();
		ProjectPath example = ExamplesTest.shaders().get(0);
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		openFile(key, example);
		String before = text();
		tapRow("New sound");
		Screens.until("why", () -> said().contains("is read-only"));
		assertEquals(before, text());
	}

	@Test
	public void theScreenMadeAgainWhileWritingStillGetsTheLine()
			throws Exception {
		open("Meins.frag", SHADER);
		CountDownLatch writing = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(() -> {
					try {
						writing.await();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				});
		// The page's answer as it gives it: it cannot list on a held queue.
		((ShaderScreen) library()).addUniform();
		ShadowActivity.IntentForResult asked = Shadows.shadowOf(screen)
				.getNextStartedActivityForResult();
		Shadows.shadowOf(screen).receiveResult(asked.intent,
				Activity.RESULT_OK, new Intent()
						.putExtra(AddUniformActivity.SOUND, true)
						.putExtra(AddUniformActivity.PROJECT, asked.intent
								.getStringExtra(AddUniformActivity.PROJECT))
						.putExtra(AddUniformActivity.FILE, asked.intent
								.getStringExtra(AddUniformActivity.FILE)));
		controller.recreate();
		writing.countDown();
		on(controller);
		Screens.until("the line", () -> open() != null &&
				text().contains(LINE));
		assertEquals(NewText.SOUND, read("Meins sound.frag"));
	}

	@Test
	public void anotherFileOpenedWhileWritingStillGetsTheLine()
			throws Exception {
		start();
		file("glow.glsl", "float glow() { return 1.0; }\n", 0);
		show("Meins.frag", "#include \"glow.glsl\"\n" + SHADER);
		openFile(ProjectPath.of("glow.glsl"));
		openFile(ProjectPath.of("Meins.frag"));
		meanwhile = () -> ReflectionHelpers.<ProjectFileManager>getField(
				library(), "files").switchTo(ProjectPath.of("glow.glsl"));
		tapRow("New sound");
		openFile(ProjectPath.of("Meins.frag"));
		Screens.until("the line", () -> text().contains(LINE));
	}

	@Test
	public void aBrokenLineIsShownAndNoSecondOneAdded() throws Exception {
		String broken = "#pragma se sound Song.frag\n";
		open("Meins.frag", broken + SHADER);
		tapRow("Open the sound");
		assertEquals(broken + SHADER, text());
		assertEquals(ProjectPath.of("Meins.frag"), open().getPath());
		assertFalse(new File(library, "Meins sound.frag").exists());
	}

	@Test
	public void aSoundThatRunsByItselfIsOfferedNone() throws Exception {
		open("Song.frag", NewText.SOUND);
		ListView list = soundPage();
		Screens.until("the rows", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return list.getAdapter() != null &&
					list.getAdapter().getCount() == 2;
		});
		work();
		assertEquals(2, list.getAdapter().getCount());
	}

	// Opened alone, as the system's picker hands one over: no file can be
	// made beside it.
	@Test
	public void aFileOpenedAloneSaysToOpenItsFolder() throws Exception {
		start();
		File folder = new File(library.getParentFile(), "picked");
		assertTrue(folder.mkdirs());
		Files.write(new File(folder, "Alone.frag").toPath(),
				SHADER.getBytes(StandardCharsets.UTF_8));
		ProviderInfo provider = new ProviderInfo();
		provider.authority = "de.markusfisch.test.documents";
		provider.exported = true;
		provider.grantUriPermissions = true;
		provider.readPermission =
				android.Manifest.permission.MANAGE_DOCUMENTS;
		provider.writePermission =
				android.Manifest.permission.MANAGE_DOCUMENTS;
		AddTextureTest.Folder.root = folder;
		Robolectric.buildContentProvider(AddTextureTest.Folder.class)
				.create(provider);
		String[] key = {null};
		new Projects(screen).openDocument(DocumentsContract.buildDocumentUri(
						provider.authority, "/Alone.frag"),
				Intent.FLAG_GRANT_READ_URI_PERMISSION |
						Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
				opened -> key[0] = opened.id());
		Screens.until("the file", () -> key[0] != null);
		openFile(key[0], ProjectPath.of("Alone.frag"));
		assertTrue(open().getProject().isSingleFile());
		ListView list = soundPage();
		Screens.until("why", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Adapter rows = list.getAdapter();
			return rows != null && rows.getCount() > 0 && said(rows.getView(0,
					null, list)).contains(
					"Open the folder of Alone.frag to give it a sound");
		});
		list.performItemClick(null, 0, 0);
		assertFalse(page.get().isFinishing());
		assertNull(Shadows.shadowOf(page.get()).getResultIntent());
	}

	@Test
	public void aSongIsCopiedAndNamedAndOneUndoTakesItsLineBack()
			throws Exception {
		open("Meins.frag", SHADER);
		choose("Nächt \"drive\"\n🌊.mp3", new byte[]{0, 1, 2});
		String name = "Nächt _drive_ 🌊.mp3";
		lineSays("#pragma se sound \"" + name + "\"");
		assertArrayEquals(new byte[]{0, 1, 2}, Files.readAllBytes(
				new File(library, name).toPath()));
		assertEquals(ProjectPath.of("Meins.frag"), open().getPath());
		editor().undo();
		work();
		assertEquals(SHADER, text());
		assertTrue(new File(library, name).isFile());
	}

	@Test
	public void theSameSongIsCopiedOnceAndAnotherReplacesIt()
			throws Exception {
		open("Meins.frag", "#pragma se sound \"old.frag\" // mine\n" + SHADER);
		choose("a.mp3", new byte[]{0, 1});
		lineSays("#pragma se sound \"a.mp3\" // mine\n" + SHADER);
		choose("a.mp3", new byte[]{0, 1});
		work();
		assertFalse(new File(library, "a 2.mp3").exists());
		choose("a.mp3", new byte[]{0, 2});
		lineSays("#pragma se sound \"a 2.mp3\" // mine\n" + SHADER);
		assertArrayEquals(new byte[]{0, 1}, Files.readAllBytes(
				new File(library, "a.mp3").toPath()));
	}

	@Test
	@Config(shadows = SmallerSongTest.Extractor.class)
	public void whatDoesNotFitIsOfferedBeforeAnythingIsCopied()
			throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		choose("Night drive.wav", new byte[]{0});
		assertEquals("Night drive.wav is too large\nIt has 39 MB, at most 15 " +
				"MB fit into a shader. Made smaller it has 0.1 MB and sounds " +
				"nearly the same.\n", asked());
		assertEquals("Make it smaller", button(DialogInterface.BUTTON_POSITIVE));
		assertEquals("Cancel", button(DialogInterface.BUTTON_NEGATIVE));
		// It says less than it has.
		Songs.size = null;
		choose("Night drive.wav", new byte[(15 << 20) + 1]);
		assertTrue(asked(), asked().contains("It has more than 15 MB, which " +
				"is the most that fits into a shader. Made smaller"));

		// Too large and too long is too long.
		SmallerSongTest.phone(7084);
		Songs.size = 39L << 20;
		choose("Summer mix.wav", new byte[]{0});
		assertEquals("Summer mix.wav is too long\nIt runs 1:58:04, at most " +
				"15 minutes fit into a shader.\n", asked());
		assertEquals("Use the first 15 minutes",
				button(DialogInterface.BUTTON_POSITIVE));
		micros = 7084 * 1000000L;
		Songs.size = 0L;
		choose("Summer mix.wav", new byte[]{0});
		assertTrue(asked(), asked().contains("It runs 1:58:04"));

		press(DialogInterface.BUTTON_NEGATIVE);
		assertFalse(page.get().isFinishing());
		assertEquals(SHADER, text());
		unplayable = true;
		choose("odd.wma", new byte[]{0});
		assertTrue(said(page.get().getWindow().getDecorView()).contains(
				"This phone cannot play odd.wma\nChoose another"));
		assertEquals(0, library.listFiles((folder, name) ->
				!name.endsWith(".frag") && !name.startsWith(".")).length);
	}

	@Test
	@Config(shadows = SmallerSongTest.Extractor.class)
	public void whatIsMadeSmallerGoesBesideTheShaderLikeAnySong()
			throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		choose("Night drive.wav", new byte[]{0});
		press(DialogInterface.BUTTON_POSITIVE);
		answered();
		lineSays("#pragma se sound \"Night drive.m4a\"");
		assertTrue(new File(library, "Night drive.m4a").length() > 0);
		assertNothingIsLeftOfTheMaking();
		editor().undo();
		work();
		assertEquals(SHADER, text());
		// The same bytes are used again.
		choose("Night drive.wav", new byte[]{0});
		press(DialogInterface.BUTTON_POSITIVE);
		answered();
		lineSays("#pragma se sound \"Night drive.m4a\"");
		assertFalse(new File(library, "Night drive 2.m4a").exists());
	}

	@Test
	@Config(shadows = SmallerSongTest.Extractor.class)
	public void aTurnWhileItIsMadeShowsTheWaitAgainAndCancelClosesAtOnce()
			throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		choose("Night drive.wav", new byte[]{0});
		// The provider does not answer.
		Songs.waits = new CountDownLatch(1);
		press(DialogInterface.BUTTON_POSITIVE);
		page.recreate();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		AlertDialog wait = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(wait.isShowing());
		assertTrue(said(wait.getWindow().getDecorView()).contains(
				"Making it smaller… 0%"));
		Object job = job();
		wait.cancel();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertFalse(wait.isShowing());
		assertTrue(ReflectionHelpers.<CancellationSignal>getField(job,
				"cancel").isCanceled());
		Songs.waits.countDown();
		Screens.until("the end of the making", () ->
				(boolean) ReflectionHelpers.getField(job, "done"));
		work();
		assertFalse(new File(library, "Night drive.m4a").exists());
		assertNothingIsLeftOfTheMaking();
	}

	@Test
	// The shadow has the constructor of this Android alone.
	@Config(sdk = 35, shadows = {SmallerSongTest.Extractor.class,
			SmallerSongTest.NoEncoder.class})
	public void whatCannotBeMadeIsSaidWithChooseAnother() throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		choose("Night drive.wav", new byte[]{0});
		SmallerSongTest.NoEncoder.why =
				new IllegalArgumentException("NAME_NOT_FOUND");
		press(DialogInterface.BUTTON_POSITIVE);
		answered();
		assertTrue(said(page.get().getWindow().getDecorView()), said(page.get()
				.getWindow().getDecorView()).contains("This phone cannot make " +
				"a song smaller; save it as MP3 or M4A on another device\n" +
				"Choose another"));
		assertFalse(page.get().isFinishing());
		assertEquals(SHADER, text());
		assertNothingIsLeftOfTheMaking();
	}

	@Test
	@Config(sdk = 35, shadows = SmallerSongTest.Extractor.class)
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void theLongButtonIsWholeAtLargeText() throws Exception {
		open("Meins.frag", SHADER);
		RuntimeEnvironment.setFontScale(2f);
		SmallerSongTest.phone(7084);
		Songs.size = 39L << 20;
		choose("Summer mix.wav", new byte[]{0});
		View view = ShadowDialog.getLatestDialog().getWindow().getDecorView();
		view.measure(View.MeasureSpec.makeMeasureSpec(360,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				1000, View.MeasureSpec.AT_MOST));
		view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
		TextView button = ((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(DialogInterface.BUTTON_POSITIVE);
		for (int i = 0; i < button.getLineCount(); ++i) {
			assertEquals(0, button.getLayout().getEllipsisCount(i));
		}
	}

	// The muxer writes the second of the making into the file.
	@Test
	@Config(sdk = 35, shadows = {SmallerSongTest.Extractor.class,
			Dated.class})
	public void theSameSongMadeTwiceIsOneFile() throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		for (int i = 0; i < 2; ++i) {
			choose("Night drive.wav", new byte[]{0});
			press(DialogInterface.BUTTON_POSITIVE);
			answered();
			work();
		}
		assertEquals("[Night drive.m4a]", Arrays.toString(
				library.list((folder, name) -> name.endsWith(".m4a"))));
		byte[] made = Files.readAllBytes(
				new File(library, "Night drive.m4a").toPath());
		assertArrayEquals(Dated.boxes(0), Arrays.copyOf(made,
				Dated.boxes(0).length));
	}

	@Test
	@Config(sdk = 35, shadows = SmallerSongTest.Extractor.class)
	public void thePerCentLeavesTheWindowsTitleAlone() throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(2);
		Songs.size = 39L << 20;
		AlertDialog wait = waitFor("Night drive.wav");
		Object title = windowTitle(wait);
		MutableLiveData<Integer> percent = ReflectionHelpers.getField(job(),
				"percent");
		percent.setValue(7);
		assertEquals(title, windowTitle(wait));
		assertEquals("Making it smaller… 7%", shown(wait));
		wait.cancel();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	@Config(sdk = 35, shadows = SmallerSongTest.Extractor.class)
	public void theFirstMinutesAreTakenAndNotCalledSmaller()
			throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(7084);
		Songs.size = 39L << 20;
		AlertDialog wait = waitFor("Summer mix.wav");
		assertEquals("Taking the first 15 minutes… 0%", shown(wait));
		wait.cancel();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	// Nothing can be made of what only streams, but why it was to be made is
	// still true.
	@Test
	@Config(sdk = 35, shadows = {SmallerSongTest.Extractor.class,
			Pipe.class})
	public void aProviderThatOnlyStreamsIsToldWhatDoesNotFit()
			throws Exception {
		open("Meins.frag", SHADER);
		SmallerSongTest.phone(200);
		Songs.size = 39L << 20;
		choose("Night drive.wav", new byte[]{0});
		assertPageSays("Night drive.wav is larger than 15 MB, which is the " +
				"most a sound file may have\nChoose another");
		micros = 7084 * 1000000L;
		Songs.size = 0L;
		choose("Summer mix.mp3", new byte[]{0});
		assertPageSays("Summer mix.mp3 is longer than 15 minutes, which is " +
				"the most a sound file may last\nChoose another");
	}

	/** As the system answers for a pipe. */
	@Implements(AssetFileDescriptor.class)
	public static class Pipe {
		@Implementation
		protected long getLength() {
			return -1;
		}
	}

	/** Writes what MPEG4Writer says of the time, in front of the sound. */
	@Implements(MediaMuxer.class)
	public static class Dated extends ShadowMediaMuxer {
		private static int second;
		@RealObject
		private MediaMuxer muxer;

		@Implementation
		protected void start() {
			Shadow.directlyOn(muxer, MediaMuxer.class, "start");
			var info = new MediaCodec.BufferInfo();
			byte[] boxes = boxes(++second);
			info.set(0, boxes.length, 0, 0);
			muxer.writeSampleData(0, ByteBuffer.wrap(boxes), info);
		}

		static byte[] boxes(int time) {
			return box("moov", box("mvhd", times(0, time)), box("trak",
					box("tkhd", times(0, time)), box("mdia",
							box("mdhd", times(1, time)))));
		}

		// Version and flags, made, changed, and what stays.
		private static byte[] times(int version, int time) {
			var bytes = ByteBuffer.allocate(version == 1 ? 24 : 16)
					.putInt(version << 24);
			if (version == 1) {
				bytes.putLong(time).putLong(time);
			} else {
				bytes.putInt(time).putInt(time);
			}
			return bytes.putInt(1000).array();
		}

		private static byte[] box(String name, byte[]... contents) {
			int size = 8;
			for (byte[] content : contents) {
				size += content.length;
			}
			var box = ByteBuffer.allocate(size).putInt(size)
					.put(name.getBytes(StandardCharsets.US_ASCII));
			for (byte[] content : contents) {
				box.put(content);
			}
			return box.array();
		}
	}

	private AlertDialog waitFor(String name) throws IOException {
		choose(name, new byte[]{0});
		// The provider does not answer.
		Songs.waits = new CountDownLatch(1);
		press(DialogInterface.BUTTON_POSITIVE);
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private static Object windowTitle(AlertDialog dialog) {
		return String.valueOf((Object) ReflectionHelpers.getField(
				dialog.getWindow().getAttributes(), "accessibilityTitle"));
	}

	private static String shown(AlertDialog dialog) {
		return ((TextView) dialog.findViewById(
				androidx.appcompat.R.id.alertTitle)).getText().toString();
	}

	private void assertPageSays(String words) {
		String all = said(page.get().getWindow().getDecorView());
		assertTrue(all, all.contains(words));
	}

	private Object job() {
		return ReflectionHelpers.<LiveData<?>>getField(
				new ViewModelProvider(page.get()).get(
						ChoosingSong.State.class), "job").getValue();
	}

	private void assertNothingIsLeftOfTheMaking() {
		File[] left = new File(screen.getFilesDir(), "film").listFiles();
		assertTrue(Arrays.toString(left), left == null || left.length == 0);
	}

	private static String button(int which) {
		return ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(which)
				.getText().toString();
	}

	private static void press(int which) {
		((AlertDialog) ShadowDialog.getLatestDialog()).getButton(which)
				.performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void aTurnWhileItIsReadLosesNothingAndCancelLeavesNothing()
			throws Exception {
		open("Meins.frag", SHADER);
		Songs.waits = new CountDownLatch(1);
		pick("a.mp3", new byte[]{0, 1});
		page.recreate();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		assertTrue(ShadowDialog.getLatestDialog().isShowing());
		Songs.waits.countDown();
		answered();
		lineSays("#pragma se sound \"a.mp3\"");

		Songs.waits = new CountDownLatch(1);
		pick("b.mp3", new byte[]{0, 2});
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		Object job = ReflectionHelpers.<LiveData<?>>getField(
				new ViewModelProvider(page.get()).get(
						ChoosingSong.State.class), "job").getValue();
		ShadowDialog.getLatestDialog().cancel();
		// The dialog tells it by a message.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		// At once: a read that ends now is not written any more.
		assertTrue(ReflectionHelpers.<CancellationSignal>getField(job,
				"cancel").isCanceled());
		Songs.waits.countDown();
		Screens.until("the end of the read", () ->
				(boolean) ReflectionHelpers.getField(job, "done"));
		work();
		assertFalse(ShadowDialog.getLatestDialog().isShowing());
		assertFalse(page.get().isFinishing());
		assertFalse(new File(library, "b.mp3").exists());
	}

	@Test
	public void aSongAShaderDoesNotHearIsSaid() throws Exception {
		open("Meins.frag", "uniform float micAmplitude;\n" + SHADER.replace(
				"vec4(time)", "vec4(micAmplitude)"));
		Screens.until("a build", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			var build = ReflectionHelpers.<ProjectFileManager>getField(
					library(), "files").build();
			return build != null && build.preparation() != null &&
					build.preparation().plan() != null;
		});
		choose("Night drive.mp3", new byte[]{0});
		Screens.until("why", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return said().contains("Meins.frag listens to the microphone, " +
					"not to Night drive");
		});
	}

	// Of the songs that are opened, as no codec runs here.
	private long micros = 1000000;
	private boolean unplayable;

	@Before
	public void songs() {
		ChoosingSong.opener = file -> {
			if (unplayable) {
				throw new Song.Unplayable("wma", null);
			}
			return new Song() {
				@Override
				public long micros() {
					return micros;
				}

				@Override
				public void seek(long micros) {
				}

				@Override
				public Piece read() {
					return Piece.END;
				}

				@Override
				public void close() {
				}
			};
		};
		Songs.size = 0L;
		Songs.waits = new CountDownLatch(0);
		ProviderInfo provider = new ProviderInfo();
		provider.authority = "de.markusfisch.test.songs";
		Robolectric.buildContentProvider(Songs.class).create(provider);
	}

	@After
	public void noSongs() {
		ShadowMediaCodec.clearCodecs();
		Songs.waits.countDown();
		ChoosingSong.opener = SongDecoder::open;
	}

	/** Another app's one song. */
	public static final class Songs extends ContentProvider {
		private static String name;
		private static File file;
		// As it says it, or null.
		private static Long size;
		private static volatile CountDownLatch waits;

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection,
				String[] arguments, String order) {
			MatrixCursor cursor = new MatrixCursor(projection);
			cursor.addRow(new Object[]{projection[0].equals(
					OpenableColumns.SIZE) ? size : name});
			return cursor;
		}

		@Override
		public ParcelFileDescriptor openFile(Uri uri, String mode)
				throws FileNotFoundException {
			CountDownLatch waits = Songs.waits;
			try {
				waits.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return ParcelFileDescriptor.open(file,
					ParcelFileDescriptor.MODE_READ_ONLY);
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] arguments) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection,
				String[] arguments) {
			return 0;
		}
	}

	// A tap on the row, and the song called name chosen from Android's list.
	private void pick(String name, byte[] bytes) throws IOException {
		Songs.name = name;
		Songs.file = File.createTempFile("song", null);
		Songs.file.deleteOnExit();
		Files.write(Songs.file.toPath(), bytes);
		ListView list = soundPage();
		int at = row(list, "ong…");
		list.performItemClick(null, at, 0);
		ShadowActivity.IntentForResult picker = Shadows.shadowOf(page.get())
				.getNextStartedActivityForResult();
		assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());
		Shadows.shadowOf(page.get()).receiveResult(picker.intent,
				Activity.RESULT_OK, new Intent().setData(Uri.parse(
						"content://de.markusfisch.test.songs/1")));
	}

	private void choose(String name, byte[] bytes) throws IOException {
		pick(name, bytes);
		answered();
	}

	// The page is over with a song, or says why not.
	private void answered() {
		Screens.until("an answer", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			ChoosingSong.State state = new ViewModelProvider(page.get())
					.get(ChoosingSong.State.class);
			return state.isAnswered();
		});
		if (page.get().isFinishing()) {
			ShadowActivity shadow = Shadows.shadowOf(page.get());
			Shadows.shadowOf(screen).receiveResult(request.intent,
					shadow.getResultCode(), shadow.getResultIntent());
			work();
		}
	}

	private String asked() {
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
		TextView why = dialog.findViewById(android.R.id.message);
		return title.getText() + "\n" + why.getText() + "\n";
	}

	private void lineSays(String line) {
		Screens.until(line, () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return text().contains(line);
		});
	}

	private String read(String path) throws IOException {
		return new String(Files.readAllBytes(
				new File(library, path).toPath()), StandardCharsets.UTF_8);
	}

	private void until(String path) {
		Screens.until(path, () -> open() != null &&
				open().getPath().equals(ProjectPath.of(path)));
		work();
	}

	private void show(String path, String text) throws IOException {
		file(path, text, 0);
		openFile(ProjectPath.of(path));
	}

	private void open(String path, String text) throws IOException {
		start();
		show(path, text);
	}

	private void openFile(ProjectPath path) {
		openFile(new Projects(screen).libraryKey(), path);
	}

	private void openFile(String key, ProjectPath path) {
		drawer.openFile(key, path, null);
		Screens.until(path + " open", () -> open() != null &&
				open().getProject().id().equals(key) &&
				open().getPath().equals(path));
		work();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen, "screen");
	}

	private ProjectFile open() {
		return ReflectionHelpers.<Object>getField(library(), "open")
				instanceof ProjectFile file ? file : null;
	}

	private EditorFragment editor() {
		return ReflectionHelpers.getField(library(), "editorFragment");
	}

	private String text() {
		return editor().getText();
	}

	// Done between the answer and what it starts.
	private Runnable meanwhile = () -> {
	};
	private ShadowActivity.IntentForResult request;
	private ActivityController<AddUniformActivity> page;

	// The page Sound, the last, as Add to shader opens it.
	private ListView soundPage() {
		((ShaderScreen) library()).addUniform();
		request = Shadows.shadowOf(screen).getNextStartedActivityForResult();
		page = screens.build(AddUniformActivity.class, request.intent).setup();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		ViewPager2 pager = page.get().findViewById(R.id.pager);
		pager.setCurrentItem(pager.getAdapter().getItemCount() - 1, false);
		ListView[] list = {null};
		Screens.until("the page Sound", () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			list[0] = list(page.get().findViewById(android.R.id.content));
			return list[0] != null;
		});
		return list[0];
	}

	// The row of the page Sound that holds name, tapped.
	private void tapRow(String name) {
		ListView list = soundPage();
		list.performItemClick(null, row(list, name), 0);
		assertTrue(page.get().isFinishing());
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		Shadows.shadowOf(screen).receiveResult(request.intent,
				shadow.getResultCode(), shadow.getResultIntent());
		meanwhile.run();
		work();
	}

	private static int row(ListView list, String name) {
		int[] at = {-1};
		Screens.until("the row " + name, () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Adapter adapter = list.getAdapter();
			for (int i = 0; adapter != null && i < adapter.getCount(); ++i) {
				if (said(adapter.getView(i, null, list)).contains(name)) {
					at[0] = i;
					return true;
				}
			}
			return false;
		});
		return at[0];
	}

	private static ListView list(View view) {
		if (view instanceof ListView list) {
			return list.getAdapter() != null && view.isShown() ? list : null;
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView found = list(group.getChildAt(i));
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private String said() {
		return said(screen.getWindow().getDecorView());
	}

	private static String said(View view) {
		StringBuilder said = new StringBuilder();
		if (view instanceof TextView text) {
			said.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				said.append(said(group.getChildAt(i)));
			}
		}
		return said.toString();
	}
}
