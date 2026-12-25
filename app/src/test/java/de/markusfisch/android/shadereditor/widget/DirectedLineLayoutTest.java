package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Motion;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.syntax.PlainSyntax;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// Marks in lines of two directions stand where the platform's selection does.
// Android 15 alone: without native graphics, as for Android 6, Robolectric
// gives text no width.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DirectedLineLayoutTest {
	private static final int WIDTH = 360;
	private static final String EMOJI = "\uD83D\uDE00";
	private static final String SHALOM = "שלום";
	private static final String OLAM = "עולם";

	@Rule
	public final Screens screens = new Screens();

	private FrameLayout content;
	private Document document;
	private CodeView view;

	@Before
	public void screen() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		controller.windowFocusChanged(true);
		content = new FrameLayout(activity);
		view = new CodeView(activity);
		content.addView(view);
		activity.setContentView(content);
	}

	private LineLayout show(String text, Syntax syntax, int width) {
		document = new Document(Text.of(text));
		view.setDocument(document, new LineStyles(document, syntax,
				LineStyles.BUDGET), null);
		content.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(600,
						View.MeasureSpec.EXACTLY));
		content.layout(0, 0, width, 600);
		view.requestFocus();
		return view.layoutOf(0);
	}

	private Bitmap draw() {
		Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(),
				Bitmap.Config.ARGB_8888);
		content.draw(new Canvas(bitmap));
		return bitmap;
	}

	// What the platform selects from from to to in a row, as pairs of left
	// and right, without what it adds up to the edges of the layout.
	private static List<float[]> selected(LineLayout line, int row, int from,
			int to) {
		android.text.Layout layout = ((DirectedLineLayout) line).layout;
		int start = Math.max(from, layout.getLineStart(row));
		int end = Math.min(to, layout.getLineEnd(row));
		float low = Math.max(0, layout.getLineLeft(row));
		float high = Math.min(layout.getWidth(), layout.getLineRight(row));
		List<float[]> spans = new ArrayList<>();
		if (start < end) {
			layout.getSelectionPath(start, end, new Path() {
				@Override
				public void addRect(float left, float top, float right,
						float bottom, Direction direction) {
					float a = Math.max(low, Math.min(left, right));
					float b = Math.min(high, Math.max(left, right));
					if (a < b && top == layout.getLineTop(row)) {
						spans.add(new float[]{a, b});
					}
				}
			});
		}
		return spans;
	}

	// Whether the pixel at x is marked; null at the edge of a mark.
	private static Boolean isIn(List<float[]> spans, float x) {
		boolean in = false;
		for (float[] span : spans) {
			if (Math.abs(x - span[0]) < 1 || Math.abs(x - span[1]) < 1) {
				return null;
			}
			in |= x > span[0] && x < span[1];
		}
		return in;
	}

	@Test
	public void eachRangeIsMarkedAsThePlatformSelectsIt() {
		String[] words = {SHALOM, OLAM, "wow", "hel", "12", "3.5", EMOJI,
				"a", "ש", "(", ")", "-", "e\u0301", "**b**"};
		Random random = new Random(1520);
		int gaps = 0;
		for (int round = 0; round < 24; ++round) {
			StringBuilder s = new StringBuilder(round % 2 == 0 ? OLAM : "in");
			while (s.length() < 32) {
				s.append(random.nextInt(4) == 0 ? "" : " ")
						.append(words[random.nextInt(words.length)]);
			}
			LineLayout line = show(s.toString(), round % 3 == 2
					? PlainSyntax.INSTANCE : MarkdownSyntax.INSTANCE,
					140 + random.nextInt(200));
			int width = (int) Math.ceil(line.width()) + 2;
			Bitmap bitmap = Bitmap.createBitmap(width, line.height(),
					Bitmap.Config.ARGB_8888);
			Canvas canvas = new Canvas(bitmap);
			Paint paint = new Paint();
			paint.setColor(0xff0000ff);
			int[] pixels = new int[width];
			for (int from = 0; from < s.length(); ++from) {
				for (int to = from + 1; to <= s.length(); ++to) {
					bitmap.eraseColor(0);
					line.eachPart(canvas, from, to, (left, top, right,
							bottom) -> canvas.drawRect(left, bottom - 3,
							right, bottom, paint));
					for (int row = 0; row < line.rows(); ++row) {
						List<float[]> spans = selected(line, row, from, to);
						gaps += spans.size() > 1 ? 1 : 0;
						bitmap.getPixels(pixels, 0, width, 0,
								line.rowTop(row + 1) - 2, width, 1);
						for (int x = 0; x < width; ++x) {
							Boolean in = isIn(spans, x + .5f);
							if (in != null && in != (pixels[x] != 0)) {
								throw new AssertionError("\"" + s + "\" " +
										from + " to " + to + ", row " + row +
										", x " + x + ": " + !in);
							}
						}
					}
				}
			}
		}
		assertTrue(gaps > 1000);
	}

	private void assertUnderlined(String text, String composed,
			Syntax syntax) {
		LineLayout line = show(text, syntax, WIDTH);
		int from = text.lastIndexOf(composed);
		int to = from + composed.length();
		Bitmap before = draw();
		view.setComposingRegion(from, to);
		Bitmap after = draw();
		float left = view.textLeft(1);
		int ground = before.getPixel(WIDTH - 1, 599);
		int marked = 0;
		for (int row = 0; row < line.rows(); ++row) {
			List<float[]> spans = selected(line, row, from, to);
			int y = (int) view.lineTop(0) + line.rowTop(row + 1) - 1;
			for (int x = (int) left + 1; x < WIDTH; ++x) {
				Boolean in = isIn(spans, x + .5f - left);
				String at = text + ", row " + row + ", x " + x;
				if (in == null) {
					continue;
				}
				if (in) {
					++marked;
					assertNotEquals(at, ground, after.getPixel(x, y));
				} else {
					assertEquals(at, before.getPixel(x, y),
							after.getPixel(x, y));
				}
			}
		}
		assertTrue(marked > 3);
	}

	@Test
	public void whatComposesIsUnderlinedWhereItStands() {
		String hebrew = SHALOM + " " + OLAM + " ";
		for (Syntax syntax : new Syntax[]{MarkdownSyntax.INSTANCE,
				PlainSyntax.INSTANCE}) {
			assertUnderlined(hebrew + "wow hel", "hel", syntax);
			assertUnderlined(hebrew + "wow hel", "wow", syntax);
			assertUnderlined(hebrew + "one wow hel", "wow", syntax);
			assertUnderlined(hebrew + "one wow hel " + OLAM, "hel", syntax);
			assertUnderlined(hebrew + "wow 12 " + OLAM + " 34", "12", syntax);
			assertUnderlined(hebrew + "12 34 " + OLAM, "34", syntax);
			assertUnderlined("one " + hebrew + "two", OLAM, syntax);
			assertUnderlined("one " + SHALOM + " 12 two", "12", syntax);
			assertUnderlined(hebrew + "wow " + EMOJI + " hel", "hel", syntax);
			assertUnderlined(hebrew + "wow hel", OLAM + " wow", syntax);
		}
		String across = "wow hello world and all";
		assertUnderlined((hebrew + "is ").repeat(4) + across, across,
				MarkdownSyntax.INSTANCE);
		assertTrue(view.layoutOf(0).rows() > 1);
	}

	// The handles stand beside the first and the last character.
	@Test
	public void aSelectionEndsBesideItsCharacters() {
		String text = OLAM + " wow hel " + SHALOM;
		LineLayout line = show(text, MarkdownSyntax.INSTANCE, WIDTH);
		float[] span = new float[2];
		int hel = text.indexOf("hel");
		line.spanOf(hel, hel + 3, span);
		assertTrue(span[0] < span[1]);
		assertEquals(span[0], line.startOf(hel), 0);
		assertEquals(span[1], line.endOf(hel + 3), 0);
		int wow = text.indexOf("wow");
		line.spanOf(wow, wow + 3, span);
		assertEquals(span[0], line.startOf(wow), 0);
		assertEquals(span[1], line.endOf(wow + 3), 0);
		line.spanOf(0, OLAM.length(), span);
		assertEquals(span[1], line.startOf(0), 0);
		assertEquals(span[0], line.endOf(OLAM.length()), 0);
	}

	private void touch(int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	@Test
	@Config(shadows = RenderedDocsTest.NoMagnifier.class)
	public void takingAHandleLeavesTheSelection() {
		String text = OLAM + " wow hel";
		show(text, MarkdownSyntax.INSTANCE, WIDTH);
		// The window lays it out in its own size.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		LineLayout line = view.layoutOf(0);
		int hel = text.indexOf("hel");
		float[] span = new float[2];
		line.spanOf(hel, hel + 3, span);
		float left = view.textLeft(1);
		touch(MotionEvent.ACTION_DOWN, left + (span[0] + span[1]) / 2,
				view.lineTop(0) + 5);
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
				ViewConfiguration.getLongPressTimeout() + 200));
		touch(MotionEvent.ACTION_UP, left + (span[0] + span[1]) / 2,
				view.lineTop(0) + 5);
		assertEquals(hel, document.selection().start());
		assertEquals(hel + 3, document.selection().end());
		draw();
		SelectionHandles handles = ReflectionHelpers.getField(view, "handles");
		assertEquals(left + span[0], handles.x(SelectionHandles.START), 0);
		assertEquals(left + span[1], handles.x(SelectionHandles.END), 0);
		float x = handles.x(SelectionHandles.END) + 4;
		float y = handles.y(SelectionHandles.END) + 8;
		touch(MotionEvent.ACTION_DOWN, x, y);
		touch(MotionEvent.ACTION_MOVE, x, y + 1);
		assertEquals(hel + 3, document.selection().end());
		// Back over the word the end only goes back, and stays in it.
		int end = hel + 3;
		for (float to = x; to > left + span[0] + 6; --to) {
			touch(MotionEvent.ACTION_MOVE, to, y);
			int now = document.selection().end();
			assertTrue("at " + to + ": " + now, now <= end && now > hel);
			end = now;
		}
		assertEquals(hel, document.selection().start());
		assertEquals(hel + 1, end, 1);
		touch(MotionEvent.ACTION_UP, x, y);
	}

	@Test
	public void aServiceFindsEachCharacterWhereItStands() {
		String text = SHALOM + " wow 12 " + OLAM + " hel";
		LineLayout line = show(text, MarkdownSyntax.INSTANCE, WIDTH);
		RectF[] bounds = new RectF[text.length()];
		view.characterBounds(0, bounds);
		float[] lefts = new float[bounds.length];
		float width = 0;
		for (int i = 0; i < bounds.length; ++i) {
			assertTrue("at " + i, bounds[i].width() > 0);
			lefts[i] = bounds[i].left;
			width += bounds[i].width();
		}
		Arrays.sort(lefts);
		for (int i = 1; i < lefts.length; ++i) {
			assertTrue(lefts[i] > lefts[i - 1]);
		}
		float[] all = new float[2];
		line.spanOf(0, text.length(), all);
		assertEquals(all[1] - all[0], width, .1);
	}

	// Android 6 can answer a tap with a place inside an emoji.
	@Test
	public void aTapFindsTheNearerEndOfAnEmojiFromRightToLeft() {
		String text = SHALOM + EMOJI + OLAM;
		LineLayout line = show(text, MarkdownSyntax.INSTANCE, WIDTH);
		int at = SHALOM.length();
		assertTrue(line.xOf(at) > line.xOf(at + 2));
		for (int end : new int[]{at, at + 2}) {
			float x = line.xOf(end) + (end == at ? -1 : 1);
			assertEquals(end, new TouchSelection(new Motion()).offsetAt(
					document.text(), 0, x, new TouchSelection.Line() {
						@Override
						public float xOf(int offset) {
							return line.xOf(offset);
						}

						@Override
						public int offsetAt(float x) {
							return at + 1;
						}
					}));
		}
	}
}
