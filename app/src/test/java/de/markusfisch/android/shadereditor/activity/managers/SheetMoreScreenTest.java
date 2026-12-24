package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.SheetScrollView;

// What the open sheet scrolls on to below Last opened. The list and the
// pictures of Community are stored; nothing here has a server to ask.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class SheetMoreScreenTest {
	private static final String CODE = "void main() {}\n";
	private static final String SITE = CommunityHold.HOME.toString();

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;
	private Shelf shelf;
	private byte[] zip;
	private String sum;

	@Before
	public void start() throws Exception {
		var app = RuntimeEnvironment.getApplication();
		Shadows.shadowOf(app).grantPermissions(Manifest.permission.INTERNET);
		connect(true);
		Projects projects = new Projects(app);
		folder = ReflectionHelpers.callInstanceMethod(projects.library(),
				"folder");
		for (String name : new String[]{"plain.frag", "loose.frag",
				"kit/a.frag", "kit/b.frag", "kit/c.frag",
				"kit/parts/main.frag", "kit/parts/blur.frag",
				"kit/deep/far.frag", "two/a.frag", "two/b.frag"}) {
			write(name, CODE);
		}
		shelf = projects.shelf();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream out = new ZipOutputStream(bytes)) {
			out.putNextEntry(new ZipEntry("main.frag"));
			out.write(CODE.getBytes(StandardCharsets.UTF_8));
		}
		zip = bytes.toByteArray();
		StringBuilder hex = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256").digest(zip)) {
			hex.append(String.format("%02x", b & 255));
		}
		sum = hex.toString();
		list("mira/Tide", "mira/Fog", "ben/Ink", "mira/Low sun", "ben/Oil",
				"eve/1", "eve/2", "eve/3", "eve/4", "eve/5", "eve/6");
	}

	@Test
	public void aFolderOfMineGoesOnBelow() {
		launch("kit/a.frag");
		openSheet();
		assertEquals(List.of("More in kit", "Explore"), headings());
		// As the drawer lists them: a shader with parts is one, what lies
		// in another folder is not of this one.
		assertEquals(List.of("b.frag", "c.frag", "parts"), names(0));
		assertTrue(ViewCompat.isAccessibilityHeading(heading(0)));
		assertEquals("All, More in kit", String.valueOf(all(0)
				.getContentDescription()));
		tiles(0).get(0).performClick();
		until(() -> "kit/b.frag".equals(open()));
		settle();
		assertFalse(sheet().isOpen());
		openSheet();
		// The one opened before stands above now.
		assertEquals(List.of("a.frag", "c.frag", "parts"), names(0));
	}

	@Test
	public void aTapKeepsWhatWasTyped() {
		launch("kit/a.frag");
		var project = files().file().getProject();
		project.document(ProjectPath.of("kit/a.frag")).replace(0, 0,
				Text.of("// typed\n"));
		openSheet();
		tiles(0).get(0).performClick();
		until(() -> "kit/b.frag".equals(open()));
		settle();
		drawer().openFile(files().key(), ProjectPath.of("kit/a.frag"), null);
		until(() -> "kit/a.frag".equals(open()));
		assertTrue(files().file().getProject().document(
				ProjectPath.of("kit/a.frag")).text().toString()
				.startsWith("// typed"));
	}

	@Test
	public void aPartGoesOnWithWhatLiesBesideItsShader() {
		launch("kit/parts/blur.frag");
		openSheet();
		assertEquals(List.of("a.frag", "b.frag", "c.frag"), names(0));
	}

	@Test
	public void atTheTopOrWithOneBesideThereIsNoRow() {
		launch("plain.frag");
		openSheet();
		assertEquals(List.of("Explore"), headings());
		close();
		assertEquals(List.of(), headings());
		show("two/a.frag");
		openSheet();
		assertEquals(List.of("Explore"), headings());
	}

	@Test
	public void allLeadsToTheFolder() {
		launch("kit/a.frag");
		openSheet();
		all(0).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertTrue(drawerIsOpen());
		assertEquals("kit", browser().level().path());
	}

	@Test
	public void aShaderOfCommunityGoesOnWithItsAuthor() {
		launch("plain.frag");
		community("mira/Tide");
		openSheet();
		assertEquals(List.of("More by mira", "Explore"), headings());
		assertEquals(List.of("Fog", "Low sun"), names(0));
		// Newest first, and nothing twice.
		assertEquals(List.of("Ink", "Oil", "1", "2", "3", "4"), names(1));
		assertEquals("by ben", String.valueOf(((TextView) tiles(1).get(0)
				.findViewById(R.id.seen_by)).getText()));
		tiles(1).get(0).performClick();
		until(() -> "ben/Ink".equals(
				files().file().getProject().madeAs()));
		settle();
		assertFalse(sheet().isOpen());
	}

	@Test
	public void allOfAnAuthorIsTheSearchForTheName() {
		launch("plain.frag");
		community("mira/Tide");
		openSheet();
		all(0).performClick();
		settle();
		assertTrue(drawerIsOpen());
		assertEquals("mira", String.valueOf(((EditText) view(
				R.id.navigation_search_field)).getText()));
		until(() -> {
			List<String> found = new ArrayList<>();
			for (var row : browser().rows()) {
				found.add(row.name());
			}
			return found.containsAll(List.of("Tide", "Fog", "Low sun")) &&
					!found.contains("Ink");
		});
	}

	@Test
	public void aCopyKnowsItsAuthorByItsNote() throws IOException {
		write("Tide/main.frag", CODE);
		write("Tide/ABOUT.txt", CommunityShaders.about("Tide", "mira/Tide",
				"MIT", SITE));
		launch("Tide/main.frag");
		openSheet();
		assertEquals(List.of("More by mira", "Explore"), headings());
		assertEquals(List.of("Fog", "Low sun"), names(0));
	}

	@Test
	public void whoIsHiddenStaysHidden() throws IOException {
		shelf.hide("mira");
		shelf.hide("eve/1");
		launch("plain.frag");
		community("mira/Tide");
		openSheet();
		assertEquals(List.of("Explore"), headings());
		assertEquals(List.of("Ink", "Oil", "2", "3", "4", "5"), names(0));
	}

	@Test
	public void withoutAConnectionThereIsNoExplore() {
		connect(false);
		launch("kit/a.frag");
		openSheet();
		assertEquals(List.of("More in kit"), headings());
	}

	@Test
	public void withoutAListThereIsNoExplore() {
		for (File file : filesOf(new File(RuntimeEnvironment.getApplication()
				.getNoBackupFilesDir(), "community"))) {
			file.delete();
		}
		launch("plain.frag");
		openSheet();
		assertEquals(List.of(), headings());
	}

	@Test
	public void theFirstScreenStaysAndNothingComesWhileItIsPulled() {
		launch("kit/a.frag");
		pull(R.id.bar_names, -400, false);
		assertEquals(List.of(), headings());
		pull(R.id.bar_names, 0, true);
		settle();
		if (sheet().isOpen()) {
			close();
		}
		connect(false);
		show("plain.frag");
		openSheet();
		assertEquals(List.of(), headings());
		int room = scroll().getRoom();
		int name = top(R.id.sheet_name);
		close();
		connect(true);
		openSheet();
		assertEquals(List.of("Explore"), headings());
		assertEquals(room, scroll().getRoom());
		assertEquals(name, top(R.id.sheet_name));
		assertTrue(view(R.id.sheet_scroll).canScrollVertically(1));
	}

	@Test
	public void aPullDownScrollsFirstAndClosesFromTheTop() {
		launch("kit/a.frag");
		openSheet();
		View scroll = view(R.id.sheet_scroll);
		scroll.scrollTo(0, 300);
		pull(R.id.sheet_large, 200, true);
		settle();
		assertTrue(sheet().isOpen());
		assertTrue("at " + scroll.getScrollY(), scroll.getScrollY() < 300);
		scroll.scrollTo(0, 0);
		pull(R.id.sheet_large, 500, true);
		settle();
		assertFalse(sheet().isOpen());
		openSheet();
		assertEquals(0, scroll.getScrollY());
	}

	@Test
	public void aFingerThatStaysAtTheFootDoesNotOpenItAgain() {
		launch("kit/a.frag");
		openSheet();
		int room = scroll().getRoom();
		pull(R.id.sheet_large, 500, false);
		assertFalse(sheet().isOpen());
		assertEquals(room, scroll().getRoom());
		var up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 20, 0, 0);
		scroll().dispatchTouchEvent(up);
		up.recycle();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(0, scroll().getRoom());
	}

	// As while it is pulled: both share the GPU.
	@Test
	public void aSlowShaderRestsWhileSomethingIsScrolled() {
		launch("kit/a.frag");
		openSheet();
		ShaderViewManager shown = field(screen.get(), "shaderViewManager");
		for (int rate : new int[]{60, 10}) {
			ReflectionHelpers.setField(shown, "rate", rate);
			pull(R.id.sheet_large, -200, false);
			assertEquals(rate == 10, yields());
			pass(1000);
			// The finger is still there.
			assertEquals(rate == 10, yields());
			var up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 20, 0,
					0);
			view(R.id.sheet_scroll).dispatchTouchEvent(up);
			up.recycle();
			pass(2000);
			assertFalse(yields());
			scroll().scrollTo(0, 0);
			assertEquals(rate == 10, yields());
			pass(100);
			assertEquals(rate == 10, yields());
			pass(100);
			assertFalse(yields());
		}
	}

	@Test
	public void theListComesUpFromWhereTheScrolledSheetWasSeen() {
		launch("kit/a.frag");
		openSheet();
		scroll().scrollTo(0, 300);
		int seen = view(R.id.shader_sheet).getTop() +
				scroll().getRoomLeft();
		view(R.id.sheet_more).performClick();
		View sheet = view(R.id.shader_sheet);
		// Where it is as it is about to be drawn for the first time.
		List<Float> begins = new ArrayList<>();
		sheet.getViewTreeObserver().addOnPreDrawListener(() -> {
			begins.add(sheet.getTop() + sheet.getTranslationY());
			return true;
		});
		settle();
		assertEquals(seen, begins.get(0), 0);
	}

	@Test
	public void aPassInAFolderOfAShaderIsAPartOfIt() throws IOException {
		for (String name : new String[]{"a", "b", "c"}) {
			write("kit/parts/passes/" + name + ".frag", CODE);
		}
		launch("kit/parts/passes/a.frag");
		openSheet();
		assertEquals(List.of("More in kit", "Explore"), headings());
		assertEquals(List.of("a.frag", "b.frag", "c.frag"), names(0));
	}

	@Test
	@Config(sdk = 35)
	public void theOldPlaceholderIsNoPicture() {
		launch("kit/a.frag");
		var projects = new Projects(screen.get());
		var png = new ByteArrayOutputStream();
		BitmapFactory.decodeResource(screen.get().getResources(),
				R.drawable.thumbnail_new_shader).compress(
				Bitmap.CompressFormat.PNG, 100, png);
		projects.setPreview(projects.libraryKey(),
				ProjectPath.of("kit/b.frag"), "1", png.toByteArray(),
				done -> {
				});
		settle();
		openSheet();
		assertEquals("b.frag", names(0).get(0));
		assertNull(((ImageView) tiles(0).get(0).findViewById(
				R.id.seen_picture)).getDrawable());
	}

	// Last opened answers after the sheet came to rest, with another list.
	@Test
	public void whatGoesOnBelowIsReadOnce() {
		launch("kit/a.frag");
		SheetContent content = sheet().content();
		SheetContent.Subject real = field(content, "subject");
		List<Runnable> answers = new ArrayList<>();
		int[] reads = {0};
		content.setSubject((SheetContent.Subject) Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{SheetContent.Subject.class},
				(proxy, method, args) -> {
			if (method.getName().equals("lastOpened")) {
				Consumer<List<Projects.Seen>> told =
						(Consumer<List<Projects.Seen>>) args[0];
				answers.add(() -> told.accept(List.of(new Projects.Seen(
						files().key(), ProjectPath.of("two/a.frag"), 1, 1,
						null, "", null, null))));
				return null;
			} else if (method.getName().equals("more")) {
				++reads[0];
			}
			return method.invoke(real, args);
		}));
		openSheet();
		assertEquals(0, reads[0]);
		answers.get(answers.size() - 1).run();
		settle();
		assertEquals(1, reads[0]);
		close();
		// The same again.
		openSheet();
		answers.get(answers.size() - 1).run();
		settle();
		assertEquals(2, reads[0]);
	}

	// Drawn again over what is scrolled, where Android's buttons are.
	@Test
	public void theButtonsOfAndroidHaveAGround() {
		launch("kit/a.frag");
		openSheet();
		scroll().setFoot(96);
		int[] drawn = {0};
		int[] foot = {0};
		scroll().setGround(new ColorDrawable(Color.RED) {
			@Override
			public void draw(Canvas canvas) {
				++drawn[0];
			}
		}, null);
		Canvas canvas = new Canvas(Bitmap.createBitmap(8, 8,
				Bitmap.Config.ARGB_8888)) {
			@Override
			public boolean clipRect(int left, int top, int right,
					int bottom) {
				if (drawn[0] == 1) {
					foot[0] = bottom - top;
				}
				return super.clipRect(left, top, right, bottom);
			}
		};
		scroll().draw(canvas);
		assertEquals(2, drawn[0]);
		assertEquals(96, foot[0]);
		scroll().setFoot(0);
		scroll().draw(canvas);
		assertEquals(3, drawn[0]);
	}

	// The same place for all of the first screen, whether it may go up or
	// not, and nothing in the way of the code once it is closed.
	@Test
	public void atRestItReachesUpToTheSignsAndClosedItIsAsBefore() {
		launch("kit/a.frag");
		view(R.id.bar_names).performClick();
		int parent = ((View) view(R.id.shader_sheet).getParent()).getHeight();
		settle();
		int room = scroll().getRoom();
		assertTrue("room " + room, room > parent / 4);
		assertEquals(view(R.id.sheet_signs).getBottom(),
				view(R.id.shader_sheet).getTop());
		assertEquals(0, scroll().getScrollY());
		close();
		assertEquals(0, scroll().getRoom());
		assertEquals(0, view(R.id.shader_bar).getTranslationY(), 0);
		assertTrue(view(R.id.shader_sheet).getTop() > parent / 2);
	}

	@Test
	public void whatIsScrolledGoesOverTheShaderAndNothingIsLaidOut() {
		launch("kit/a.frag");
		openSheet();
		int room = scroll().getRoom();
		int name = top(R.id.sheet_name);
		float shader = view(R.id.preview).getTranslationY();
		List<String> laidOut = new ArrayList<>();
		view(R.id.shader_sheet).getViewTreeObserver()
				.addOnGlobalLayoutListener(() -> laidOut.add("laid out"));
		for (int y = 0; y <= room; y += 40) {
			scroll().scrollTo(0, y);
			assertFalse(view(R.id.shader_sheet).isLayoutRequested());
			assertEquals(name - y, top(R.id.sheet_name));
			assertEquals(room - y, view(R.id.sheet_edge).getTranslationY(),
					0);
		}
		scroll().scrollTo(0, 100000);
		assertEquals(0, view(R.id.sheet_edge).getTranslationY(), 0);
		assertEquals(shader, view(R.id.preview).getTranslationY(), 0);
		assertEquals(List.of(), laidOut);
	}

	@Test
	public void aTouchAboveItIsTheShadersUntilSomethingIsThere() {
		launch("kit/a.frag");
		openSheet();
		int y = scroll().getRoom() / 2;
		assertFalse(touches(y));
		scroll().scrollTo(0, scroll().getRoom());
		assertTrue(touches(y));
	}

	@Test
	public void theArrowClosesFromTheMiddleAndItOpensAtItsTop() {
		launch("kit/a.frag");
		openSheet();
		int name = top(R.id.sheet_name);
		scroll().scrollTo(0, scroll().getRoom() + 50);
		view(R.id.sheet_close).performClick();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(0, scroll().getScrollY());
		openSheet();
		assertEquals(name, top(R.id.sheet_name));
		scroll().scrollTo(0, 200);
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		assertFalse(sheet().isOpen());
	}

	// The first frame may be drawn before the sheet has gone a pixel.
	@Test
	public void theArrowClosesWhateverTheFirstFrameFinds() {
		launch("kit/a.frag");
		int bar = view(R.id.shader_sheet).getTop();
		openSheet();
		int open = view(R.id.shader_sheet).getTop();
		scroll().scrollTo(0, 300);
		settle();
		view(R.id.sheet_close).performClick();
		assertEquals(open, view(R.id.shader_sheet).getTop());
		scroll().computeScroll();
		settle();
		assertFalse(sheet().isOpen());
		assertEquals(bar, view(R.id.shader_sheet).getTop());
		assertEquals(0, scroll().getRoom());
	}

	@Test
	public void theListComesFromTheMiddleAndTheRestIsBackAtItsTop() {
		launch("kit/a.frag");
		openSheet();
		int name = top(R.id.sheet_name);
		scroll().scrollTo(0, 300);
		view(R.id.sheet_more).performClick();
		settle();
		assertEquals(0, scroll().getRoom());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		assertTrue(sheet().isOpen());
		assertEquals(name, top(R.id.sheet_name));
	}

	@Test
	public void aTurnShowsThemAgain() {
		launch("kit/a.frag");
		openSheet();
		screen.recreate();
		settle();
		assertTrue(sheet().isOpen());
		until(() -> headings().equals(List.of("More in kit", "Explore")));
	}

	@Test
	@Config(qualifiers = "w891dp-h411dp-land-xhdpi")
	public void sidewaysNothingScrollsUnderTheSigns() {
		launch("kit/a.frag");
		openSheet();
		View scroll = view(R.id.sheet_scroll);
		scroll.scrollTo(0, 100);
		List<Integer> tops = new ArrayList<>();
		boolean[] whole = {false};
		scroll().setGround(new ColorDrawable(Color.RED) {
			@Override
			public void draw(Canvas canvas) {
				whole[0] = tops.isEmpty() && getBounds().top == 100;
			}
		}, null);
		assertEquals(0, scroll().getRoom());
		scroll.draw(new Canvas(Bitmap.createBitmap(8, 8,
				Bitmap.Config.ARGB_8888)) {
			@Override
			public boolean clipRect(int left, int top, int right,
					int bottom) {
				tops.add(top);
				return super.clipRect(left, top, right, bottom);
			}
		});
		assertTrue("the ground goes on behind the signs", whole[0]);
		int signs = view(R.id.sheet_more).getBottom();
		assertTrue(signs > 0);
		assertTrue(tops + " under " + signs, tops.get(0) - 100 >= signs);
	}

	@Test
	@Config(qualifiers = "ru-w360dp-h640dp-xhdpi")
	public void theLargestFontCutsNoHeading() {
		RuntimeEnvironment.setFontScale(2f);
		launch("kit/a.frag");
		openSheet();
		for (int i = 0; i < headings().size(); ++i) {
			TextView text = heading(i);
			assertEquals(0, text.getLayout().getEllipsisCount(0));
			assertTrue(all(i).getRight() <=
					((View) all(i).getParent()).getWidth());
			assertTrue(text.getWidth() > 0 &&
					text.getHeight() >= text.getLayout().getHeight());
		}
	}

	private SheetScrollView scroll() {
		return (SheetScrollView) view(R.id.sheet_scroll);
	}

	private boolean yields() {
		return field(view(R.id.preview), "yields");
	}

	private static void pass(int millis) {
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(millis));
	}

	private boolean touches(float y) {
		long now = SystemClock.uptimeMillis();
		var event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
				20, y, 0);
		boolean taken = scroll().dispatchTouchEvent(event);
		event.setAction(MotionEvent.ACTION_CANCEL);
		scroll().dispatchTouchEvent(event);
		event.recycle();
		return taken;
	}

	private void launch(String path) {
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		settle();
		// Its folders and the examples' session are known.
		until(() -> ReflectionHelpers.getField(drawer(), "examplesKey") !=
				null);
		show(path);
	}

	private void show(String path) {
		ProjectFileManager files = files();
		files.open(new Projects(screen.get()).libraryKey(),
				ProjectPath.of(path), false);
		until(() -> path.equals(open()));
		settle();
	}

	private void community(String id) {
		drawer().others().read(() -> drawer().openOther(id));
		until(() -> id.equals(files().file().getProject().madeAs()));
		settle();
	}

	// Newest first, all on the phone: the same ZIP under each id.
	private void list(String... ids) throws IOException {
		List<String> rows = new ArrayList<>();
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, png);
		for (String id : ids) {
			String name = id.substring(id.indexOf('/') + 1);
			String picture = "pictures/" + id.replace('/', '-')
					.replace(' ', '-') + ".png";
			rows.add("[\"" + id + "\",\"" + name + "\",\"" +
					id.substring(0, id.indexOf('/')) +
					"\",\"patterns\",\"" + picture + "\",\"zips/x.zip\"," +
					zip.length + ",\"" + sum + "\",\"main.frag\"]");
			shelf.write(SITE + picture, png.toByteArray(), null);
		}
		shelf.putShader(sum, zip);
		shelf.write(SITE + "index.json", ("{\"version\":1,\"shaders\":" +
				ids.length + "}").getBytes(StandardCharsets.UTF_8), null);
		shelf.write(SITE + "all.json", ("{\"version\":1,\"fields\":[\"id\"," +
				"\"name\",\"author\",\"subject\",\"picture\",\"zip\"," +
				"\"bytes\",\"sha256\",\"entry\"],\"shaders\":[" +
				String.join(",", rows) + "]}")
				.getBytes(StandardCharsets.UTF_8), null);
	}

	private static void connect(boolean connected) {
		ConnectivityManager network = RuntimeEnvironment.getApplication()
				.getSystemService(ConnectivityManager.class);
		NetworkCapabilities now = ShadowNetworkCapabilities.newInstance();
		if (connected) {
			Shadows.shadowOf(now).addCapability(
					NetworkCapabilities.NET_CAPABILITY_INTERNET);
		} else {
			Shadows.shadowOf(now).removeCapability(
					NetworkCapabilities.NET_CAPABILITY_INTERNET);
		}
		Shadows.shadowOf(network).setNetworkCapabilities(
				network.getActiveNetwork(), now);
	}

	private List<View> heads() {
		List<View> heads = new ArrayList<>();
		ViewGroup more = (ViewGroup) view(R.id.sheet_more_shaders);
		for (int i = 0; i < more.getChildCount(); ++i) {
			if (more.getChildAt(i).findViewById(R.id.section_name) != null) {
				heads.add(more.getChildAt(i));
			}
		}
		return heads;
	}

	private TextView heading(int at) {
		return heads().get(at).findViewById(R.id.section_name);
	}

	private View all(int at) {
		return heads().get(at).findViewById(R.id.section_all);
	}

	private List<String> headings() {
		List<String> headings = new ArrayList<>();
		for (int i = 0; i < heads().size(); ++i) {
			headings.add(String.valueOf(heading(i).getText()));
		}
		return headings;
	}

	// The tiles under the heading at, up to the next.
	private List<View> tiles(int at) {
		ViewGroup more = (ViewGroup) view(R.id.sheet_more_shaders);
		List<View> tiles = new ArrayList<>();
		for (int i = more.indexOfChild(heads().get(at)) + 1;
				i < more.getChildCount() &&
						!heads().contains(more.getChildAt(i)); ++i) {
			tilesIn(more.getChildAt(i), tiles);
		}
		return tiles;
	}

	private static void tilesIn(View view, List<View> tiles) {
		if (view.isClickable()) {
			tiles.add(view);
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				tilesIn(group.getChildAt(i), tiles);
			}
		}
	}

	private List<String> names(int at) {
		List<String> names = new ArrayList<>();
		for (View tile : tiles(at)) {
			names.add(String.valueOf(((TextView) tile.findViewById(
					R.id.seen_name)).getText()));
		}
		return names;
	}

	private int top(int id) {
		int[] at = new int[2];
		view(id).getLocationInWindow(at);
		return at[1];
	}

	private void openSheet() {
		view(R.id.bar_names).performClick();
		settle();
		assertTrue(sheet().isOpen());
	}

	private void close() {
		sheet().close();
		settle();
		assertFalse(sheet().isOpen());
	}

	// A finger on the view, by so many pixels in twelve steps.
	private void pull(int id, int by, boolean lets) {
		View root = screen.get().getWindow().getDecorView();
		int[] at = new int[2];
		view(id).getLocationInWindow(at);
		float x = at[0] + 20;
		float from = at[1] + 20;
		long down = SystemClock.uptimeMillis();
		touch(root, down, MotionEvent.ACTION_DOWN, x, from);
		for (int i = 1; i <= 12; ++i) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
			touch(root, down, MotionEvent.ACTION_MOVE, x, from + by * i / 12f);
		}
		if (lets) {
			touch(root, down, MotionEvent.ACTION_UP, x, from + by);
		}
	}

	private static void touch(View root, long down, int action, float x,
			float y) {
		var event = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
				action, x, y, 0);
		root.dispatchTouchEvent(event);
		event.recycle();
	}

	// Its parent moves it on as it draws, which nothing does here.
	private boolean drawerIsOpen() {
		for (int i = 0; i < 40; ++i) {
			view(R.id.drawer_layout).computeScroll();
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(16));
		}
		return ((DrawerLayout) view(R.id.drawer_layout)).isDrawerOpen(
				view(R.id.navigation_drawer));
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private String open() {
		return files().file().getPath().toString();
	}

	private ShaderSheet sheet() {
		return field(field(screen.get(), "frame"), "sheet");
	}

	private NavigationDrawer drawer() {
		return field(field(screen.get(), "screen"), "drawer");
	}

	private FolderBrowser browser() {
		return field(drawer(), "browser");
	}

	private ProjectFileManager files() {
		return field(field(screen.get(), "screen"), "files");
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	// Until what moves has arrived and the threads have answered.
	private void settle() {
		for (int i = 0; i < 12; ++i) {
			Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
					"QUEUE"));
			Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
					"READER"));
			Screens.finish((ExecutorService)
					FolderSource.LOOKS);
			CommunityHold hold = field(drawer().others(), "hold");
			Screens.finish(field(hold, "threads"));
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(60));
		}
	}

	private static void until(BooleanSupplier done) {
		Screens.until("it is there", done);
	}

	private static File[] filesOf(File dir) {
		File[] files = dir.listFiles();
		assertTrue(dir + " has files", files != null && files.length > 0);
		return files;
	}

	private void write(String name, String text) throws IOException {
		File file = new File(folder, name);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
		// All at one time: then they stand by name.
		assertTrue(file.setLastModified(1_000_000_000_000L));
	}
}
