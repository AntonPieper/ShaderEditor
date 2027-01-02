package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.adapter.CompletionsAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.PictureKey;

// The one row at the keyboard, on the real screen: what stands in it in each
// state, at each width, text size and language.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h823dp-port-xhdpi",
		shadows = TypingRowTest.Keyboard.class)
public class TypingRowTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private static final String TEXT = """
			precision mediump float;
			uniform vec2 resolution;
			uniform float time;

			float glow(vec2 p) {
				return 0.02 / length(p);
			}

			void main() {
				vec2 uv = gl_FragCoord.xy / resolution;
			\t
				gl_FragColor = vec4(vec3(glow(uv - 0.5)), 1.0);
			}
			""";
	private static final String EXAMPLE = "First steps/GLES 3/main.frag";
	private static final int EMPTY = TEXT.indexOf("\t\n") + 1;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private long tapped;

	@After
	public void end() {
		Keyboard.open = false;
	}

	@Test
	public void everyStateFitsInEnglish() throws Exception {
		everyStateFits("en");
	}

	@Test
	public void everyStateFitsInGerman() throws Exception {
		everyStateFits("de");
	}

	@Test
	public void everyStateFitsInRussian() throws Exception {
		everyStateFits("ru");
	}

	// It comes once the engine has it, whatever one types meanwhile.
	@Test
	@Config(qualifiers = "w360dp-h823dp-port-xhdpi")
	public void noSignChangesItsWidthAsThePictureComesAndGoes()
			throws Exception {
		start();
		type("");
		until(() -> !words() && items().getChildCount() > 0);
		PictureKey key = (PictureKey) view(R.id.tool_picture);
		boolean wanted = key.isWanted();
		int wide = signWidth();
		for (boolean next : new boolean[]{!wanted, wanted}) {
			key.setWanted(next);
			settle();
			assertEquals(next, shows(R.id.tool_picture));
			assertEquals(wide, signWidth());
		}
	}

	private void everyStateFits(String language) throws Exception {
		RuntimeEnvironment.setQualifiers("+" + language);
		start();
		for (float font : new float[]{1, 2}) {
			RuntimeEnvironment.setFontScale(font);
			for (int dp : new int[]{411, 360}) {
				RuntimeEnvironment.setQualifiers("+w" + dp + "dp");
				turn();
				assertEquals(Math.round(dp * screen.get().getResources()
						.getDisplayMetrics().density),
						view(R.id.extra_keys).getWidth());
				String at = language + "-" + dp + "-" + font + "-";
				type("");
				until(() -> !words() && items().getChildCount() > 0);
				int scroll = code().getScrollY();
				int[] undo = place(R.id.tool_undo);
				int key = signWidth();
				for (State state : State.values()) {
					if (Build.VERSION.SDK_INT < 28 &&
							state.compareTo(State.COMMENT) > 0) {
						// No page is laid out there, see below.
						continue;
					}
					state.go(this);
					// The strip has them a thread later.
					until(() -> words() == (state == State.WORD));
					String what = at + state;
					assertFits(what);
					assertEquals(what, scroll, code().getScrollY());
					assertEquals(what, undo[0], place(R.id.tool_undo)[0]);
					assertEquals(what, undo[1], place(R.id.tool_undo)[1]);
					if (shows(R.id.completions) && !words()) {
						assertEquals(what, key, signWidth());
					}
					state.leave(this);
				}
			}
		}
	}

	/** Each state of the row that the drawing has. */
	enum State {
		SIGNS {
			@Override
			void go(TypingRowTest at) {
				at.type("");
				at.until(() -> !at.words());
				at.until(() -> at.shows(R.id.tool_code));
			}
		},
		WORD {
			@Override
			void go(TypingRowTest at) {
				at.type("s");
				at.until(() -> at.words());
				at.until(() -> "smoothstep(".equals(at.said(0)));
			}
		},
		WHOLE_WORD {
			@Override
			void go(TypingRowTest at) {
				at.type("vec3");
				at.until(() -> "(".equals(at.said(0)));
			}
		},
		CALL {
			@Override
			void go(TypingRowTest at) {
				at.type("smoothstep(0.0, ");
				at.until(() -> at.shows(R.id.signature));
			}
		},
		FAILS {
			@Override
			void go(TypingRowTest at) {
				at.type("");
				at.fails();
				at.until(() -> at.shows(R.id.tool_state));
				TextView state = (TextView) at.view(R.id.tool_state);
				assertTrue(state.getLayout().getHeight() + " in " +
						state.getHeight(), state.getLayout().getHeight() <=
						state.getHeight() - state.getTotalPaddingTop() -
								state.getTotalPaddingBottom());
				at.until(() -> !at.shows(R.id.tool_code));
			}
		},
		REDO {
			@Override
			void go(TypingRowTest at) {
				at.type("x");
				at.view(R.id.tool_undo).performClick();
				at.frame();
				at.until(() -> at.shows(R.id.tool_redo));
			}
		},
		FAILS_AND_REDO {
			@Override
			void go(TypingRowTest at) {
				REDO.go(at);
				at.fails();
			}
		},
		MISSES {
			@Override
			void go(TypingRowTest at) {
				at.type("float a = 1.0");
				at.fails();
				at.settle();
				// As the driver says it of the line below, and where in the
				// line the trees of a build say it goes.
				Object editor = at.editor();
				List<ProjectDiagnostic> errors = List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR,
						"'gl_FragColor' : syntax error", null, 12),
						ProjectDiagnostic.missingSemicolon(null, 11,
								"1.0"));
				ReflectionHelpers.callInstanceMethod(editor, "setErrors",
						ReflectionHelpers.ClassParameter.from(List.class,
								errors));
				ReflectionHelpers.callInstanceMethod(editor, "markErrors");
				ReflectionHelpers.<LineMarks>getField(editor, "marks")
						.placeHint("\tfloat a = 1.0".length());
				at.caret(EMPTY);
				at.until(() -> at.shows(R.id.insert_semicolon) &&
						!at.words());
			}
		},
		DEFINITION {
			@Override
			void go(TypingRowTest at) {
				at.type("");
				at.caret(TEXT.indexOf("glow(uv") + 2);
				at.settle();
				at.until(() -> at.shows(R.id.name_action) &&
						!at.words());
			}
		},
		NUMBER {
			@Override
			void go(TypingRowTest at) {
				at.type("");
				at.caret(TEXT.indexOf("0.5") + 1);
				at.settle();
				at.until(() -> at.shows(R.id.tune) &&
						!at.words());
			}
		},
		COMMENT {
			@Override
			void go(TypingRowTest at) {
				// It shows its lines until the caret has left.
				at.type("/** eins *");
				at.connection().commitText("/", 1);
				at.until(() -> at.shows(R.id.comment_lines) &&
						!at.words());
				// Typed before the text was read, it stands set at once.
				if (at.shows(R.id.comment_tools)) {
					at.view(R.id.comment_lines).performClick();
					at.until(() -> !at.shows(R.id.comment_tools));
				}
			}
		},
		COMMENT_SET {
			@Override
			void go(TypingRowTest at) {
				COMMENT.go(at);
				at.view(R.id.comment_lines).performClick();
				at.until(() -> at.shows(R.id.comment_tools));
				assertFalse(at.shows(R.id.completions));
			}
		},
		COMMENT_LINK {
			@Override
			void go(TypingRowTest at) {
				COMMENT_SET.go(at);
				at.inComment(R.string.write_link).performClick();
				at.settle();
				assertEquals("https://\u2026", at.commentKeys().get(at
						.commentKeys().size() - 1));
			}
		};

		abstract void go(TypingRowTest at);

		void leave(TypingRowTest at) {
			at.listener().onNothingReported();
			at.settle();
		}
	}

	@Test
	public void theThingsOfTheListOpenBelowTheRow() throws Exception {
		start();
		type("s");
		// In a function there is one more, once the text is read.
		caret(0);
		view(R.id.tool_more).performClick();
		settle();
		PopupWindow list = list();
		assertNotNull(list);
		assertEquals(List.of(text(R.string.go_to), text(R.string.add_uniform),
				text(R.string.find)), acts(list));
		assertTrue(list.isFocusable());
		assertEquals(PopupWindow.INPUT_METHOD_NOT_NEEDED,
				list.getInputMethodMode());
		act(list, R.string.find).performClick();
		settle();
		// Find stands at the foot, and no row beside it.
		assertTrue(shows(R.id.find_bar));
		assertFalse(shows(R.id.extra_keys));
		assertEquals(((View) view(R.id.find_bar).getParent()).getHeight() -
				((View) view(R.id.find_bar).getParent()).getPaddingBottom(),
				view(R.id.find_bar).getBottom());
		assertEquals(view(R.id.content_frame).getBottom(),
				view(R.id.find_bar).getTop());
		var message = Message.make(screen.get(), "Wrong", Snackbar.LENGTH_LONG);
		assertEquals(view(R.id.find_bar), message.getAnchorView());
	}

	// Android says the focused code again as the window has its focus back,
	// before the screen reader is sent to the dots (view/MenuFocus).
	@Test
	public void theCodeIsNotSaidAsTheListCloses() throws Exception {
		start();
		keyboard(true);
		type("");
		assertTrue(code().isFocused());
		var talkBack = (android.view.accessibility.AccessibilityManager)
				screen.get().getSystemService(
						android.content.Context.ACCESSIBILITY_SERVICE);
		org.robolectric.Shadows.shadowOf(talkBack).setEnabled(true);
		org.robolectric.Shadows.shadowOf(talkBack)
				.setTouchExplorationEnabled(true);
		view(R.id.tool_more).performClick();
		settle();
		android.widget.PopupWindow list = ReflectionHelpers.getField(
				ReflectionHelpers.getField(keys(), "tools"), "list");
		screen.windowFocusChanged(false);
		list.dismiss();
		settle();
		int before = focused(talkBack);
		screen.windowFocusChanged(true);
		settle();
		assertEquals(before, focused(talkBack));
		// The next focus is said again.
		code().sendAccessibilityEvent(android.view.accessibility
				.AccessibilityEvent.TYPE_VIEW_FOCUSED);
		assertEquals(before + 1, focused(talkBack));
	}

	// The row can be gone as the window has its focus back: the code is
	// said again all the same.
	@Test
	public void theCodeIsSaidAgainWhereTheDotsAreGone() throws Exception {
		start();
		keyboard(true);
		type("");
		var talkBack = (android.view.accessibility.AccessibilityManager)
				screen.get().getSystemService(
						android.content.Context.ACCESSIBILITY_SERVICE);
		org.robolectric.Shadows.shadowOf(talkBack).setEnabled(true);
		org.robolectric.Shadows.shadowOf(talkBack)
				.setTouchExplorationEnabled(true);
		View dots = view(R.id.tool_more);
		screen.windowFocusChanged(false);
		de.markusfisch.android.shadereditor.view.MenuFocus.point(dots);
		dots.setVisibility(View.GONE);
		screen.windowFocusChanged(true);
		settle();
		dots.setVisibility(View.VISIBLE);
		int before = focused(talkBack);
		code().sendAccessibilityEvent(android.view.accessibility
				.AccessibilityEvent.TYPE_VIEW_FOCUSED);
		assertEquals(before + 1, focused(talkBack));
	}

	private static int focused(
			android.view.accessibility.AccessibilityManager talkBack) {
		int count = 0;
		for (var event : org.robolectric.Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() == android.view.accessibility
					.AccessibilityEvent.TYPE_VIEW_FOCUSED) {
				++count;
			}
		}
		return count;
	}

	@Test
	public void theListLeadsBackToTheShaderBefore() throws Exception {
		start();
		tapped("other.frag");
		tapped("glow.frag");
		String back = screen.get().getString(R.string.a11y_back_to,
				"other.frag");
		until(() -> ReflectionHelpers.getField(keys().tools(), "back")
				instanceof Act act && back.contentEquals(act.title()));
		view(R.id.tool_more).performClick();
		settle();
		assertEquals(back, acts(list()).get(0));
		((ViewGroup) ((ViewGroup) list().getContentView()).getChildAt(0))
				.getChildAt(0).performClick();
		Screens.until("the shader before is open", () -> "other.frag".equals(
				files().file().getPath().toString()));
	}

	// Whether a file runs is read on a thread: here the next is opened as a
	// rule before that is known of the one before.
	@Test
	public void theWayBackIsToTheShaderLeftAtOnceToo() throws Exception {
		start();
		drawer().openFile(files().key(), ProjectPath.of("other.frag"), null);
		Screens.untilJust("other.frag is shown", () -> "other.frag".equals(
				files().file().getPath().toString()));
		tapped("glow.frag");
		String back = screen.get().getString(R.string.a11y_back_to,
				"other.frag");
		until(() -> ReflectionHelpers.getField(keys().tools(), "back")
				instanceof Act act && back.contentEquals(act.title()));
	}

	// What stands in for the layout of Android 6 here breaks no lines, and
	// the real one asked for a place behind the end of one never answers.
	@Test
	@Config(sdk = 35)
	public void theLinesOfACommentAreOneTouchAlsoAfterATurn()
			throws Exception {
		start();
		State.COMMENT.go(this);
		int line = code().getDocument().text().lineOf(EMPTY);
		caret(0);
		until(() -> isSet(line) && !shows(R.id.comment_lines));
		caret(EMPTY + 6);
		until(() -> shows(R.id.comment_lines));
		assertTrue(isSet(line));
		turn();
		until(() -> isSet(line) && shows(R.id.comment_lines));
		view(R.id.comment_lines).performClick();
		assertFalse(isSet(line));
		until(() -> shows(R.id.comment_lines));
		view(R.id.comment_lines).performClick();
		assertTrue(isSet(line));
	}

	@Test
	@Config(sdk = 35)
	public void inASetCommentTheRowHasTheToolsOfAText() throws Exception {
		start();
		State.COMMENT.go(this);
		assertFalse(shows(R.id.comment_tools));
		int height = view(R.id.extra_keys).getHeight();
		int[] undo = place(R.id.tool_undo);
		int[] lines = place(R.id.comment_lines);
		view(R.id.comment_lines).performClick();
		until(() -> shows(R.id.comment_tools));
		frame();
		assertEquals(height, view(R.id.extra_keys).getHeight());
		assertArrayEquals(undo, place(R.id.tool_undo));
		assertArrayEquals(lines, place(R.id.comment_lines));
		View bold = inComment(R.string.write_bold);
		assertFalse(info(bold).isChecked());
		caret(EMPTY + 6);
		bold.performClick();
		settle();
		assertTrue(now(), now().contains("/** **eins** */"));
		assertTrue(info(bold).isCheckable() && info(bold).isChecked());
		assertEquals("android.widget.ToggleButton", info(bold)
				.getClassName().toString());
		// Below the border the keys of the code are back.
		caret(0);
		until(() -> !shows(R.id.comment_tools) && shows(R.id.completions));
		assertFalse(shows(R.id.comment_lines));
	}

	@Test
	@Config(sdk = 35)
	public void aFunctionIsDescribedFromTheList() throws Exception {
		start();
		type("");
		caret(TEXT.indexOf("0.02"));
		settle();
		view(R.id.tool_more).performClick();
		settle();
		assertEquals(List.of(text(R.string.go_to), text(R.string.add_uniform),
				text(R.string.describe), text(R.string.find),
				// Tune stands in its place.
				((PictureKey) view(R.id.tool_picture)).words()),
				acts(list()));
		act(list(), R.string.describe).performClick();
		settle();
		assertTrue(now(), now().contains("\n\n/// \nfloat glow("));
		until(() -> shows(R.id.comment_tools));
		connection().commitText("Glow", 1);
		caret(now().indexOf("0.02"));
		// Once the text is read.
		until(() -> {
			view(R.id.tool_more).performClick();
			settle();
			return act(list(), R.string.description_change) != null;
		});
		act(list(), R.string.description_change).performClick();
		settle();
		assertEquals(now().indexOf("Glow"), code().getDocument()
				.selection().head());
		// Outside of functions there is none to describe.
		caret(3);
		settle();
		view(R.id.tool_more).performClick();
		settle();
		assertEquals(List.of(text(R.string.go_to), text(R.string.add_uniform),
				text(R.string.find)), acts(list()));
	}

	@Test
	@Config(sdk = 35)
	public void theParametersOfAFunctionAreInTheRow() throws Exception {
		start();
		type("");
		caret(TEXT.indexOf("0.02"));
		settle();
		view(R.id.tool_more).performClick();
		settle();
		act(list(), R.string.describe).performClick();
		until(() -> shows(R.id.comment_tools));
		frame();
		assertEquals(List.of(text(R.string.write_parameter),
				text(R.string.write_bold), text(R.string.write_list),
				text(R.string.write_code), text(R.string.write_link)),
				commentKeys());
		inComment(R.string.write_parameter).performClick();
		settle();
		assertEquals(List.of("p", "return"), commentKeys());
		assertFits("parameters");
		((ViewGroup) view(R.id.comment_tools_row)).getChildAt(0)
				.performClick();
		settle();
		assertTrue(now(), now().contains("\n/// @param p \nfloat glow("));
		assertEquals(5, commentKeys().size());
	}

	private AccessibilityNodeInfo info(View view) {
		AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
		view.onInitializeAccessibilityNodeInfo(info);
		return info;
	}

	private View inComment(int name) {
		ViewGroup keys = (ViewGroup) view(R.id.comment_tools_row);
		return keys.getChildAt(commentKeys().indexOf(text(name)));
	}

	private List<String> commentKeys() {
		ViewGroup keys = (ViewGroup) view(R.id.comment_tools_row);
		List<String> names = new ArrayList<>();
		for (int i = 0; i < keys.getChildCount(); ++i) {
			View key = keys.getChildAt(i);
			names.add(String.valueOf(key.getContentDescription() != null
					? key.getContentDescription()
					: ((TextView) key).getText()));
		}
		return names;
	}

	@Test
	public void theMissingSemicolonIsOneTouch() throws Exception {
		start();
		State.MISSES.go(this);
		view(R.id.insert_semicolon).performClick();
		settle();
		assertTrue(code().getDocument().text().toString().contains(
				"\tfloat a = 1.0;\n"));
		until(() -> !shows(R.id.insert_semicolon));
	}

	@Test
	public void theLitTileTakesTheCodeAndTheKeyboardAway() throws Exception {
		start();
		type("");
		view(R.id.tool_code_switch).performClick();
		keyboard(false);
		assertFalse(shows(R.id.main_layout));
		assertFalse(code().hasFocus());
		// Both come back by the switch in the bar, with the caret.
		view(R.id.bar_code).performClick();
		keyboard(true);
		assertTrue(shows(R.id.extra_keys));
		assertTrue(code().hasFocus());
		assertEquals(EMPTY, code().getDocument().selection().head());
	}

	@Test
	public void theSettingOffTakesTheSignsAlone() throws Exception {
		start();
		signsOff();
		type("");
		assertTrue(shows(R.id.tool_undo) && shows(R.id.tool_more) &&
				shows(R.id.tool_code));
		until(() -> items().getAdapter().getItemCount() == 0);
		type("s");
		until(() -> words() && "smoothstep(".equals(said(0)));
	}

	@Test
	@Config(qualifiers = "+qwerty")
	public void theSettingOffLeavesTune() throws Exception {
		start();
		signsOff();
		for (boolean onScreen : new boolean[]{true, false}) {
			view(R.id.extra_keys).getResources().getConfiguration()
					.hardKeyboardHidden = onScreen
					? Configuration.HARDKEYBOARDHIDDEN_YES
					: Configuration.HARDKEYBOARDHIDDEN_NO;
			keyboard(onScreen);
			State.NUMBER.go(this);
			tapAt(middle(R.id.tune));
			assertTrue(shows(R.id.tuning_bar));
			view(R.id.tuning_done).performClick();
			settle();
		}
	}

	// The panel appears and takes a screen reader's focus, which cut off a
	// spoken announcement: its pane title is what Android says then.
	@Test
	public void theTuningBarNamesItselfForAScreenReader() throws Exception {
		start();
		signsOff();
		State.NUMBER.go(this);
		tapAt(middle(R.id.tune));
		CharSequence title = androidx.core.view.ViewCompat
				.getAccessibilityPaneTitle(view(R.id.tuning_bar));
		assertTrue(String.valueOf(title),
				String.valueOf(title).startsWith("Tuning "));
	}

	// A screen reader tells the sliders of a colour apart.
	@Test
	public void theSlidersOfAColourAreSaidByTheirLetters() throws Exception {
		start();
		signsOff();
		type("vec3 tint = vec3(0.29, 0.4, 0.6);");
		caret(code().getDocument().text().toString().indexOf("0.4") + 1);
		settle();
		until(() -> shows(R.id.tune) && !words());
		tapAt(middle(R.id.tune));
		view(R.id.tuning_colour).performClick();
		settle();
		ViewGroup colours = (ViewGroup) view(R.id.tuning_colours);
		assertEquals(3, colours.getChildCount());
		for (int i = 0; i < 3; ++i) {
			View slider = colours.getChildAt(i).findViewById(R.id.slider);
			var node = slider.getAccessibilityNodeProvider()
					.createAccessibilityNodeInfo(0);
			CharSequence said = android.os.Build.VERSION.SDK_INT >= 30
					? androidx.core.view.accessibility
							.AccessibilityNodeInfoCompat.wrap(node)
							.getStateDescription()
					: node.getContentDescription();
			assertTrue(String.valueOf(said), String.valueOf(said)
					.startsWith("rgb".charAt(i) + ","));
			// The number as beside it, not the slider's hundredths: the
			// bubble of a dragging finger, and before Android 11 the value
			// that is read.
			String beside = ((android.widget.TextView) colours.getChildAt(i)
					.findViewById(R.id.value)).getText().toString();
			assertEquals(new String[]{"0.29", "0.4", "0.6"}[i], beside);
			var drawn = (com.google.android.material.slider.Slider) slider;
			assertEquals(beside, org.robolectric.util.ReflectionHelpers
					.callInstanceMethod(com.google.android.material.slider
							.Slider.class.getSuperclass(), drawn,
							"formatValue", org.robolectric.util
									.ReflectionHelpers.ClassParameter.from(
											float.class, drawn.getValue())));
			if (android.os.Build.VERSION.SDK_INT < 30) {
				var read = slider.getAccessibilityNodeProvider()
						.createAccessibilityNodeInfo(0)
						.getContentDescription();
				assertTrue(String.valueOf(read),
						String.valueOf(read).endsWith(beside));
			}
		}
	}

	// Said after the slider's own words, a new pane title with the value
	// from before the swipe is what stays in the ear.
	@Test
	public void aSwipeOnAnotherColourPartNamesNoOldValue() throws Exception {
		start();
		signsOff();
		type("vec3 tint = vec3(0.2, 0.4, 0.6);");
		caret(code().getDocument().text().toString().indexOf("0.4") + 1);
		settle();
		until(() -> shows(R.id.tune) && !words());
		tapAt(middle(R.id.tune));
		view(R.id.tuning_colour).performClick();
		settle();
		var talkBack = (android.view.accessibility.AccessibilityManager)
				screen.get().getSystemService(
						android.content.Context.ACCESSIBILITY_SERVICE);
		org.robolectric.Shadows.shadowOf(talkBack).setEnabled(true);
		int before = org.robolectric.Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents().size();

		View red = ((ViewGroup) view(R.id.tuning_colours)).getChildAt(0)
				.findViewById(R.id.slider);
		assertTrue(red.getAccessibilityNodeProvider().performAction(0,
				android.view.accessibility.AccessibilityNodeInfo
						.ACTION_SCROLL_FORWARD, null));
		settle();

		var events = org.robolectric.Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents();
		for (var event : events.subList(before, events.size())) {
			assertFalse(String.valueOf(event), event.getEventType() ==
					android.view.accessibility.AccessibilityEvent
							.TYPE_WINDOW_STATE_CHANGED);
		}
		// The swipe did change the part it was on, a step as in Adjust.
		var slider = (com.google.android.material.slider.Slider) red;
		assertEquals(.25f, slider.getValue() / slider.getValueTo(), 1e-6f);
		assertEquals("0.25", ((android.widget.TextView) ((ViewGroup) view(
				R.id.tuning_colours)).getChildAt(0).findViewById(R.id.value))
				.getText().toString());
	}

	// The focus stays on Undo, and the value is that of the pane's title.
	@Test
	public void undoWhileTuningSaysTheNumberItBringsBack() throws Exception {
		start();
		signsOff();
		State.NUMBER.go(this);
		tapAt(middle(R.id.tune));
		String title = String.valueOf(androidx.core.view.ViewCompat
				.getAccessibilityPaneTitle(view(R.id.tuning_bar)));
		var talkBack = (android.view.accessibility.AccessibilityManager)
				screen.get().getSystemService(
						android.content.Context.ACCESSIBILITY_SERVICE);
		org.robolectric.Shadows.shadowOf(talkBack).setEnabled(true);
		view(R.id.tuning_increase).performClick();
		settle();
		((de.markusfisch.android.shadereditor.widget.TuningBar) view(
				R.id.tuning_bar)).undo();
		settle();
		List<String> said = new java.util.ArrayList<>();
		for (var event : org.robolectric.Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() == android.view.accessibility
					.AccessibilityEvent.TYPE_ANNOUNCEMENT) {
				said.add(String.valueOf(event.getText().get(0)));
			}
		}
		assertTrue(said + " " + title, said.contains(title));
	}

	// Else the title that is read with the pane keeps the first number.
	@Test
	public void thePaneTitleFollowsToAnotherNumberAndSaysItOnce()
			throws Exception {
		start();
		signsOff();
		State.NUMBER.go(this);
		tapAt(middle(R.id.tune));
		var bar = view(R.id.tuning_bar);
		var talkBack = (android.view.accessibility.AccessibilityManager)
				screen.get().getSystemService(
						android.content.Context.ACCESSIBILITY_SERVICE);
		org.robolectric.Shadows.shadowOf(talkBack).setEnabled(true);
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(screen.get(), "screen"),
				"tapTuningCode", ReflectionHelpers.ClassParameter.from(
						int.class, code().getDocument().text().toString()
								.indexOf("0.02")));
		settle();
		assertEquals("Tuning 0.02", String.valueOf(androidx.core.view.ViewCompat
				.getAccessibilityPaneTitle(bar)));
		for (var event : org.robolectric.Shadows.shadowOf(talkBack)
				.getSentAccessibilityEvents()) {
			if (event.getEventType() == android.view.accessibility
					.AccessibilityEvent.TYPE_ANNOUNCEMENT) {
				assertFalse("said twice", String.valueOf(event.getText())
						.contains("0.02"));
			}
		}
	}

	@Test
	public void aMessageLeavesTheTuningBarFree() throws Exception {
		messageAboveTuning();
	}

	@Test
	@Config(qualifiers = "w823dp-h411dp-land-xhdpi")
	public void aMessageLeavesTheTuningBarFreeInLandscape() throws Exception {
		messageAboveTuning();
	}

	private void messageAboveTuning() throws Exception {
		start();
		State.NUMBER.go(this);
		view(R.id.tune).performClick();
		settle();
		assertTrue(shows(R.id.tuning_bar));
		Message.letGo();
		Snackbar message = Message.make(screen.get(), "Moved",
				Snackbar.LENGTH_INDEFINITE).setAction("Undo", v -> {
				});
		message.show();
		until(() -> message.isShown() && message.getView().getHeight() > 0);
		settle();
		int[] at = new int[2];
		message.getView().getLocationOnScreen(at);
		assertTrue(at[1] >= 0 && at[1] + message.getView().getHeight() <=
				place(R.id.tuning_bar)[1]);
		message.dismiss();
	}

	@Test
	@Config(qualifiers = "+qwerty")
	public void atAHardwareKeyboardTheRowHasNoSigns() throws Exception {
		start();
		view(R.id.extra_keys).getResources().getConfiguration()
				.hardKeyboardHidden =
				Configuration.HARDKEYBOARDHIDDEN_NO;
		keyboard(false);
		type("");
		until(() -> items().getAdapter().getItemCount() == 0);
		assertTrue(shows(R.id.tool_undo) && shows(R.id.tool_more));
		assertFalse(shows(R.id.tool_code));
		// The bar stays below.
		assertTrue(shows(R.id.shader_bar));
		view(R.id.tool_more).performClick();
		settle();
		assertTrue(acts(list()).containsAll(List.of(text(R.string.go_to),
				text(R.string.add_uniform), text(R.string.find))));
		list().dismiss();
		type("s");
		until(this::words);
		assertFits("hardware");
		tapAt(middle(inRow("smoothstep(")));
		until(() -> !words());
	}

	// On its side the screen has the least room, with either keyboard.
	@Test
	@Config(qualifiers = "w823dp-h411dp-land-xhdpi-qwerty")
	public void undoAndRedoHaveTheirPlaceInLandscape() throws Exception {
		start();
		for (boolean onScreen : new boolean[]{true, false}) {
			view(R.id.extra_keys).getResources().getConfiguration()
					.hardKeyboardHidden = onScreen
					? Configuration.HARDKEYBOARDHIDDEN_YES
					: Configuration.HARDKEYBOARDHIDDEN_NO;
			keyboard(onScreen);
			type("x");
			String typed = now();
			view(R.id.tool_undo).performClick();
			settle();
			until(() -> shows(R.id.tool_redo));
			assertFits("landscape");
			assertNotEquals(typed, now());
			view(R.id.tool_redo).performClick();
			settle();
			assertEquals(typed, now());
		}
	}

	// An example takes what is typed, and is saved as a copy.
	@Test
	public void anExampleHasTheSameRow() throws Exception {
		start();
		String[] examples = new String[1];
		new Projects(screen.get()).examples("Examples",
				key -> examples[0] = key);
		Screens.until("the examples are there", () -> examples[0] != null);
		files().open(examples[0], ProjectPath.of(EXAMPLE), false);
		Screens.until("the example is shown", () -> files().file()
				.isReadOnly());
		code().requestFocus();
		type("s");
		until(this::words);
		assertTrue(shows(R.id.tool_undo) && shows(R.id.tool_more));
		assertTrue(view(R.id.tool_undo).isEnabled());
		assertFits("example");
	}

	// The rate is told twice a second.
	@Test
	public void aNewRateLaysNothingOut() throws Exception {
		start();
		type("");
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		PictureKey key = (PictureKey) view(R.id.tool_picture);
		assertTrue(shows(R.id.tool_picture));
		int width = key.getWidth();
		for (String rate : new String[]{"58 fps", "9 fps", "120 fps",
				text(R.string.passes_on_change), null}) {
			key.setRate(rate);
			assertFalse(rate, view(R.id.extra_keys).isLayoutRequested());
			frame.setFrameRate(rate);
			settle();
			assertEquals(rate, width, key.getWidth());
		}
	}

	// The key draws its ground itself: a press and the focus of a
	// hardware keyboard are seen over it.
	@Test
	public void aPressIsSeenOverTheKeysGround() throws Exception {
		start();
		type("");
		View key = view(R.id.tool_picture);
		assertTrue(key.getForeground() != null &&
				key.getForeground().isStateful());
		assertNull(key.getBackground());
	}

	@Test
	public void theKeySaysThePicturesValues() throws Exception {
		start();
		type("");
		PictureKey key = (PictureKey) view(R.id.tool_picture);
		ShaderViewManager shader = ReflectionHelpers.getField(screen.get(),
				"shaderViewManager");
		shader.setQuality(.5f);
		key.setRate("58 fps");
		assertEquals("Picture, 58 frames a second, resolution 1/2",
				key.spoken());
		shader.setQuality(.4f);
		key.setRate(null);
		key.setShown("ink");
		assertEquals("Picture, resolution 0.4, Showing ink", key.spoken());
	}

	@Test
	public void aTextThatRunsNothingHasNoKeyOfAPicture() throws Exception {
		start();
		files("notes.md");
		drawer().openFile(files().key(), ProjectPath.of("notes.md"), null);
		Screens.until("the notes are open", () -> "notes.md".equals(
				files().file().getPath().toString()));
		settle();
		assertFalse(((PictureKey) view(R.id.tool_picture)).isWanted());
	}

	@Test
	public void undoTwiceIsTwoTouches() throws Exception {
		start();
		type("");
		String before = code().getDocument().text().toString();
		for (String typed : new String[]{"\ta;\n", "\tb;\n"}) {
			connection().commitText(typed, 1);
			settle();
			caret(EMPTY);
		}
		view(R.id.tool_undo).performClick();
		view(R.id.tool_undo).performClick();
		assertEquals(before, code().getDocument().text().toString());
	}

	@Test
	public void aUniformIsAddedFromTheList() throws Exception {
		start();
		type("");
		view(R.id.tool_more).performClick();
		settle();
		act(list(), R.string.add_uniform).performClick();
		settle();
		assertEquals(AddUniformActivity.class.getName(), Shadows.shadowOf(
				screen.get()).getNextStartedActivityForResult().intent
				.getComponent().getClassName());
	}

	@Test
	public void talkBackReadsTheToolsThenTheWordsThenTheSigns()
			throws Exception {
		start();
		type("");
		type("s");
		List<Integer> order = new ArrayList<>();
		for (int id : new int[]{R.id.tool_undo, R.id.tool_more,
				R.id.completions, R.id.tool_end}) {
			order.add(((ViewGroup) view(R.id.extra_keys)).indexOfChild(
					view(id)));
		}
		List<Integer> sorted = new ArrayList<>(order);
		sorted.sort(null);
		assertEquals(sorted, order);
		until(this::words);
		assertEquals("Undo", String.valueOf(
				view(R.id.tool_undo).getContentDescription()));
	}

	// From the first letter to the last sign, by the keyboard's letters and
	// the row alone.
	@Test
	public void aCallTakesSeventeenTouches() throws Exception {
		start();
		for (int dp : new int[]{411, 360}) {
			RuntimeEnvironment.setQualifiers("+w" + dp + "dp");
			turn();
			type("");
			int touches = 0;
			for (String part : "s,m,!smoothstep(,0,.,0,\\,, ,1,.,0,\\,, ,x,!)"
					.split("(?<!\\\\),")) {
				part = part.replace("\\,", ",");
				++touches;
				if (part.startsWith("!")) {
					String sign = part.substring(1);
					until(() -> inRow(sign) != null);
					inRow(sign).performClick();
				} else {
					connection().commitText(part, 1);
				}
				settle();
			}
			String now = String.valueOf(connection()
					.getTextBeforeCursor(25, 0)).trim();
			assertEquals("smoothstep(0.0, 1.0, x)", now);
			assertTrue(dp + " dp: " + touches, touches <= 17);
		}
	}

	// Redo tapped once more than there are steps.
	@Test
	public void redoTappedOnceTooOftenTypesNothing() throws Exception {
		start();
		type("x");
		view(R.id.tool_undo).performClick();
		settle();
		until(() -> shows(R.id.tool_redo));
		int[] redo = middle(R.id.tool_redo);
		tapAt(redo);
		String done = now();
		assertFalse(view(R.id.tool_redo).isEnabled());
		tapAt(redo);
		assertEquals(done, now());
	}

	@Test
	public void redoOfASignTappedOnceTooOftenTypesNothing() throws Exception {
		start();
		type("");
		connection().commitText("(", 1);
		settle();
		view(R.id.tool_undo).performClick();
		settle();
		until(() -> shows(R.id.tool_redo));
		int[] redo = middle(R.id.tool_redo);
		tapAt(redo);
		String done = now();
		tapAt(redo);
		assertEquals(done, now());
	}

	@Test
	public void theMissingSemicolonTappedTwiceTypesNothingElse() throws Exception {
		start();
		State.MISSES.go(this);
		int[] at = middle(R.id.insert_semicolon);
		tapAt(at);
		String done = now();
		assertTrue(done.contains("1.0;\n"));
		tapQuick(at);
		assertEquals(done, now());
	}

	// The caret moves between blanks, or a blank is typed there: nothing in
	// the row changes.
	@Test
	public void aCaretThatChangesNothingAsksForNoLayout() throws Exception {
		start();
		type("a;        b;");
		caret(EMPTY + 4);
		settle();
		caret(EMPTY + 5);
		settle();
		assertFalse(view(R.id.extra_keys).isLayoutRequested());
		caret(EMPTY + 6);
		boolean moved = view(R.id.extra_keys).isLayoutRequested();
		boolean all = view(R.id.main_layout).isLayoutRequested();
		settle();
		connection().commitText(" ", 1);
		boolean typed = view(R.id.extra_keys).isLayoutRequested();
		assertFalse(moved || all || typed);
	}

	// As a finger on the space bar drags it, over names, numbers and blanks:
	// what stands at the end is another, and all else stays.
	@Test
	public void aDraggedCaretMovesNeitherTheCodeNorTheSigns()
			throws Exception {
		start();
		type("");
		until(() -> !words() && items().getChildCount() > 0);
		int[] undo = place(R.id.tool_undo);
		int[] signs = place(R.id.completions);
		int sign = signWidth();
		int height = code().getHeight();
		int[] laid = new int[1];
		boolean[] offered = new boolean[2];
		code().addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
				++laid[0]);
		for (int at = EMPTY; at < TEXT.length(); ++at) {
			caret(at);
			assertFalse(code().isLayoutRequested());
			settle();
			String what = "at " + at;
			assertEquals(what, undo[0], place(R.id.tool_undo)[0]);
			assertEquals(what, signs[0], place(R.id.completions)[0]);
			// Behind a type or a keyword stand words.
			if (!words()) {
				assertEquals(what, sign, signWidth());
			}
			assertEquals(what, 0, items().computeHorizontalScrollOffset());
			assertEquals(what, height, code().getHeight());
			boolean offers = shows(R.id.name_action) || shows(R.id.tune) ||
					shows(R.id.name_form);
			assertFalse(what, offers && shows(R.id.tool_picture));
			offered[offers ? 1 : 0] = true;
		}
		assertTrue(offered[0] && offered[1]);
		assertEquals(0, laid[0]);
	}

	// Letter by letter, and back as the delete key is held, the end of the
	// row stands still: nothing is offered of a name that is being typed.
	@Test
	public void theEndOfTheRowStandsStillWhileOneTypes() throws Exception {
		start();
		type("");
		int[] picture = place(R.id.tool_picture);
		int sign = signWidth();
		String typed = "glow";
		for (int i = 0; i < 2 * typed.length(); ++i) {
			if (i < typed.length()) {
				connection().commitText(typed.substring(i, i + 1), 1);
			} else {
				connection().deleteSurroundingText(1, 0);
			}
			settle();
			assertTrue("" + i, shows(R.id.tool_picture));
			assertEquals("" + i, picture[0], place(R.id.tool_picture)[0]);
			assertFalse("" + i, shows(R.id.name_action));
			if (!words()) {
				assertEquals("" + i, sign, signWidth());
			}
		}
	}

	// What belongs behind a word is there at once; a quick second tap was
	// for the word, a slow one is for what stands there.
	@Test
	public void aWordTappedTwiceTypesNoOther() throws Exception {
		start();
		for (String[] typed : new String[][]{{"s", "smoothstep("},
				{"s", "sin("}, {"t", "time"}, {"ve", "vec2"}}) {
			type(typed[0]);
			until(() -> inRow(typed[1]) != null);
			int[] at = middle(inRow(typed[1]));
			tapAt(at);
			until(() -> !words() && inRow("(") != null);
			String done = now();
			assertTrue(done, done.contains("\t" + typed[1]));
			assertEquals(typed[1].endsWith("("), shows(R.id.signature));
			tapQuick(at);
			assertEquals(done, now());
			if (!shows(R.id.signature)) {
				tapAt(at);
				assertNotEquals(done, now());
			}
		}
	}

	@Test
	public void quickTapsOnSignsAreAllTaken() throws Exception {
		start();
		type("");
		until(() -> !words() && inRow("(") != null);
		String[] signs = {"(", ")", ";"};
		int[][] at = new int[signs.length][];
		StringBuilder typed = new StringBuilder("\t");
		for (int i = 0; i < signs.length; ++i) {
			at[i] = middle(inRow(signs[i]));
		}
		tapAt(at[0]);
		typed.append(signs[0]);
		for (int i = 1; i < 9; ++i) {
			tapQuick(at[i % 3]);
			typed.append(signs[i % 3]);
		}
		assertTrue(now(), now().contains(typed + "\n"));
		// Also where the user scrolled them to.
		type("");
		items().scrollBy(3 * signWidth(), 0);
		until(() -> inRow("}") != null);
		int[] scrolled = middle(inRow("}"));
		tapAt(scrolled);
		tapQuick(scrolled);
		assertTrue(now(), now().contains("}}\n"));
	}

	// The row takes in what was typed a moment later than the code: its lists
	// are compared on a thread. So it is clicked here before it does.
	@Test
	public void aWordChosenBeforeTheRowTookTheLetterIsWhole()
			throws Exception {
		start();
		type("s");
		until(() -> inRow("smoothstep(") != null);
		View word = inRow("smoothstep(");
		connection().commitText("m", 1);
		word.performClick();
		assertTrue(now(), now().contains("\tsmoothstep(\n"));
	}

	@Test
	public void aWordTheLetterRuledOutIsNotPutIn() throws Exception {
		start();
		type("s");
		until(() -> inRow("sin(") != null);
		View word = inRow("sin(");
		connection().commitText("m", 1);
		word.performClick();
		assertTrue(now(), now().contains("\tsm\n"));
	}

	@Test
	public void aWordClickedTwiceAtOnceIsPutInOnce() throws Exception {
		start();
		for (String[] typed : new String[][]{{"ve", "vec3", "vec3"},
				{"s", "sin(", "sin("}, {"#inc", "include", "#include"},
				{"#include \"ot", "other.frag", "#include \"other.frag\""}}) {
			type(typed[0]);
			until(() -> inRow(typed[1]) != null);
			frame();
			View word = inRow(typed[1]);
			word.performClick();
			String once = now();
			assertTrue(once, once.contains("\t" + typed[2]));
			word.performClick();
			assertEquals(once, now());
		}
	}

	// What a letter of the keyboard changed takes no tap away, however soon
	// it comes.
	@Test
	public void aSignRightAfterALetterIsTaken() throws Exception {
		start();
		for (String[] typed : new String[][]{{"si", "n", "("},
				{"ab", "s", "("}, {"tim", "e", ";"}, {"s", "m", "("},
				{"smoothste", "x", ")"}}) {
			type(typed[0]);
			until(this::words);
			List<?> before = offered();
			connection().commitText(typed[1], 1);
			long letter = SystemClock.uptimeMillis();
			until(() -> !offered().equals(before) &&
					inRow(typed[2]) != null);
			frame();
			tap(letter + 50, middle(inRow(typed[2])));
			assertTrue(now(), now().contains("\t" + String.join("", typed) +
					"\n"));
		}
	}

	// Two swipes in turn: the second is no tap meant for another key.
	@Test
	public void aTouchAfterAScrolledRowIsTaken() throws Exception {
		start();
		type("");
		until(() -> !words() && inRow("(") != null);
		int[] at = middle(inRow("("));
		tapAt(at);
		items().scrollBy(3 * signWidth(), 0);
		String before = now();
		tapQuick(at);
		assertNotEquals(before, now());
	}

	// Find's way back lies where Undo comes back to.
	@Test
	public void findClosedTwiceUndoesNothing() throws Exception {
		start();
		type("abc;");
		view(R.id.tool_more).performClick();
		settle();
		act(list(), R.string.find).performClick();
		settle();
		assertFalse(shows(R.id.extra_keys));
		String before = now();
		int[] at = middle(R.id.find_close);
		tapped = SystemClock.uptimeMillis();
		touch(tapped, MotionEvent.ACTION_DOWN, at);
		touch(tapped + 20, MotionEvent.ACTION_UP, at);
		frame();
		assertTrue(shows(R.id.extra_keys));
		tapQuick(at);
		assertEquals(before, now());
		tapAt(middle(R.id.tool_undo));
		assertNotEquals(before, now());
	}

	// Its place goes to the switch and to signs, wherever one taps.
	@Test
	public void runTappedTwiceRunsOnceAndLeavesTheCode() throws Exception {
		start();
		PreferenceManager.getDefaultSharedPreferences(screen.get()).edit()
				.putString(Preferences.RUN, Preferences.ONLY_WITH_RUN)
				.commit();
		ShaderEditorApp.preferences.update(screen.get());
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		BarFrame.Actions actions = ReflectionHelpers.getField(frame,
				"actions");
		int[] runs = new int[1];
		ReflectionHelpers.setField(frame, "actions", Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{BarFrame.Actions.class},
				(proxy, method, args) -> {
					runs[0] += method.getName().equals("run") ? 1 : 0;
					return method.invoke(actions, args);
				}));
		for (int part = 1; part < 8; ++part) {
			type(";");
			until(() -> shows(R.id.tool_state));
			int[] at = place(R.id.tool_state);
			at[0] += view(R.id.tool_state).getWidth() * part / 8;
			at[1] += view(R.id.tool_state).getHeight() / 2;
			String before = now();
			runs[0] = 0;
			tapAt(at);
			assertTrue(shows(R.id.tool_code) && !shows(R.id.tool_state));
			tapQuick(at);
			assertEquals(1, runs[0]);
			assertEquals(before, now());
			assertTrue(shows(R.id.main_layout) && shows(R.id.extra_keys));
		}
	}

	@Test
	public void afterAWordTheNextFileHasItsOwnRow() throws Exception {
		start();
		type("t");
		until(() -> inRow("time") != null);
		tapAt(middle(inRow("time")));
		tapped("other.frag");
		until(() -> !words() && inRow("(") != null);
		assertEquals(0, items().computeHorizontalScrollOffset());
	}

	// Dictation and a word of the keyboard's own strip come as these.
	@Test
	public void whatAKeyboardPutsInAfterAWordLeavesTheRowAtItsStart()
			throws Exception {
		start();
		for (int way = 0; way < 3; ++way) {
			type("s");
			until(() -> inRow("smoothstep(") != null);
			tapAt(middle(inRow("smoothstep(")));
			InputConnection keyboard = connection();
			if (way == 0) {
				keyboard.setComposingText("1", 1);
				keyboard.setComposingText("1.0 ", 1);
				keyboard.finishComposingText();
			} else if (way == 1) {
				keyboard.commitText("1.0 ", 1);
			} else {
				keyboard.setSelection(EMPTY - 2, EMPTY - 2);
			}
			until(() -> inRow("(") != null);
			assertEquals(0, items().computeHorizontalScrollOffset());
		}
	}

	// Each sign is where it always is as the words go, whatever was tapped.
	@Test
	public void theSignsStandAtTheirStartOnceWordsGo() throws Exception {
		start();
		type("");
		until(() -> !words() && inRow("(") != null);
		int[] sign = middle(inRow("("));
		for (String[] typed : new String[][]{{"s", "smoothstep("},
				{"s", "sin("}, {"smoothst", "smoothstep("},
				{"smoothst", "("}}) {
			type(typed[0]);
			until(() -> words() && inRow(typed[1]) != null);
			tapAt(middle(inRow(typed[1])));
			connection().commitText(" ", 1);
			until(() -> !words() && inRow("(") != null);
			assertArrayEquals(typed[1], sign, middle(inRow("(")));
		}
		// Scrolled by the user it stays so, until words come.
		items().scrollBy(2 * signWidth(), 0);
		frame();
		int scrolled = items().computeHorizontalScrollOffset();
		assertTrue(scrolled > 0);
		connection().commitText(" ", 1);
		settle();
		assertEquals(scrolled, items().computeHorizontalScrollOffset());
		connection().commitText("s", 1);
		until(this::words);
		assertEquals(0, items().computeHorizontalScrollOffset());
		connection().commitText(" ", 1);
		until(() -> !words() && inRow("(") != null);
		assertArrayEquals(sign, middle(inRow("(")));
	}

	@Test
	public void whatIsInATappedFolderIsInSight() throws Exception {
		start();
		files("aa.glsl", "bb.glsl", "lib2/deep.glsl");
		type("#include \"");
		until(() -> offers("lib2/"));
		items().scrollToPosition(((CompletionsAdapter) items().getAdapter())
				.getCurrentList().indexOf("lib2/"));
		until(() -> inRow("lib2/") != null);
		tapAt(middle(inRow("lib2/")));
		until(() -> inRow("deep.glsl") != null);
		assertEquals("deep.glsl", said(0));
	}

	@Test
	public void upTwoFoldersIsTwoTaps() throws Exception {
		start();
		files("a/b/inner.frag");
		tapped("a/b/inner.frag");
		code().requestFocus();
		type("#include \"");
		until(() -> inRow("../") != null && inRow("../").isEnabled());
		tapAt(middle(inRow("../")));
		// The row of the folder above, which "b/" is in: the one before
		// shows "../" further right until it is replaced.
		until(() -> inRow("b/") != null && inRow("../") != null &&
				inRow("../").isEnabled());
		tapAt(middle(inRow("../")));
		assertTrue(now(), now().contains("#include \"../../"));
	}

	// What a tap brings about is told at once.
	@Test
	public void theErrorAfterRedoIsTold() throws Exception {
		start();
		type("x");
		view(R.id.tool_undo).performClick();
		until(() -> shows(R.id.tool_redo));
		tapAt(middle(R.id.tool_redo));
		fails();
		assertTrue(shows(R.id.tool_state));
	}

	// The build that follows takes the error away, and the wider switch comes
	// in the place of its button.
	@Test
	public void theMissingSemicolonTypesNothingMoreAsTheErrorGoes()
			throws Exception {
		RuntimeEnvironment.setFontScale(2);
		start();
		State.MISSES.go(this);
		int[] at = middle(R.id.insert_semicolon);
		tapAt(at);
		listener().onNothingReported();
		settle();
		String done = now();
		assertTrue(shows(R.id.tool_code));
		tapQuick(at);
		assertEquals(done, now());
		connection().commitText("x", 1);
		until(() -> !shows(R.id.insert_semicolon));
	}

	// The caret goes where the name is declared, by the tap itself.
	@Test
	public void definitionTappedTwiceTypesNothing() throws Exception {
		start();
		State.DEFINITION.go(this);
		int[] at = middle(R.id.name_action);
		String done = now();
		tapAt(at);
		// Looked for on a thread.
		until(() -> TEXT.indexOf("glow(") ==
				code().getDocument().selection().start());
		// The picture's key stands there again, and was not meant.
		View key = view(R.id.tool_picture);
		until(() -> shows(R.id.tool_picture));
		assertTrue(at[0] > middle(key)[0] - key.getWidth());
		boolean[] opened = new boolean[1];
		key.setOnClickListener(v -> opened[0] = true);
		tapQuick(at);
		assertEquals(done, now());
		assertFalse(opened[0]);
	}

	// The keyboard takes nothing of the window: floating, or the other half
	// of a split screen has it.
	@Test
	public void theListHasRoomOverAFloatingKeyboard() throws Exception {
		start();
		type("s");
		view(R.id.tool_more).performClick();
		settle();
		float dp = screen.get().getResources().getDisplayMetrics().density;
		assertTrue(list().getHeight() / dp >= 96);
		View window = screen.get().getWindow().getDecorView();
		var at = (android.view.WindowManager.LayoutParams) list()
				.getContentView().getRootView().getLayoutParams();
		assertTrue(at.y >= 0 && at.y + at.height <= window.getHeight());
	}

	@Test
	public void theListLeadsBackToAProjectOfTheSameFileName() throws Exception {
		assertEquals("Back to Halo", backAfter("Halo/main.frag",
				"Rain/main.frag"));
	}

	@Test
	public void theListLeadsBackToAProjectOfAnotherFileName() throws Exception {
		assertEquals("Back to halo.frag", backAfter("Halo/halo.frag",
				"Rain/rain.frag"));
	}

	@Test
	public void theListGoesWithTheScreen() throws Exception {
		start();
		type("s");
		view(R.id.tool_more).performClick();
		settle();
		PopupWindow list = list();
		turn();
		assertFalse(list.isShowing());
	}

	// The clock went on by more than a double tap takes since the last.
	private void tapAt(int[] at) {
		frame();
		tap(SystemClock.uptimeMillis(), at);
	}

	// One 100 ms after the last, however far the clock went since.
	private void tapQuick(int[] at) {
		tap(tapped + 100, at);
	}

	// No clock runs between down and up: an animation would run to its end
	// there and make the tap a long press.
	private void tap(long time, int[] at) {
		tapped = time;
		touch(time, MotionEvent.ACTION_DOWN, at);
		touch(time + 20, MotionEvent.ACTION_UP, at);
		settle();
	}

	private void touch(long time, int action, int[] at) {
		MotionEvent event = MotionEvent.obtain(time, time, action, at[0],
				at[1], 0);
		event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
		screen.get().getWindow().getDecorView().dispatchTouchEvent(event);
		event.recycle();
	}

	private int[] middle(int id) {
		return middle(view(id));
	}

	private static int[] middle(View view) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		at[0] += view.getWidth() / 2;
		at[1] += view.getHeight() / 2;
		return at;
	}

	private String now() {
		return code().getDocument().text().toString();
	}

	private boolean offers(String item) {
		return ((CompletionsAdapter) items().getAdapter()).getCurrentList()
				.contains(item);
	}

	private void files(String... names) throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		for (String name : names) {
			File file = new File(folder, name);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(), TEXT.getBytes(StandardCharsets.UTF_8));
		}
	}

	private String backAfter(String first, String second) throws Exception {
		start();
		files(first, second);
		for (String name : new String[]{first, second}) {
			tapped(name);
			// What was opened is written first and read behind it.
			boolean[] read = new boolean[1];
			new Projects(screen.get()).lastOpened(all -> read[0] = true);
			Screens.until("what was opened is read", () -> read[0]);
			settle();
		}
		Act back = ReflectionHelpers.getField(keys().tools(), "back");
		return back == null ? null : String.valueOf(back.title());
	}

	private void assertFits(String at) {
		ViewGroup row = (ViewGroup) view(R.id.extra_keys);
		float density = row.getResources().getDisplayMetrics().density;
		assertTrue(at, row.isShown());
		assertEquals(at, Math.round(48 * density), row.getHeight());
		int end = row.getPaddingLeft();
		for (int i = 0; i < row.getChildCount(); ++i) {
			View child = row.getChildAt(i);
			if (child.getVisibility() != View.VISIBLE) {
				continue;
			}
			String what = at + " " + row.getResources().getResourceEntryName(
					child.getId());
			assertTrue(what + " at " + child.getLeft() + " after " + end,
					child.getLeft() >= end);
			assertTrue(what + " is " + child.getWidth(),
					child.getWidth() > 0);
			end = child.getRight();
			assertTrue(what + " to " + end + " of " + row.getWidth(),
					end <= row.getWidth());
			if (child instanceof TextView text && child.isClickable() &&
					child.getId() != R.id.signature) {
				assertTrue(what, text.getText().length() == 0 ||
						text.getLayout().getEllipsisCount(0) == 0);
			}
		}
		// What is offered can be read: the first of it is whole.
		if (shows(R.id.completions) &&
				items().getAdapter().getItemCount() > 0) {
			View first = items().getChildAt(0);
			assertNotNull(at, first);
			assertTrue(at + " first " + first.getRight() + " of " +
					items().getWidth(), first.getLeft() >= 0 &&
					first.getRight() <= items().getWidth());
		}
	}

	private void start() throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		for (String name : new String[]{"glow.frag", "other.frag"}) {
			Files.write(new File(folder, name).toPath(),
					TEXT.getBytes(StandardCharsets.UTF_8));
		}
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		files().open(files().key(), ProjectPath.of("glow.frag"), false);
		awaitText();
		// Until it is what runs, the one the start opened still does, and
		// the row offers the way back to that.
		Screens.until("glow.frag runs", () -> ProjectPath.of("glow.frag")
				.equals(files().file().getProject().running()));
		listener().onNothingReported();
		code().requestFocus();
		keyboard(true);
	}

	private void turn() {
		screen.recreate();
		awaitText();
		code().requestFocus();
		settle();
	}

	// Its path is known before its text is shown, and it may be the file the
	// screen started with, which is then shown once more. It runs only once
	// its text is known to: until then the picture is of the shader before,
	// and the change to its own clears what is told of errors.
	private void awaitText() {
		Screens.until("the file is shown", () -> code() != null &&
				ReflectionHelpers.getField(files(), "coming") == null &&
				code().getDocument().text().toString().startsWith("precision") &&
				"glow.frag".equals(files().file().getPath().toString()));
		Screens.until("the file runs", () -> {
			Object picture = files().picture();
			return picture != null && ProjectPath.of("glow.frag").equals(
					ReflectionHelpers.getField(picture, "path")) &&
					ReflectionHelpers.getField(library(), "warned") == picture;
		});
	}

	// The text as it was, with typed in its empty line.
	private void type(String typed) {
		InputConnection keyboard = connection();
		keyboard.setSelection(0, code().getDocument().text().length());
		keyboard.commitText(TEXT, 1);
		keyboard.setSelection(EMPTY, EMPTY);
		if (!typed.isEmpty()) {
			keyboard.commitText(typed, 1);
		}
		settle();
	}

	private void caret(int at) {
		connection().setSelection(at, at);
	}

	private InputConnection connection() {
		return code().onCreateInputConnection(new EditorInfo());
	}

	// One whose middle is in sight, null for none.
	private View inRow(String sign) {
		for (int i = 0; i < items().getChildCount(); ++i) {
			TextView item = items().getChildAt(i).findViewById(R.id.btn);
			View cell = items().getChildAt(i);
			if (String.valueOf(item.getText()).equals(sign) &&
					cell.getLeft() + cell.getWidth() / 2 <
							items().getWidth()) {
				return item;
			}
		}
		return null;
	}

	private List<?> offered() {
		return ((CompletionsAdapter) items().getAdapter()).getCurrentList();
	}

	private boolean words() {
		CompletionsAdapter adapter = (CompletionsAdapter)
				items().getAdapter();
		return adapter.getItemCount() > 0 && !CompletionsAdapter.isKey(
				adapter.getCurrentList().get(0));
	}

	private String said(int at) {
		List<String> offered = ((CompletionsAdapter) items().getAdapter())
				.getCurrentList();
		return at < offered.size() ? offered.get(at) : "";
	}

	private int signWidth() {
		return items().getChildAt(0).getWidth();
	}

	private RecyclerView items() {
		return (RecyclerView) view(R.id.completions);
	}

	private PopupWindow list() {
		return ReflectionHelpers.getField(keys().tools(), "list");
	}

	private static List<String> acts(PopupWindow list) {
		List<String> names = new ArrayList<>();
		ViewGroup acts = (ViewGroup) ((ViewGroup) list.getContentView())
				.getChildAt(0);
		for (int i = 0; i < acts.getChildCount(); ++i) {
			names.add(String.valueOf(((TextView) acts.getChildAt(i))
					.getText()));
		}
		return names;
	}

	private View act(PopupWindow list, int title) {
		return ((ViewGroup) ((ViewGroup) list.getContentView())
				.getChildAt(0)).getChildAt(acts(list).indexOf(text(title)));
	}

	// The engine reports a picture only once it has it. Until then a run,
	// as typing asks for, clears what the bar says of errors.
	private void fails() {
		Screens.until("what was asked to be built is", () -> ReflectionHelpers
				.getField(library(), "warned") == files().picture());
		listener().onInfoLog(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 3)));
		frame();
	}

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(library(), "drawer");
	}

	private void tapped(String name) {
		ProjectPath path = ProjectPath.of(name);
		drawer().openFile(files().key(), path, null);
		Screens.until(name + " is open", () -> path.equals(
				files().file().getPath()));
		settle();
	}

	// The words are compared with those before on a thread. What comes later
	// comes too, as the next analysis: after a slow one it waits, on a clock
	// that nothing else moves here.
	private void until(java.util.function.BooleanSupplier shown) {
		Screens.untilOnClock("the row shows it", () -> {
			frame();
			return shown.getAsBoolean();
		});
	}

	private void signsOff() {
		PreferenceManager.getDefaultSharedPreferences(screen.get()).edit()
				.putBoolean(Preferences.SHOW_EXTRA_KEYS, false).commit();
		ShaderEditorApp.preferences.update(screen.get());
		keys().updateVisibility();
	}

	private void keyboard(boolean open) {
		Keyboard.open = open;
		view(R.id.main_layout).requestLayout();
		settle();
	}

	private void settle() {
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(java.time.Duration.ofMillis(500));
		frame();
	}

	private void frame() {
		View root = screen.get().getWindow().getDecorView();
		var metrics = root.getResources().getDisplayMetrics();
		for (int i = 0; i < 2; ++i) {
			root.measure(View.MeasureSpec.makeMeasureSpec(
							metrics.widthPixels, View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
							View.MeasureSpec.EXACTLY));
			root.layout(0, 0, root.getMeasuredWidth(),
					root.getMeasuredHeight());
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private int[] place(int id) {
		int[] at = new int[2];
		view(id).getLocationInWindow(at);
		return at;
	}

	private boolean shows(int id) {
		View view = view(id);
		return view != null && view.isShown() &&
				view.getGlobalVisibleRect(new Rect());
	}

	protected View view(int id) {
		return screen.get().findViewById(id);
	}

	private String text(int id) {
		return screen.get().getString(id);
	}

	private CodeView code() {
		EditorFragment editor = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		return editor.findableCode();
	}

	// Whether a comment stands there without its lines.
	private boolean isSet(int line) {
		return ReflectionHelpers.callInstanceMethod(CodeView.class, code(),
				"hides", ReflectionHelpers.ClassParameter.from(int.class,
						line));
	}

	private Object editor() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "editorFragment"), "editor");
	}

	private ExtraKeysManager keys() {
		return ReflectionHelpers.getField(screen.get(), "extraKeysManager");
	}

	private LibraryScreen library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(library(), "files");
	}

	private ShaderViewManager.Listener listener() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "shaderViewManager"), "listener");
	}
}
