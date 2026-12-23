package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;

// The editor's own toolbar, laid out at phone widths, with the warning
// sign and the eye: where the frame rate stands.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h760dp-420dpi")
public class ToolbarRateTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private UIManager ui;

	private void open(float font, String folder, List<String> shorter,
			boolean passShown, int passes) {
		RuntimeEnvironment.setFontScale(font);
		// The editor's screen and its toolbar as it is, without the app
		// that loads a shader into it.
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.create().start().resume().visible().get();
		activity.setContentView(R.layout.activity_main);
		var views = new ShaderViewManager(activity,
				activity.findViewById(R.id.preview),
				activity.findViewById(R.id.quality),
				unheard(ShaderViewManager.Listener.class));
		ui = new UIManager(activity, new EditorFragment(),
				new ExtraKeysManager(activity,
						activity.findViewById(android.R.id.content),
						unheard(ExtraKeysManager.Editor.class)),
				views);
		// The drawer's sign, which the title starts behind.
		activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		View chip = activity.findViewById(R.id.quality);
		ui.setChipSlot(chip, chip);
		ui.setToolbarTitle("main.frag", folder, shorter, false);
		activity.findViewById(R.id.show_errors).setVisibility(View.VISIBLE);
		ui.setPicture(passShown, passes, false);
		ui.setFrameRate("60 fps");
		idle();
	}

	// Laid out, then the line chosen from what was laid out.
	private static void idle() {
		for (int i = 0; i < 4; ++i) {
			ShadowLooper.idleMainLooper();
		}
	}

	// Hears everything and does nothing.
	private static <T> T unheard(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> null));
	}

	private String whole(int id) {
		TextView view = activity.findViewById(id);
		assertEquals("cut: " + view.getText(), 0,
				view.getLayout().getEllipsisCount(0));
		return view.getText().toString();
	}

	private void assertLines(String second) {
		assertEquals("main.frag", whole(R.id.toolbar_title));
		assertEquals(second, whole(R.id.toolbar_subtitle));
	}

	@Test
	public void besideAShortChipTheRateLeads() {
		open(1, "Tinderbox", List.of(), false, 10);
		assertLines("60 fps \u00b7 Tinderbox");
	}

	// The same form at every rate, cut at its end where it is too long.
	@Test
	@Config(qualifiers = "w384dp-h760dp-450dpi")
	public void theNameIsCutBehindTheRateWhateverTheRate() {
		open(1, "Tinderbox", List.of(), false, 10);
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		for (String rate : new String[]{"9 fps", "60 fps", "120 fps"}) {
			ui.setFrameRate(rate);
			idle();
			assertEquals(rate + " \u00b7 Tinderbox", line.getText().toString());
			assertEquals(TextUtils.TruncateAt.END, line.getEllipsize());
		}
		// The longest rate leaves the start of the name.
		int cut = line.getLayout().getEllipsisStart(0);
		assertTrue("cut at " + cut, line.getLayout().getEllipsisCount(0) > 0 &&
				cut >= "120 fps \u00b7 Tinde".length());
		assertEquals("main.frag", whole(R.id.toolbar_title));
	}

	@Test
	@Config(qualifiers = "w355dp-h760dp-420dpi")
	public void withoutRoomForHalfTheNameItStandsAlone() {
		open(1, "Tinderbox", List.of(), false, 10);
		assertLines("Tinderbox");
	}

	@Test
	public void atALargeFontTheNameIsCutBehindTheRate() {
		open(1.3f, "Tinderbox", List.of(), false, 10);
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("60 fps \u00b7 Tinderbox", line.getText().toString());
	}

	@Test
	public void atTheLargestFontTheFolderStandsAlone() {
		open(2, "Tinderbox", List.of(), false, 10);
		// The name is cut at this size, with the rate or without.
		assertEquals("Tinderbox", whole(R.id.toolbar_subtitle));
	}

	@Test
	@Config(qualifiers = "w720dp-h960dp-420dpi")
	public void atALargeFontTheRateLeadsOnAWideScreen() {
		open(2, "Tinderbox", List.of(), false, 10);
		assertLines("60 fps \u00b7 Tinderbox");
	}

	@Test
	public void aLongFolderKeepsTheRateOut() {
		open(1, "Tinderbox of very many different things", List.of(), false, 10);
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("Tinderbox of very many different things",
				line.getText().toString());
	}

	@Test
	public void aPassShownKeepsTheRateFirst() {
		open(1, "Tinderbox", List.of(), true, 10);
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("60 fps \u00b7 Tinderbox", line.getText().toString());
	}

	@Test
	public void ofAShaderOfExploreTheNameStaysBehindTheRate() {
		open(1, "Explore / Aurora \u00b7 by anna",
				List.of("Explore / Aurora", "Aurora"), false, 10);
		assertLines("60 fps \u00b7 Aurora");
	}

	@Test
	public void withOnePassTheRateStaysInTheChip() {
		open(1, "Tinderbox", List.of(), false, 1);
		assertLines("Tinderbox");
	}
}
