package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.text.Layout;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

/** Names and sentences in the drawer's list that are not to be cut. */
// Robolectric measures text from SDK 26 on only.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		qualifiers = "w360dp-h640dp-mdpi", sdk = 35)
public class NamesWholeTest {
	@Rule
	public final Screens screens = new Screens();

	// The text of the name of a row or tile, width px wide, at font 2.
	private TextView name(boolean tiles, Tap tap, String text, int width) {
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(), (NavigationAdapter.Listener) Proxy
				.newProxyInstance(NamesWholeTest.class.getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setTiles(tiles);
		adapter.setItems(List.of(new Item(null, 0, false, new Row("a",
				Row.Kind.FOLDER, Row.Picture.of(Row.Picture.Icon.FOLDER),
				text, null, 0, null, Set.of(), Set.of()), tiles, false,
				Set.of(), tap, null)), false, null);
		RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(
				new FrameLayout(activity), adapter.getItemViewType(0));
		adapter.onBindViewHolder(holder, 0);
		holder.itemView.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		holder.itemView.layout(0, 0, width,
				holder.itemView.getMeasuredHeight());
		return holder.itemView.findViewById(R.id.navigation_name);
	}

	// Every line ends between words, and nothing is left out.
	private static void assertWhole(String text, TextView view) {
		Layout layout = view.getLayout();
		assertEquals(text, view.getText().toString());
		for (int i = 0; i < layout.getLineCount(); ++i) {
			assertEquals(0, layout.getEllipsisCount(i));
			int end = layout.getLineEnd(i);
			if (end < text.length()) {
				assertEquals(text.substring(0, end), ' ', text.charAt(end - 1));
			}
		}
	}

	@Test
	public void aTilesNameOfOneWordIsWhole() {
		assertWhole("Notifications",
				name(true, Tap.OPEN, "Notifications", 144));
	}

	@Test
	public void theWayToAnotherFolderIsWhole() {
		String said = "Другая папка на этом устройстве…";
		assertWhole(said, name(false, Tap.ELSEWHERE, said, 320));
	}
}
