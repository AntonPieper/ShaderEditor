package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.EdgeEffect;
import android.widget.EditText;
import android.widget.OverScroller;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.ActivityResultRegistry;
import androidx.activity.result.ActivityResultRegistryOwner;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.core.graphics.Insets;
import androidx.core.util.Supplier;
import androidx.core.view.SoftwareKeyboardControllerCompat;
import androidx.core.view.ViewConfigurationCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.AutoIndent;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.EditCommands;
import de.markusfisch.android.shadereditor.editor.KeyCommands;
import de.markusfisch.android.shadereditor.editor.LineTools;
import de.markusfisch.android.shadereditor.editor.KeyboardSession;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Motion;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Pages;
import de.markusfisch.android.shadereditor.editor.Rows;
import de.markusfisch.android.shadereditor.editor.Search;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.TextInput;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.resource.Resources;
import de.markusfisch.android.shadereditor.syntax.DocEdit;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// Shows a Document: the lines on screen in the colours of its LineStyles, their
// numbers in a gutter that stays when the text scrolls sideways, the marks of
// its LineMarks, the selection, the composing region and a blinking caret. It
// owns no text. Under the open line of the marks a row shows the messages of
// its errors; opening, closing or resizing it keeps the caret's line where it
// is on screen.
//
// The lines of a syntax that wraps, which is prose, take as many rows as they
// need (WrappedLineLayout), so a line's height is known once it was laid out.
// Those that come into view are, before the view is where it goes to
// (settle), and what was in view stays where it was.
//
// Keys become KeyCommands, and the soft keyboard edits through one TextInput
// per connection. Touch, handles, the floating toolbar, drag and drop and the
// mouse work as in the platform's text views; a tap inside the selection places
// the caret, as anywhere else, and a long press past the end of a line shows
// the toolbar for the caret.
//
// The view keeps the state of a touch, a drag and drop and the mouse itself
// (what it started as, where the pointer is, what it selected, whether it
// scrolls), as drawing, scrolling, focus, the toolbar and edits all read or
// reset it. What of it has a boundary of its own is outside: TouchSelection,
// which text a gesture selects, tested on its own; SelectionHandles,
// SelectionToolbar and DragMagnifier, one widget each. Moving more out would
// pass that state back and forth.
//
// From Android 10 on, a line's drawing is recorded once and replayed until its
// string or colours change; a frame records at most a third of the lines on
// screen and draws the others directly. The app runs from Android 6 on, so
// what later versions add is used behind version checks. Accessibility
// services see it as an EditText, through CodeAccessibility and AccessibleText.
public class CodeView extends View {
	public interface LookUp {
		boolean has(@NonNull String word);

		void lookUp(@NonNull String word);
	}

	/**
	 * What can be done with the name the caret rests in, by a key and
	 * TalkBack.
	 */
	public interface Names {
		/** The name the caret rests in, or null. */
		@Nullable
		String name();

		/** Whether the value of the name can be asked. */
		boolean offersValue();

		/** Whether a value is shown, of this name or another. */
		boolean showsValue();

		/** Show it under its line, or take away the one shown. */
		void value();

		/** Go where it is declared (F12, a click with Ctrl). */
		void definition();

		/** List its uses (Shift+F12), renaming at once (F2). */
		void uses(boolean rename);

		/** Whether it may be declared in the text: F12, a click with Ctrl. */
		boolean definable();

		/** Whether the caret rests on its declaration: Definition is Uses. */
		boolean onDeclaration();

		/** Whether its uses can be listed, and renamed there. */
		boolean listsUses();

		/** Whether nothing uses it, as the code shows in grey. */
		boolean unused();

		/** Take an unused one out; whether it can, without doing it for !now. */
		boolean remove(boolean now);

		/** Explain it (Ctrl+Q). */
		void lookUp();

		/**
		 * What describing the function is called that the selection is in,
		 * or whose name it is in when named: an id of R.id, 0 for none.
		 */
		int describes(boolean named);

		/** Describe it. */
		void describe(boolean named);

		/** Go back one place (Alt+Left); return whether there was one. */
		boolean back();

		/** What going back is called, "Back to line 25", or null. */
		@Nullable
		String wayBack();
	}

	/** Draws some lines its own way, by what they mean. */
	public interface Bands {
		/** Whether line shows as a band, without its text and number. */
		boolean covers(int line);

		/** The first line from line on that is not as any other, or -1. */
		int next(int line);

		/** Draw the ground of line, and all of it where it is a band. */
		void draw(@NonNull Canvas canvas, int line, boolean band,
				float left, float top, float right, float height);

		/** What a screen reader says of line beside its number, or null. */
		@Nullable
		String describe(int line);

		/**
		 * The words of line to be marked, each as its start and end in it,
		 * in their order, or null.
		 */
		@Nullable
		int[] words(int line);

		/** Mark one of them, from left to right of a line at 0. */
		void drawWord(@NonNull Canvas canvas, int line, float left,
				float right, float height);
	}

	public interface LineLink {
		// The name of the file line names, to be opened; null for none.
		@Nullable
		String name(int line);

		void open(int line);
	}

	// labels come longest first; the row shows the first that fits. When even
	// the last does not, its name from cutStart to cutEnd is cut in the middle;
	// -1 for a label that is never cut.
	public record Fix(@NonNull String spoken, @NonNull List<String> labels,
			int cutStart, int cutEnd) {
		@NonNull
		public static Fix of(@NonNull String label) {
			return new Fix(label, List.of(label), -1, -1);
		}

		@NonNull
		public static Fix of(@NonNull String spoken,
				@NonNull List<String> labels) {
			return new Fix(spoken, labels, -1, -1);
		}

		@NonNull
		public static Fix cutting(@NonNull String label, int start,
				int end) {
			return new Fix(label, List.of(label), start, end);
		}
	}

	// At most MAX_FIXES fixes for the messages of a line.
	public interface RowFix {
		// Empty for none.
		@NonNull
		List<Fix> fixes(int line, @NonNull List<String> messages);

		void apply(int line, @NonNull List<String> messages, int index);

		@NonNull
		default List<String> shown(int line, @NonNull List<String> messages) {
			return messages;
		}
	}

	public static final int MAX_FIXES = 3;
	// The most lines of what setSaid() shows.
	private static final int SAID_LINES = 16;

	private static final int[] NO_LINES = new int[0];

	// Its fixes are on fixLines lines of their own under the text; text from
	// hintFrom on is the hint of line hint. NONE while no row is open.
	private record Row(int line, @Nullable List<String> messages, int width,
			@NonNull String[] text, @NonNull List<MessageRow.Placed> fixes,
			int fixLines, int hint, int hintFrom) {
		static final Row NONE = new Row(-1, null, 0, new String[0],
				Collections.emptyList(), 0, -1, 0);

		// Its height: the padding, the lines of text, 4 dp, the lines of
		// fixes with a gap between them, the padding.
		int height(@NonNull CodeAppearance a) {
			return text.length * a.rowLineHeight + 2 * a.rowPaddingVertical +
					(fixLines > 0
							? a.fixInset + fixLines * a.fixHeight +
							(fixLines - 1) * a.fixLineGap
							: 0);
		}

		float fixTop(int line, @NonNull CodeAppearance a) {
			return a.rowPaddingVertical + text.length * a.rowLineHeight +
					a.fixInset + line * (a.fixHeight + a.fixLineGap);
		}
	}

	/** The input type of today's editor with native suggestions hidden. */
	public static final int INPUT_TYPE_NO_SUGGESTIONS = InputType.TYPE_NULL;
	// With native suggestions shown: unlike today's editor, which keeps
	// NO_SUGGESTIONS there, so the AOSP keyboard and Gboard offer none.
	public static final int INPUT_TYPE_TEXT = InputType.TYPE_CLASS_TEXT |
			InputType.TYPE_TEXT_FLAG_MULTI_LINE;

	private static final long BLINK = 500;
	// As the platform's insertion handle.
	private static final long CARET_HANDLE = 4000;
	// What the clipboard takes: a clip goes to the system, and from it
	// to every app that reads it, in binder transactions of at most
	// 1 MB, at up to two bytes a character.
	private static final int MAX_CLIP = 400_000;
	private static final String PROCESS_TEXT = "CodeView.processText";
	private static final int HORIZONTAL = 1;
	private static final int VERTICAL = 2;
	private static final int DRAG_WORDS = 1;
	private static final int DRAG_HANDLE = 2;
	private static final int DRAG_MOUSE = 3;
	// While text dragged by the system is over the view.
	private static final int DRAG_DROP = 4;
	private static final int DRAG_LINES = 5;
	// The longest selection Look up is offered for.
	private static final int MAX_WORD = 64;
	// How many characters wide what stands for folded lines is.
	private static final float CHIP = 2.6f;

	private final CodeAppearance appearance;
	private final LineGeometry lines = new LineGeometry();
	private final Paint fill = new Paint();
	private final Path wave = new Path();
	private final LineCache cache;
	private final char[] digits = new char[10];
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final DocumentWork work = new DocumentWork();
	private final CodeAccessibility accessibility = new CodeAccessibility(this);
	private final RenderedDocs docs;
	private final FunctionFolds folds;
	// How far docs, or lines that turned out higher or lower than thought,
	// moved the view during a fling, which knows nothing of it.
	private int flingShift;
	private boolean writesDocs;
	@Nullable
	private OnComment onComment;
	@Nullable
	private Runnable onLines;
	// What it heard last.
	@Nullable
	private Comment toldComment;
	private Supplier<List<String>> targets = List::of;
	// Whether a finger or a button of the mouse is down.
	private boolean held;
	// What a comment is for a keyboard.
	private static final int PROSE = InputType.TYPE_CLASS_TEXT |
			InputType.TYPE_TEXT_FLAG_MULTI_LINE |
			InputType.TYPE_TEXT_FLAG_AUTO_CORRECT |
			InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
	// Whether the keyboard was asked for prose last.
	private boolean heardAsProse;
	private final Runnable restart = this::restartInput;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			// A drag in progress goes on in the new text.
			touch.map(change);
			sidewaysAt = change.map(sidewaysAt);
			edited = true;
			markedLines = NO_LINES;
			if (lines.wrapped() != null) {
				lines.wrapped().change(change, document.text());
			}
			folds.changed(change, before);
			accessibility.changed(change, before);
			if (change.removed().lineCount() !=
					change.inserted().lineCount()) {
				// The gutter leaves out lines of pages and folded ones, and
				// the lines that wrap are not all of one height.
				gutterLast = -1;
			}
			invalidate();
		}

		@Override
		public void onUpdate() {
			docs.updated(edited);
			tellComment();
			if (!selecting && touched != null &&
					touched != document.selection()) {
				touched = null;
				toolbar.close();
			}
			if (bands != null) {
				// The caret's line has its number.
				gutterLast = -1;
			}
			// The gutter may be wider now.
			wrapAnew(getHeight());
			placeRow();
			edited = false;
			toolbar.moved();
			restartBlink();
			scrollInside(getScrollX(), getScrollY());
			accessibility.updated();
			invalidate();
		}
	};
	private String newShader;
	private final Runnable blink = this::blink;
	private final Runnable edgeScroll = this::edgeScroll;
	private final Runnable hideCaretHandle = () -> {
		caretHandle = false;
		invalidate();
	};
	private final SelectionHandles handles;
	private final TouchSelection touch = new TouchSelection(new Motion());
	private final KeyCommands.Clipboard clipboard =
			new KeyCommands.Clipboard() {
				@Override
				public Text read() {
					CharSequence clip = clipText();
					return clip != null ? Text.of(clip) : null;
				}

				@Override
				public boolean set(Text text, int start, int end) {
					ClipboardManager manager = clipboardManager();
					try {
						if (end - start <= MAX_CLIP) {
							String words = docs.copied(start, end);
							manager.setPrimaryClip(ClipData.newPlainText(null,
									words != null ? words
											: text.substring(start, end)));
							return true;
						}
					} catch (RuntimeException e) {
						// Too large after all.
					}
					Toast.makeText(getContext(), R.string.copy_failed,
							Toast.LENGTH_SHORT).show();
					return false;
				}
			};
	private final Pages pages = new Pages() {
		@Override
		public int beside(int head, int count, float x) {
			if (!docs.writes()) {
				return -1;
			}
			Text text = document.text();
			int n = text.lineOf(head);
			LineBlocks.Block doc = docs.hiding(n);
			int row = doc == null ? 0
					: RenderedDocs.page(doc).rowOf(head -
							text.lineStart(doc.from()));
			boolean met = doc != null;
			int step = count < 0 ? -1 : 1;
			for (int i = Math.abs(count); i > 0; --i) {
				if (doc != null && row + step >= 0 &&
						row + step < RenderedDocs.page(doc).rows()) {
					row += step;
					continue;
				}
				n = folds.over(doc == null ? n + step
						: step > 0 ? doc.to() + 1 : doc.from() - 1, step > 0);
				if (n < 0 || n >= text.lineCount()) {
					return !met ? -1 : n < 0 ? 0 : text.length();
				}
				doc = docs.hiding(n);
				if (doc != null) {
					met = true;
					row = step > 0 ? 0 : RenderedDocs.page(doc).rows() - 1;
				}
			}
			return !met ? -1 : doc != null
					? text.lineStart(doc.from()) +
							RenderedDocs.page(doc).caretIn(row, x)
					: touch.offsetAt(text, n, x, layoutOf(n));
		}

		@Override
		public int edge(int head, boolean end) {
			LineBlocks.Block doc = docs.hiding(document.text().lineOf(head));
			if (doc == null || !docs.writes() || head == 0 && !end) {
				return -1;
			}
			DocPage page = RenderedDocs.page(doc);
			int start = document.text().lineStart(doc.from());
			return start + page.edge(page.rowOf(head - start), end);
		}

		@Override
		public float x(int offset) {
			Text text = document.text();
			int n = text.lineOf(offset);
			LineBlocks.Block doc = docs.hiding(n);
			return doc != null ? RenderedDocs.page(doc)
					.xOf(offset - text.lineStart(doc.from()))
					: layoutOf(n).xOf(offset - text.lineStart(n));
		}

		@Override
		public int column(float x) {
			return Math.round(x / appearance.charWidth);
		}
	};
	private final Rows rows = new Rows() {
		@Override
		public int row(int offset, int count) {
			Text text = document.text();
			int n = text.lineOf(offset);
			int row = layoutOf(n).rowOf(offset - text.lineStart(n)) + count;
			while (row < 0) {
				if (--n < 0) {
					return -1;
				}
				row += layoutOf(n).rows();
			}
			for (int there; row >= (there = layoutOf(n).rows()); row -= there) {
				if (++n == text.lineCount()) {
					return -1;
				}
			}
			return text.lineStart(n) + layoutOf(n).rowStart(row);
		}

		@Override
		public float x(int offset) {
			Text text = document.text();
			int n = text.lineOf(offset);
			return layoutOf(n).xOf(offset - text.lineStart(n));
		}

		@Override
		public int at(int start, float x) {
			Text text = document.text();
			int n = text.lineOf(start);
			LineLayout layout = layoutOf(n);
			return touch.offsetAt(text, n, x, layout.row(layout.rowOf(
					start - text.lineStart(n))));
		}
	};
	private final SelectionToolbar toolbar = new SelectionToolbar(this);
	private final OverScroller scroller;
	private final GestureDetector gestures;
	private final int touchSlop;
	private final EdgeEffect edgeTop;
	private final EdgeEffect edgeBottom;
	private final EdgeEffect edgeLeft;
	private final EdgeEffect edgeRight;
	private Insets insets = Insets.NONE;
	// While another text was asked for, and whether something typed
	// meanwhile went nowhere.
	@Nullable
	private Runnable awaiting;
	private boolean dropped;
	// The insets given, and what a bar over the code takes at its bottom.
	private Insets given = Insets.NONE;
	private int cover;
	@Nullable
	private OnTap onTap;
	// Whether the last tap ended what taps were heard for: the double
	// tap it begins does nothing more.
	private boolean tapEnded;
	// What a touch, the mouse or a drop drags, 0 while no drag is in
	// progress; where it went down, whether it moved since, and where
	// the finger is.
	private int dragging;
	private float downX;
	private float downY;
	private boolean moved;
	private float dragX;
	private float dragY;
	private boolean edgeScrolling;
	// From the finger to the place a dragged handle points at.
	private float pointDx;
	private float pointDy;
	// The same after a tap on a page, whose word is elsewhere in the source:
	// for a double tap.
	private float tappedDx;
	// Whether that tap was on a page, and whether a drag of words waits for
	// the finger to leave the touch slop.
	private boolean tappedPage;
	private boolean dragWaits;
	// Under touch exploration a service sends its long press to the middle
	// of the view: a touch is moved to where the code was explored last, or
	// to the caret, by touchDx and touchDy.
	private float exploredX = Float.NaN;
	private float exploredY;
	private boolean keepsScrolled;
	private float touchDx;
	private float touchDy;
	private boolean caretHandle;
	// A DragMagnifier from Android 9 on, once something was dragged.
	private Object magnifier;
	// When and where the last mouse click was that may become a double
	// click.
	private long clicked;
	private float clickX;
	private float clickY;
	// The selection the last touch made, while it is the document's.
	private Document.Selection touched;
	private boolean selecting;
	// The selection, and whether it had handles, from before a drag of text
	// came over the view, while it is over it or may come back.
	private Document.Selection beforeDrag;
	private boolean handlesBeforeDrag;
	private int revisionBeforeDrag;
	// A request before the window has the focus is dropped.
	private boolean keyboardOnFocus;
	// At the first size; once there is one, when the view next gets lower: a
	// place put back had the caret in sight, and the keyboard may follow.
	private boolean caretIntoViewWhenLaidOut;
	// The least far the view was to the side since the user or a restore put
	// it there, while showing the caret holds it farther: where it goes back
	// to once the line that does is set in a page. -1 while none does.
	private int sidewaysBefore = -1;
	// An offset in that line, which follows the edits.
	private int sidewaysAt;
	private int[] scrollWhenLaidOut;
	// Where restoreScroll put the view, until somebody scrolls, selects or
	// types: the sizes the view has in between, as after a turn and back,
	// do not move the place it is left at.
	@Nullable
	private int[] restored;
	private long restoredRevision;
	private Document.Selection restoredSelection;
	// The lines the last jump showed as one, until somebody touches the code,
	// selects or types, and where it put the view for them.
	@Nullable
	private Block block;
	private int blockScroll;
	// With it, a place is shown as a jump shows it, not just in view.
	private boolean showWhenLaidOut;
	// The axis a drag is locked to.
	private int axis;
	private Document document;
	private EditCommands commands;
	private KeyCommands keys;
	// The accent of a dead key, for the next key to combine with.
	private int deadChar;
	private int inputType = INPUT_TYPE_NO_SUGGESTIONS;
	// The keyboard's open connections. It may go on using one after it
	// was given a newer one.
	private final ArrayList<CodeInputConnection> connections =
			new ArrayList<>();
	// The connection the keyboard used last; only its updates reach it.
	private CodeInputConnection active;
	private KeyboardSession session;
	private LineStyles styles;
	private LineMarks marks;
	private boolean connected;
	private LookUp lookUp;
	@Nullable
	private Runnable toLibrary;
	@Nullable
	private Names names;
	@Nullable
	private Bands bands;
	private LineLink lineLink;
	private RowFix rowFix;
	// The lines marked after a fix put them in, until the next edit.
	private int[] markedLines = NO_LINES;
	// What Find marks on the lines on screen; nothing when empty.
	private Search.Query found = Search.Query.NONE;
	// The count of found, which says where a stretch too hard to read for a
	// frame has its matches; null while it is counted.
	@Nullable
	private Search.Matches foundMatches;
	private final Search.Budget marksBudget = new Search.Budget(0);
	private final FoundMarks foundMarks = new FoundMarks();
	private Runnable documentShown;
	// The fix pressed, or -1.
	private int fixPressed = -1;
	private AnalysisScheduler.Callback analysisListener;
	private boolean tabIndents = true;
	private final EscapeTab escapeTab = new EscapeTab();
	private boolean showLineNumbers = true;
	private int composingStart = -1;
	private int composingEnd = -1;
	private boolean caretOn;
	// Where the last frame put the caret, if on screen.
	private boolean caretShown;
	private float caretX;
	private float caretTop;
	private int caretHeight;
	private float caretClipLeft;
	// From Android 10 on, the drawing of everything but the caret,
	// replayed when only the caret blinked. Typed Object, as gutter, so
	// only code behind a version check names RenderNode.
	private Object content;
	private boolean caretOnly;
	// From Android 10 on, the numbers of the lines from gutterFirst to
	// gutterLast, whole blocks around those on screen, recorded until a
	// line of another block comes into view.
	private Object gutter;
	private int gutterFirst;
	private int gutterLast = -1;
	private int gutterDigits;
	private int gutterMarks;
	// The row under the open line of the marks: the messages it shows,
	// the width it was laid out for, and its lines of text.
	private final MessageRow.Style rowStyle = new MessageRow.Style() {
		@Override
		public float width(String text) {
			return appearance.rowPaint.measureText(text);
		}

		@Override
		public int fit(String text, int start, float width) {
			return appearance.rowPaint.breakText(text, start, text.length(),
					true, width, null);
		}

		@Override
		public String ellipsis() {
			return "\u2026";
		}

		@Override
		public String more(int count) {
			return getResources().getString(R.string.error_row_more, count);
		}
	};
	private final RectF rowRect = new RectF();
	// What the open row shows, laid out: the one value of the row,
	// made when its messages, its fixes or its width change.
	@NonNull
	private Row row = Row.NONE;
	// Whether the document changed since the last update; a row that
	// moved with its line then moved with the text, and the scroll
	// position stays.
	private boolean edited;
	// The lines with errors when the user last opened or closed the row,
	// while that choice stands.
	private int[] chosenFor;
	// The lines drawn by the last frame, from shownFirst on.
	private LineCache.Line[] shown = new LineCache.Line[0];
	private int shownFirst;
	private int shownCount;
	private float shownWidest;

	public CodeView(Context context) {
		this(context, null);
	}

	public CodeView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs, 0, R.style.CodeView);
		appearance = new CodeAppearance(context);
		lines.setLineHeight(appearance.lineHeight);
		cache = new LineCache(appearance);
		docs = new RenderedDocs(this, appearance, lines, work);
		folds = new FunctionFolds(this, docs, lines);
		handles = new SelectionHandles(context, appearance.handleColor,
				getResources().getDimension(R.dimen.se_tap_target));
		setFocusable(true);
		setFocusableInTouchMode(true);
		setAccessibilityDelegate(accessibility);
		scroller = new OverScroller(context);
		edgeTop = new EdgeEffect(context);
		edgeBottom = new EdgeEffect(context);
		edgeLeft = new EdgeEffect(context);
		edgeRight = new EdgeEffect(context);
		touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
		gestures = new GestureDetector(context,
				new GestureDetector.SimpleOnGestureListener() {
					@Override
					public boolean onDown(@NonNull MotionEvent e) {
						scroller.forceFinished(true);
						axis = 0;
						tapEnded = false;
						return true;
					}

					@Override
					public boolean onSingleTapUp(@NonNull MotionEvent e) {
						int mark = markAt(e.getX(), e.getY());
						int fix = fixAt(e.getX(), e.getY());
						FunctionFolds.Fold fold =
								foldAt(e.getX(), e.getY(), mark);
						if (fix >= 0) {
							if (!heardAsTap(e.getX(), e.getY())) {
								applyRowFix(fix);
							}
						} else if (mark >= 0) {
							toggleRow(mark);
						} else if (fold != null) {
							toggleFold(fold);
							// A second tap selects no word.
							tapEnded = true;
						} else {
							placeCaret(e.getX(), e.getY());
						}
						return true;
					}

					@Override
					public boolean onDoubleTap(@NonNull MotionEvent e) {
						if (!tapEnded && !heardAsTap(e.getX(), e.getY())) {
							dragWords(e.getX(), e.getY(), false);
						}
						return true;
					}

					@Override
					public void onLongPress(@NonNull MotionEvent e) {
						if (dragging != 0 || fixPressed >= 0 ||
								heardAsTap(e.getX(), e.getY())) {
							// After a double tap, or held on a fix of the
							// row, which is not the code.
							return;
						}
						boolean number = onNumber(e.getX(), e.getY());
						// Under touch exploration the finger is not where the
						// press is, and a drag would carry text off unseen.
						if (toolbar.isShown() && !accessibility.exploresByTouch()
								&& !number && inSelection(e.getX(), e.getY())) {
							dragText();
						} else if (number || onText(e.getX(), e.getY())) {
							dragWords(e.getX(), e.getY(), true);
						} else {
							dragCaret(e.getX(), e.getY());
						}
					}

					@Override
					public boolean onScroll(@Nullable MotionEvent down,
							@NonNull MotionEvent e, float dx, float dy) {
						if (axis == 0) {
							axis = down != null
									? dominant(e.getX() - down.getX(),
											e.getY() - down.getY())
									: dominant(dx, dy);
						}
						drag(axis == HORIZONTAL ? dx : 0,
								axis == VERTICAL ? dy : 0, e);
						return true;
					}

					@Override
					public boolean onFling(@Nullable MotionEvent down,
							@NonNull MotionEvent e, float vx, float vy) {
						fling(axis == HORIZONTAL ? (int) -vx : 0,
								axis == VERTICAL ? (int) -vy : 0);
						return true;
					}
				});
	}

	// marks may be null.
	public void setDocument(@NonNull Document document,
			@NonNull LineStyles styles, @Nullable LineMarks marks) {
		take(document, styles, marks, false);
	}

	/**
	 * The document shown is read as another language: styles colours it
	 * from now on. It stays where it is, with its marks and what Find
	 * counted.
	 */
	public void setStyles(@NonNull LineStyles styles) {
		int[] scroll = scroll();
		take(document, styles, marks, true);
		restoreScroll(scroll);
	}

	private void take(@NonNull Document document, @NonNull LineStyles styles,
			@Nullable LineMarks marks, boolean again) {
		boolean goesOn = !again && goesOn(document);
		if (goesOn) {
			for (CodeInputConnection connection : connections) {
				connection.move(document);
			}
		} else {
			// First: a word it still composes is whole then.
			closeInput();
		}
		disconnect();
		toolbar.close();
		this.document = document;
		this.styles = styles;
		this.marks = marks;
		commands = new EditCommands(document);
		commands.setTabWidth(appearance.tabWidth);
		commands.setIndentation(styles.syntax().indentation());
		keys = new KeyCommands(document, commands, clipboard);
		keys.setTemplate(this::newShaderTemplate,
				getResources().getBoolean(R.bool.project_mode));
		dropped = false;
		if (!goesOn) {
			deadChar = 0;
			composingStart = composingEnd = -1;
		}
		touched = null;
		beforeDrag = null;
		dragging = 0;
		forgetLines();
		lines.setRow(-1, 0);
		lines.setWrapped(null);
		appearance.wrapWidth = 0;
		commands.setRows(styles.syntax().wraps() ? rows : null);
		commands.setPages(writesDocs && !styles.syntax().wraps() ? pages
				: null);
		folds.setDocument(document, marks, goesOn);
		docs.setDocument(document, styles.syntax(), marks, goesOn);
		row = Row.NONE;
		said = null;
		fixPressed = -1;
		// A mark of the last document's lines is not one of these.
		markedLines = NO_LINES;
		chosenFor = null;
		// The gutter's recording keys on the count of its marks' changes,
		// which starts again with each document.
		gutterLast = -1;
		wrapAnew(getHeight());
		if (!again) {
			block = null;
			scrollTo(0, 0);
		}
		if (isAttachedToWindow()) {
			connect();
			if (!goesOn) {
				restartInput();
			}
		}
		accessibility.documentChanged();
		invalidate();
		if (!again && documentShown != null) {
			documentShown.run();
		}
	}

	// Whether the keyboard goes on in next as if nothing were new: begun
	// anew, it would lose the keys on their way to the connection before.
	private boolean goesOn(Document next) {
		return !connections.isEmpty() && !dropped &&
				!document.isReadOnly() && !next.isReadOnly() &&
				next.selection().equals(document.selection()) &&
				next.text().length() == document.text().length() &&
				next.text().toString().equals(document.text().toString());
	}

	/** What Enter does in the document just set, not the editor's own. */
	// For one in a sheet: a drag that scrolls back is not the sheet's.
	void keepScrollBack() {
		keepsScrolled = true;
	}

	void setEnter(@NonNull Runnable enter) {
		commands.setEnter(enter);
	}

	// Where the first character of the first line stands in the view.
	Point textOrigin() {
		return new Point(Math.round(textLeft(document.text().lineCount())),
				Math.round(textTop()));
	}

	/** Whether doc comments stand rendered in the place of their lines. */
	public void setRendersDocs(boolean rendersDocs) {
		docs.setOn(rendersDocs);
		tellComment();
	}

	/** Whether one is written in as it stands, for the next document. */
	public void setWritesDocs(boolean writesDocs) {
		this.writesDocs = writesDocs;
		docs.setInPlace(writesDocs);
	}

	/**
	 * The doc comment the caret is in: whether its lines show, and else what
	 * the tools of a text do there. ofFile says that it describes no
	 * declaration, ofFunction that it describes a function or a macro, and
	 * hasMore that this has parameters without a word yet. words is what can
	 * be put in at the caret in place of the tools: what a link leads to, or
	 * the name of a parameter.
	 */
	public record Comment(boolean bare, boolean ofFile, boolean ofFunction,
			boolean hasMore, @NonNull Set<MarkdownTool> on,
			@NonNull Set<MarkdownTool> usable, @NonNull List<String> words) {
		private static final Comment BARE = new Comment(true, false, false,
				false, Set.of(), Set.of(), List.of());
	}

	/** Hears of the comment the caret of view is in, null for none. */
	public interface OnComment {
		void onComment(@NonNull CodeView view, @Nullable Comment comment);
	}

	public void setOnComment(@Nullable OnComment onComment) {
		this.onComment = onComment;
		toldComment = null;
		tellComment();
	}

	/** Hears when what lineState() says may have changed. */
	public void setOnLines(@Nullable Runnable onLines) {
		this.onLines = onLines;
		if (onLines != null) {
			onLines.run();
		}
	}

	/** What the tools for lines offer, null unless several are selected. */
	@Nullable
	public LineTools.State lineState() {
		return document == null || docs.isWriting() ? null
				: lineTools().state();
	}

	/** Does act to the lines of the selection or the caret, and says so. */
	public boolean editLines(@NonNull LineTools.Act act) {
		if (document == null || keys == null || !offersLines() || drops()) {
			return false;
		}
		// What is folded there, or beside them, is not to be parted unseen.
		Text text = document.text();
		folds.openLines(text.lineOf(document.selection().start()) - 1,
				text.lineOf(document.selection().end()) + 1);
		LineTools tools = lineTools();
		int said = tools.said(act);
		boolean shown = touched != null;
		boolean done;
		selecting = true;
		try {
			done = tools.run(act);
		} finally {
			selecting = false;
		}
		if (done) {
			// The handles stay at the lines; the toolbar is in their way.
			if (shown) {
				touched = document.selection();
				toolbar.close();
			}
			bringCaretIntoView();
			invalidate();
			announceForAccessibility(getContext().getString(said));
		}
		return done;
	}

	// What the keys can do now, for Android's list of them.
	public boolean takesNameKeys() {
		return names() != null;
	}

	@Nullable
	public String wayBack() {
		return names() != null ? names().wayBack() : null;
	}

	public boolean takesLineKeys() {
		return offersLines() && !isReadOnly();
	}

	/** What Ctrl+/ does, an id of R.string, 0 without a line comment. */
	public int commentKeyWord() {
		return styles.syntax().indentation().lineComment() == null ? 0
				: lineTools().commented() ? R.string.comment_in
				: R.string.comment_out;
	}

	// Where nobody hears of lines, as in the released app, there are no acts
	// on them; nor while a comment is written in as a page, whose end the
	// lines would move past.
	private boolean offersLines() {
		return onLines != null && !docs.isWriting();
	}

	// Not while a finger or a mouse still drags the selection, so that the
	// row changes once it is up.
	private void tellLines() {
		if (onLines != null && dragging == 0) {
			onLines.run();
		}
	}

	private LineTools lineTools() {
		return new LineTools(document,
				styles.syntax().indentation().lineComment(),
				appearance.tabWidth);
	}

	/** What a link in a comment can lead to, asked when one has no target. */
	public void setTargets(@NonNull Supplier<List<String>> targets) {
		this.targets = targets;
	}

	/** Shows the lines of the one with the caret, or it set again. */
	public void toggleCommentLines() {
		docs.toggleBare();
		bringCaretIntoView();
	}

	/** Has tool mark what is selected in the comment. */
	public void useTool(@NonNull MarkdownTool tool) {
		if (!drops()) {
			docs.use(tool);
			bringCaretIntoView();
		}
	}

	/** Offers the parameters without a word yet, as words. */
	public void askTag() {
		docs.askTag();
		tellComment();
	}

	/** Puts in word, one of the words offered. */
	public void putWord(@NonNull String word) {
		if (drops()) {
			return;
		} else if (MarkdownTool.asksTarget(document)) {
			MarkdownTool.putTarget(document, word);
		} else {
			docs.putTag(word);
		}
		bringCaretIntoView();
	}

	/** To be told again, as what a link can lead to is another now. */
	public void tellComment() {
		tellKeyboard();
		if (onComment == null) {
			return;
		}
		tellLines();
		Comment comment = document == null || !docs.isAtComment() ? null
				: docs.isBare() ? Comment.BARE
				: docs.tools(MarkdownTool.asksTarget(document)
						? targets.get() : List.of());
		if (!Objects.equals(comment, toldComment)) {
			toldComment = comment;
			onComment.onComment(this, comment);
		}
	}

	// Words want a keyboard that corrects them, code does not: it begins anew
	// once it is done with this key.
	private void tellKeyboard() {
		if (docs.isWriting() != heardAsProse) {
			heardAsProse = !heardAsProse;
			removeCallbacks(restart);
			post(restart);
		}
	}

	int capsMode(int modes) {
		return docs.isWriting() ? docs.writtenPage().capsMode(modes) : 0;
	}

	boolean isComposing() {
		return active != null && active.composingStart() > -1;
	}

	// Whether line is one of a page, which shows in the place of its lines.
	boolean hides(int line) {
		return docs.hiding(line) != null || folds.hiding(line) != null;
	}

	// How wide such a page of document is, 0 before the first size.
	int pageWidth(Document document) {
		return getWidth() == 0 ? 0 : pageWidth(getWidth() - insets.left -
				insets.right, document.text().lineCount());
	}

	// In as much room for the code, on any thread.
	int pageWidth(int width, int lineCount) {
		return Math.round(width - appearance.padding - getPaddingLeft() -
				gutterWidth(lineCount));
	}

	// How wide the code will be, before the first size: what is round it
	// leaves the sides of the window to the system, and nothing else. It
	// asks the system, so not on the main thread.
	int windowWidth() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			return getResources().getDisplayMetrics().widthPixels;
		}
		WindowMetrics window = getContext()
				.getSystemService(WindowManager.class)
				.getCurrentWindowMetrics();
		android.graphics.Insets sides = window.getWindowInsets()
				.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() |
						WindowInsets.Type.displayCutout());
		return window.getBounds().width() - sides.left - sides.right;
	}

	/**
	 * Make what stands for doc comments where document is shown first, and
	 * then run shown, which gives it to setDocument: until then what is shown
	 * now stays. At once where there is nothing to make.
	 *
	 * @param scroll what scroll() returned when it was left, or null for
	 *               where its caret is
	 * @param line   where a jump goes to in it instead, or -1
	 */
	public void prepare(@NonNull Document document, @NonNull Syntax syntax,
			@Nullable int[] scroll, int line, @NonNull Runnable shown) {
		docs.ahead(document, syntax, line > -1 ? line : scroll != null
				? scroll[1] / Math.max(1, scroll[2] >> 1)
				: document.text().lineOf(document.selection().head()), shown);
	}

	// The line of the caret if any of it is on screen, else -1.
	int caretLineInSight() {
		int caret = caretLine();
		return caretInSight(getHeight()) ? caret : -1;
	}

	// As a tap at y on what a page shows of offset, for a service.
	void openSource(int offset, float y) {
		select(offset, offset, y);
		touched = null;
		requestFocus();
		showKeyboard();
		accessibility.jumped();
	}

	// Whether the user is at something that nothing may move under.
	boolean isHeld() {
		return held || dragging != 0;
	}

	RenderedDocs docs() {
		return docs;
	}

	// Lines have other heights now: to where what one looks at stays, as far
	// as the text goes. Returns how far beyond its end that was.
	int moveTo(int y) {
		int refused = y - clamp(y, maxScrollY());
		accessibility.pagesChanged();
		int from = getScrollY();
		scrollInside(getScrollX(), y);
		flingShift += getScrollY() - from;
		return refused;
	}

	/** Whether functions fold at the number of their first line. */
	public void setFoldsFunctions(boolean foldsFunctions) {
		folds.setOn(foldsFunctions);
	}

	// The line whose message shows, or is about to, or -1.
	int messageLine() {
		return said != null ? said.line() : marks != null ? marks.open() : -1;
	}

	private void toggleFold(FunctionFolds.Fold fold) {
		toolbar.close();
		folds.toggle(fold);
		showHiddenCaret();
	}

	// The function that starts in the caret's line and can fold, or null.
	@Nullable
	FunctionFolds.Fold caretLineFold() {
		FunctionFolds.Fold fold = folds.at(caretLine());
		return fold == null || fold.failing ? null : fold;
	}

	boolean toggleCaretLineFold() {
		FunctionFolds.Fold fold = caretLineFold();
		if (fold != null) {
			toggleFold(fold);
			announceForAccessibility(folds.words(fold));
		}
		return fold != null;
	}

	FunctionFolds folds() {
		return folds;
	}

	/** What toggleFolds does, in words, or 0 where nothing folds. */
	@StringRes
	public int foldsAll() {
		return folds.all();
	}

	/** Fold all functions, or open them where all are folded. */
	public void toggleFolds() {
		toolbar.close();
		folds.toggleAll();
	}

	void foldsChanged() {
		// The place it was left at is not this one any more.
		restored = null;
		accessibility.textChanged();
		drawAnew();
	}

	// Other lines or pages are in sight.
	void drawAnew() {
		gutterLast = -1;
		invalidate();
	}

	// None when null.
	public void setOnDocumentShown(@Nullable Runnable shown) {
		documentShown = shown;
	}

	// From the lines' own text in the frame that draws them; nothing for an
	// empty query. The matches are the count of it, if there is one.
	public void setFound(@NonNull Search.Query query,
			@Nullable Search.Matches matches) {
		if (!query.equals(found) || matches != foundMatches) {
			found = query;
			foundMatches = matches;
			invalidate();
		}
	}

	// From the next connection on; nothing for null.
	public void setKeyboardSession(@Nullable KeyboardSession session) {
		this.session = session;
		closeInput();
		restartInput();
	}

	// INPUT_TYPE_NO_SUGGESTIONS by default.
	public void setInputType(int inputType) {
		this.inputType = inputType;
		restartInput();
	}

	/** Hears a tap or a click on the code; a screen reader's comes at the caret. */
	public interface OnTap {
		/** Whether the tap at offset was taken, and does nothing more. */
		boolean onTap(int offset);
	}

	public void setOnTap(@Nullable OnTap onTap) {
		this.onTap = onTap;
		// Meanwhile the code takes no input focus: no key, paste or undo
		// reaches it, and every other gesture is heard as a tap.
		setFocusable(onTap == null);
		setFocusableInTouchMode(onTap == null);
	}

	// While a tap is heard, a gesture other than a tap is heard as one
	// and does nothing more.
	private boolean heardAsTap(float x, float y) {
		// Heard, it may end what it listens for, and stop listening. A
		// screen reader hands its gestures on as touches where it likes:
		// they come at the caret, as its double-tap does.
		OnTap heard = onTap;
		if (heard != null) {
			heard.onTap(accessibility.exploresByTouch()
					? document.selection().head()
					: offsetAt(x, y));
		}
		return heard != null;
	}

	boolean hearsTaps() {
		return onTap != null;
	}

	/**
	 * Another text was asked for: until it is shown, or does not come,
	 * which null tells, what is typed goes nowhere, as it is meant for that
	 * one. Each time awaiting runs.
	 */
	public void setAwaiting(@Nullable Runnable awaiting) {
		this.awaiting = awaiting;
		if (awaiting == null && dropped) {
			dropped = false;
			// The keyboard thinks the text has what it typed.
			restartInput();
		}
	}

	// Whether something typed now goes nowhere.
	public boolean drops() {
		if (awaiting == null) {
			return false;
		}
		dropped = true;
		awaiting.run();
		return true;
	}

	/** Keep bottom pixels clear, as for the keyboard: a bar over the code. */
	public void setCover(int bottom) {
		cover = bottom;
		fitInsets(true);
	}

	@Nullable
	public Document getDocument() {
		return document;
	}

	// As its document: read, selected and copied from, with no caret and no
	// keyboard. The document refuses what edits it all the same.
	public boolean isReadOnly() {
		return document != null && document.isReadOnly();
	}

	int inputType() {
		return inputType;
	}

	// -1 for none.
	public void setComposingRegion(int start, int end) {
		composingStart = start;
		composingEnd = end;
		invalidate();
	}

	public void setTypeface(@NonNull Typeface typeface) {
		appearance.paint.setTypeface(typeface);
		appearanceChanged();
	}

	// As TextView does.
	public void setTextSize(int unit, float size) {
		appearance.paint.setTextSize(TypedValue.applyDimension(unit, size,
				getResources().getDisplayMetrics()));
		appearanceChanged();
	}

	// As TextView does; ligatures, for example.
	public void setFontFeatureSettings(@Nullable String settings) {
		appearance.paint.setFontFeatureSettings(settings);
		appearanceChanged();
	}

	/** Look as the settings of the editor say. */
	public void applyAppearance(@NonNull Preferences preferences) {
		Paint paint = appearance.paint;
		float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
				preferences.getTextSize(), getResources().getDisplayMetrics());
		Typeface font = preferences.getFont();
		String features = font == Typeface.MONOSPACE ? null :
				preferences.useLigatures() ? "normal" : "calt off";
		int tabWidth = preferences.getTabWidth();
		// They are applied each time the screen comes back.
		if (size != paint.getTextSize() || font != paint.getTypeface() ||
				!Objects.equals(features, paint.getFontFeatureSettings()) ||
				tabWidth != appearance.tabWidth) {
			paint.setTextSize(size);
			paint.setTypeface(font);
			paint.setFontFeatureSettings(features);
			// Measures the text anew, once.
			setTabWidth(tabWidth);
		}
		setRendersDocs(preferences.renderDocComments());
	}

	public void setTabWidth(int tabWidth) {
		appearance.tabWidth = tabWidth;
		if (commands != null) {
			commands.setTabWidth(tabWidth);
		}
		appearanceChanged();
	}

	public void setShowLineNumbers(boolean showLineNumbers) {
		this.showLineNumbers = showLineNumbers;
		wrapAnew(getHeight());
		placeRow();
		invalidate();
	}

	// On this thread.
	public void setAnalysisListener(
			@Nullable AnalysisScheduler.Callback listener) {
		analysisListener = listener;
	}

	// Possibly of an older revision.
	@NonNull
	public Analysis getAnalysis() {
		return work.latest();
	}

	// The GLSL ES version of a text that says none, for the document
	// shown.
	public void setVersion(int version) {
		work.setVersion(version);
	}

	// Runs task on the thread that analyses, which owns the analysis' tree.
	public void onAnalysisThread(@NonNull Runnable task) {
		work.run(task);
	}

	// On the thread that makes the pages of the first frame.
	@VisibleForTesting
	void soon(Runnable task) {
		work.soon(task);
	}

	// How many characters the text begins with as the analysis's text did.
	public int getAnalysedAlike() {
		return work.alike();
	}

	// True by default; false leaves Tab to move the focus, as the platform
	// does.
	public void setTabIndents(boolean tabIndents) {
		this.tabIndents = tabIndents;
	}

	// For a selected word that lookUp has; none for null, the default.
	public void setLookUp(@Nullable LookUp lookUp) {
		this.lookUp = lookUp;
	}

	// For a selection that has more than a line's part of a function; none
	// for null, the default.
	public void setToLibrary(@Nullable Runnable toLibrary) {
		this.toLibrary = toLibrary;
	}

	// For the name at the caret; none for null, the default.
	public void setNames(@Nullable Names names) {
		this.names = names;
	}

	// None while a tap is heard, as while a number is tuned: the name
	// actions are off then.
	@Nullable
	Names names() {
		return onTap == null ? names : null;
	}

	/** Null for none, the default. */
	public void setBands(@Nullable Bands bands) {
		this.bands = bands;
		bandsChanged();
	}

	/** Where they are set. */
	public void removeBands(@NonNull Bands bands) {
		if (this.bands == bands) {
			setBands(null);
		}
	}

	/** Other lines have a meaning now. */
	public void bandsChanged() {
		gutterLast = -1;
		folds.marksChanged();
		invalidate();
	}

	// Whether any of the lines from from to to has a meaning of the bands.
	boolean isInBands(int from, int to) {
		int next = bands != null ? bands.next(from) : -1;
		return next > -1 && next <= to;
	}

	// The caret's line shows what is in it.
	private boolean isBand(int line) {
		return bands != null && bands.covers(line) && line != caretLine();
	}

	@Nullable
	String caretLineBand() {
		return bands != null ? bands.describe(caretLine()) : null;
	}

	// For a line that names a file; none for null, the default.
	public void setLineLink(@Nullable LineLink lineLink) {
		this.lineLink = lineLink;
	}

	// None for null, the default.
	public void setRowFix(@Nullable RowFix rowFix) {
		this.rowFix = rowFix;
		fixesChanged();
	}

	// Undo or redo asked for outside the code: done is the string that
	// tells services of it, with what changed.
	public void tell(int done, @NonNull Runnable edit) {
		accessibility.tell(done, edit);
	}

	/** What edit changed, in words, or null; the caller tells of it. */
	@Nullable
	public String hear(@NonNull Runnable edit) {
		return accessibility.hear(edit);
	}

	// What stands in the row under a line in place of what is said of the
	// open line, with one button.
	private record Below(int line, @NonNull List<String> lines,
			@NonNull Fix close, @NonNull Runnable onClose) {
	}

	@Nullable
	private Below said;
	// The most lines of text its row had: it keeps that height, as what is
	// said may change by itself and the code below is to stay.
	private int saidLines;

	/**
	 * Show lines under line, with a button labelled close that runs
	 * onClose; with null lines take them away.
	 */
	public void setSaid(int line, @Nullable List<String> lines,
			@NonNull String close, @NonNull Runnable onClose) {
		Rect before = saidButton();
		if (lines == null || said == null || said.line() != line) {
			saidLines = 0;
		}
		said = lines != null
				? new Below(line, List.copyOf(lines), Fix.of(close), onClose)
				: null;
		// The old row stays until the new one is laid: that moves rendered
		// comments, whereupon a screen reader reads the button, and keeps
		// a place without bounds for its frame.
		placeRow();
		invalidate();
		// Its button is a node of its own.
		if (!Objects.equals(before, saidButton())) {
			accessibility.pagesChanged();
		}
	}

	// Where the button of what setSaid() shows takes a touch, in the
	// content; null while nothing is said.
	@Nullable
	Rect saidButton() {
		if (said == null || document == null || lines.rowLine() < 0 ||
				row.line() != said.line() || row.fixes().isEmpty()) {
			return null;
		}
		RectF target = fixTarget(row.fixes().get(0));
		Rect bounds = new Rect();
		target.roundOut(bounds);
		return bounds;
	}

	// The label of that button, and what it does.
	@Nullable
	String saidButtonLabel() {
		return said == null ? null : said.close().spoken();
	}

	void pressSaidButton() {
		if (said != null) {
			said.onClose().run();
		}
	}

	public void fixesChanged() {
		row = Row.NONE;
		placeRow();
	}

	// As ones that were just put in, until the next edit.
	public void markLines(@NonNull int[] lines) {
		markedLines = lines.clone();
		invalidate();
	}

	// With the row of the line MessageRow.choose picks, unless the user opened
	// or closed one by tapping a mark while the lines with errors were the
	// same.
	public void marksChanged() {
		if (document == null || marks == null) {
			return;
		}
		int refused = folds.marksChanged();
		int[] failing = marks.errorLines();
		if (!Arrays.equals(failing, chosenFor)) {
			chosenFor = null;
			chooseRow();
		}
		placeRow(refused);
		invalidate();
		int count = 0;
		for (int line : failing) {
			count += marks.messages(line).size();
		}
		accessibility.errorsChanged(count, failing.length > 0 ? failing[0] : -1);
	}

	private void chooseRow() {
		int line = MessageRow.choose(marks.errorLines(), marks.open(),
				document.text().lineOf(document.selection().head()),
				firstShown(), lastShown());
		// An open warning stays where no error takes its place.
		if (line >= 0 || marks.severity(marks.open()) !=
				ProjectDiagnostic.Severity.WARNING) {
			marks.open(line);
		}
	}

	// Without the line, which the state says first; null if it has none.
	@Nullable
	CharSequence caretLineError() {
		return caretLineSaid(ProjectDiagnostic.Severity.ERROR);
	}

	@Nullable
	CharSequence caretLineWarning() {
		return caretLineSaid(ProjectDiagnostic.Severity.WARNING);
	}

	// The hint below the messages of the caret's line, if there is one.
	@Nullable
	String caretLineHint() {
		return document == null || marks == null ? null
				: hintSaid(caretLine());
	}

	@Nullable
	private CharSequence caretLineSaid(ProjectDiagnostic.Severity severity) {
		if (document == null || marks == null) {
			return null;
		}
		int line = document.text().lineOf(document.selection().head());
		List<String> messages = marks.messages(line);
		if (marks.severity(line) != severity) {
			return null;
		}
		// The place belongs to the first error of the line.
		List<String> said = worded(messages);
		said.set(0, withLocated(line, said.get(0)));
		String hint = hintSaid(line);
		if (hint != null) {
			said.add(hint);
		}
		return TextUtils.join("\n", said);
	}

	/** What a marked message says, or null for one without a kind. */
	@Nullable
	public Said said(@NonNull String message) {
		return marks == null ? null : marks.said(message);
	}

	// The reader's words; the marks and their fixes go by the messages.
	private String worded(String message) {
		var said = marks.said(message);
		return said == null ? message : SaidWords.of(getContext(), said);
	}

	private List<String> worded(List<String> messages) {
		List<String> words = new ArrayList<>(messages.size());
		for (String message : messages) {
			words.add(worded(message));
		}
		return words;
	}

	private String errorOnLine(int line, String message) {
		return getResources().getString(R.string.error_on_line, line + 1,
				message);
	}

	// With the line and column of the token the syntax trees place the
	// error of line at.
	private String withLocated(int line, String said) {
		int[] at = marks.located();
		return at == null || at[0] != line ? said : said + "\n" +
				getResources().getString(R.string.error_at, at[1] + 1,
						document.text().line(at[1]).codePointCount(0, at[2]) + 1);
	}

	// A wavy line under a token of a line, from start to end, or one
	// character wide behind start where nothing is between them.
	private void drawWave(Canvas canvas, LineLayout layout, int length,
			int start, int end) {
		if (Math.min(end, length) > start) {
			layout.eachPart(canvas, start, Math.min(end, length),
					(left, top, right, bottom) ->
							drawWave(canvas, left, right));
		} else {
			float from = layout.xOf(Math.min(start, length));
			drawWave(canvas, from, start < end ? from
					: from + appearance.charWidth);
		}
	}

	private void drawWave(Canvas canvas, float from, float to) {
		CodeAppearance a = appearance;
		int n = Math.max(2, Math.round((to - from) / a.wave));
		float bottom = a.lineHeight - a.underline / 2;
		wave.rewind();
		wave.moveTo(from, bottom - a.wave);
		for (int i = 1; i <= n; ++i) {
			wave.lineTo(from + (to - from) * i / n,
					bottom - (i % 2 == 0 ? a.wave : 0));
		}
		canvas.drawPath(wave, a.wavePaint);
	}

	public int getLineHeight() {
		return appearance.lineHeight;
	}

	// The caret was put somewhere else on purpose, by Go to or a link, or the
	// code is back where the caret was after tuning.
	public void jumped() {
		showFound();
		accessibility.jumped();
	}

	// As jumped, with all lines from first to last, the caret's among them,
	// where they fit.
	public void jumped(int first, int last) {
		block = new Block(first, last, document.revision(),
				document.selection());
		jumped();
	}

	private record Block(int first, int last, long revision,
			Document.Selection selection) {
	}

	private boolean hasBlock() {
		return block != null && document != null &&
				block.revision == document.revision() &&
				block.selection.equals(document.selection());
	}

	// Where lines wrap no more of it is measured than space has room for.
	private int blockHeight(float space) {
		float top = lines.top(block.first);
		for (int i = block.first; lines.wrapped() != null &&
				i <= block.last && lines.top(i) - top <= space; ++i) {
			know(i);
		}
		return Math.round(lines.top(block.last) +
				lines.heightOf(block.last) - top);
	}

	// A jump is about to move the caret: a service hears its landing only.
	public void jumping() {
		accessibility.jumping();
	}

	// A jump to another file is asked for: a service hears nothing of the
	// file it leaves, then its landing; or it ended, landed or not.
	public void arriving(boolean arriving) {
		accessibility.arriving(arriving);
	}

	// The document shown is where a jump to another file landed, with the
	// caret where it was: a screen reader hears that line, as after a jump.
	public void landed() {
		accessibility.jumped();
	}

	public void bringCaretIntoView() {
		if (document == null) {
			return;
		}
		if (getWidth() == 0 || getHeight() == 0) {
			caretIntoViewWhenLaidOut = true;
			docs.ahead(document, styles.syntax(), caretLine(), null);
			return;
		}
		caretIntoViewWhenLaidOut = false;
		Text text = document.text();
		int head = document.selection().head();
		int n = text.lineOf(head);
		if (lines.wrapped() != null) {
			// An estimated height would end the scroll short of the caret.
			know(n);
		}
		float x = xOf(head);
		float margin = appearance.charWidth * 4;
		int scrollX = getScrollX();
		int scrollY = getScrollY();
		float visibleLeft = scrollX + textLeft(text.lineCount());
		float visibleRight = scrollX + getWidth() - insets.right;
		if (docs.isWritten(docs.hiding(n))) {
			// A page stays where it is.
			scrollX = getScrollX();
		} else if (lines.wrapped() != null &&
				text.line(n).length() <= LineLayout.LONG) {
			// All of it is there; only a line too long to wrap goes on.
			scrollX = 0;
		} else if (x - margin < visibleLeft) {
			scrollX -= (int) Math.ceil(visibleLeft - x + margin);
		} else if (x + margin > visibleRight) {
			scrollX += (int) Math.ceil(x + margin - visibleRight);
		}
		scrollY = revealCaret(scrollY);
		scroller.forceFinished(true);
		holdSideways(Math.max(0, scrollX), head);
		scrollInside(scrollX, scrollY, false, n);
		docs.arrived();
	}

	// A finger can put the caret where the view, panned to the side for a
	// longer line, does not show it: at the end of a short or empty one.
	private void showHiddenCaret() {
		Text text = document.text();
		int head = document.selection().head();
		float x = xOf(head);
		if (x >= getScrollX() + textLeft(text.lineCount()) &&
				x <= getScrollX() + getWidth() - insets.right) {
			return;
		}
		if (fitsFromTheLineStart(text.lineOf(head))) {
			scrollInside(0, getScrollY());
		}
		bringCaretIntoView();
	}

	// Before the view goes to x to show the caret at head.
	private void holdSideways(int x, int head) {
		int before = sidewaysBefore < 0 ? getScrollX() : sidewaysBefore;
		if (x > getScrollX()) {
			sidewaysAt = head;
		}
		// Only while the edits are heard is it known where that is.
		sidewaysBefore = connected && x > before ? before : -1;
	}

	// The line that holds the view to the side, or -1.
	int sidewaysLine() {
		return sidewaysBefore < 0 ? -1 : document.text().lineOf(sidewaysAt);
	}

	// That line was set in a page: back, if the caret is seen there.
	void sidewaysLineSet() {
		if (seesCaretFrom(sidewaysBefore)) {
			scrollInside(Math.min(getScrollX(), sidewaysBefore), getScrollY());
		}
		sidewaysBefore = -1;
	}

	// Whether a view scrolled x to the side shows the caret, a page or a
	// comment that will be one as a whole.
	private boolean seesCaretFrom(int x) {
		int n = caretLine();
		if (docs.hiding(n) != null || docs.setsAgain(n)) {
			return true;
		}
		float at = xOf(document.selection().head());
		return at >= x + textLeft(document.text().lineCount()) &&
				at <= x + getWidth() - insets.right;
	}

	// As Find shows a match, and Go to a place: its line stays where it is
	// when all of it is on screen, else it goes a third of the way down, so
	// that what follows it can be read. Before the first size it waits for
	// it.
	public void showFound() {
		if (document == null || getWidth() == 0 || getHeight() == 0) {
			showWhenLaidOut = true;
			bringCaretIntoView();
			return;
		}
		showWhenLaidOut = false;
		folds.openSelected(true);
		int found = document.selection().start();
		int n = document.text().lineOf(found);
		float textTop = textTop();
		float visibleTop = insets.top - textTop;
		float visibleBottom = getHeight() - insets.bottom - textTop;
		int scrollY = hasBlock()
				? lines.landing(getScrollY(), block.first, 0,
						blockHeight(visibleBottom - visibleTop),
						visibleTop, visibleBottom)
				: lines.landing(getScrollY(), n, rowTop(found),
						rowBottom(found), visibleTop, visibleBottom);
		scroller.forceFinished(true);
		scrollInside(fitsFromTheLineStart(n) ? 0 : getScrollX(), scrollY,
				false, n);
		bringCaretIntoView();
		blockScroll = getScrollY();
		if (hides(n)) {
			return;
		}
		// Its start too, which a long line can leave beside the screen.
		Text text = document.text();
		int start = document.selection().start();
		float left = textLeft(text.lineCount());
		float x = left + layoutOf(n).xOf(start - text.lineStart(n)) -
				appearance.charWidth * 4;
		if (x < getScrollX() + left) {
			scrollInside((int) Math.floor(x - left), getScrollY());
		}
	}

	// Whether line n shows the caret, and the name or match it is at, with
	// no sideways scroll. A jump then shows the line from its start: the
	// scroll the file was left with would cut its first letters.
	private boolean fitsFromTheLineStart(int n) {
		if (hides(n)) {
			return true;
		}
		Text text = document.text();
		int lineStart = text.lineStart(n);
		String line = text.line(n);
		int head = document.selection().head() - lineStart;
		int end = Math.min(document.selection().end() - lineStart,
				line.length());
		while (end < line.length() &&
				Character.isJavaIdentifierPart(line.charAt(end))) {
			++end;
		}
		LineLayout layout = layoutOf(n);
		float right = textLeft(text.lineCount()) + Math.max(layout.xOf(end),
				layout.xOf(Math.min(head, line.length())) +
						appearance.charWidth * 4);
		return right <= getWidth() - insets.right;
	}

	// In pixels per second.
	public void fling(int velocityX, int velocityY) {
		// Pages above may turn out higher or lower on the way.
		int slack = docs.isEmpty() && lines.wrapped() == null ? 0
				: maxScrollY();
		flingShift = 0;
		scroller.fling(getScrollX(), getScrollY(), velocityX, velocityY,
				0, keptMaxScrollX(), -slack, maxScrollY() + slack);
		postInvalidateOnAnimation();
	}

	// Where the view was left in this document. Before its first size the
	// range of the text is not known: it waits for that.
	public void restoreScroll(@NonNull int[] scroll) {
		if (styles.syntax().hasFunctions()) {
			folds.restore(scroll, 3);
		}
		// The same lines, also where the text has another size now, as
		// after a change of the font scale.
		int left = scroll[2] >> 1;
		float scale = left > 0 ? (float) appearance.lineHeight / left : 1f;
		int[] to = {Math.round(scroll[0] * scale),
				Math.round(scroll[1] * scale),
				scroll[2] & 1 | appearance.lineHeight << 1};
		restored = to.clone();
		restoredRevision = document.revision();
		restoredSelection = document.selection();
		scrollWhenLaidOut = null;
		sidewaysBefore = -1;
		scrollToPlain(to[0], to[1]);
		if (getWidth() == 0 || getHeight() == 0) {
			scrollWhenLaidOut = to;
			docs.ahead(document, styles.syntax(),
					to[1] / appearance.lineHeight, null);
		}
		caretIntoViewWhenLaidOut = (to[2] & 1) != 0;
	}

	// x, y as if every line were as high as the others and, in one number,
	// whether the caret's line is in sight there (bit 0) and the height of
	// a line x and y were measured with (the rest), also while a scroll
	// waits for the first size. Behind them the folded functions.
	@NonNull
	public int[] scroll() {
		return folds.kept(place());
	}

	private int[] place() {
		if (scrollWhenLaidOut != null) {
			return scrollWhenLaidOut;
		}
		if (restored != null && restoredRevision == document.revision() &&
				restoredSelection.equals(document.selection())) {
			return restored;
		}
		boolean seen = caretIntoViewWhenLaidOut || document != null &&
				caretInSight(getHeight());
		// Opened again, a comment that shows its lines now is set.
		int x = sidewaysBefore >= 0 && document != null &&
				docs.setsAgain(sidewaysLine()) &&
				seesCaretFrom(sidewaysBefore)
				? Math.min(getScrollX(), sidewaysBefore) : getScrollX();
		return new int[]{x,
				lines.plain(Math.max(0, getScrollY())),
				(seen ? 1 : 0) | appearance.lineHeight << 1};
	}

	// Kept inside the range of the text.
	@Override
	public void scrollTo(int x, int y) {
		restored = null;
		scrollWhenLaidOut = null;
		caretIntoViewWhenLaidOut = false;
		sidewaysBefore = -1;
		scrollInside(x, y);
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		wrapAnew(oldh);
		// Marks set before the first size, as after a rotation, saw no
		// line on screen.
		if (oldh == 0 && document != null && marks != null &&
				chosenFor == null) {
			chooseRow();
		}
		placeRow();
		if (scrollWhenLaidOut != null && w > 0 && h > 0) {
			scrollToPlain(scrollWhenLaidOut[0], scrollWhenLaidOut[1]);
			scrollWhenLaidOut = null;
		} else if (h < oldh && !isFocused() && !found.isEmpty()) {
			// The keyboard came up for Find's field after the jump: the
			// match goes where Find puts one.
			showFound();
		} else if (h < oldh && hasBlock() && getScrollY() == blockScroll) {
			// As the bar that decides a conflict comes with the jump to it.
			showFound();
		} else if (caretIntoViewWhenLaidOut &&
				(oldw == 0 || oldh == 0 || h < oldh)) {
			if (showWhenLaidOut) {
				showFound();
			} else {
				bringCaretIntoView();
			}
		} else {
			int scrollY = getScrollY();
			if (h < oldh && document != null) {
				// A caret that was seen stays seen, and the row of its line
				// in view with it; a place scrolled away from it stays. Up
				// and down only: a keyboard takes no width.
				int caret = document.text().lineOf(document.selection().head());
				if ((isFocused() || caret == lines.rowLine()) &&
						caretInSight(oldh)) {
					scrollY = revealCaret(scrollY);
				}
			}
			scrollInside(getScrollX(), scrollY);
		}
		// Who hears of a comment changes the row of keys, and that is laid
		// out in this same pass: what it asks for now would be lost.
		OnComment told = onComment;
		onComment = null;
		docs.prepare();
		onComment = told;
		post(this::tellComment);
	}

	// Whether any of the caret's row is on screen in a view of this height.
	private boolean caretInSight(int height) {
		float textTop = textTop();
		int caret = document.selection().head();
		return lines.shows(getScrollY(), caretLine(), rowTop(caret),
				rowBottom(caret), insets.top - textTop,
				height - insets.bottom - textTop);
	}

	// Where the row of offset begins and ends, from the top of its line.
	private int rowTop(int offset) {
		return edgeOfRow(offset, 0);
	}

	private int rowBottom(int offset) {
		return edgeOfRow(offset, 1);
	}

	private int edgeOfRow(int offset, int edge) {
		LineBlocks.Block doc = docs.isEmpty() ? null
				: docs.hiding(document.text().lineOf(offset));
		if (docs.isWritten(doc)) {
			DocPage page = RenderedDocs.page(doc);
			int at = offset - document.text().lineStart(doc.from());
			return Math.round(lines.top(doc.from()) - lines.top(
					document.text().lineOf(offset))) +
					(edge == 0 ? page.rowTop(at) : page.rowBottom(at));
		}
		if (lines.wrapped() == null) {
			return edge * appearance.lineHeight;
		}
		Text text = document.text();
		int n = text.lineOf(offset);
		LineLayout layout = layoutOf(n);
		return layout.rowTop(layout.rowOf(offset - text.lineStart(n)) + edge);
	}

	// Breaks the lines where the view ends now, if that is another place than
	// before, or all of them if they are of a text or a font that is gone.
	// height is the one the view had. The row of the caret stays where it is
	// on screen, else what is at the top.
	private void wrapAnew(int height) {
		if (document == null) {
			return;
		}
		CodeAppearance a = appearance;
		Text text = document.text();
		RowHeights before = lines.wrapped();
		int width = getWidth() == 0 || !styles.syntax().wraps() ? 0
				: Math.max((int) (4 * a.charWidth), (int) (getWidth() -
						insets.right - getPaddingRight() - a.charWidth -
						textLeft(text.lineCount())));
		if (width == a.wrapWidth && (width == 0 ||
				before != null && before.text() == text)) {
			return;
		}
		int caret = document.selection().head();
		boolean seen = width > 0 && before != null &&
				before.text() == text && caretInSight(height);
		float at = seen ? lineTop(caretLine()) + rowTop(caret) - getScrollY()
				: 0;
		int plain = lines.plain(getScrollY());
		setWrapWidth(width);
		if (seen) {
			keepCaretAt(at);
		} else {
			scrollToPlain(getScrollX(), plain);
		}
	}

	private void setWrapWidth(int width) {
		appearance.wrapWidth = width;
		forgetLines();
		shownWidest = 0;
		gutterLast = -1;
		lines.setWrapped(width == 0 ? null : new RowHeights(document.text(),
				appearance.lineHeight, width / appearance.charWidth));
		invalidate();
	}

	private void keepCaretAt(float y) {
		int n = caretLine();
		know(n);
		scrollInside(getScrollX(), Math.round(lineTop(n) +
				rowTop(document.selection().head()) - y), false, n);
	}

	// To where y is plain, see LineGeometry.
	private void scrollToPlain(int x, int plain) {
		if (lines.wrapped() == null) {
			scrollInside(x, lines.placed(plain));
			return;
		}
		int n = lines.lineOfPlain(plain);
		know(n);
		scrollInside(x, lines.placed(plain), false, n);
	}

	// Has line n the height it takes; whether that is new.
	private boolean know(int n) {
		boolean isNew = lines.wrapped().set(n, layoutOf(n).height());
		if (isNew) {
			// The numbers below it move.
			gutterLast = -1;
		}
		return isNew;
	}

	// Lays out the lines in view at y and returns the y that leaves line
	// still where it was then, or for -1 the first that was in view before,
	// else the first that was known.
	private int settle(int y, int still) {
		RowHeights heights = lines.wrapped();
		if (heights == null) {
			return y;
		}
		int seen = lineAt(getScrollY());
		for (boolean moved = true; moved; ) {
			moved = false;
			int first = lineAt(y);
			int last = lineAt(y + getHeight());
			// Its heading may turn out to be code.
			styles.show(first, last + 1);
			int anchor = still;
			for (int n = seen > first && seen <= last ? seen : first;
					anchor < 0 && n <= last; ++n) {
				if (heights.knows(n)) {
					anchor = n;
				}
			}
			anchor = anchor < 0 ? first : anchor;
			float top = lines.top(anchor);
			for (int n = first; n <= last; ++n) {
				moved |= know(n);
			}
			if (moved) {
				y += Math.round(lines.top(anchor) - top);
			}
		}
		return y;
	}

	@Override
	public void computeScroll() {
		if (document != null) {
			flingOn();
			docs.prepare();
		}
	}

	private void flingOn() {
		if (!scroller.computeScrollOffset()) {
			return;
		}
		int y = scroller.getCurrY() + flingShift;
		int velocity = (int) scroller.getCurrVelocity();
		if (y <= 0 && getScrollY() > 0) {
			edgeTop.onAbsorb(velocity);
		} else if (y >= maxScrollY() && getScrollY() < maxScrollY()) {
			edgeBottom.onAbsorb(velocity);
		}
		caretIntoViewWhenLaidOut = false;
		boolean ends = y < 0 || y > maxScrollY();
		int shift = flingShift;
		// One up or down leaves the sides to what moved them meanwhile.
		scrollInside(scroller.getStartX() == scroller.getFinalX()
				? getScrollX() : scroller.getCurrX(), y, true, -1);
		y += flingShift - shift;
		if (ends && (y < 0 || y > maxScrollY())) {
			scroller.forceFinished(true);
		}
		postInvalidateOnAnimation();
	}

	@Override
	public boolean onHoverEvent(MotionEvent event) {
		if (!event.isFromSource(InputDevice.SOURCE_MOUSE) &&
				accessibility.exploresByTouch()) {
			exploredX = event.getX();
			exploredY = event.getY();
		}
		return super.onHoverEvent(event);
	}

	@Override
	protected boolean dispatchHoverEvent(MotionEvent event) {
		return accessibility.hovers(event) || super.dispatchHoverEvent(event);
	}

	void forgetExplored() {
		exploredX = Float.NaN;
	}

	// The gesture detector calls performClick for a tap.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		int action = event.getActionMasked();
		held = action != MotionEvent.ACTION_UP &&
				action != MotionEvent.ACTION_CANCEL;
		if (action == MotionEvent.ACTION_DOWN) {
			restored = null;
			block = null;
		}
		if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
			return mouse(event) || super.onTouchEvent(event);
		}
		if (action == MotionEvent.ACTION_DOWN) {
			touchDx = touchDy = 0;
			if ((isReadOnly() || keepsScrolled && canScrollVertically(-1)) &&
					getParent() != null) {
				// Of a sheet, which a drag on its code does not move.
				getParent().requestDisallowInterceptTouchEvent(true);
			}
			if (document != null && accessibility.exploresByTouch()) {
				placeExploredTouch(event.getX(), event.getY());
			}
		}
		if (touchDx == 0 && touchDy == 0) {
			return touch(event);
		}
		MotionEvent moved = MotionEvent.obtain(event);
		moved.offsetLocation(touchDx, touchDy);
		try {
			return touch(moved);
		} finally {
			moved.recycle();
		}
	}

	private void placeExploredTouch(float x, float y) {
		if (Float.isNaN(exploredX)) {
			Text text = document.text();
			int head = document.selection().head();
			int n = text.lineOf(head);
			touchDx = textLeft(text.lineCount()) +
					layoutOf(n).xOf(head - text.lineStart(n)) -
					getScrollX() - x;
			touchDy = lineTop(n) + (rowTop(head) + rowBottom(head)) / 2f -
					getScrollY() - y;
		} else {
			touchDx = exploredX - x;
			touchDy = exploredY - y;
		}
	}

	private boolean touch(MotionEvent event) {
		int action = event.getActionMasked();
		if (dragging == DRAG_DROP && action != MotionEvent.ACTION_DOWN) {
			// The touch that started a drag of text ends under it.
			return true;
		}
		if (action == MotionEvent.ACTION_DOWN) {
			dragging = 0;
			moved = false;
			downX = event.getX();
			downY = event.getY();
			// Nor is it on a handle: an explored press beside one is
			// for the word there.
			if (!accessibility.exploresByTouch()) {
				grabHandle(downX, downY);
			}
			fixPressed = fixAt(downX, downY);
			if (fixPressed >= 0) {
				invalidate();
			}
		} else if (fixPressed >= 0 && (action != MotionEvent.ACTION_MOVE ||
				fixAt(event.getX(), event.getY()) != fixPressed)) {
			fixPressed = -1;
			invalidate();
		}
		boolean handled = dragging == DRAG_HANDLE ||
				gestures.onTouchEvent(event);
		if (dragging != 0 && document != null) {
			dragX = event.getX();
			dragY = event.getY();
			if (action == MotionEvent.ACTION_MOVE) {
				if (moved || Math.abs(dragX - downX) > touchSlop ||
						Math.abs(dragY - downY) > touchSlop) {
					moved = true;
					toolbar.hide();
				}
				if (moved || dragging != DRAG_LINES &&
						(dragging != DRAG_WORDS || !dragWaits)) {
					dragSelection();
				}
			} else if (action == MotionEvent.ACTION_UP ||
					action == MotionEvent.ACTION_CANCEL) {
				drop();
			}
			return true;
		}
		if (action == MotionEvent.ACTION_UP ||
				action == MotionEvent.ACTION_CANCEL) {
			edgeTop.onRelease();
			edgeBottom.onRelease();
			edgeLeft.onRelease();
			edgeRight.onRelease();
			postInvalidateOnAnimation();
		}
		return handled || super.onTouchEvent(event);
	}

	@Override
	public boolean onGenericMotionEvent(MotionEvent event) {
		if (document != null &&
				event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
				event.getAction() == MotionEvent.ACTION_SCROLL) {
			float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
			float h = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
			if ((event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) {
				h = -v;
				v = 0;
			}
			if (v != 0 || h != 0) {
				restored = null;
				ViewConfiguration config = ViewConfiguration.get(getContext());
				scroller.forceFinished(true);
				caretIntoViewWhenLaidOut = false;
				scrollInside(getScrollX() + Math.round(h *
								ViewConfigurationCompat
										.getScaledHorizontalScrollFactor(config,
												getContext())),
						getScrollY() - Math.round(v * ViewConfigurationCompat
								.getScaledVerticalScrollFactor(config,
										getContext())), true);
				awakenScrollBars();
				return true;
			}
		}
		return super.onGenericMotionEvent(event);
	}

	@RequiresApi(Build.VERSION_CODES.N)
	@Override
	public PointerIcon onResolvePointerIcon(MotionEvent event, int index) {
		// Android asks what lies beneath where what lies over has no sign
		// of its own: over a sheet or a bar this is none of the text.
		if (document != null && event.isFromSource(InputDevice.SOURCE_MOUSE) &&
				event.getX(index) >= textLeft(document.text().lineCount()) &&
				PictureCover.isBare(this, event.getX(index),
						event.getY(index))) {
			return PointerIcon.getSystemIcon(getContext(),
					PointerIcon.TYPE_TEXT);
		}
		return super.onResolvePointerIcon(event, index);
	}

	@Override
	protected void onCreateContextMenu(ContextMenu menu) {
		if (document != null) {
			SelectionToolbar.fill(menu, offered(),
					item -> contextMenuAction(item.getItemId()));
		}
	}

	@Override
	public void addExtraDataToAccessibilityNodeInfo(
			@NonNull AccessibilityNodeInfo info, @NonNull String key,
			@Nullable Bundle arguments) {
		super.addExtraDataToAccessibilityNodeInfo(info, key, arguments);
		accessibility.addExtraData(info, key, arguments);
	}

	@Override
	public CharSequence getAccessibilityClassName() {
		// While a tap is heard the code takes no input: no edit box.
		return (onTap != null || isReadOnly() ? TextView.class : EditText.class).getName();
	}

	// Takes text dragged over the view, as TextView does: the caret
	// follows it, the text scrolls near an edge, and a drop moves text
	// dragged from here and inserts text from elsewhere, as one step. A
	// drag that ends with the text unchanged leaves the selection as it was.
	@Override
	public boolean onDragEvent(DragEvent event) {
		if (document == null) {
			return false;
		}
		switch (event.getAction()) {
			case DragEvent.ACTION_DRAG_STARTED:
				// Of a drag whose end never came.
				beforeDrag = null;
				return onTap == null && !isReadOnly() &&
						event.getClipDescription() != null &&
						event.getClipDescription().hasMimeType("text/*");
			case DragEvent.ACTION_DRAG_ENTERED:
				requestFocus();
				// A caret without its handle follows the drag.
				handler.removeCallbacks(hideCaretHandle);
				caretHandle = false;
				int offset = offsetAt(event.getX(), event.getY());
				if (beforeDrag == null) {
					beforeDrag = document.selection();
					handlesBeforeDrag = touched == document.selection();
					revisionBeforeDrag = document.revision();
				}
				touch.dragHandle(offset, offset);
				startDrag(DRAG_DROP, event.getX(), event.getY());
				return true;
			case DragEvent.ACTION_DRAG_LOCATION:
				if (dragging == DRAG_DROP) {
					dragX = event.getX();
					dragY = event.getY();
					dragSelection();
				}
				return true;
			case DragEvent.ACTION_DROP:
				dragging = 0;
				drop(event);
				return true;
			default:
				if (dragging == DRAG_DROP) {
					dragging = 0;
					tellLines();
				}
				if (event.getAction() == DragEvent.ACTION_DRAG_ENDED) {
					putBackSelection();
				}
				return true;
		}
	}

	private void putBackSelection() {
		Document.Selection before = beforeDrag;
		beforeDrag = null;
		if (before == null || revisionBeforeDrag != document.revision()) {
			return;
		}
		select(before.anchor(), before.head());
		touched = handlesBeforeDrag ? document.selection() : null;
		invalidate();
	}

	@Override
	public boolean onCheckIsTextEditor() {
		return !isReadOnly();
	}

	@Override
	public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
		if (document == null || isReadOnly()) {
			return null;
		}
		heardAsProse = docs.isWriting();
		outAttrs.inputType = heardAsProse ? PROSE : inputType;
		outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI |
				EditorInfo.IME_FLAG_NO_FULLSCREEN |
				EditorInfo.IME_FLAG_NO_ENTER_ACTION;
		Document.Selection selection = document.selection();
		outAttrs.initialSelStart = selection.anchor();
		outAttrs.initialSelEnd = selection.head();
		outAttrs.initialCapsMode = capsMode(PROSE);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
				selection.end() - selection.start() <= TextInput.MAX_READ) {
			Text text = document.text();
			int from = Math.max(0, selection.start() - TextInput.MAX_READ / 4);
			outAttrs.setInitialSurroundingSubText(text.substring(from,
					Math.min(text.length(),
							selection.end() + TextInput.MAX_READ / 4)), from);
		}
		CodeInputConnection connection = new CodeInputConnection(this,
				document, session);
		connections.add(connection);
		if (active == null) {
			active = connection;
		}
		return connection;
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		// The toolbar is what is open here, and goes first.
		if (keyCode == KeyEvent.KEYCODE_ESCAPE && toolbar.isShown()) {
			toolbar.dismiss();
			return true;
		}
		if (escapeTab.leaves(event)) {
			return super.onKeyDown(keyCode, event);
		}
		// The editor takes Escape: left over, Android 6 makes Back of it
		// and leaves the app. A view to look at, in a dialog, passes it on.
		// With Ctrl or Alt it is left over: Android makes Menu or Home of it.
		if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers() &&
				(tabIndents ||
						document != null && !document.isReadOnly())) {
			// A selection with no toolbar, as a writing tool leaves it: the
			// next key would replace it.
			if (document != null && !document.selection().isEmpty()) {
				dropSelection();
			}
			return true;
		}
		if (keys == null ||
				(keyCode == KeyEvent.KEYCODE_TAB && !tabIndents)) {
			return super.onKeyDown(keyCode, event);
		}
		int meta = event.getMetaState();
		if (awaiting != null) {
			return takes(keyCode, event) && drops() ||
					super.onKeyDown(keyCode, event);
		}
		if (names() != null && nameKey(keyCode, event)) {
			action("key", event.getAction(), keyCode, meta, null);
			return true;
		}
		// Alt+Enter, the quick fix key of Android Studio, applies the
		// first fix of the caret's line.
		if ((keyCode == KeyEvent.KEYCODE_ENTER ||
				keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
				event.isAltPressed() && !event.isCtrlPressed() &&
				!caretLineFixes().isEmpty()) {
			action("key", event.getAction(), keyCode, meta, null);
			if (event.getRepeatCount() == 0) {
				applyCaretLineFix(0);
			}
			return true;
		}
		LineTools.Act lineAct = LineTools.act(keyCode, event);
		if (lineAct != null && offersLines() && !isReadOnly()) {
			editLines(lineAct);
			return true;
		}
		int c = event.getUnicodeChar(meta);
		if ((c & KeyCharacterMap.COMBINING_ACCENT) != 0 &&
				KeyCommands.types(meta)) {
			action("key", event.getAction(), keyCode, meta, null);
			deadChar = c & KeyCharacterMap.COMBINING_ACCENT_MASK;
			return true;
		}
		String typed = c != 0 ? new String(Character.toChars(c)) : null;
		if (deadChar != 0 && KeyCommands.command(keyCode, meta) != null) {
			deadChar = 0;
		} else if (deadChar != 0 && c != 0) {
			// An accent that does not combine stays in front, as on Android.
			int combined = KeyEvent.getDeadChar(deadChar, c);
			typed = combined != 0
					? new String(Character.toChars(combined))
					: new String(Character.toChars(deadChar)) + typed;
			deadChar = 0;
		}
		if (KeyCommands.command(keyCode, meta) ==
				KeyCommands.Command.PASTE) {
			recordClip();
		}
		action("key", event.getAction(), keyCode, meta, typed);
		return key(keyCode, meta, typed) || super.onKeyDown(keyCode, event);
	}

	// Whether the last Alt+Left pressed went back.
	private boolean wentBack;
	// Where a click with Ctrl on a name went down, else -1.
	private int ctrlClick = -1;

	// The keys of other editors for a name: F12 Definition, Shift+F12
	// Uses, F2 Rename, Ctrl+Q the docs, Alt+Left back, where the way back has a place,
	// else the caret moves as without Alt. A key held down does it once.
	private boolean nameKey(int keyCode, KeyEvent event) {
		boolean shift = event.isShiftPressed();
		boolean ctrl = event.isCtrlPressed();
		boolean alt = event.isAltPressed();
		boolean once = event.getRepeatCount() == 0;
		if (keyCode == KeyEvent.KEYCODE_F12 && !ctrl && !alt &&
				(shift || names.definable())) {
			if (once && shift) {
				names.uses(false);
			} else if (once) {
				names.definition();
			}
			return true;
		} else if (keyCode == KeyEvent.KEYCODE_F2 && !shift && !ctrl &&
				!alt) {
			if (once) {
				names.uses(true);
			}
			return true;
		} else if (keyCode == KeyEvent.KEYCODE_Q && ctrl && !shift && !alt) {
			if (once) {
				names.lookUp();
			}
			return true;
		}
		if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT || !alt || ctrl || shift) {
			return false;
		} else if (once) {
			wentBack = names.back();
		}
		// Held, it does not move the caret from where it went back to.
		return wentBack;
	}

	// Back closes the toolbar first while Back comes as a key: before Android
	// 13, and later while predictive back is off for the app.
	@Override
	public boolean onKeyPreIme(int keyCode, KeyEvent event) {
		if (keyCode == KeyEvent.KEYCODE_BACK && toolbar.isShown()) {
			if (event.getAction() == KeyEvent.ACTION_UP) {
				toolbar.dismiss();
			}
			return true;
		}
		return super.onKeyPreIme(keyCode, event);
	}

	@Override
	public boolean onKeyMultiple(int keyCode, int count, KeyEvent event) {
		String characters = event.getCharacters();
		action("key", event.getAction(), keyCode, 0, characters);
		return keyCode == KeyEvent.KEYCODE_UNKNOWN && characters != null &&
				keys != null && (drops() || key(keyCode, 0, characters)) ||
				super.onKeyMultiple(keyCode, count, event);
	}

	@Override
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (escapeTab.leaves(event)) {
			return super.onKeyUp(keyCode, event);
		}
		int meta = event.getMetaState();
		action("key", event.getAction(), keyCode, meta, null);
		return keys != null &&
				(keyCode != KeyEvent.KEYCODE_TAB || tabIndents) &&
				takes(keyCode, event) || super.onKeyUp(keyCode, event);
	}

	// Whether the key is a command or types something.
	private static boolean takes(int keyCode, KeyEvent event) {
		int meta = event.getMetaState();
		return KeyCommands.command(keyCode, meta) != null ||
				KeyCommands.types(meta) && event.getUnicodeChar(meta) != 0;
	}

	@Override
	public WindowInsets onApplyWindowInsets(WindowInsets windowInsets) {
		// Only the insets given: with the view, AndroidX below Android 11
		// adds the keyboard read from the window, which a host that made
		// room for it has already taken off the view's height.
		given = WindowInsetsCompat.toWindowInsetsCompat(windowInsets)
				.getInsets(WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.displayCutout() |
						WindowInsetsCompat.Type.ime());
		fitInsets(isFocused());
		return windowInsets;
	}

	// More room taken at the bottom keeps the caret's line clear of it.
	private void fitInsets(boolean reveal) {
		int bottom = insets.bottom;
		insets = Insets.of(given.left, given.top, given.right, Math.max(given.bottom, cover));
		// Those at the sides take width from the rows.
		wrapAnew(getHeight());
		if (insets.bottom > bottom && reveal) {
			bringCaretIntoView();
		} else {
			scrollInside(getScrollX(), getScrollY());
		}
		invalidate();
	}

	@Override
	public void draw(@NonNull Canvas canvas) {
		super.draw(canvas);
		int w = getWidth();
		int h = getHeight();
		boolean more = drawEdge(canvas, edgeTop, 0, 0, 0, w, h);
		more |= drawEdge(canvas, edgeBottom, w, h, 180, w, h);
		more |= drawEdge(canvas, edgeLeft, 0, h, 270, h, w);
		more |= drawEdge(canvas, edgeRight, w, 0, 90, h, w);
		if (more) {
			postInvalidateOnAnimation();
		}
	}

	@Override
	protected int computeVerticalScrollRange() {
		return document == null ? 0 : maxScrollY() + getHeight();
	}

	@Override
	protected int computeHorizontalScrollRange() {
		return document == null ? 0 : maxScrollX() + getWidth();
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if (document != null) {
			connect();
		}
	}

	@Override
	protected void onDetachedFromWindow() {
		closeInput();
		disconnect();
		toolbar.close();
		super.onDetachedFromWindow();
	}

	@Override
	protected void onScrollChanged(int l, int t, int oldl, int oldt) {
		super.onScrollChanged(l, t, oldl, oldt);
		toolbar.moved();
	}

	@Override
	protected void onFocusChanged(boolean gainFocus, int direction,
			@Nullable Rect previouslyFocusedRect) {
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
		deadChar = 0;
		if (!gainFocus) {
			touched = null;
			toolbar.close();
		}
		restartBlink();
		invalidate();
	}

	@Override
	public void onWindowFocusChanged(boolean hasWindowFocus) {
		super.onWindowFocusChanged(hasWindowFocus);
		if (hasWindowFocus) {
			accessibility.windowFocused();
			if (keyboardOnFocus) {
				showKeyboardWhenFocused();
			}
		}
		restartBlink();
		invalidate();
	}

	/** Show the keyboard, taking the focus, once the window has the focus. */
	public void showKeyboardWhenFocused() {
		keyboardOnFocus = !hasWindowFocus();
		if (!keyboardOnFocus) {
			// Through the window's insets: once, also where the system
			// brings it back itself.
			new SoftwareKeyboardControllerCompat(this).show();
		}
	}

	@Override
	public void invalidate() {
		caretOnly = false;
		super.invalidate();
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		if (document == null) {
			return;
		}
		if (docs.isWaiting()) {
			return;
		}
		boolean recorded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
				canvas.isHardwareAccelerated();
		if (recorded) {
			drawRecorded(canvas);
		} else {
			drawText(canvas);
		}
		drawCaret(canvas);
		drawHandles(canvas);
	}

	@RequiresApi(Build.VERSION_CODES.Q)
	private void drawRecorded(Canvas canvas) {
		if (content == null) {
			content = new RenderNode("text");
		}
		RenderNode node = (RenderNode) content;
		int scrollX = getScrollX();
		int scrollY = getScrollY();
		if (!caretOnly || !node.hasDisplayList() ||
				node.getLeft() != scrollX || node.getTop() != scrollY ||
				node.getWidth() != getWidth() ||
				node.getHeight() != getHeight()) {
			node.setPosition(scrollX, scrollY, scrollX + getWidth(),
					scrollY + getHeight());
			RecordingCanvas recording = node.beginRecording();
			try {
				recording.translate(-scrollX, -scrollY);
				drawText(recording);
			} finally {
				node.endRecording();
			}
		}
		canvas.drawRenderNode(node);
	}

	private void drawCaret(Canvas canvas) {
		if (!caretOn || !caretShown) {
			return;
		}
		CodeAppearance a = appearance;
		int scrollY = getScrollY();
		int save = canvas.save();
		canvas.clipRect(caretClipLeft, scrollY,
				getScrollX() + getWidth() - insets.right,
				scrollY + getHeight());
		fill.setColor(a.caretColor);
		canvas.drawRect(caretX - a.caretWidth / 2, caretTop,
				caretX + a.caretWidth / 2, caretTop + caretHeight, fill);
		canvas.restoreToCount(save);
	}

	// Draws everything but the caret, and remembers where the caret goes.
	private void drawText(Canvas canvas) {
		cache.nextFrame();
		CodeAppearance a = appearance;
		Text text = document.text();
		int lineCount = text.lineCount();
		int scrollX = getScrollX();
		int scrollY = getScrollY();
		// The text keeps out of the insets at the sides.
		int right = scrollX + getWidth() - insets.right;
		float textTop = textTop();
		float textLeft = textLeft(lineCount);
		float clipLeft = showLineNumbers
				? scrollX + textLeft - a.padding / 2
				: scrollX + insets.left;
		int first = lineAt(scrollY);
		int last = lineAt(scrollY + getHeight());
		if (styles != null) {
			styles.show(first, last + 1);
		}
		show(first, last + 1);
		Document.Selection selection = document.selection();
		int selStart = selection.start();
		int selEnd = selection.end();
		int save = canvas.save();
		canvas.clipRect(clipLeft, scrollY, right, scrollY + getHeight());
		caretShown = false;
		caretClipLeft = clipLeft;
		int lineStart = text.lineStart(first);
		int[] located = marks != null ? marks.located() : null;
		int recordable = RecordBudget.lines(Math.min(last - first,
				getHeight() / a.lineHeight + 1) + 1);
		boolean unrecorded = false;
		shownWidest = 0;
		for (int n = first; n <= last; ++n) {
			String s = text.line(n);
			LineBlocks.Block doc = docs.hiding(n);
			FunctionFolds.Fold fold = folds.closedAt(n);
			if (doc != null) {
				float top = textTop + lines.top(doc.from());
				if (docs.selects(doc)) {
					fill.setColor(a.selectionColor);
					canvas.drawRect(clipLeft, top, right, top + doc.height(),
							fill);
				}
				canvas.translate(scrollX + textLeft, top);
				DocPage page = RenderedDocs.page(doc);
				if (!found.isEmpty()) {
					drawFound(canvas, text, doc, page, selStart, selEnd);
				}
				int start = text.lineStart(doc.from());
				if (docs.isWritten(doc) && !selection.isEmpty()) {
					fill.setColor(a.selectionColor);
					page.drawSelection(canvas, selStart - start,
							selEnd - start, fill);
				}
				page.draw(canvas);
				int caret = docs.isWritten(doc) ? selection.head() - start
						: -1;
				for (DocEdit.Param name : docs.wrong(doc)) {
					// One that is being typed is not wrong yet.
					if (caret < name.start() || caret > name.end()) {
						page.eachPart(canvas, name.start(), name.end(),
								(l, t, r, b) -> {
									canvas.translate(0, b - a.lineHeight);
									drawWave(canvas, l, r);
									canvas.translate(0, a.lineHeight - b);
								});
					}
				}
				String hint = docs.isWritten(doc) ? docs.hint() : null;
				if (hint != null) {
					page.drawHint(canvas, hint);
				}
				if (docs.isWritten(doc) && composingStart >= start &&
						composingStart < composingEnd) {
					fill.setColor(a.textColor);
					page.eachPart(canvas, composingStart - start,
							composingEnd - start, (l, t, r, b) -> canvas
									.drawRect(l, b - a.underline, r, b, fill));
				}
				canvas.translate(-scrollX - textLeft, -top);
				if (docs.isWritten(doc) && selection.isEmpty()) {
					caretShown = true;
					caretX = xOf(selStart);
					caretTop = lineTop(text.lineOf(selStart)) +
							rowTop(selStart);
					caretHeight = rowBottom(selStart) - rowTop(selStart);
				} else if (selection.isEmpty() && text.lineOf(selStart) >= n &&
						text.lineOf(selStart) <= doc.to()) {
					caretShown = true;
					caretX = xOf(selStart);
					caretTop = textTop + lines.top(text.lineOf(selStart));
					caretHeight = a.lineHeight;
				}
				Arrays.fill(shown, n - first,
						Math.min(doc.to(), last) - first + 1, null);
				n = doc.to();
				lineStart = n < last ? text.lineStart(n + 1) : lineStart;
				continue;
			}
			LineCache.Line line = cache.get(s,
					styles != null ? styles.runs(n) : null, true);
			shown[n - first] = line;
			LineLayout layout = line.layout();
			int lineHeight = layout.height();
			shownWidest = Math.max(shownWidest, layout.width());
			float top = textTop + lines.top(n);
			int lineEnd = lineStart + s.length();
			boolean band = isBand(n);
			if (bands != null) {
				bands.draw(canvas, n, band, clipLeft, top, right, lineHeight);
			}
			ProjectDiagnostic.Severity severity =
					marks != null ? marks.severity(n) : null;
			if (severity != null) {
				fill.setColor(severity == ProjectDiagnostic.Severity.ERROR
						? a.errorColor
						: a.warningColor);
				canvas.drawRect(clipLeft, top, right, top + lineHeight, fill);
			}
			if (marked(n)) {
				fill.setColor(a.selectionColor);
				canvas.drawRect(clipLeft, top, right, top + lineHeight, fill);
			}
			canvas.translate(textLeft, top);
			if (bands != null && !band) {
				drawWords(canvas, n, layout, s.length(), clipLeft - textLeft,
						right - textLeft, scrollY - top);
			}
			if (!found.isEmpty()) {
				drawFound(canvas, text, lineStart, s, layout,
						selStart - lineStart, selEnd - lineStart,
						clipLeft - textLeft, right - textLeft,
						scrollY - top);
			}
			if (selStart < selEnd && selStart <= lineEnd &&
					selEnd > lineStart) {
				fill.setColor(a.selectionColor);
				int from = Math.max(selStart, lineStart) - lineStart;
				int to = Math.min(selEnd, lineEnd) - lineStart;
				if (from < to) {
					layout.drawSelection(canvas, from, to, fill);
				}
				if (selEnd > lineEnd) {
					// The line break.
					float x = layout.xOf(s.length());
					int row = layout.rows() - 1;
					float breakLeft = layout.isRightToLeft(row)
							? x - a.charWidth : x;
					canvas.drawRect(breakLeft, layout.rowTop(row),
							breakLeft + a.charWidth, lineHeight, fill);
				}
			}
			if (fold != null) {
				canvas.save();
				// The end of a longer line is under what stands for the rest.
				canvas.clipRect(clipLeft - textLeft, 0,
						foldLeft(n, layout) - textLeft, lineHeight);
			}
			if (!s.isEmpty() && !band) {
				boolean record = recordable > 0;
				if (line.needsRecording(canvas)) {
					if (record) {
						--recordable;
					} else {
						unrecorded = true;
					}
				}
				line.draw(canvas, clipLeft - textLeft, right - textLeft,
						lineHeight, record);
			}
			if (fold != null) {
				canvas.restore();
			}
			if (located != null && located[1] == n) {
				drawWave(canvas, layout, s.length(), located[2], located[3]);
			}
			if (composingStart < composingEnd &&
					composingStart <= lineEnd && composingEnd > lineStart) {
				fill.setColor(a.textColor);
				layout.eachPart(canvas, Math.max(composingStart, lineStart) -
								lineStart,
						Math.min(composingEnd, lineEnd) - lineStart,
						(l, t, r, b) -> canvas.drawRect(l, b - a.underline,
								r, b, fill));
			}
			if (selStart == selEnd && selStart >= lineStart &&
					selStart <= lineEnd) {
				caretShown = true;
				caretX = textLeft + layout.xOf(selStart - lineStart);
				int row = layout.rowOf(selStart - lineStart);
				caretTop = top + layout.rowTop(row);
				caretHeight = layout.rowTop(row + 1) - layout.rowTop(row);
			}
			canvas.translate(-textLeft, -top);
			lineStart = lineEnd + 1;
			if (fold != null) {
				drawFold(canvas, fold, s, foldLeft(n, layout), top);
				Arrays.fill(shown, n - first + 1,
						Math.min(fold.to, last) - first + 1, null);
				n = fold.to;
				lineStart = n < last ? text.lineStart(n + 1) : lineStart;
			}
		}
		drawRow(canvas, clipLeft, right, textLeft);
		canvas.restoreToCount(save);
		if (showLineNumbers) {
			drawLineNumbers(canvas, first, last, scrollX + gutterLeft(),
					textTop, lineCount);
		}
		if (unrecorded) {
			// Record the lines drawn directly in the frames to come.
			postInvalidateOnAnimation();
		}
	}

	// What stands for the lines fold hides, behind its first line, s: dots on
	// a ground, and the brace that ends it.
	private void drawFold(Canvas canvas, FunctionFolds.Fold fold, String s,
			float left, float top) {
		CodeAppearance a = appearance;
		float w = a.charWidth;
		float h = a.lineHeight;
		if (folds.selects(fold)) {
			fill.setColor(a.selectionColor);
			canvas.drawRect(left, top, left + foldWidth(s), top + h, fill);
		}
		Paint paint = a.paint;
		paint.setColor(a.textColor);
		canvas.drawText(foldStart(s), left, top + a.baseline, paint);
		float chip = left + foldStart(s).length() * w;
		rowRect.set(chip, top + h * .1f, chip + CHIP * w, top + h * .9f);
		fill.setColor(a.foldChipColor);
		canvas.drawRoundRect(rowRect, h * .25f, h * .25f, fill);
		for (int i = -1; i <= 1; ++i) {
			canvas.drawCircle(chip + (CHIP / 2 + i * .55f) * w, top + h / 2,
					h * .06f, paint);
		}
		canvas.drawText("}", chip + (CHIP + .4f) * w, top + a.baseline, paint);
		int head = document.selection().head();
		if (document.selection().isEmpty() &&
				folds.hiding(document.text().lineOf(head)) == fold) {
			// At the end of the text, which is folded.
			caretShown = true;
			caretX = xOf(head);
			caretTop = top;
			caretHeight = a.lineHeight;
		}
	}

	// Its brace may be in a line of its own, which is hidden.
	private static String foldStart(String s) {
		return s.indexOf('{') < 0 ? " { " : " ";
	}

	private float foldWidth(String s) {
		return (foldStart(s).length() + CHIP + 1.4f) * appearance.charWidth;
	}

	// Where that starts for line n: behind the line, held at the right edge
	// where the line is longer.
	private float foldLeft(int n, LineLayout layout) {
		Text text = document.text();
		return Math.min(textLeft(text.lineCount()) + layout.width(),
				getScrollX() + getWidth() - insets.right -
						foldWidth(text.line(n)));
	}

	// The function that a tap there folds or opens, or null: at the nearest
	// number, or on what stands for the hidden lines. mark is what markAt
	// found.
	@Nullable
	private FunctionFolds.Fold foldAt(float x, float y, int mark) {
		if (document == null || mark >= 0) {
			return null;
		}
		if (showLineNumbers && x < textLeft(document.text().lineCount())) {
			return folds.at(numberAt(y));
		}
		int n = lineAt(y + getScrollY());
		FunctionFolds.Fold fold = folds.closedAt(n);
		float left = fold == null ? 0 : foldLeft(n, layoutOf(n)) - getScrollX();
		return fold != null && y + getScrollY() < lineTop(n) +
				appearance.lineHeight && x >= left && x <= left +
				foldWidth(document.text().line(n)) + appearance.charWidth
				? fold : null;
	}

	// The offsets in view: of a line in one row those from left to right,
	// else those of the rows from top on.
	private int seenFrom(LineLayout layout, float left, float top) {
		return layout.rows() == 1 ? layout.offsetAt(left)
				: layout.rowStart(layout.rowAt(top));
	}

	private int seenTo(LineLayout layout, int length, float right,
			float top) {
		if (layout.rows() == 1) {
			return layout.offsetAt(right);
		}
		int row = layout.rowAt(top + getHeight()) + 1;
		return row < layout.rows() ? layout.rowStart(row) : length;
	}

	// Those of the bands, of which a long line has many more than show.
	private void drawWords(Canvas canvas, int n, LineLayout layout,
			int length, float left, float right, float top) {
		int[] words = bands.words(n);
		if (words == null) {
			return;
		}
		int from = seenFrom(layout, left, top);
		int to = seenTo(layout, length, right, top) + 1;
		int low = 0;
		int high = words.length / 2;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (words[2 * mid + 1] < from) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		for (int i = 2 * low; i < words.length && words[i] <= to; i += 2) {
			layout.eachPart(canvas, Math.min(words[i], length),
					Math.min(words[i + 1], length), (a, rowTop, b, bottom) -> {
						canvas.translate(0, rowTop);
						bands.drawWord(canvas, n, a, b, bottom - rowTop);
						canvas.translate(0, -rowTop);
					});
		}
	}

	// Marks the matches of found in the part of line s from left to right,
	// but the one that is the selection, which the selection marks. It reads
	// the part, and as far beyond as a match is long on each side; where
	// that does not tell, the count does, if it is there.
	private void drawFound(Canvas canvas, Text text, int lineStart, String s,
			LineLayout layout, int selStart, int selEnd, float left,
			float right, float top) {
		int length = found.text().length();
		int from = Columns.markFrom(seenFrom(layout, left, top), length);
		int to = Columns.markTo(seenTo(layout, s.length(), right, top),
				s.length());
		if (from >= to) {
			return;
		}
		fill.setColor(appearance.foundColor);
		foundMarks.begin(canvas, layout, length, selStart, selEnd);
		marksBudget.reset(Search.marksBudget(from, to, length));
		if (Search.marks(s, from, to, found, marksBudget, foundMarks)) {
			return;
		}
		Search.Matches matches = foundMatches;
		if (matches == null || matches.text() != text ||
				!matches.query().equals(found)) {
			return;
		}
		int first = Math.max(lineStart + from,
				lineStart + foundMarks.last + 1);
		for (int i = matches.after(first); i < matches.count() &&
				matches.start(i) < lineStart + to; ++i) {
			foundMarks.at(matches.start(i) - lineStart);
		}
	}

	// The same on a page: the matches that can be read there. Those in what is
	// hidden show with the lines, once Find is at one.
	private void drawFound(Canvas canvas, Text text, LineBlocks.Block doc,
			DocPage page, int selStart, int selEnd) {
		int length = found.text().length();
		int start = text.lineStart(doc.from());
		for (int n = doc.from(); n <= doc.to(); ++n) {
			String s = text.line(n);
			int line = text.lineStart(n);
			marksBudget.reset(Search.marksBudget(0, s.length(), length));
			Search.marks(s, 0, s.length(), found, marksBudget, at -> {
				int from = line + at;
				if ((from != selStart || from + length != selEnd) &&
						page.shows(from - start, from - start + length)) {
					fill.setColor(appearance.foundColor);
					page.drawSelection(canvas, from - start,
							from - start + length, fill);
				}
			});
		}
	}

	private final class FoundMarks implements Search.Mark {
		private Canvas canvas;
		private LineLayout layout;
		private int length;
		private int selStart;
		private int selEnd;
		// The last start marked in this line, or -1.
		private int last;

		private void begin(Canvas canvas, LineLayout layout, int length,
				int selStart, int selEnd) {
			this.canvas = canvas;
			this.layout = layout;
			this.length = length;
			this.selStart = selStart;
			this.selEnd = selEnd;
			last = -1;
		}

		@Override
		public void at(int start) {
			last = start;
			if (start != selStart || start + length != selEnd) {
				layout.drawSelection(canvas, start, start + length, fill);
			}
		}
	}

	float textTop() {
		return getPaddingTop() + insets.top;
	}

	// Without scrolling.
	float lineTop(int n) {
		return textTop() + lines.top(n);
	}

	// Without scrolling.
	int lineAt(float y) {
		return lines.lineAt(y - textTop(), document.text().lineCount());
	}

	float gutterLeft() {
		return getPaddingLeft() + insets.left;
	}

	// Without scrolling.
	float textLeft(int lineCount) {
		return gutterLeft() + gutterWidth(lineCount);
	}

	private float gutterWidth(int lineCount) {
		return showLineNumbers
				? CodeGeometry.gutterWidth(lineCount, appearance.digitWidth,
						appearance.padding)
				: 0;
	}

	// A line on screen may be wider than its characters, for a tab or a
	// wide character; only those count, so the width shrinks with the text.
	float textWidth() {
		int longest = document.text().longestLineLength();
		return Math.max(shownWidest, lines.wrapped() != null &&
				longest <= LineLayout.LONG ? 0
				: longest * appearance.charWidth);
	}

	// Null where each line is one.
	@Nullable
	Rows rows() {
		return lines.wrapped() != null ? rows : null;
	}

	LineLayout layoutOf(int n) {
		return cache.get(document.text().line(n),
				styles != null ? styles.runs(n) : null, false).layout();
	}

	// The last line, or the row under it, can scroll up to the bottom of
	// the space above the system bars or the keyboard, and no further.
	private int maxScrollY() {
		return lines.maxScroll(document.text().lineCount(), textTop(),
				getPaddingBottom() + insets.bottom, getHeight());
	}

	// Never left of where the view is: the lines on screen, whose tabs and
	// wide characters set the width, change as it scrolls up and down, and
	// that must not move it sideways.
	private int maxScrollX() {
		float right = textLeft(document.text().lineCount()) + textWidth() +
				appearance.charWidth + getPaddingRight() + insets.right;
		return Math.max(0, (int) Math.ceil(right - getWidth()));
	}

	// For a scroll of the user: the lines on screen, whose tabs and wide
	// characters set the width, change as it moves up and down, and that
	// must not move it sideways.
	private int keptMaxScrollX() {
		return Math.max(getScrollX(), maxScrollX());
	}

	private void drag(float dx, float dy, MotionEvent e) {
		float x = getScrollX() + dx;
		float y = getScrollY() + dy;
		int maxX = keptMaxScrollX();
		int maxY = maxScrollY();
		float w = getWidth();
		float h = getHeight();
		if (y < 0) {
			edgeTop.onPull(-y / h, e.getX() / w);
		} else if (y > maxY) {
			edgeBottom.onPull((y - maxY) / h, 1 - e.getX() / w);
		}
		if (x < 0) {
			edgeLeft.onPull(-x / w, 1 - e.getY() / h);
		} else if (x > maxX) {
			edgeRight.onPull((x - maxX) / w, e.getY() / h);
		}
		caretIntoViewWhenLaidOut = false;
		scrollInside(Math.round(x), Math.round(y), true);
		postInvalidateOnAnimation();
	}

	// For a line break the keyboard commits.
	void enter() {
		if (keys != null && !drops()) {
			action("command", "enter");
			commands.enter();
			bringCaretIntoView();
		}
	}

	// Whether text is a shader that takes the place of the untouched
	// template when it is pasted.
	boolean replacesTemplate(CharSequence text) {
		return keys != null && keys.replacesTemplate(Text.of(text));
	}

	// For a text the keyboard commits from its clipboard.
	void paste(CharSequence text) {
		if (keys != null) {
			action("command", "paste");
			keys.paste(Text.of(text));
			bringCaretIntoView();
		}
	}

	// For a Tab key on the screen.
	public void tab() {
		if (keys != null && !drops()) {
			action("key", KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, null);
			key(KeyEvent.KEYCODE_TAB, 0, null);
		}
	}

	// Returns whether it is known.
	boolean contextMenuAction(int id) {
		if (id == R.id.look_up) {
			return lookUpSelection();
		} else if (id == R.id.to_library) {
			return toLibrary();
		} else if (describe(id)) {
			return true;
		} else if (id == android.R.id.shareText) {
			share();
			return true;
		}
		KeyCommands.Command command = KeyCommands.contextMenuCommand(id);
		if (command != null) {
			menuCommand(id, command);
		}
		return command != null;
	}

	// Runs the command of context menu action id; returns whether it did
	// what it was asked.
	private boolean menuCommand(int id, KeyCommands.Command command) {
		if (keys == null || drops()) {
			return false;
		}
		if (command == KeyCommands.Command.PASTE) {
			recordClip();
		}
		action("contextMenu", id);
		boolean done = tells(command) || keys.run(command, false, 0);
		bringCaretIntoView();
		return done;
	}

	// Returns whether the toolbar is done. Select all keeps it, and a copy
	// leaves the caret behind the text, as the platform's do.
	boolean toolbarAction(int id) {
		if (id == R.id.look_up) {
			return lookUpSelection();
		} else if (id == R.id.to_library) {
			return toLibrary();
		} else if (describe(id)) {
			return true;
		} else if (id == R.id.comment_out || id == R.id.comment_in) {
			return editLines(LineTools.Act.COMMENT);
		}
		KeyCommands.Command command = KeyCommands.contextMenuCommand(id);
		boolean done;
		selecting = true;
		try {
			done = command != null
					? menuCommand(id, command)
					: id == android.R.id.shareText && share();
		} finally {
			selecting = false;
		}
		Document.Selection selection = document.selection();
		if (command == KeyCommands.Command.SELECT_ALL) {
			touched = selection;
			invalidate();
			toolbar.show();
			return false;
		}
		if (done) {
			// A paste puts the caret behind what it pasted.
			if (command != KeyCommands.Command.PASTE) {
				select(selection.end(), selection.end());
			}
			touched = null;
			invalidate();
		}
		return done;
	}

	// Offers the selection to other apps through the platform's chooser,
	// as TextView does; returns false if it did not, which it says when
	// the selection is too large to send.
	private boolean share() {
		Document.Selection selection = document.selection();
		if (selection.isEmpty() || tooLargeToSend(selection)) {
			return false;
		}
		Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
				.putExtra(Intent.EXTRA_TEXT, document.text().substring(
						selection.start(), selection.end()));
		try {
			getContext().startActivity(Intent.createChooser(send, null));
			return true;
		} catch (RuntimeException e) {
			// Too large after all, or nothing to share with.
			showTooLarge();
			return false;
		}
	}

	// Starts intent, an activity of another app that processes text,
	// with the selected text. The text it returns replaces the
	// selection as one step, as in TextView, if the host takes results;
	// else the intent says the text is read only. Returns false if the
	// selection is too large to send, which it says.
	boolean processText(Intent intent) {
		Document.Selection selection = document.selection();
		if (tooLargeToSend(selection)) {
			return false;
		}
		intent.putExtra(Intent.EXTRA_PROCESS_TEXT, document.text().substring(
				selection.start(), selection.end()));
		ActivityResultRegistry registry = resultRegistry();
		AtomicReference<ActivityResultLauncher<Intent>> launcher =
				new AtomicReference<>();
		try {
			if (registry == null) {
				getContext().startActivity(intent);
				return true;
			}
			launcher.set(registry.register(PROCESS_TEXT,
					new ActivityResultContracts.StartActivityForResult(),
					result -> {
						launcher.get().unregister();
						processed(result);
					}));
			launcher.get().launch(intent);
			return true;
		} catch (RuntimeException e) {
			if (launcher.get() != null) {
				launcher.get().unregister();
			}
			showTooLarge();
			return false;
		}
	}

	// The text an activity returned replaces the selection; without
	// one, the selection collapses to its end, as in TextView.
	private void processed(ActivityResult result) {
		Intent data = result.getData();
		if (document == null || keys == null) {
			return;
		}
		if (result.getResultCode() != Activity.RESULT_OK || data == null) {
			Document.Selection selection = document.selection();
			move(selection.end(), selection.end(), true);
			touched = null;
			invalidate();
			return;
		}
		CharSequence text = data.getCharSequenceExtra(
				Intent.EXTRA_PROCESS_TEXT);
		if (text != null && keys.paste(Text.of(text))) {
			bringCaretIntoView();
		}
	}

	private boolean tooLargeToSend(Document.Selection selection) {
		if (selection.end() - selection.start() <= MAX_CLIP) {
			return false;
		}
		showTooLarge();
		return true;
	}

	private void showTooLarge() {
		Toast.makeText(getContext(), R.string.selection_too_large,
				Toast.LENGTH_SHORT).show();
	}

	// Null when no result is taken: the text is read only then.
	private ActivityResultRegistry resultRegistry() {
		if (isReadOnly()) {
			return null;
		}
		for (Context context = getContext(); context instanceof ContextWrapper;
				context = ((ContextWrapper) context).getBaseContext()) {
			if (context instanceof ActivityResultRegistryOwner owner) {
				return owner.getActivityResultRegistry();
			}
		}
		return null;
	}

	// The user closed the toolbar, which then drops a selection as the
	// platform's does, or something else closed it.
	void toolbarClosed(boolean dismissed) {
		if (dismissed && touched != null) {
			dropSelection();
		} else {
			showCaretHandle();
		}
	}

	private void dropSelection() {
		// The document's end: a change may have moved it since.
		int end = document.selection().end();
		move(end, end, true);
		touched = null;
		invalidate();
	}

	// What other apps offer for the selected text.
	void addProcessText(Menu menu) {
		if (!document.selection().isEmpty()) {
			ProcessText.addTo(menu, getContext(), resultRegistry() == null);
		}
	}

	// Ids of android.R.id, look_up, to_library, describe or
	// description_change.
	int[] offered() {
		Document.Selection selection = document.selection();
		ClipboardManager manager = clipboardManager();
		int[] ids = TextActions.offered(selection.start(), selection.end(),
				document.text().length(),
				manager != null && manager.hasPrimaryClip(), isReadOnly());
		int own = selectedWord() != null ? R.id.look_up
				: offersToLibrary() ? R.id.to_library : 0;
		int describe = isReadOnly() || names() == null ? 0
				: names().describes(true);
		ids = own == 0 ? ids : with(ids, own);
		ids = describe == 0 ? ids : with(ids, describe);
		LineTools tools = lineTools();
		return selection.isEmpty() || !offersLines() || !tools.commentable()
				? ids
				: with(ids, tools.commented() ? R.id.comment_in
						: R.id.comment_out);
	}

	private static int[] with(int[] ids, int own) {
		// After paste, before what goes to the overflow first.
		int at = 0;
		while (at < ids.length && ids[at] != android.R.id.shareText &&
				ids[at] != android.R.id.selectAll) {
			++at;
		}
		int[] with = new int[ids.length + 1];
		System.arraycopy(ids, 0, with, 0, at);
		with[at] = own;
		System.arraycopy(ids, at, with, at + 1, ids.length - at);
		return with;
	}

	// Whether a function may be selected: its body begins there.
	boolean offersToLibrary() {
		if (toLibrary == null || document == null || isReadOnly()) {
			return false;
		}
		Text text = document.text();
		int start = document.selection().start();
		int end = document.selection().end();
		for (int i = text.lineOf(start), last = text.lineOf(end); i <= last;
				++i) {
			int at = text.lineStart(i);
			int brace = text.line(i).indexOf('{', Math.max(0, start - at));
			if (brace > -1 && at + brace < end) {
				return true;
			}
		}
		return false;
	}

	// Returns whether id is that action.
	boolean describe(int id) {
		if (id != R.id.describe && id != R.id.description_change) {
			return false;
		} else if (names() != null && !drops()) {
			names().describe(true);
		}
		return true;
	}

	// Returns whether it could.
	boolean toLibrary() {
		boolean offers = offersToLibrary();
		if (offers) {
			toLibrary.run();
		}
		return offers;
	}

	// Returns the selection if it is one word that can be looked up,
	// else null.
	@Nullable
	private String selectedWord() {
		Document.Selection selection = document.selection();
		int start = selection.start();
		int end = selection.end();
		if (lookUp == null || start == end || end - start > MAX_WORD) {
			return null;
		}
		String word = document.text().substring(start, end);
		for (int i = 0; i < word.length(); ++i) {
			char c = word.charAt(i);
			if (!(c == '_' || (c >= 'a' && c <= 'z') ||
					(c >= 'A' && c <= 'Z') ||
					(i > 0 && c >= '0' && c <= '9'))) {
				return null;
			}
		}
		return lookUp.has(word) ? word : null;
	}

	@Nullable
	String lookUpWord() {
		return document != null ? selectedWord() : null;
	}

	// Returns whether it could.
	boolean lookUpSelection() {
		String word = selectedWord();
		if (word != null) {
			lookUp.lookUp(word);
		}
		return word != null;
	}

	private void toggleToolbar() {
		if (toolbar.isShown()) {
			toolbar.close();
		} else {
			showToolbar();
		}
	}

	// Shows the toolbar for a touch, and, as Editor does when it starts
	// one for a selection, the keyboard, to type over the selection.
	private void showToolbar() {
		handler.removeCallbacks(hideCaretHandle);
		if (dragging != 0) {
			return;
		}
		boolean starting = !toolbar.isShown();
		toolbar.show();
		if (starting && toolbar.isShown() &&
				!document.selection().isEmpty()) {
			showKeyboard();
		}
	}

	// Puts the part of the selection on screen, and the handles under
	// it, into out, in the view's coordinates; above the view, which hides
	// the toolbar, if none is.
	void selectionRect(Rect out) {
		Text text = document.text();
		Document.Selection selection = document.selection();
		int lineCount = text.lineCount();
		int first = text.lineOf(selection.start());
		int last = text.lineOf(selection.end());
		int scrollX = getScrollX();
		int scrollY = getScrollY();
		float visibleLeft = textLeft(lineCount);
		float left = visibleLeft;
		float right = getWidth() - insets.right;
		if (first == last && rowTop(selection.start()) ==
				rowTop(selection.end())) {
			float[] span = new float[2];
			LineBlocks.Block doc = docs.hiding(first);
			int start = text.lineStart(doc != null ? doc.from() : first);
			if (doc != null) {
				RenderedDocs.page(doc).spanOf(selection.start() - start,
						selection.end() - start, span);
				right = visibleLeft + span[1];
				left += span[0];
			} else {
				layoutOf(first).spanOf(selection.start() - start,
						selection.end() - start, span);
				left += span[0] - scrollX;
				right = visibleLeft + span[1] - scrollX;
			}
		}
		float top = lineTop(first) + rowTop(selection.start()) - scrollY;
		float bottom = lineTop(last) + rowBottom(selection.end()) - scrollY +
				handles.height();
		left = Math.max(left, visibleLeft);
		right = Math.min(right, getWidth() - insets.right);
		top = Math.max(top, insets.top);
		bottom = Math.min(bottom, getHeight() - insets.bottom);
		if (left > right || top >= bottom) {
			out.set(0, -2, 0, -1);
		} else {
			out.set((int) left, (int) top, (int) Math.ceil(right),
					(int) Math.ceil(bottom));
		}
	}

	// null for a character of a line that is not on screen. A character of
	// a line on screen that runs past its edge has its place beyond the
	// edge: TalkBack finds lines by the places of characters, and would
	// cut such a line into pieces at each character it gets no place for.
	void characterBounds(int offset, RectF[] out) {
		Text text = document.text();
		int lineCount = text.lineCount();
		int[] location = new int[2];
		getLocationOnScreen(location);
		float left = textLeft(lineCount);
		float dx = location[0] - getScrollX();
		float dy = location[1] - getScrollY();
		// Line by line, each walked once.
		for (int i = 0; i < out.length; ) {
			int n = text.lineOf(offset + i);
			int from = offset + i - text.lineStart(n);
			int length = text.line(n).length();
			int count = Math.min(out.length - i, length - from + 1);
			FunctionFolds.Fold fold = folds.hiding(n);
			if (fold != null) {
				float start = foldLeft(fold.from, layoutOf(fold.from)) + dx;
				float top = lineTop(n) + dy;
				RectF at = new RectF(start, top, start + foldWidth(
						text.line(fold.from)), top + appearance.lineHeight);
				boolean seen = at.bottom > location[1] + insets.top &&
						at.top < location[1] + getHeight() - insets.bottom;
				Arrays.fill(out, i, i + count, seen ? at : null);
				i += count;
				continue;
			}
			LineBlocks.Block doc = docs.hiding(n);
			if (docs.isWritten(doc)) {
				boundsOnPage(doc, offset + i, count, left + location[0],
						dy, i, out);
				i += count;
				continue;
			}
			LineLayout layout = layoutOf(n);
			if (layout.rows() > 1 || !layout.isLeftToRight()) {
				boundsInRows(layout, from, count, length, left + dx,
						lineTop(n) + dy, dy, i, out);
				i += count;
				continue;
			}
			int to = Math.min(from + count, length);
			float[] xs = new float[to - from + 1];
			layout.xsOf(from, to, xs);
			float top = lineTop(n);
			float bottom = top + layout.height();
			boolean shown = bottom > getScrollY() + insets.top &&
					top < getScrollY() + getHeight() - insets.bottom;
			for (int column = from; column < from + count; ++column, ++i) {
				float x = left + xs[column - from];
				float right = left + xs[Math.min(column + 1, length) - from];
				out[i] = shown
						? new RectF(x + dx, top + dy, right + dx, bottom + dy)
						: null;
			}
		}
	}

	// The same for count characters from offset on of the page of doc, which is
	// at left. What is hidden there has no width.
	private void boundsOnPage(LineBlocks.Block doc, int offset, int count,
			float left, float dy, int i, RectF[] out) {
		DocPage page = RenderedDocs.page(doc);
		int start = document.text().lineStart(doc.from());
		float top = lineTop(doc.from()) + dy;
		float seenTop = getScrollY() + insets.top + dy;
		float seenBottom = getScrollY() + getHeight() - insets.bottom + dy;
		float[] span = new float[2];
		for (int at = offset - start, end = at + count; at < end; ++at, ++i) {
			float rowTop = top + page.rowTop(at);
			float rowBottom = top + page.rowBottom(at);
			page.spanOf(at, at + 1, span);
			out[i] = rowBottom <= seenTop || rowTop >= seenBottom ? null
					: new RectF(left + span[0], rowTop, left + span[1],
							rowBottom);
		}
	}

	// The same for count characters of a line of several rows, or of two
	// directions, from column from on, into out from i on. The line is at left
	// and top on the screen, and what is at 0 without scrolling at dy.
	private void boundsInRows(LineLayout layout, int from, int count,
			int length, float left, float top, float dy, int i,
			RectF[] out) {
		float seenTop = getScrollY() + insets.top + dy;
		float seenBottom = getScrollY() + getHeight() - insets.bottom + dy;
		float[] span = new float[2];
		for (int column = from; column < from + count; ++column, ++i) {
			int row = layout.rowOf(column);
			float rowTop = top + layout.rowTop(row);
			float rowBottom = top + layout.rowTop(row + 1);
			if (rowBottom <= seenTop || rowTop >= seenBottom) {
				out[i] = null;
				continue;
			}
			layout.spanOf(column, Math.min(column + 1, length), span);
			out[i] = new RectF(left + span[0], rowTop, left + span[1],
					rowBottom);
		}
	}

	int pageLines() {
		return Math.max(1, (getHeight() - insets.top - insets.bottom) /
				appearance.lineHeight - 1);
	}

	// With its handles and toolbar if shown; scrolls the head into view.
	int extendsTo(int start, int end) {
		return accessibility.extendsTo(start, end);
	}

	boolean selectsAll(int start, int end) {
		return accessibility.selectsAll(start, end);
	}

	void selectForAccessibility(int anchor, int head, boolean shown) {
		toolbar.close();
		if (shown) {
			select(anchor, head);
		} else {
			move(anchor, head, head >= document.selection().head());
		}
		touched = shown && anchor != head ? document.selection() : null;
		if (touched != null) {
			showToolbar();
		}
		bringCaretIntoView();
	}

	// The node's window from start to end replaced by text, null for none, as
	// one step with the caret behind; false if the document refused it.
	boolean replaceForAccessibility(int start, int end,
			@Nullable CharSequence text) {
		if (onTap != null || drops()) {
			return false;
		}
		Text replacement = Text.of(text != null ? text : "");
		action("setText", replacement.toString());
		document.beginBatch();
		try {
			if (!document.replace(start, end, replacement)) {
				return false;
			}
			int caret = start + replacement.length();
			document.select(caret, caret);
		} finally {
			document.endBatch();
		}
		bringCaretIntoView();
		return true;
	}

	// As an accessibility service's tap on an EditText: focus and show the
	// keyboard; the caret stays.
	boolean clickForAccessibility() {
		if (onTap != null && document != null &&
				onTap.onTap(document.selection().head())) {
			return true;
		}
		if (!isFocused()) {
			requestFocus();
		}
		performClick();
		showKeyboard();
		return true;
	}

	// As an accessibility service's long press on an EditText: show or hide the
	// toolbar for the selection or the caret.
	boolean longClickForAccessibility() {
		if (onTap != null && document != null) {
			onTap.onTap(document.selection().head());
			return true;
		}
		sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED);
		performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
		touched = document.selection();
		toggleToolbar();
		return true;
	}

	// dx and dy are -1, 0 or 1; returns whether the view scrolled.
	boolean scrollByPage(int dx, int dy) {
		int x = getScrollX();
		int y = getScrollY();
		scroller.forceFinished(true);
		scrollTo(x + dx * Math.round(getWidth() - insets.right -
						textLeft(document.text().lineCount())),
				y + dy * (getHeight() - insets.top - insets.bottom));
		awakenScrollBars();
		return x != getScrollX() || y != getScrollY();
	}

	// What is seen of the content, without what bars and the keyboard cover.
	int shownTop() {
		return getScrollY() + insets.top;
	}

	int shownBottom() {
		return getScrollY() + getHeight() - insets.bottom;
	}

	// What is from top to bottom of the content stays where it is when all
	// of it is seen, else it goes a third of the way down, or as far as it
	// fits; of what is higher than the view the start is seen.
	void scrollIntoView(int top, int bottom) {
		int height = shownBottom() - shownTop();
		if (height <= 0 || top >= shownTop() && bottom <= shownBottom()) {
			return;
		}
		scroller.forceFinished(true);
		scrollInside(getScrollX(), top - insets.top - Math.max(0,
				Math.min(height / 3, height - (bottom - top))));
	}

	void note(String name, Object answer, Object... args) {
		if (session != null) {
			session.note(name, answer, args);
		}
	}

	private void action(String name, Object... args) {
		if (session != null) {
			session.action(name, args);
		}
	}

	private void recordClip() {
		if (session != null) {
			session.action("clip", clipText());
		}
	}

	// Null if there is none or it cannot be read. A clip of a content URI is
	// read from its provider.
	private CharSequence clipText() {
		try {
			ClipboardManager manager = clipboardManager();
			ClipData clip = manager != null ? manager.getPrimaryClip() : null;
			return clip != null && clip.getItemCount() > 0
					? clip.getItemAt(0).coerceToText(getContext())
					: null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	// The text of a new shader; null if it cannot be read.
	private String newShaderTemplate() {
		if (newShader == null) {
			try {
				newShader = Resources.loadRawResource(getContext(),
						R.raw.new_shader);
			} catch (IOException e) {
				return null;
			}
		}
		return newShader;
	}

	private void restartInput() {
		InputMethodManager imm = inputMethodManager();
		if (imm != null) {
			imm.restartInput(this);
		}
	}

	// The keyboard does not go back to the older ones, so they are closed.
	void use(CodeInputConnection connection) {
		if (active != connection) {
			active = connection;
			for (int i = connections.indexOf(connection); i-- > 0; ) {
				connections.get(i).closeConnection();
			}
			setComposingRegion(connection.composingStart(),
					connection.composingEnd());
		}
	}

	// If the keyboard uses connection.
	void updateSelection(CodeInputConnection connection, int selStart,
			int selEnd, int composingStart, int composingEnd) {
		InputMethodManager imm = inputMethodManager();
		if (connection == active && imm != null) {
			setComposingRegion(composingStart, composingEnd);
			imm.updateSelection(this, selStart, selEnd, composingStart,
					composingEnd);
		}
	}

	void updateExtractedText(CodeInputConnection connection, int token,
			TextInput.Window window) {
		InputMethodManager imm = inputMethodManager();
		if (connection == active && imm != null) {
			imm.updateExtractedText(this, token,
					CodeInputConnection.extracted(window));
		}
	}

	void closed(CodeInputConnection connection) {
		connections.remove(connection);
		if (connection == active) {
			active = connections.isEmpty()
					? null
					: connections.get(connections.size() - 1);
			setComposingRegion(-1, -1);
		}
	}

	private void closeInput() {
		for (int i = connections.size(); i-- > 0; ) {
			connections.get(i).closeConnection();
		}
	}

	private void showKeyboard() {
		InputMethodManager imm = inputMethodManager();
		if (imm != null && !isReadOnly()) {
			imm.showSoftInput(this, 0);
		}
	}

	private InputMethodManager inputMethodManager() {
		return (InputMethodManager) getContext().getSystemService(
				Context.INPUT_METHOD_SERVICE);
	}

	// Undo and Redo, told as those of the row; false for another.
	private boolean tells(KeyCommands.Command command) {
		boolean undo = command == KeyCommands.Command.UNDO;
		if (undo || command == KeyCommands.Command.REDO) {
			tell(undo ? R.string.a11y_undone : R.string.a11y_redone,
					undo ? document::undo : document::redo);
			return true;
		}
		return false;
	}

	private boolean key(int keyCode, int meta, String typed) {
		if (!tells(KeyCommands.command(keyCode, meta)) &&
				!keys.keyDown(keyCode, meta, typed, pageLines())) {
			return false;
		}
		bringCaretIntoView();
		return true;
	}

	private ClipboardManager clipboardManager() {
		return (ClipboardManager) getContext().getSystemService(
				Context.CLIPBOARD_SERVICE);
	}

	private boolean drawEdge(Canvas canvas, EdgeEffect edge, int x, int y,
			int degrees, int width, int height) {
		if (edge.isFinished()) {
			return false;
		}
		int save = canvas.save();
		canvas.translate(getScrollX() + x, getScrollY() + y);
		canvas.rotate(degrees);
		edge.setSize(width, height);
		boolean more = edge.draw(canvas);
		canvas.restoreToCount(save);
		return more;
	}

	private void placeCaret(float x, float y) {
		if (document == null) {
			return;
		}
		toolbar.close();
		int offset = offsetAt(x, y);
		boolean page = isPageAt(y);
		// First, so that what the tap's listener writes moves the caret too.
		select(offset, offset, y);
		int before = getScrollX();
		showHiddenCaret();
		// Where a second tap here is: in a page at what it showed, else at
		// the same text, though the view may have gone to the side.
		tappedDx = page ? xOf(offset) - getScrollX() - x
				: before - getScrollX();
		tappedPage = page;
		OnTap heard = onTap;
		if (heard != null && heard.onTap(offset)) {
			return;
		}
		tapEnded = heard != null;
		showCaretHandle();
		requestFocus();
		showKeyboard();
		performClick();
	}

	// Or the line, and then lines, where its number is pressed.
	private void dragWords(float x, float y, boolean pressed) {
		if (document == null) {
			return;
		}
		toolbar.close();
		boolean page = isPageAt(y);
		int offset = offsetAt(pressed ? x : x + tappedDx, y);
		boolean number = pressed && onNumber(x, y);
		if (number) {
			touch.dragWhole(this::linesAt, document.text(), offset);
			selectLines();
		} else {
			touch.dragWords(document.text(), offset);
			select(touch.anchor(), touch.head(), y);
		}
		requestFocus();
		if (pressed) {
			performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
		}
		startDrag(number ? DRAG_LINES : DRAG_WORDS, x, y);
		pointDx = page ? xOf(offset) - getScrollX() - x
				: !pressed && tappedPage ? tappedDx : 0;
		// Where the first tap moved the view, another word is under the
		// finger than the one tappedDx named: a tremble keeps that one.
		dragWaits = !pressed && !page && !tappedPage && tappedDx != 0;
	}

	// The line of offset with its end, as if the last had one too. What is
	// folded, or a page, is one line.
	private Document.Selection linesAt(Text text, int offset) {
		int n = text.lineOf(offset);
		LineBlocks.Block doc = docs.hiding(n);
		int to = doc != null ? doc.to() : folds.over(n + 1, true) - 1;
		return new Document.Selection(
				text.lineStart(doc != null ? doc.from() : n),
				text.lineStart(to) + text.line(to).length() + 1);
	}

	// Where no line follows, or a page, which an end in it would open, they
	// take the end of the line before instead: cut, they leave no empty line.
	private void selectLines() {
		Text text = document.text();
		int start = Math.min(touch.anchor(), touch.head());
		int end = Math.max(touch.anchor(), touch.head());
		if (end > text.length() || docs.hiding(text.lineOf(end)) != null) {
			--end;
			if (start > 0 && !hides(text.lineOf(start - 1))) {
				--start;
			}
		}
		boolean up = touch.head() < touch.anchor();
		select(up ? end : start, up ? start : end);
	}

	private void grabHandle(float x, float y) {
		int which = handles.at(x + getScrollX(), y + getScrollY());
		if (which < 0) {
			return;
		}
		Document.Selection shown = touch.handles(touched,
				document.selection(), false);
		if (shown == null) {
			return;
		}
		int head = which == SelectionHandles.START
				? shown.start()
				: shown.end();
		touch.dragHandle(shown.isEmpty() ? head : shown.start() +
				shown.end() - head, head);
		// The handle points at the bottom of a line; the drag at its
		// middle.
		pointDx = handles.x(which) - getScrollX() - x;
		pointDy = handles.y(which) - getScrollY() -
				appearance.lineHeight / 2f - y;
		int n = document.text().lineOf(head);
		if (!shown.isEmpty() && docs.hiding(n) == null &&
				!layoutOf(n).isLeftToRight()) {
			touch.takenAt(draggedTo(x + pointDx, y + pointDy));
		}
		handler.removeCallbacks(hideCaretHandle);
		startDrag(DRAG_HANDLE, x, y);
	}

	// Places the caret, with its handle, where a long press past the
	// end of a line was; a drag after it moves the caret.
	private void dragCaret(float x, float y) {
		if (document == null) {
			return;
		}
		toolbar.close();
		int offset = offsetAt(x, y);
		touch.dragHandle(offset, offset);
		select(offset, offset, y);
		requestFocus();
		performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
		caretHandle = !isReadOnly();
		startDrag(DRAG_WORDS, x, y);
	}

	private void startDrag(int what, float x, float y) {
		if (what != DRAG_HANDLE) {
			pointDx = pointDy = 0;
		}
		dragging = what;
		dragX = x;
		dragY = y;
		scroller.forceFinished(true);
		if (getParent() != null) {
			getParent().requestDisallowInterceptTouchEvent(true);
		}
	}

	// The finger lifted from a drag. The toolbar shows for a selection,
	// for the caret after a long press, again if it showed before, and
	// a tap on the caret's handle shows or hides it.
	private void drop() {
		boolean tapped = dragging == DRAG_HANDLE && !moved;
		boolean pressed = dragging == DRAG_WORDS || dragging == DRAG_LINES;
		dragging = 0;
		tellLines();
		dismissMagnifier();
		invalidate();
		if (touched == null) {
			return;
		}
		// Of a selection the finger may have taken the end that is in sight.
		if (touched.isEmpty()) {
			showHiddenCaret();
		}
		showCaretHandle();
		if (tapped && touched.isEmpty()) {
			toggleToolbar();
		} else if (!touched.isEmpty() || pressed || toolbar.isShown()) {
			showToolbar();
		}
		if (!touched.isEmpty() && accessibility.exploresByTouch()) {
			accessibility.selectedByTouch();
		}
	}

	// Selects up to the place of the finger, and scrolls while it is
	// near an edge.
	private void dragSelection() {
		Text text = document.text();
		if (dragging == DRAG_LINES) {
			if (touch.dragTo(text, offsetAt(dragX, dragY))) {
				selectLines();
			}
		} else if (touch.dragTo(text, draggedTo(dragX + pointDx, dragY + pointDy))) {
			move(touch.anchor(), touch.head(),
					touch.head() >= document.selection().head());
		}
		if (dragging == DRAG_WORDS || (dragging == DRAG_HANDLE && moved)) {
			magnify();
		}
		// Not while a finger rests within the slop near an edge; a mouse has
		// none.
		if ((moved || dragging == DRAG_MOUSE) && !edgeScrolling &&
				(edgeStepX() != 0 || edgeStepY() != 0)) {
			edgeScrolling = true;
			postOnAnimation(edgeScroll);
		}
	}

	// Shows the magnifier over the line of the dragged end, at the
	// finger, from Android 9 on, as the platform's text views do: kept
	// over the text of that line beyond the other end, hidden when the
	// finger is far from it, the line out of view or its text too tall.
	private void magnify() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
			return;
		}
		if (magnifier == null) {
			magnifier = new DragMagnifier(this);
		}
		DragMagnifier m = (DragMagnifier) magnifier;
		Text text = document.text();
		int head = touch.head();
		int anchor = touch.anchor();
		int n = text.lineOf(head);
		int start = text.lineStart(n);
		float visibleLeft = textLeft(text.lineCount());
		if (docs.isWritten(docs.hiding(n))) {
			int top = rowTop(head);
			int bottom = rowBottom(head);
			float mid = lineTop(n) + (top + bottom) / 2f - getScrollY();
			float at = TouchSelection.magnifierX(dragX, visibleLeft,
					getWidth() - insets.right, m.halfWidth());
			if (Float.isNaN(at) || !m.fits(bottom - top) ||
					mid < insets.top || mid > getHeight() - insets.bottom) {
				m.dismiss();
			} else {
				m.show(at, mid);
			}
			return;
		}
		LineLayout layout = layoutOf(n);
		float left = visibleLeft - getScrollX();
		int row = layout.rowOf(head - start);
		float right = left + layout.width();
		if (anchor != head && layout.isLeftToRight() &&
				text.lineOf(anchor) == n &&
				layout.rowOf(anchor - start) == row) {
			float x = left + layout.xOf(anchor - start);
			if (head > anchor) {
				left = x;
			} else {
				right = x;
			}
		}
		float x = TouchSelection.magnifierX(dragX, Math.max(left,
				visibleLeft), right, m.halfWidth());
		int rowTop = layout.rowTop(row);
		int rowBottom = layout.rowTop(row + 1);
		float y = lineTop(n) + (rowTop + rowBottom) / 2f - getScrollY();
		if (Float.isNaN(x) || !m.fits(rowBottom - rowTop) ||
				y < insets.top || y > getHeight() - insets.bottom) {
			m.dismiss();
		} else {
			m.show(x, y);
		}
	}

	private void dismissMagnifier() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
				magnifier != null) {
			((DragMagnifier) magnifier).dismiss();
		}
	}

	// A click places the caret, a double click selects a word, with
	// Shift held a click extends the selection; a drag after each
	// selects by character or by word. A click with Ctrl on a name goes
	// where it is declared. A secondary click opens the context menu.
	// A mouse shows no handles.
	private boolean mouse(MotionEvent event) {
		if (document == null) {
			return false;
		}
		float x = event.getX();
		float y = event.getY();
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				int offset = offsetAt(x, y);
				if (onTap != null) {
					// As a tap: the caret first, so that what the listener writes moves it.
					// Ending tuning, a click gives the code the focus, and does nothing more.
					select(offset, offset, y);
					showHiddenCaret();
					if (!onTap.onTap(offset) &&
							!event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) {
						requestFocus();
					}
					return true;
				}
				requestFocus();
				toolbar.close();
				touched = null;
				int mark = markAt(x, y);
				int fix = fixAt(x, y);
				FunctionFolds.Fold fold = event.isButtonPressed(
						MotionEvent.BUTTON_SECONDARY) ? null
						: foldAt(x, y, mark);
				if (fix >= 0) {
					applyRowFix(fix);
					return true;
				} else if (mark >= 0 &&
						!event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) {
					toggleRow(mark);
					return true;
				} else if (fold != null) {
					toggleFold(fold);
					return true;
				}
				startDrag(DRAG_MOUSE, x, y);
				moved = false;
				if (event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) {
					dragging = 0;
					contextClick(x, y);
					return true;
				}
				click(event, offset);
				// A click with Ctrl alone on a name goes where it is
				// declared, when the button comes up where it went down.
				ctrlClick = (event.getMetaState() & (KeyEvent.META_CTRL_ON |
						KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON |
						KeyEvent.META_META_ON)) == KeyEvent.META_CTRL_ON &&
						onName(x + pointDx, offset) ? offset : -1;
				return true;
			case MotionEvent.ACTION_MOVE:
				boolean still = Math.abs(x - clickX) <= touchSlop &&
						Math.abs(y - clickY) <= touchSlop;
				dragWaits &= still;
				moved |= !still;
				if (dragging == DRAG_MOUSE && !dragWaits) {
					dragX = x;
					dragY = y;
					dragSelection();
				}
				return true;
			case MotionEvent.ACTION_UP:
				Document.Selection selection = document.selection();
				if (ctrlClick > -1 && selection.isEmpty() &&
						selection.head() == ctrlClick && names() != null &&
						names.definable()) {
					names.definition();
				} else if (dragging == DRAG_MOUSE && (selection.isEmpty() ||
						// A click with Shift; clicked is 0 after a double.
						!moved && clicked != 0)) {
					// Not before the button is up: it would drag from here.
					int before = getScrollX();
					showHiddenCaret();
					// Where a second click here is, as after a tap.
					tappedDx += before - getScrollX();
				}
				// Fall through.
			case MotionEvent.ACTION_CANCEL:
				ctrlClick = -1;
				dragging = 0;
				tellLines();
				return true;
			default:
				return false;
		}
	}

	// Whether x falls in a character of a name in the line of offset,
	// the end of a character nearest x.
	private boolean onName(float x, int offset) {
		Text text = document.text();
		int n = text.lineOf(offset);
		int i = offset - text.lineStart(n);
		if (x + getScrollX() - textLeft(text.lineCount()) <
				layoutOf(n).xOf(i)) {
			--i;
		}
		String line = text.line(n);
		return i >= 0 && i < line.length() &&
				(Character.isLetterOrDigit(line.charAt(i)) ||
						line.charAt(i) == '_');
	}

	private void click(MotionEvent event, int offset) {
		long time = event.getEventTime();
		float x = event.getX();
		float y = event.getY();
		boolean twice = time - clicked < ViewConfiguration.getDoubleTapTimeout() &&
				Math.abs(x - clickX) < touchSlop &&
				Math.abs(y - clickY) < touchSlop;
		// A third click is a first one again.
		clicked = twice ? 0 : time;
		clickX = x;
		clickY = y;
		boolean page = isPageAt(y);
		if (twice) {
			touch.dragWords(document.text(), offsetAt(x + tappedDx, y));
		} else if ((event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) {
			touch.dragChars(document.selection().anchor(), offset);
		} else {
			touch.dragChars(offset, offset);
		}
		select(touch.anchor(), touch.head(), y);
		if (!twice) {
			tappedDx = page ? xOf(offset) - getScrollX() - x : 0;
			tappedPage = page;
		}
		// As for a finger's double tap: after the view moved, another word
		// is under the pointer, and a tremble keeps the one selected.
		pointDx = page || tappedPage ? tappedDx : 0;
		dragWaits = twice && !page && !tappedPage && tappedDx != 0;
		showKeyboard();
	}

	// Opens the context menu at x, y, before Android 7 the toolbar, for
	// the selection if x, y is in it, else for a caret placed there.
	private void contextClick(float x, float y) {
		int offset = offsetAt(x, y);
		Document.Selection selection = document.selection();
		if (offset < selection.start() || offset > selection.end()) {
			select(offset, offset, y);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			touched = null;
			showContextMenu(x, y);
		} else {
			// Not the keyboard, which a click does not show.
			toolbar.show();
		}
	}

	private void edgeScroll() {
		edgeScrolling = false;
		if (dragging == 0 || document == null) {
			return;
		}
		int x = getScrollX();
		int y = getScrollY();
		scrollInside(x + edgeStepX(), y + edgeStepY(), true);
		if (x != getScrollX() || y != getScrollY()) {
			dragSelection();
		}
	}

	private int edgeStepX() {
		if (docs.isWriting() || dragging == DRAG_LINES) {
			return 0;
		}
		return edgeStep(dragX, textLeft(document.text().lineCount()),
				getWidth() - insets.right);
	}

	private int edgeStepY() {
		return edgeStep(dragY, insets.top, getHeight() - insets.bottom);
	}

	// Returns how far to scroll in a frame for a finger at, from 0 when it
	// is two lines from the edge low or high to a line beyond it.
	private int edgeStep(float at, float low, float high) {
		float zone = appearance.lineHeight * 2f;
		float depth = at < low + zone
				? at - low - zone
				: at > high - zone ? at - high + zone : 0;
		return Math.round(Math.max(-1, Math.min(1, depth / zone)) *
				appearance.lineHeight);
	}

	// Starts a drag of the selection, as TextView does on a long press
	// inside it while its toolbar shows: other apps may take a copy, and
	// a drop into this view moves it.
	private void dragText() {
		Document.Selection selection = document.selection();
		if (tooLargeToSend(selection)) {
			return;
		}
		int start = selection.start();
		int end = selection.end();
		Text all = document.text();
		String text = all.substring(start, end);
		Document.Selection shown = touch.shadowOf(all, start, end);
		int n = all.lineOf(shown.start());
		int lineStart = all.lineStart(n);
		// In one row, also what wraps.
		LineLayout layout = lines.wrapped() == null ? layoutOf(n)
				: new PlatformLineLayout(all.line(n), styles.runs(n),
						appearance);
		float[] span = new float[2];
		layout.spanOf(shown.start() - lineStart, shown.end() - lineStart,
				span);
		DragShadowBuilder builder = new TextShadow(layout, span[0], span[1],
				appearance.lineHeight, appearance);
		toolbar.close();
		ClipData clip = ClipData.newPlainText(null, text);
		TextDrag drag = new TextDrag(document.text(), start, end);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			// Opaque: a card that lets the code through is hard to read.
			startDragAndDrop(clip, builder, drag, View.DRAG_FLAG_GLOBAL |
					View.DRAG_FLAG_OPAQUE);
		} else {
			startDrag(clip, builder, drag, 0);
		}
	}

	// Moves text dragged from this document to the drop, or inserts
	// what another drag carries there, as one step with the caret
	// behind, as TextView does; a drop the document refuses changes
	// nothing.
	private void drop(DragEvent event) {
		int offset = draggedTo(event.getX(), event.getY());
		if (event.getLocalState() instanceof TextDrag drag &&
				drag.text() == document.text()) {
			drop(drag.start(), drag.end(), offset);
		} else {
			ClipData clip = event.getClipData();
			StringBuilder text = new StringBuilder();
			for (int i = 0; clip != null && i < clip.getItemCount(); ++i) {
				if (i > 0) {
					text.append('\n');
				}
				text.append(clip.getItemAt(i).coerceToText(getContext()));
			}
			if (text.length() == 0 || keys == null) {
				return;
			}
			select(offset, offset);
			keys.paste(Text.of(text));
		}
		touched = null;
		bringCaretIntoView();
	}

	// Moves the text from start to end to a drop at offset.
	void drop(int start, int end, int offset) {
		int to = TouchSelection.dropAt(start, end, offset);
		if (to < 0) {
			return;
		}
		Text moved = document.text().slice(start, end);
		String words = docs.copied(start, end);
		document.beginBatch();
		try {
			document.replace(start, end, Text.EMPTY);
			// From a comment to a comment go the words alone.
			moved = document.incoming(to, to, words != null &&
					docs.copied(to, to) != null ? Text.of(words) : moved);
			document.replace(to, to, moved);
			int caret = to + moved.length();
			document.select(caret, caret);
		} finally {
			document.endBatch();
		}
	}

	// What a drag of text started here carries: the text it was taken
	// from, which the document still has if nothing changed it since,
	// and where.
	private record TextDrag(Text text, int start, int end) {
	}

	// Returns whether x and y of the view are inside the selection the
	// last touch made.
	private boolean inSelection(float x, float y) {
		if (document == null || touched == null || touched.isEmpty()) {
			return false;
		}
		int offset = offsetAt(x, y);
		return offset >= touched.start() && offset <= touched.end();
	}

	// Returns whether x and y of the view are beside a line in the strip of
	// numbers; a page has none, nor a message, nor what is below the last.
	private boolean onNumber(float x, float y) {
		int n = lineAt(y + getScrollY());
		return showLineNumbers && docs.hiding(n) == null &&
				x < textLeft(document.text().lineCount()) &&
				y + getScrollY() < lineTop(n) + layoutOf(n).height();
	}

	// Returns whether x and y of the view are on the text of a line, not
	// past its end or below the last.
	private boolean onText(float x, float y) {
		Text text = document.text();
		int n = lineAt(y + getScrollY());
		if (docs.hiding(n) != null) {
			return true;
		}
		LineLayout layout = layoutOf(n);
		float into = y + getScrollY() - lineTop(n);
		int row = layout.rowAt(into);
		float at = x + getScrollX() - textLeft(text.lineCount());
		return into < layout.height() && (layout.isRightToLeft(row)
				? at > layout.rowEnd(row)
				: at < layout.rowEnd(row));
	}

	int offsetAt(float x, float y) {
		Text text = document.text();
		int n = lineAt(y + getScrollY());
		LineBlocks.Block doc = docs.hiding(n);
		if (doc != null) {
			if (docs.writes()) {
				String s = text.substring(text.lineStart(doc.from()),
						text.lineStart(doc.to()) +
								text.line(doc.to()).length());
				return text.lineStart(doc.from()) + new DocEdit(s).near(
						RenderedDocs.page(doc).caretAt(
								x - textLeft(text.lineCount()),
								y + getScrollY() - lineTop(doc.from())));
			}
			// Below a page that ends the text, n is its last line.
			return text.lineStart(doc.from()) + RenderedDocs.page(doc)
					.sourceAt(x - textLeft(text.lineCount()),
							y + getScrollY() - lineTop(doc.from()));
		}
		LineLayout layout = layoutOf(n);
		return touch.offsetAt(text, n,
				x + getScrollX() - textLeft(text.lineCount()),
				layout.row(layout.rowAt(y + getScrollY() - lineTop(n))));
	}

	private boolean isPageAt(float y) {
		return docs.hiding(lineAt(y + getScrollY())) != null;
	}

	// Of offset, which at a page is one of its two outer edges.
	private float xOf(int offset) {
		Text text = document.text();
		int n = text.lineOf(offset);
		float left = textLeft(text.lineCount());
		FunctionFolds.Fold fold = folds.hiding(n);
		if (fold != null) {
			return foldLeft(fold.from, layoutOf(fold.from)) +
					foldWidth(text.line(fold.from));
		}
		LineBlocks.Block doc = docs.hiding(n);
		if (docs.isWritten(doc)) {
			return left + getScrollX() + RenderedDocs.page(doc)
					.xOf(offset - text.lineStart(doc.from()));
		}
		if (doc != null) {
			return left + getScrollX() + (offset == text.lineStart(doc.from())
					? 0 : RenderedDocs.page(doc).end());
		}
		return left + layoutOf(n).xOf(offset - text.lineStart(n));
	}

	// The offset a drag at x and y is at. In a page it is the end nearer to
	// y: just outside, but the page's own where a selection takes it in.
	private int draggedTo(float x, float y) {
		float at = y + getScrollY();
		LineBlocks.Block doc = docs.hiding(lineAt(at));
		if (doc == null || docs.writes() && (touch.anchor() == touch.head() ||
				doc == docs.hiding(document.text().lineOf(
						touch.anchor())))) {
			return offsetAt(x, y);
		}
		Text text = document.text();
		int start = text.lineStart(doc.from());
		int end = text.lineStart(doc.to()) + text.line(doc.to()).length();
		boolean later = at > lineTop(doc.from()) + doc.height() / 2f;
		boolean taken = touch.anchor() != touch.head() &&
				later == touch.anchor() <= start;
		return later ? taken ? end : Math.min(end + 1, text.length())
				: taken ? start : Math.max(start - 1, 0);
	}

	// By a finger or pointer at y: the line comes to be there where it was
	// hidden in a page, which opens; below a page that ends the text, to the
	// end of that.
	private void select(int anchor, int head, float y) {
		LineBlocks.Block doc = docs.hiding(lineAt(y + getScrollY()));
		boolean page = doc != null;
		int n = document.text().lineOf(head);
		docs.setFinger(page ? Math.min(y, lineTop(doc.from()) +
				doc.height() - getScrollY()) : y);
		try {
			select(anchor, head);
			if (page && !docs.writes()) {
				docs.open(n, n);
			}
		} finally {
			docs.setFinger(Float.NaN);
		}
	}

	private void select(int anchor, int head) {
		action("select", anchor, head);
		select(() -> document.select(anchor, head));
	}

	// As Document.move.
	private void move(int anchor, int head, boolean forward) {
		action("select", anchor, head);
		select(() -> document.move(anchor, head, forward));
	}

	private void select(Runnable selection) {
		selecting = true;
		try {
			selection.run();
		} finally {
			selecting = false;
		}
		touched = dragging == DRAG_MOUSE ? null : document.selection();
	}

	private void showCaretHandle() {
		handler.removeCallbacks(hideCaretHandle);
		if (touched != null && touched.isEmpty() && !isReadOnly()) {
			caretHandle = true;
			handler.postDelayed(hideCaretHandle, CARET_HANDLE);
			invalidate();
		}
	}

	// Draws the handles of the selection the last touch made while it is
	// the document's, those whose place is in view.
	private void drawHandles(Canvas canvas) {
		handles.clear();
		Document.Selection shown = touch.handles(touched,
				document.selection(), dragging != 0);
		if (shown == null || (shown.isEmpty() && !caretHandle) ||
				!isFocused()) {
			return;
		}
		if (shown.isEmpty()) {
			placeHandle(-1, shown.head());
		} else {
			placeHandle(SelectionHandles.START, shown.start());
			placeHandle(SelectionHandles.END, shown.end());
		}
		handles.draw(canvas);
	}

	private void placeHandle(int which, int offset) {
		Text text = document.text();
		int n = text.lineOf(offset);
		int scrollX = getScrollX();
		int scrollY = getScrollY();
		float textLeft = textLeft(text.lineCount());
		float bottom = lineTop(n) + rowBottom(offset);
		if (bottom <= scrollY + insets.top ||
				bottom > scrollY + getHeight() - insets.bottom) {
			return;
		}
		float x = xOf(offset);
		LineBlocks.Block doc = docs.hiding(n);
		if (which >= 0 && docs.isWritten(doc)) {
			DocPage page = RenderedDocs.page(doc);
			int at = offset - text.lineStart(doc.from());
			x = scrollX + textLeft + (which == SelectionHandles.START
					? page.startOf(at) : page.endOf(at));
		} else if (which >= 0 && doc == null && folds.hiding(n) == null) {
			LineLayout layout = layoutOf(n);
			int i = offset - text.lineStart(n);
			x = textLeft + (which == SelectionHandles.START
					? layout.startOf(i) : layout.endOf(i));
		}
		// Not under the line numbers.
		if (x < scrollX + textLeft - 1 ||
				x > scrollX + getWidth() - insets.right) {
			return;
		}
		if (which < 0) {
			handles.caret(x, bottom);
		} else {
			handles.end(which, x, bottom);
		}
	}

	private void scrollInside(int x, int y) {
		scrollInside(x, y, false);
	}

	private void scrollInside(int x, int y, boolean kept) {
		scrollInside(x, y, kept, -1);
	}

	// kept for a scroll of the user, see keptMaxScrollX; still as for settle.
	private void scrollInside(int x, int y, boolean kept, int still) {
		y = document == null ? 0 : clamp(y, maxScrollY());
		if (lines.wrapped() != null) {
			int asked = y;
			for (int to; (to = clamp(settle(y, still),
					maxScrollY())) != y; ) {
				y = to;
			}
			flingShift += y - asked;
		}
		x = document == null ? 0 : clamp(x, kept
				? keptMaxScrollX()
				: maxScrollX());
		if (kept && x != getScrollX()) {
			sidewaysBefore = -1;
		}
		super.scrollTo(x, y);
	}

	private static int dominant(float dx, float dy) {
		return Math.abs(dx) > Math.abs(dy) ? HORIZONTAL : VERTICAL;
	}

	private static int clamp(int value, int max) {
		return Math.max(0, Math.min(value, max));
	}

	private void drawLineNumbers(Canvas canvas, int first, int last,
			float left, float textTop, int lineCount) {
		int digitCount = CodeGeometry.digits(lineCount);
		boolean recorded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
				canvas.isHardwareAccelerated();
		// Lines out of view have no height yet where they wrap.
		if (recorded && lines.wrapped() == null) {
			first = CodeGeometry.numbersFrom(first);
			last = CodeGeometry.numbersTo(last, lineCount);
		}
		float top = textTop + lines.top(first);
		int save = canvas.save();
		if (recorded) {
			// The lines of the blocks that are out of view.
			int scrollX = getScrollX();
			int scrollY = getScrollY();
			canvas.clipRect(scrollX, scrollY, scrollX + getWidth(),
					scrollY + getHeight());
		}
		canvas.translate(left, top);
		if (recorded) {
			drawRecordedNumbers(canvas, first, last, digitCount);
		} else {
			drawNumbers(canvas, first, last, digitCount);
		}
		canvas.restoreToCount(save);
	}

	@RequiresApi(Build.VERSION_CODES.Q)
	private void drawRecordedNumbers(Canvas canvas, int first, int last,
			int digitCount) {
		if (gutter == null) {
			gutter = new RenderNode("gutter");
		}
		RenderNode node = (RenderNode) gutter;
		int markChanges = marks != null ? marks.changes() : 0;
		if (first != gutterFirst || last != gutterLast ||
				digitCount != gutterDigits || markChanges != gutterMarks ||
				!node.hasDisplayList()) {
			node.setPosition(0, 0,
					(int) Math.ceil(digitCount * appearance.digitWidth) + 1,
					(int) Math.ceil(lines.top(last) - lines.top(first)) +
							lines.heightOf(last));
			node.setClipToBounds(false);
			RecordingCanvas recording = node.beginRecording();
			try {
				drawNumbers(recording, first, last, digitCount);
			} finally {
				node.endRecording();
			}
			gutterFirst = first;
			gutterLast = last;
			gutterDigits = digitCount;
			gutterMarks = markChanges;
		}
		canvas.drawRenderNode(node);
	}

	// Draws the numbers of the lines from first to last, the top of the
	// first at 0.
	private void drawNumbers(Canvas canvas, int first, int last,
			int digitCount) {
		CodeAppearance a = appearance;
		Paint paint = a.paint;
		float right = digitCount * a.digitWidth;
		float firstTop = lines.top(first);
		// The leading edge of the gutter, left of the padding.
		float edge = -getPaddingLeft();
		for (int n = first; n <= last; ++n) {
			FunctionFolds.Fold folded = folds.hiding(n);
			if (folded != null) {
				n = folded.to;
				continue;
			}
			LineBlocks.Block doc = docs.hiding(n);
			if (doc != null && n > doc.from()) {
				// A page has the number of its first line.
				n = doc.to();
				continue;
			}
			if (isBand(n)) {
				continue;
			}
			ProjectDiagnostic.Severity severity =
					marks != null ? marks.severity(n) : null;
			boolean marked = severity != null;
			int color = severity == ProjectDiagnostic.Severity.WARNING
					? a.hintColor
					: a.markColor;
			if (marked) {
				fill.setColor(color);
				float top = lines.top(n) - firstTop;
				canvas.drawRect(edge, top, edge + a.markWidth,
						top + lines.heightOf(n) +
								(n == lines.rowLine() ? lines.rowHeight() : 0),
						fill);
			}
			FunctionFolds.Fold fold = folds.at(n);
			paint.setColor(marked ? color
					: fold == null || fold.failing ? a.lineNumberColor
					: fold.closed ? a.foldedColor : a.foldableColor);
			int start = digits.length;
			for (int number = n + 1; number > 0; number /= 10) {
				digits[--start] = (char) ('0' + number % 10);
			}
			int count = digits.length - start;
			canvas.drawText(digits, start, count,
					right - count * a.digitWidth,
					lines.top(n) - firstTop + (lines.wrapped() == null
							? a.baseline : layoutOf(n).baseline()), paint);
		}
	}

	/** Open the message under line, if it is marked, as a tap on its mark. */
	public void openRow(int line) {
		if (marks != null && marks.open() != marks.rowOf(line) &&
				marks.severity(line) != null) {
			toggleRow(line);
		}
	}

	/**
	 * Close the row of line, from 0, where no mark is there to close it
	 * and the caret is where a jump to it goes; whether it did.
	 */
	public boolean closeRow(int line) {
		int[] wave = marks.waveOf(line);
		if (showLineNumbers || marks.open() != marks.rowOf(line) ||
				caretLine() != (wave != null ? wave[0] : line)) {
			return false;
		}
		toggleRow(line);
		return true;
	}

	// Opens or closes the row of line and keeps that choice while the
	// lines with errors stay the same.
	private void toggleRow(int line) {
		line = marks.rowOf(line);
		marks.open(line == marks.open() ? -1 : line);
		chosenFor = marks.errorLines();
		placeRow();
	}

	// Lays the row out under the open line of the marks, if it changed,
	// with the scroll position that keeps the caret's line, or else the
	// first line on screen, where it is.
	private void placeRow() {
		placeRow(0);
	}

	// refused is how far the view could not go while pages opened that the
	// row has yet to make room for.
	private void placeRow(int refused) {
		if (document == null) {
			return;
		}
		boolean says = said != null &&
				said.line() < document.text().lineCount();
		int line = says ? said.line() : marks != null ? marks.open() : -1;
		if (line != row.line() || line < 0 && lines.rowLine() >= 0) {
			// A rendered comment may hide it, or no longer show it.
			refused += folds.marksChanged();
		}
		List<String> messages = says ? said.lines()
				: line >= 0 ? marks.messages(line) : null;
		// The text wraps short of the edge, or of the widest a row is.
		int width = Math.round(Math.min(getWidth() - insets.right -
						textLeft(document.text().lineCount()),
				appearance.rowMaxWidth) - appearance.rowPadding);
		// A forgotten row may still have its room under a line.
		if (line == row.line() && messages == row.messages() &&
				(line < 0 ? lines.rowLine() < 0 : width == row.width() &&
						hintFor(line) == row.hint())) {
			return;
		}
		int anchor = anchorLine();
		int oldLine = lines.rowLine();
		int oldHeight = lines.rowHeight();
		row = line < 0 ? Row.NONE : layRow(line, messages, width);
		lines.setRow(line, line < 0 ? 0 : row.height(appearance));
		int scrollY = getScrollY() + refused;
		if (!edited || line == oldLine) {
			scrollY = lines.keep(scrollY, anchor, oldLine, oldHeight);
		}
		// The row of the caret's line belongs to it: both stay in view.
		int caret = document.text().lineOf(document.selection().head());
		if (line == caret && anchor == caret) {
			scrollY = revealCaret(scrollY);
		}
		scrollInside(getScrollX(), scrollY);
		gutterLast = -1;
		invalidate();
	}

	// Returns the scroll position nearest scrollY that shows the caret's row,
	// or its line with what is said of it, between the insets.
	private int revealCaret(int scrollY) {
		float textTop = textTop();
		int caret = document.selection().head();
		return lines.reveal(scrollY, caretLine(), rowTop(caret),
				rowBottom(caret), insets.top - textTop,
				getHeight() - insets.bottom - textTop);
	}

	// Returns the caret's line if any of it is on screen, else the first
	// line on screen.
	private int anchorLine() {
		int caret = caretLineInSight();
		return caret > -1 ? caret : lineAt(getScrollY() + insets.top);
	}

	// Returns the marked line whose mark is nearest x and y of the
	// view, inside a tap target as wide as the gutter, so that a tap on
	// the text always places the caret, and a tap target tall around its
	// number; -1 for none.
	private int markAt(float x, float y) {
		if (document == null || marks == null || !showLineNumbers ||
				x >= textLeft(document.text().lineCount())) {
			return -1;
		}
		int found = numberAt(y);
		return found < 0 || marks.severity(found) == null ? -1 : found;
	}

	// The line with the number nearest y that does something, or -1.
	private int numberAt(float y) {
		float at = y + getScrollY();
		float reach = appearance.tapTarget / 2;
		int found = -1;
		for (int n = lineAt(at - reach), last = lineAt(at + reach);
				n <= last; ++n) {
			float distance = Math.abs(lineTop(n) +
					appearance.lineHeight / 2f - at);
			FunctionFolds.Fold fold = folds.at(n);
			if (distance <= reach && folds.hiding(n) == null && (
					marks != null && marks.severity(n) != null ||
					fold != null && !fold.failing)) {
				reach = distance;
				found = n;
			}
		}
		return found;
	}

	// Draws the row under its line, from left to right, its text aligned
	// with the code at textLeft; square where it touches the screen edge.
	private void drawRow(Canvas canvas, float left, float right,
			float textLeft) {
		int line = lines.rowLine();
		if (line < 0) {
			return;
		}
		CodeAppearance a = appearance;
		float top = lineTop(line) + lines.heightOf(line);
		float bottom = top + lines.rowHeight();
		int scrollY = getScrollY();
		if (bottom <= scrollY || top >= scrollY + getHeight()) {
			return;
		}
		float corner = showLineNumbers ? a.corner : 0;
		fill.setColor(a.rowColor);
		rowRect.set(left, top, right, bottom);
		canvas.drawRoundRect(rowRect, corner, corner, fill);
		canvas.drawRect(right - corner, top, right, bottom, fill);
		float x = getScrollX() + textLeft;
		float y = top + a.rowPaddingVertical + a.rowBaseline;
		String[] text = row.text();
		boolean warns = said == null && marks.severity(line) ==
				ProjectDiagnostic.Severity.WARNING;
		for (int i = 0; i < text.length; ++i) {
			a.rowPaint.setColor(said != null ? a.textColor
					: !warns && i < row.hintFrom() ? a.markColor
					: a.hintColor);
			canvas.drawText(text[i], x, y, a.rowPaint);
			y += a.rowLineHeight;
		}
		a.rowPaint.setColor(a.markColor);
		for (MessageRow.Placed fix : row.fixes()) {
			float lineTop = top + row.fixTop(fix.line(), a);
			if (fixPressed == fix.index()) {
				// 12 % of the accent, 32 dp centred on the label's line.
				float middle = lineTop + a.fixHeight / 2f;
				fill.setColor(a.fixPressedColor);
				rowRect.set(x + fix.start(), middle - a.fixPressedHeight / 2f,
						x + fix.end(), middle + a.fixPressedHeight / 2f);
				canvas.drawRoundRect(rowRect, a.corner, a.corner, fill);
			}
			canvas.drawText(fix.label(), x + fix.start() + a.fixPadding,
					lineTop + a.fixBaseline, a.fixPaint);
		}
	}

	// What the row of line tells below its messages, naming the hint's line
	// where it is another; null where it tells nothing.
	@Nullable
	private String hintSaid(int line) {
		int hint = marks.hintFor(line);
		if (hint < 0) {
			return null;
		}
		String words = worded(marks.hint().message());
		return hint == line ? words : errorOnLine(hint, words);
	}

	private int hintFor(int line) {
		return said != null || marks == null ? -1 : marks.hintFor(line);
	}

	// Lays out the row of line with messages for text width wide: its
	// lines of text, and its fixes end-aligned short of its edge.
	@NonNull
	private Row layRow(int line, @NonNull List<String> messages,
			int width) {
		CodeAppearance a = appearance;
		boolean says = said != null && messages == said.lines();
		List<String> shown = rowFix != null && !says
				? rowFix.shown(line, messages)
				: messages;
		shown = worded(shown);
		String[] text = MessageRow.lines(shown, Math.max(1, width), rowStyle,
				says ? SAID_LINES : MessageRow.MAX_LINES);
		if (says) {
			int count = text.length;
			saidLines = Math.max(saidLines, count);
			text = Arrays.copyOf(text, saidLines);
			Arrays.fill(text, count, saidLines, "");
		}
		int hint = hintFor(line);
		int hintFrom = text.length;
		if (hint >= 0) {
			// The hint first: a driver's message may fill every line.
			String[] told = MessageRow.lines(Collections.singletonList(
					hintSaid(line)),
					Math.max(1, width), rowStyle, MessageRow.MAX_LINES - 1);
			text = MessageRow.lines(shown, Math.max(1, width), rowStyle,
					MessageRow.MAX_LINES - told.length);
			hintFrom = text.length;
			text = Arrays.copyOf(text, hintFrom + told.length);
			System.arraycopy(told, 0, text, hintFrom, told.length);
		}
		List<MessageRow.Placed> placed = MessageRow.place(says
						? Collections.singletonList(said.close())
						: fixes(line, messages), width + a.rowPadding - a.fixInset,
				new MessageRow.FixMetrics(a.fixPadding, a.fixGap,
						a.fixPaint::measureText, "\u2026"));
		int fixLines = 0;
		for (MessageRow.Placed fix : placed) {
			fixLines = Math.max(fixLines, fix.line() + 1);
		}
		return new Row(line, messages, width, text, placed, fixLines, hint,
				hintFrom);
	}

	// Returns the fix of the row at the view's point x, y, or -1: each
	// target is as wide as the button and a little more, and reaches up
	// over the last line of text, so it is at least a tap target high.
	private int fixAt(float x, float y) {
		int line = lines.rowLine();
		if (line < 0 || row.fixes().isEmpty() || document == null) {
			return -1;
		}
		x += getScrollX();
		y += getScrollY();
		for (MessageRow.Placed fix : row.fixes()) {
			if (fixTarget(fix).contains(x, y)) {
				return fix.index();
			}
		}
		return -1;
	}

	// Where fix of the row takes a touch, in the content.
	@NonNull
	private RectF fixTarget(@NonNull MessageRow.Placed fix) {
		CodeAppearance a = appearance;
		int line = lines.rowLine();
		float top = lineTop(line) + lines.heightOf(line);
		float left = getScrollX() + textLeft(document.text().lineCount());
		float fixTop = top + row.fixTop(fix.line(), a);
		float targetTop = fix.line() == 0
				? fixTop - a.fixInset - a.rowLineHeight
				: fixTop - a.fixLineGap / 2f;
		float targetBottom = fix.line() == row.fixLines() - 1
				? Math.max(top + row.height(a), targetTop + a.tapTarget)
				: fixTop + a.fixHeight + a.fixLineGap / 2f;
		targetTop = Math.min(targetTop, targetBottom - a.tapTarget);
		// A touch on its right or lower edge is in it too.
		return new RectF(left + fix.start() - a.fixInset, targetTop,
				left + fix.end() + a.fixInset + 1, targetBottom + 1);
	}

	// Whether line n was just put in by a fix.
	private boolean marked(int n) {
		for (int line : markedLines) {
			if (line == n) {
				return true;
			}
		}
		return false;
	}

	// At most MAX_FIXES: what the list of errors offers for an error of that
	// line.
	@NonNull
	public List<Fix> fixesOf(int line) {
		return marks != null
				? fixes(line, marks.messages(line))
				: Collections.emptyList();
	}

	// As the row does.
	public void applyFixOf(int line, int index) {
		if (index < fixesOf(line).size()) {
			applyFix(line, marks.messages(line), index);
		}
	}

	private void applyRowFix(int index) {
		if (said != null) {
			said.onClose().run();
		} else if (rowFix != null && row.messages() != null) {
			applyFix(row.line(), row.messages(), index);
		}
	}

	// Applies fix index of messages of line. A fix puts text in, so only
	// where the code is seen from above may change; the sideways scroll
	// stays.
	private void applyFix(int line, @NonNull List<String> messages,
			int index) {
		int scrollX = getScrollX();
		rowFix.apply(line, messages, index);
		scrollInside(scrollX, getScrollY());
	}

	@NonNull
	private List<Fix> fixes(int line, List<String> messages) {
		List<Fix> fixes = rowFix != null
				? rowFix.fixes(line, messages)
				: Collections.emptyList();
		return fixes.size() > MAX_FIXES
				? fixes.subList(0, MAX_FIXES)
				: fixes;
	}

	@NonNull
	private static List<String> spoken(@NonNull List<Fix> fixes) {
		List<String> spoken = new ArrayList<>(fixes.size());
		for (Fix fix : fixes) {
			spoken.add(fix.spoken());
		}
		return spoken;
	}

	@NonNull
	public List<String> caretLineFixes() {
		List<String> messages = caretLineMessages();
		return messages != null
				? spoken(fixes(caretLine(), messages))
				: Collections.emptyList();
	}

	// Returns whether it had one.
	boolean applyCaretLineFix(int index) {
		List<String> messages = caretLineMessages();
		if (onTap != null || messages == null ||
				index >= fixes(caretLine(), messages).size()) {
			return false;
		}
		applyFix(caretLine(), messages, index);
		return true;
	}

	private int caretLine() {
		return document.text().lineOf(document.selection().head());
	}

	@Nullable
	String caretLineLink() {
		return document != null && lineLink != null
				? lineLink.name(caretLine())
				: null;
	}

	// Returns whether it had one.
	boolean openCaretLineLink() {
		if (caretLineLink() == null) {
			return false;
		}
		lineLink.open(caretLine());
		return true;
	}

	@Nullable
	private List<String> caretLineMessages() {
		if (rowFix == null || document == null || marks == null) {
			return null;
		}
		List<String> messages = marks.messages(document.text().lineOf(
				document.selection().head()));
		return messages.isEmpty() ? null : messages;
	}

	// Returns the first line all of which is on screen.
	private int firstShown() {
		int top = getScrollY() + insets.top;
		int n = lineAt(top);
		return lineTop(n) < top ? n + 1 : n;
	}

	// Returns the last line all of which is on screen.
	private int lastShown() {
		int bottom = getScrollY() + getHeight() - insets.bottom;
		int n = lineAt(bottom);
		return lineTop(n) + lines.heightOf(n) > bottom ? n - 1 : n;
	}

	private void connect() {
		document.addListener(listener);
		document.setTypedRule((text, at) ->
				AutoIndent.closingIndent(text, at, styles));
		work.start(document, styles, this::restyled, analysis -> {
			folds.read(analysis);
			if (analysisListener != null) {
				analysisListener.onAnalysis(analysis);
			}
		});
		connected = true;
		// It may have changed meanwhile.
		wrapAnew(getHeight());
		folds.connect();
		document.setFolds(folds);
		docs.connect();
		restartBlink();
	}

	private void disconnect() {
		docs.disconnect();
		handler.removeCallbacks(blink);
		handler.removeCallbacks(hideCaretHandle);
		caretHandle = false;
		dismissMagnifier();
		if (connected) {
			// An open file outlives this screen.
			document.removeListener(listener);
			document.setTypedRule(null);
			document.setFolds(null);
			work.stop();
			connected = false;
		}
		sidewaysBefore = -1;
	}

	// Draws again only if a line on screen has other colours now.
	private void restyled() {
		Text text = document.text();
		for (int i = 0; i < shownCount; ++i) {
			int n = shownFirst + i;
			if (shown[i] == null) {
				continue;
			}
			if (n >= text.lineCount() ||
					!shown[i].shows(text.line(n), styles.runs(n))) {
				// A heading may be code now, or code a heading.
				scrollInside(getScrollX(), getScrollY());
				invalidate();
				return;
			}
		}
	}

	// The line one reads stays where it is on screen.
	private void appearanceChanged() {
		if (lines.wrapped() != null) {
			wrappedAppearanceChanged();
			return;
		}
		boolean shown = document != null && getHeight() > 0;
		int anchor = shown ? anchorLine() : -1;
		float anchorTop = shown ? lineTop(anchor) - getScrollY() : 0;
		appearance.measure();
		lines.setLineHeight(appearance.lineHeight);
		forgetLines();
		// The row's text follows the code's size: lay it out again.
		row = Row.NONE;
		placeRow();
		shownWidest = 0;
		if (shown) {
			int y = clamp(Math.round(lineTop(anchor) - anchorTop),
					maxScrollY());
			// The widths of the last frame are of the old appearance.
			Text text = document.text();
			for (int i = lineAt(y), last = lineAt(y + getHeight());
					i <= last; ++i) {
				shownWidest = Math.max(shownWidest, cache.get(text.line(i),
						styles != null ? styles.runs(i) : null, false)
						.layout().width());
			}
			scrollInside(getScrollX(), y);
		}
		gutterLast = -1;
		invalidate();
	}

	// The row of the caret stays where it is, else what is at the top.
	private void wrappedAppearanceChanged() {
		int caret = document.selection().head();
		boolean seen = caretInSight(getHeight());
		float at = lineTop(caretLine()) + rowTop(caret) - getScrollY();
		float plain = lines.plain(getScrollY()) /
				(float) appearance.lineHeight;
		appearance.measure();
		lines.setLineHeight(appearance.lineHeight);
		setWrapWidth(0);
		wrapAnew(getHeight());
		row = Row.NONE;
		placeRow();
		if (seen) {
			keepCaretAt(at);
		} else {
			scrollToPlain(getScrollX(), Math.round(plain *
					appearance.lineHeight));
		}
	}

	// Remembers which lines this frame draws, so restyled can tell
	// whether one of them changed.
	private void show(int from, int to) {
		if (shown.length < to - from) {
			shown = new LineCache.Line[(to - from) * 2];
		}
		shownFirst = from;
		shownCount = to - from;
	}

	private void forgetLines() {
		cache.clear();
		shownCount = 0;
	}

	private void restartBlink() {
		handler.removeCallbacks(blink);
		caretOn = document != null && !isReadOnly() && isAttachedToWindow() &&
				hasWindowFocus() && isFocused() &&
				document.selection().isEmpty();
		if (caretOn) {
			handler.postDelayed(blink, BLINK);
		}
	}

	private void blink() {
		caretOn = !caretOn;
		// Unless something else was invalidated since the last frame.
		caretOnly = caretOnly || !isDirty();
		super.invalidate();
		handler.postDelayed(blink, BLINK);
	}
}
