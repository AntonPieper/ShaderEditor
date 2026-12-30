package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.PassLine;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// What a typed quality or size of a pass comes to.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShareRulesTest {
	@Rule
	public final Screens screens = new Screens();

	private final Activity activity = activity();

	// A screen with a picture of 1080 by 2400.
	private Activity activity() {
		var activity = screens.build(Activity.class).setup().get();
		var picture = new View(activity);
		picture.setId(R.id.preview);
		var root = new FrameLayout(activity);
		root.addView(picture);
		activity.setContentView(root);
		picture.layout(0, 0, 1080, 2400);
		return activity;
	}

	@Test
	public void aShareIsReadInEveryForm() {
		for (String[] said : new String[][]{{"0.4", "0.4"}, {"0,4", "0.4"},
				{"40 %", "0.4"}, {"40%", "0.4"}, {"40", "0.4"},
				{"2/5", "0.4"}, {"2 / 5", "0.4"}, {".5", "0.5"},
				{"100", "1"}, {"2", "2"}, {"3", "0.03"},
				{"1/3", "0.333333"}, {"40\uff05", "0.4"},
				{"40\u00a0%", "0.4"}, {"\u0660\u066b\u0664", "0.4"}}) {
			assertEquals(said[0], said[1],
					ShareRules.parse(said[0]).toPlainString());
		}
		for (String none : new String[]{"", "%", "/", "1/0", "a", "1e9",
				"-1", "432x960", "1/2/3", "111111111111111111111"}) {
			assertNull(none, ShareRules.parse(none));
		}
	}

	@Test
	public void aQualityIsFrom001To2AndSaysItsPixels() {
		var rule = new ShareRules.Quality(4096);
		var reading = rule.read(activity, "40 %");
		assertEquals("0.4", reading.value());
		assertEquals("432 × 960", reading.line().toString());
		for (String wrong : new String[]{"", "0", "-1", "1e9", "2.5",
				"150", "0.001"}) {
			assertNull(wrong, rule.read(activity, wrong).value());
		}
		assertEquals("1.5", rule.read(activity, "150 %").value());
		// Twice 2400 is past the largest texture of this device.
		assertNull(rule.read(activity, "2").value());
		assertEquals("2160 × 4800 is more than the 4096 this device allows",
				rule.read(activity, "2").line().toString());
	}

	@Test
	public void aPassTakesAShareUpTo1OrPixels() {
		var rule = new ShareRules.PassSize("light.frag", 0.5f, 4096, null);
		assertEquals("scale=0.4", rule.read(activity, "2/5").value());
		// Of the picture at quality 1/2.
		assertEquals("216 × 480", rule.read(activity, "0.4").line()
				.toString());
		var byAxis = rule.read(activity, "0.5x1/4");
		assertEquals("scale=0.5x0.25", byAxis.value());
		assertEquals("270 × 300", byAxis.line().toString());
		assertEquals("scale=0.4", rule.read(activity, "0.4 × 40 %").value());
		for (String wrong : new String[]{"0.5x", "x0.5", "0.5x0",
				"0.5x1.5", "0.5x0.5x0.5"}) {
			assertNull(wrong, rule.read(activity, wrong).value());
		}
		assertEquals("size=432x960", rule.read(activity, "432x960").value());
		assertEquals("size=432x960", rule.read(activity,
				NumberDialog.plain("432 × 960"))
				.value());
		assertEquals("size=432x960", rule.read(activity, "432\u0445960")
				.value());
		for (String wrong : new String[]{"", "0", "0x0", "1.5", "150 %",
				"5000x5", "99999999999x1", "0.0000001", "432x"}) {
			assertNull(wrong, rule.read(activity, wrong).value());
		}
	}

	// The dialog keeps its rule through a turn.
	@Test
	public void aShareOfAnotherPassSaysThePixelsOfThat() throws Exception {
		var file = ProjectPath.parse("m.frag").value();
		var rule = new ShareRules.PassSize("light.frag", 0.5f, 4096,
				new RenderPlan.Target(1, 300, 200, null, 0, null, 0, 1, 1,
						null, file, 1));
		var bytes = new ByteArrayOutputStream();
		new ObjectOutputStream(bytes).writeObject(rule);
		var kept = (ShareRules.PassSize) new ObjectInputStream(
				new ByteArrayInputStream(bytes.toByteArray())).readObject();
		assertEquals(rule, kept);
		assertEquals("150 × 100", kept.read(activity, "1/2").line()
				.toString());
	}

	@Test
	public void theSizeReplacesWhatTheLineSays() {
		String text = "#version 300 es\n#pragma se pass scale=0.5\n";
		var edit = PassLine.size(text, "size=432x960");
		assertEquals("#version 300 es\n#pragma se pass size=432x960\n",
				text.substring(0, edit.start()) + edit.text() +
						text.substring(edit.end()));
	}

	@Test
	public void aQualityOfOnesOwnReadsShort() {
		assertEquals("0.4", ShareRules.label(0.4f));
		assertEquals("0.3333", ShareRules.label(0.333333f));
		assertEquals("2", ShareRules.label(2f));
	}
}
