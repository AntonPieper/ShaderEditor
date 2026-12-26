package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import de.markusfisch.android.shadereditor.editor.Document;
import java.util.concurrent.TimeUnit;
import com.google.android.material.button.MaterialButton;
import android.view.ViewConfiguration;
import android.view.MotionEvent;
import android.text.Layout;
import android.os.SystemClock;
import android.graphics.Rect;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// The head and the strip of the sheet, whole at every size and language.
// Widths at SDK 35 alone: before 26 Robolectric measures a letter as 1 px.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class LookSheetSizesTest {
	private static LookSheet.Page page(String name, LookSheet.Page before) {
		return new LookSheet.Page(new LookSheet.Place(ProjectPath.of("lib/noise/" + name),
				-1, 0, 0, null, false, before), Text.of("float a;\n".repeat(99)),
				GlslSyntax.INSTANCE, "lib/noise", false);
	}

	@Test
	@Config(sdk = 35)
	public void allFits() {
		StringBuilder cut = new StringBuilder();
		for (String lang : new String[]{"en-rUS", "de", "ru", "uk", "zh-rCN", "zh-rTW"}) {
			for (String size : new String[]{"w320dp-h569dp-port", "w360dp-h640dp-port", "w411dp-h923dp-port", "w569dp-h320dp-land"}) {
				for (float scale : new float[]{1f, 1.3f, 2f}) {
					RuntimeEnvironment.setQualifiers(lang + "-" + size + "-xhdpi");
					RuntimeEnvironment.setFontScale(scale);
					var screen = Robolectric.buildActivity(Activity.class);
					Activity activity = screen.get();
					activity.setTheme(R.style.Theme_ShaderEditor);
					screen.setup();
					LookSheet.Page first = page("noise.glsl", null);
					LookSheet sheet = new LookSheet(activity, first, new LookSheet.Host() {
						@Override
						public void edit(LookSheet.Place at,
								LookSheet.Origin from) {
						}

						@Override
						public void back(LookSheet.Origin from) {
						}

						@Override
						public void tapped(LookSheet s, int offset) {
						}
					});
					sheet.show(null);
					sheet.go(page("shapes.glsl", first));
					String at = lang + " " + size + " " + scale;
					sheet.offer("hash", null, () -> { }, null, () -> { });
					cut.append(lay(sheet, at + " include"));
					sheet.offer("hash", null, null, () -> { }, null);
					cut.append(lay(sheet, at + " name"));
					sheet.close();
					screen.pause().stop().destroy();
					// Else every screen stays to the end of the test, 5 MB
					// each: in the looper's queue, which waits to fade its
					// scrollbar, and in the list of dialogs shown.
					ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
					ShadowDialog.reset();
				}
			}
		}
		assertEquals("", cut.toString());
	}

	@Test
	@Config(sdk = 35)
	public void theNameIsWholeBeforeEditsWord() {
		StringBuilder wrong = new StringBuilder();
		for (String lang : new String[]{"de", "ru"}) {
			for (String size : new String[]{"w360dp-h780dp-port", "w320dp-h568dp-port"}) {
				for (float scale : new float[]{1f, 1.3f, 2f}) {
					for (String name : new String[]{"colours.glsl", "lighting-helpers.glsl"}) {
						looked(lang + "-" + size, scale, name, (sheet, edit, title) -> {
							String at = lang + " " + size + " " + scale + " " + name;
							Layout shown = title.getLayout();
							int lines = shown.getLineCount();
							String text = shown.getText().toString();
							if (!text.equals(name) || lines > 2 || shown.getEllipsisCount(lines - 1) > 0 ||
									shown.getLineEnd(lines - 1) < name.length()) {
								wrong.append(at).append(" shows ").append(text).append(" in ")
										.append(lines).append('\n');
							}
							boolean worded = edit.getText().length() > 0;
							if (worded && lines > 1) {
								wrong.append(at).append(" wraps beside the word\n");
							}
							if (!worded && (edit.getWidth() < 48 * density(edit) ||
									!edit.getContentDescription().toString()
											.equals(edit.getContext().getString(R.string.look_edit)))) {
								wrong.append(at).append(" pencil ").append(edit.getWidth()).append('\n');
							}
						});
					}
				}
			}
		}
		assertEquals("", wrong.toString());
	}

	@Test
	public void inEnglishEditKeepsItsWord() {
		looked("en-rUS-w360dp-h780dp-port", 1f, "colours.glsl", (sheet, edit, title) -> {
			assertEquals("Edit", edit.getText().toString());
			assertEquals(1, title.getLineCount());
		});
	}

	@Test
	@Config(sdk = 35)
	public void aNameTooLongForTwoLinesIsCutInItsMiddle() {
		String name = "a-very-long-name-of-a-file-that-no-two-lines-will-ever-hold-at-all.glsl";
		looked("de-w320dp-h568dp-port", 2f, name, (sheet, edit, title) -> {
			String text = title.getText().toString();
			assertTrue(text, text.contains("\u2026") && text.endsWith(".glsl"));
			assertEquals(2, title.getLineCount());
		});
	}

	@Test
	public void anotherSelectionTakesTheStripAway() {
		looked("en-rUS-w360dp-h780dp-port", 1f, "colours.glsl", (sheet, edit, title) -> {
			sheet.tint(0, 5);
			sheet.offer("float", null, () -> { }, null, null);
			Dialog dialog = ReflectionHelpers.getField(sheet, "dialog");
			View strip = dialog.findViewById(R.id.look_strip);
			assertEquals(View.VISIBLE, strip.getVisibility());
			sheet.code().getDocument().select(9, 14);
			assertEquals(View.GONE, strip.getVisibility());
		});
	}

	@Test
	@Config(sdk = 35)
	public void aLongPressElsewhereTakesTheStripAway() {
		looked("en-rUS-w360dp-h780dp-port", 1f, "colours.glsl", (sheet, edit, title) -> {
			CodeView code = sheet.code();
			Rect other = new Rect();
			code.getDocument().select(9, 14);
			code.selectionRect(other);
			sheet.tint(0, 5);
			sheet.offer("float", null, () -> { }, null, null);
			Dialog dialog = ReflectionHelpers.getField(sheet, "dialog");
			lay(sheet, "offered");
			View strip = dialog.findViewById(R.id.look_strip);
			assertEquals(View.VISIBLE, strip.getVisibility());
			long now = SystemClock.uptimeMillis();
			MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
					other.centerX(), other.top + 2, 0);
			code.dispatchTouchEvent(down);
			ShadowLooper.idleMainLooper(2L * ViewConfiguration.getLongPressTimeout(), TimeUnit.MILLISECONDS);
			down.setAction(MotionEvent.ACTION_UP);
			code.dispatchTouchEvent(down);
			down.recycle();
			Document.Selection selected = code.getDocument().selection();
			assertTrue("nothing selected", selected.start() == 9 && selected.end() > 9);
			assertEquals(View.GONE, strip.getVisibility());
		});
	}

	private interface Looked {
		void at(LookSheet sheet, MaterialButton edit, TextView title);
	}

	// The sheet of name, with the arrow back, laid out.
	private static void looked(String qualifiers, float scale, String name, Looked then) {
		RuntimeEnvironment.setQualifiers(qualifiers + "-xhdpi");
		RuntimeEnvironment.setFontScale(scale);
		var screen = Robolectric.buildActivity(Activity.class);
		Activity activity = screen.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		screen.setup();
		LookSheet.Page first = page("noise.glsl", null);
		LookSheet sheet = new LookSheet(activity, first, new LookSheet.Host() {
			@Override
			public void edit(LookSheet.Place at,
					LookSheet.Origin from) {
			}

			@Override
			public void back(LookSheet.Origin from) {
			}

			@Override
			public void tapped(LookSheet s, int offset) {
			}
		});
		sheet.show(null);
		sheet.go(page(name, first));
		lay(sheet, name);
		Dialog dialog = ReflectionHelpers.getField(sheet, "dialog");
		then.at(sheet, dialog.findViewById(R.id.look_edit), dialog.findViewById(R.id.look_name));
		sheet.close();
		screen.pause().stop().destroy();
	}

	private static float density(View view) {
		return view.getResources().getDisplayMetrics().density;
	}

	private static String lay(LookSheet sheet, String what) {
		Dialog dialog = ReflectionHelpers.getField(sheet, "dialog");
		View root = dialog.getWindow().getDecorView();
		var m = root.getResources().getDisplayMetrics();
		for (int i = 0; i < 2; ++i) {
			root.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY));
			root.layout(0, 0, m.widthPixels, m.heightPixels);
			ShadowLooper.idleMainLooper();
		}
		StringBuilder b = new StringBuilder(what);
		boolean bad = false;
		for (int id : new int[]{R.id.look_back, R.id.look_name, R.id.look_edit, R.id.look_close,
				R.id.look_words, R.id.look_up_file, R.id.look_definition, R.id.look_open}) {
			View v = dialog.findViewById(id);
			if (!v.isShown()) {
				continue;
			}
			int[] at = new int[2];
			v.getLocationInWindow(at);
			b.append(' ').append(v.getResources().getResourceEntryName(id).substring(5)).append('=')
					.append(Math.round(at[0] / m.density)).append("..")
					.append(Math.round((at[0] + v.getWidth()) / m.density));
			boolean button = id != R.id.look_name && id != R.id.look_words;
			if (at[0] + v.getWidth() > m.widthPixels || button && v.getWidth() < 48 * m.density ||
					id == R.id.look_name && v.getWidth() < 24 * m.density) {
				b.append("!!");
				bad = true;
			}
		}
		b.append(" title=").append(((TextView) dialog.findViewById(R.id.look_name)).getText());
		return bad ? b + "\n" : "";
	}
}
