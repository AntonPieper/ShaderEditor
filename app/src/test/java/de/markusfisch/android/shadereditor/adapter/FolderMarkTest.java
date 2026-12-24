package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

/** The mark on the pictures of a folder's row in the list. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FolderMarkTest {
	@Rule
	public final Screens screens = new Screens();

	// One row after the other in the same view, as a list recycles it.
	@Test
	public void aLibraryHasThePackageOnWhateverItShows() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						FolderMarkTest.class.getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		List<Row.Picture> rows = List.of(
				folder(Row.Picture.Icon.LIBRARY, true),
				folder(Row.Picture.Icon.FILE, true),
				folder(Row.Picture.Icon.LIBRARY, false),
				folder(Row.Picture.Icon.FILE, false));
		adapter.setItems(rows.stream().map(FolderMarkTest::item).toList(),
				false, null);
		RecyclerView.ViewHolder holder = adapter.onCreateViewHolder(
				new FrameLayout(activity), adapter.getItemViewType(0));
		ImageView mark = holder.itemView.findViewById(
				R.id.navigation_folder_mark);

		adapter.onBindViewHolder(holder, 0);
		assertMark(mark, R.drawable.ic_package);
		// A folder drawn from its files' pictures has none.
		adapter.onBindViewHolder(holder, 1);
		assertEquals(View.GONE, mark.getVisibility());
		// No pictures yet: the row's icon says what it is.
		adapter.onBindViewHolder(holder, 2);
		assertEquals(View.GONE, mark.getVisibility());
		assertEquals(R.drawable.ic_package, resource(holder.itemView
				.findViewById(R.id.navigation_picture)));
		adapter.onBindViewHolder(holder, 0);
		adapter.onBindViewHolder(holder, 3);
		assertEquals(View.GONE, mark.getVisibility());
	}

	private static void assertMark(ImageView mark, int resource) {
		assertEquals(View.VISIBLE, mark.getVisibility());
		assertEquals(resource, resource(mark));
	}

	private static int resource(ImageView view) {
		return Shadows.shadowOf(view.getDrawable()).getCreatedFromResId();
	}

	private static Row.Picture folder(Row.Picture.Icon icon,
			boolean pictured) {
		Row shader = new Row("glow/main.frag", Row.Kind.SHADER,
				Row.Picture.of(Row.Picture.Icon.FILE), "main.frag", null, 0,
				null, Set.of(), Set.of());
		return new Row.Picture(icon, null, 0, false, false, false,
				Row.Picture.Spoken.FOLDER, "", new Row.Inside(true, true,
						false, pictured ? List.of(shader) : List.of()));
	}

	private static Item item(Row.Picture picture) {
		return new Item(null, 0, false, new Row("glow", Row.Kind.FOLDER,
				picture, "glow", "", 0, null, Set.of(), Set.of()), false,
				false, Set.of(), Tap.ENTER, null);
	}
}
