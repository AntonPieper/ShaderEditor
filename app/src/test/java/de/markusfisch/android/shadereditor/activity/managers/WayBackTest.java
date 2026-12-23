package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Iterator;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class WayBackTest {
	private static final ProjectPath MAIN = ProjectPath.parse("main.frag")
			.value();
	private final Object screen = new Object();

	@Test
	public void goesBackOnePlaceAtATime() {
		Document document = new Document(Text.of("a\nb\nc\n"));
		WayBack way = new WayBack();
		way.push(screen, MAIN, MAIN, document, 0, null);
		way.push(screen, MAIN, MAIN, document, 4, null);
		assertEquals(4, top(way, screen).offset);
		way.remove(top(way, screen));
		assertEquals(0, top(way, screen).offset);
		way.remove(top(way, screen));
		assertNull(top(way, screen));
	}

	@Test
	public void aPlaceMovesWithEditsAboveAndGoesWithItsText() {
		Document document = new Document(Text.of("one\ntwo\nthree\n"));
		WayBack way = new WayBack();
		way.push(screen, MAIN, MAIN, document, 5, null);
		document.replace(0, 0, Text.of("zero\n"));
		assertEquals(10, top(way, screen).offset);
		// Text after it changes nothing; text around it drops it.
		document.replace(14, 14, Text.of("!"));
		assertEquals(10, top(way, screen).offset);
		document.replace(9, 12, Text.of(""));
		assertNull(top(way, screen));
	}

	@Test
	public void keepsTheLastTwentyAndForgetsWhatAnotherScreenLeft() {
		Document document = new Document(Text.of("x"));
		WayBack way = new WayBack();
		Runnable uses = () -> {
		};
		for (int i = 0; i < WayBack.MOST + 5; ++i) {
			way.push(screen, MAIN, MAIN, document, 0, uses);
		}
		int count = 0;
		for (; top(way, screen) != null; way.remove(top(way, screen))) {
			++count;
		}
		assertEquals(WayBack.MOST, count);
		way.push(screen, MAIN, MAIN, document, 0, uses);
		assertSame(uses, top(way, screen).then);
		assertNull(top(way, new Object()).then);
	}

	@Test
	public void aReloadDropsThePlacesOfItsDocument() {
		Document document = new Document(Text.of("a\nb\n"));
		WayBack way = new WayBack();
		way.push(screen, MAIN, MAIN, document, 0, null);
		document.replace(0, document.text().length(), Text.of("a\nb\nc\n"));
		assertNull(top(way, screen));
	}

	@Test
	public void aPlaceDroppedByAnEditStopsListening() throws Exception {
		Document document = new Document(Text.of("one\ntwo\nthree\n"));
		WayBack way = new WayBack();
		way.push(screen, MAIN, MAIN, document, 5, null);
		assertEquals(1, listeners(document));
		document.replace(4, 8, Text.of(""));
		assertNull(top(way, screen));
		assertEquals(0, listeners(document));
	}

	// Document has no getter for its listeners, and a listener left behind
	// changes nothing a test could see but memory.
	private static int listeners(Document document) throws Exception {
		Field field = Document.class.getDeclaredField("listeners");
		field.setAccessible(true);
		return ((Object[]) field.get(document)).length;
	}

	private static WayBack.Place top(WayBack way, Object owner) {
		Iterator<WayBack.Place> places = way.fromTop(owner);
		return places.hasNext() ? places.next() : null;
	}
}
