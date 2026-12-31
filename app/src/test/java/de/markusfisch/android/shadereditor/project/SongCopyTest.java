package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.os.CancellationSignal;
import android.provider.DocumentsContract;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;

// A song copied into a folder of Android's picker.
@RunWith(RobolectricTestRunner.class)
public class SongCopyTest {
	private final FakeDocuments documents = new FakeDocuments();
	private final SafProjectFiles files = new SafProjectFiles(documents,
			documents.root.id, true);

	@Test
	public void aSongAppearsWholeOrNotAtAll() {
		// As a process left it that ended.
		documents.put(".shadereditor-deleted-unfinished", "half");
		var cancel = new CancellationSignal();
		assertEquals(ProjectPath.of("a.mp3"), place("a.mp3", "x", cancel));
		assertEquals("x", text("a.mp3"));
		assertEquals(ProjectPath.of("a.mp3"), place("a.mp3", "x", cancel));
		assertEquals(ProjectPath.of("a 2.mp3"), place("a.mp3", "y", cancel));
		assertEquals(2, documents.children(documents.root).size());
		documents.failRename = 1;
		assertNull(place("b.mp3", "z", cancel));
		cancel.cancel();
		assertNull(place("b.mp3", "z", cancel));
		assertEquals(2, documents.children(documents.root).size());
	}

	@Test
	public void aSongComesAlsoWhereNothingIsRenamed() {
		documents.fileFlags &=
				~DocumentsContract.Document.FLAG_SUPPORTS_RENAME;
		assertEquals(ProjectPath.of("a.mp3"), place("a.mp3", "x",
				new CancellationSignal()));
		assertEquals("x", text("a.mp3"));
		assertEquals(1, documents.children(documents.root).size());
	}

	private ProjectPath place(String name, String text,
			CancellationSignal cancel) {
		return AppTextures.place(files, "", name, text.getBytes(StandardCharsets.UTF_8), cancel)
				.path();
	}

	private String text(String name) {
		return new String(((ProjectFiles.Content) files.read(
				ProjectPath.of(name))).bytes(), StandardCharsets.UTF_8);
	}
}
