package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;

// The editor's own toolbar, laid out at phone widths, with the warning
// sign and the eye: where the frame rate stands.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h760dp-420dpi")
public class ToolbarRateTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private UIManager ui;

	private void open(float font, String folder, List<String> shorter) {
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
		ui.showOpen("main.frag", folder, shorter, false);
		activity.findViewById(R.id.show_errors).setVisibility(View.VISIBLE);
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
	@Config(qualifiers = "w355dp-h760dp-420dpi")
	public void withoutRoomForHalfTheNameItStandsAlone() {
		open(1, "Tinderbox", List.of());
		assertLines("Tinderbox");
	}

	@Test
	public void atTheLargestFontTheFolderStandsAlone() {
		open(2, "Tinderbox", List.of());
		// Chip and name do not take the room from each other in turns: idle()
		// would not end.
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("Tinderbox", line.getText().toString());
	}

	@Test
	public void aLongFolderKeepsTheRateOut() {
		open(1, "Tinderbox of very many different things", List.of());
		TextView line = activity.findViewById(R.id.toolbar_subtitle);
		assertEquals("Tinderbox of very many different things",
				line.getText().toString());
	}
}
