package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
		qualifiers = "w360dp-h640dp-xhdpi")
public class NavigationPathTest {
	private static final String SHORT = "github.com/anna/sea";
	private static final String LONG =
			"github.com/AntonPieper/pocket-shaders";

	@Rule
	public final Screens screens = new Screens();

	private ViewGroup header;

	@Test
	public void theAddressStandsCloseUnderThePath() {
		assertStands();
	}

	@Test
	public void theAddressStandsCloseUnderThePathAtLargeText() {
		RuntimeEnvironment.setFontScale(2);
		assertStands();
	}

	private void assertStands() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		header = (ViewGroup) LayoutInflater.from(activity)
				.inflate(R.layout.navigation_path, null);
		TextView line = header.findViewById(R.id.navigation_subtitle);
		TextView action = header.findViewById(R.id.navigation_line_action);
		View path = header.findViewById(R.id.navigation_path);
		View address = (View) line.getParent();
		float density = activity.getResources().getDisplayMetrics().density;
		int close = Math.round(8 * density);
		header.findViewById(R.id.navigation_read_only)
				.setVisibility(View.GONE);
		action.setText("Commit 2 files");
		for (String text : new String[]{SHORT, LONG}) {
			line.setText(text);
			for (int visibility : new int[]{View.GONE, View.VISIBLE,
					View.INVISIBLE}) {
				action.setVisibility(visibility);
				int width = Math.round(300 * density);
				header.measure(View.MeasureSpec.makeMeasureSpec(width,
								View.MeasureSpec.EXACTLY),
						View.MeasureSpec.makeMeasureSpec(0,
								View.MeasureSpec.UNSPECIFIED));
				header.layout(0, 0, width, header.getMeasuredHeight());
				String state = text + " " + visibility;
				assertEquals(state, path.getBottom() - close,
						at(address).top);
				// Nothing above it cuts any of it off.
				for (View view = line; view != header;
						view = (View) view.getParent()) {
					assertTrue(state, view.getTop() >= 0 ||
							view.getParent() == header);
				}
				if (visibility == View.GONE) {
					assertEquals(state, path.getHeight() +
							address.getHeight() - close,
							header.getHeight());
				} else {
					assertTrue(state, at(action).top >= at(address).top);
					assertTrue(state, action.getHeight() >=
							Math.round(48 * density));
				}
			}
		}
	}

	private Rect at(View view) {
		Rect at = new Rect(0, 0, view.getWidth(), view.getHeight());
		header.offsetDescendantRectToMyCoords(view, at);
		return at;
	}
}
