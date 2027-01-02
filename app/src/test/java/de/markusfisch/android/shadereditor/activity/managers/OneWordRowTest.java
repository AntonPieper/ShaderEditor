package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager.Reference;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.NameView;

// The row by itself, told what the caret is on: one word at most, whole or
// as its sign, in every language, width and text size.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		qualifiers = "w411dp-h640dp-xhdpi",
		shadows = OneWordRowTest.Keyboard.class)
public class OneWordRowTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	private static final Runnable NOTHING = () -> {
	};

	@Rule
	public final Screens screens = new Screens();

	private FrameLayout root;
	private ExtraKeysManager keys;
	private StateButtons states;

	@After
	public void end() {
		Keyboard.open = false;
	}

	@SuppressWarnings("unchecked")
	private static <T> T idle(Class<T> type) {
		return (T) Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) ->
						method.getReturnType() == boolean.class
								? (Object) !method.getName().equals("canRedo")
								: method.getReturnType() == int.class
								? 0 : null);
	}

	private void lay(float font, boolean onScreen) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		PreferenceManager.getDefaultSharedPreferences(activity).edit()
				.putBoolean(Preferences.SHOW_EXTRA_KEYS, true)
				.putBoolean(Preferences.SHOW_INSERT_TAB, true).commit();
		ShaderEditorApp.preferences.init(activity);
		root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.file_row, root);
		activity.getLayoutInflater().inflate(R.layout.extra_keys, root);
		View bar = activity.getLayoutInflater().inflate(R.layout.shader_bar, root,
				false);
		activity.setContentView(root);
		keys = new ExtraKeysManager(activity, root,
				idle(ExtraKeysManager.Editor.class));
		states = new StateButtons((FittingLinearLayout) bar, root,
				NOTHING);
		keys.setHost(idle(MainMenuManager.EditorActions.class), NOTHING,
				() -> true);
		keys.setHasText(true);
		root.getResources().getConfiguration().keyboard =
				Configuration.KEYBOARD_QWERTY;
		root.getResources().getConfiguration().hardKeyboardHidden = onScreen
				? Configuration.HARDKEYBOARDHIDDEN_YES
				: Configuration.HARDKEYBOARDHIDDEN_NO;
		Keyboard.open = onScreen;
		keys.setCodeShown(() -> true);
		keys.picture().keepPlace();
		keys.picture().setWanted(true);
		keys.picture().setRate("58 fps");
		keys.picture().setResolution("1/1");
		keys.setCompletions(GlslCompletion.KEYS, 0, true);
	}

	private void state(BarState state) {
		states.show(state);
		keys.tools().setHasState(state.kind() != BarState.Kind.NONE);
	}

	private static final BarState FAILS = BarState.of(null, false,
			false, List.of(new ProjectDiagnostic(ProjectDiagnostic.Severity
					.ERROR, "Wrong", null, 31)));

	private NameView.Name name(int word, int icon) {
		return new NameView.Name("stroke", "stroke(p, a, b)", "stroke",
				NOTHING, root.getContext().getString(word), icon, "spoken",
				NOTHING, word == R.string.uses);
	}

	private static Reference pass() {
		Bitmap green = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
		green.eraseColor(0xff0a5020);
		return new Reference("columns.frag", green, Reference.Kind.PASS, null,
				NOTHING, null, NOTHING, NOTHING);
	}

	private static Reference code() {
		return new Reference("noise.glsl", null, Reference.Kind.CODE,
				"hash21, noise, fbm, ridge", null, NOTHING, NOTHING, null);
	}

	private void settle() {
		Screens.settle((AppCompatActivity) root.getContext());
	}

	private void width(int dp) {
		root.getLayoutParams().width = px(dp);
		root.requestLayout();
	}

	private int px(int dp) {
		return Math.round(dp * root.getResources().getDisplayMetrics()
				.density);
	}

	private <T extends View> T find(int id) {
		return root.findViewById(id);
	}

	private boolean shows(int id) {
		return find(id).isShown();
	}

	private List<String> listed() {
		find(R.id.tool_more).performClick();
		PopupWindow list = ReflectionHelpers.getField(keys.tools(), "list");
		ViewGroup acts = (ViewGroup) ((ViewGroup) list.getContentView())
				.getChildAt(0);
		List<String> names = new ArrayList<>();
		for (int i = 0; i < acts.getChildCount(); ++i) {
			names.add(((TextView) acts.getChildAt(i)).getText().toString());
		}
		list.dismiss();
		return names;
	}

	/** What the caret can be on, and the one thing the row offers there. */
	private enum Place {
		NOTHING_THERE(0),
		NAME(R.id.name_action),
		DECLARATION(0),
		UNUSED(R.id.name_action),
		NUMBER(R.id.tune),
		MISSING(R.id.insert_semicolon),
		PASS(R.id.reference_open),
		IMAGE(R.id.reference_replace),
		INCLUDE(R.id.reference_open),
		LIBRARY(R.id.add_library);

		private final int offer;

		Place(int offer) {
			this.offer = offer;
		}
	}

	private void go(Place place) {
		keys.showName(switch (place) {
			case NAME -> name(R.string.definition,
					R.drawable.ic_arrow_forward);
			case DECLARATION -> name(R.string.uses,
					R.drawable.ic_arrow_forward);
			case UNUSED -> name(R.string.nav_remove, R.drawable.ic_delete);
			default -> null;
		});
		keys.setTunable("0.5", place == Place.NUMBER ? NOTHING : null);
		keys.setMissing(place == Place.MISSING ? NOTHING : null);
		keys.showReference(switch (place) {
			case PASS -> pass();
			case IMAGE -> new Reference("noise.png", null,
					Reference.Kind.IMAGE, null, null, null, null, NOTHING);
			case INCLUDE -> code();
			default -> null;
		});
		// Typed in the path of a file that is there, too.
		keys.showAddLibrary(place == Place.LIBRARY || place == Place.INCLUDE
				? NOTHING : null);
	}

	@Test
	@Config(sdk = {23, 35})
	public void oneWordAtMostAndNoneIsCut() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			for (float font : new float[]{1, 1.3f, 2}) {
				// One screen for all widths: a screen stays in memory until
				// its test ends.
				lay(font, true);
				for (int dp : new int[]{320, 360, 411, 823}) {
					width(dp);
					for (BarState state : new BarState[]{BarState.NONE,
							FAILS}) {
						state(state);
						for (Place place : Place.values()) {
							go(place);
							settle();
							assertOneWord(language + " " + font + " " + dp +
									" " + state.kind() + " " + place, place,
									state);
						}
					}
				}
			}
		}
	}

	private void assertOneWord(String at, Place place, BarState state) {
		ViewGroup row = find(R.id.extra_keys);
		assertEquals(at, px(48), row.getHeight());
		for (int id : new int[]{R.id.name_action, R.id.tune,
				R.id.insert_semicolon, R.id.reference_open,
				R.id.reference_replace, R.id.add_library}) {
			assertEquals(at, id == place.offer, shows(id));
		}
		boolean fails = state != BarState.NONE;
		assertEquals(at, fails, shows(R.id.tool_state));
		assertEquals(at, place.offer == 0 && !fails,
				shows(R.id.tool_picture));
		int end = 0;
		for (int i = 0; i < row.getChildCount(); ++i) {
			View child = row.getChildAt(i);
			if (child.getVisibility() == View.VISIBLE) {
				assertTrue(at, child.getLeft() >= end);
				end = child.getRight();
			}
		}
		assertTrue(at + " to " + end, end <= row.getWidth());
		if (place.offer != 0) {
			MaterialButton offer = find(place.offer);
			assertTrue(at, offer.getWidth() >= px(44) &&
					offer.getHeight() == px(48));
			assertTrue(at, ((View) offer.getParent()).getWidth() >=
					offer.getRight());
			assertTrue(at, String.valueOf(offer.getContentDescription())
					.length() > 0);
			if (offer.getText().length() == 0) {
				assertNotNull(at, offer.getIcon());
			} else {
				assertEquals(at, 1, offer.getLineCount());
				assertEquals(at, 0, offer.getLayout().getEllipsisCount(0));
				assertTrue(at, offer.getLayout().getLineWidth(0) <=
						offer.getWidth() - offer.getTotalPaddingLeft() -
								offer.getTotalPaddingRight());
			}
		}
		// Beside a state in the narrowest row what acts comes first: the
		// picture goes before Open, and of the signs as much as it takes.
		boolean gives = fails && row.getWidth() == px(320);
		if (place == Place.PASS || place == Place.INCLUDE) {
			View thing = find(place == Place.PASS ? R.id.reference_picture
					: R.id.reference_names);
			assertTrue(at + " " + thing.getWidth(), gives ||
					thing.getWidth() >= px(44) &&
							thing.getHeight() == px(48));
		} else if (place != Place.IMAGE) {
			RecyclerView signs = find(R.id.completions);
			assertTrue(at + " " + signs.getWidth(), gives ||
					signs.getWidth() >= signs.getChildAt(0).getWidth());
		}
	}

	@Test
	public void whatAPathNamesIsAButton() {
		lay(1, true);
		List<String> done = new ArrayList<>();
		keys.showReference(new Reference("columns.frag", null,
				Reference.Kind.PASS, null, () -> done.add("show"), null,
				() -> done.add("open"), null));
		assertButton(R.id.reference_picture, "Show columns.frag");
		keys.showReference(new Reference("noise.glsl", null,
				Reference.Kind.CODE, "hash21", null, () -> done.add("docs"),
				() -> done.add("open"), null));
		assertButton(R.id.reference_names, "Look up noise.glsl");
		assertEquals(List.of("show", "docs"), done);
		go(Place.IMAGE);
		View image = find(R.id.reference_picture);
		assertFalse(image.isClickable());
		assertNull(image.getForeground());
		assertEquals("Picture noise.png", image.getContentDescription());
	}

	private void assertButton(int id, String says) {
		View view = find(id);
		assertEquals(says, view.getContentDescription());
		assertEquals("android.widget.Button",
				view.createAccessibilityNodeInfo().getClassName());
		view.performClick();
	}

	@Test
	public void theListHasWhatTheRowHasNot() {
		lay(1, true);
		settle();
		String picture = "Picture: 58 fps, 1/1";
		assertFalse(listed().contains(picture));
		go(Place.DECLARATION);
		settle();
		assertEquals("spoken", listed().get(0));
		assertFalse(listed().contains(picture));
		go(Place.NAME);
		settle();
		assertFalse(listed().contains("spoken"));
		assertEquals(picture, listed().get(listed().size() - 1));
		go(Place.PASS);
		settle();
		assertEquals("Replace input…", listed().get(0));
		go(Place.IMAGE);
		settle();
		assertFalse(listed().contains("Replace input…"));
		go(Place.NOTHING_THERE);
		state(FAILS);
		settle();
		assertTrue(listed().contains(picture));
	}

	@Test
	public void aHardwareKeyboardHasTheSameRowWithoutSigns() {
		lay(1, false);
		settle();
		assertTrue(shows(R.id.tool_undo) && shows(R.id.tool_more));
		assertFalse(shows(R.id.tool_end));
		assertEquals(0, this.<RecyclerView>find(R.id.completions)
				.getChildCount());
		ViewGroup row = find(R.id.extra_keys);
		int end = row.getWidth() - row.getPaddingRight();
		assertEquals(end, find(R.id.tool_picture).getRight());
		go(Place.NAME);
		settle();
		assertFalse(shows(R.id.tool_picture));
		assertEquals(end, find(R.id.name_action).getRight());
	}
}
