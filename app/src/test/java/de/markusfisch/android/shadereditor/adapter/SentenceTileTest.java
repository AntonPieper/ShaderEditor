package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.navigation.Tiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;

/** What a README says of an entry stands whole under its tile. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		qualifiers = "w360dp-h640dp-mdpi")
public class SentenceTileTest {
	// As many lines as were accepted under a tile at the largest font.
	private static final int MOST = 7;

	@Rule
	public final Screens screens = new Screens();

	private NavigationAdapter adapter;
	private RecyclerView.ViewHolder tile;
	private int width;

	private void open(float font) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		adapter = new NavigationAdapter(NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						SentenceTileTest.class.getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setTiles(true);
		show("a", face().says("b"));
		tile = adapter.onCreateViewHolder(new FrameLayout(activity),
				adapter.getItemViewType(0));
		var dimens = activity.getResources();
		int count = Tiles.perLine(font);
		int drawer = Math.min(dimens.getDimensionPixelSize(
				R.dimen.se_drawer_max_width), 360 -
				dimens.getDimensionPixelSize(
						R.dimen.navigation_drawer_screen_margin));
		int[] sides = Tiles.sides(0, count, dimens.getDimensionPixelSize(
				R.dimen.navigation_row_inset), dimens.getDimensionPixelSize(
				R.dimen.tile_gap));
		width = drawer / count - sides[0] - sides[1];
	}

	private static Row.Picture face() {
		return new Row.Picture(Row.Picture.Icon.FILE, null, 0, false, true,
				false, Row.Picture.Spoken.SHADER);
	}

	private void show(String name, Row.Picture face) {
		adapter.setItems(List.of(new Item(null, 0, false, new Row("a/main.frag",
				Row.Kind.SHADER, face, name, face.under(), 0, null, Set.of(),
				Set.of()), true, false, Set.of(), Tap.OPEN, null)), false,
				null);
	}

	private TextView line(String name, Row.Picture face) {
		show(name, face);
		adapter.onBindViewHolder(tile, 0);
		tile.itemView.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		tile.itemView.layout(0, 0, width, tile.itemView.getMeasuredHeight());
		return tile.itemView.findViewById(R.id.navigation_detail);
	}

	// Whether text stands whole, with no word broken in two.
	private static String fault(TextView view, boolean words) {
		Layout text = view.getLayout();
		int lines = text.getLineCount();
		if (lines > MOST || text.getEllipsisCount(lines - 1) > 0 ||
				view.getHeight() < text.getHeight()) {
			return lines + " lines: " + view.getText();
		}
		for (int i = 0; words && i < lines - 1; ++i) {
			int end = text.getLineEnd(i);
			if (Character.isLetter(view.getText().charAt(end - 1)) &&
					Character.isLetter(view.getText().charAt(end))) {
				return "broken: " + view.getText().subSequence(0, end) + "|" +
						view.getText().subSequence(end, view.length());
			}
		}
		return null;
	}

	private void everySentenceStandsWhole(float font) throws IOException {
		open(font);
		List<String> faults = new ArrayList<>();
		List<File> folders = new ArrayList<>();
		folders.add(ExamplesTest.folder());
		for (String subject : Explore.SUBJECTS) {
			folders.add(new File(ExamplesTest.folder(), subject));
		}
		for (String reader : new String[]{"en", "de", "ru", "uk", "zh-CN",
				"zh-TW"}) {
			for (File folder : folders) {
				Set<String> names = Set.of(folder.list());
				Readme.Page page = Readme.page(Readme.of(names,
						Locale.forLanguageTag(reader)), names, name ->
						bytes(new File(folder, name)));
				for (Readme.Linked entry :
						page.sections().get(0).entries()) {
					String fault = fault(line(entry.name(),
							face().says(entry.line())),
							!reader.startsWith("zh"));
					if (fault != null) {
						faults.add(reader + " " + entry.name() + " " + fault);
					}
				}
			}
		}
		assertEquals("", String.join("\n", faults));
	}

	private static byte[] bytes(File file) {
		try {
			return Files.readAllBytes(file.toPath());
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void everySentenceStandsWholeAtTheUsualFont() throws IOException {
		everySentenceStandsWhole(1);
	}

	@Test
	public void everySentenceStandsWholeAtTheLargestFont()
			throws IOException {
		everySentenceStandsWhole(2);
	}

	// What is no sentence stays on its one line, also in a tile used
	// before; and a page written as one item does not fill the drawer.
	@Test
	public void onlyASentenceTakesMoreLines() {
		open(1);
		String many = "word ".repeat(500);
		TextView line = line("a", face().says(many));
		assertTrue(line.getLayout().getEllipsisCount(MOST - 1) > 0);
		assertTrue(line.getHeight() <= (MOST + 1) * line.getLineHeight());
		assertEquals(1, line("a", face().with("in " + many, null))
				.getLineCount());
	}

	// A sentence of a language written from the right.
	@Test
	public void aSentenceFromTheRightStandsWhole() {
		open(2);
		TextView line = line("Ink", face().says(
				"أمل الهاتف، فينساب الحبر إلى الأسفل"));
		assertEquals(null, fault(line, true));
		assertEquals(Layout.DIR_RIGHT_TO_LEFT,
				line.getLayout().getParagraphDirection(0));
	}
}
