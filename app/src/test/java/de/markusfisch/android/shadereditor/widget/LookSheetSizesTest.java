package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

// The head and the strip of the sheet, whole at every size and language.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LookSheetSizesTest {
	private static LookSheet.Page page(String name, LookSheet.Page before) {
		return new LookSheet.Page(new LookSheet.Place(ProjectPath.of("lib/noise/" + name),
				-1, 0, 0, null, false, before), Text.of("float a;\n".repeat(99)),
				GlslSyntax.INSTANCE, "lib/noise", false);
	}

	@Test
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
						public void edit(LookSheet.Place at) {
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
				}
			}
		}
		assertEquals("", cut.toString());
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
