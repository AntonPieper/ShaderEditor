package de.markusfisch.android.shadereditor.tuning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.TuningBar;

// The bar in each window, font and language (mdpi: a px is a dp): all of it
// whole and a finger wide, the value over its ruler over the step, and
// nothing moves while a number changes.
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TuningBarFitsTest {
	private static final String NUMBER =
			"void main() {\n\tfloat glow = 0.06 / (d + 0.02);\n}\n";
	private static final String VECTOR =
			"void main() {\n\tgl_FragColor = vec4(0.80, 0.35, 0.20, 1.0);\n}\n";
	private static final int[] CONTROLS = {R.id.tuning_previous,
			R.id.tuning_line, R.id.tuning_colour, R.id.tuning_next,
			R.id.tuning_decrease, R.id.tuning_value, R.id.tuning_increase,
			R.id.tuning_ruler, R.id.tuning_before, R.id.tuning_more,
			R.id.tuning_step, R.id.tuning_done};

	@Rule
	public final Screens screens = new Screens();

	@Parameters(name = "{0} x{1}")
	public static List<Object[]> cases() {
		List<Object[]> cases = new ArrayList<>();
		for (String size : new String[]{"w320dp-h569dp-port",
				"w360dp-h640dp-port", "w411dp-h914dp-port",
				"w700dp-h900dp-port", "w740dp-h360dp-land",
				"w640dp-h360dp-land", "w569dp-h320dp-land",
				// Half of a window split.
				"w411dp-h380dp-land"}) {
			for (float font : new float[]{1, 1.3f, 2}) {
				cases.add(new Object[]{size, font});
			}
		}
		return cases;
	}

	private final String size;
	private final float font;
	private final int width;
	private final boolean sideways;
	private final Object curves = Screens.growTextLinearly();
	private String density = "mdpi";
	private TuningBar bar;
	private TuningSession session;

	public TuningBarFitsTest(String size, float font) {
		this.size = size;
		this.font = font;
		width = Integer.parseInt(size.substring(1, size.indexOf("dp")));
		sideways = size.endsWith("land") && width >= 520;
	}

	@After
	public void end() {
		Screens.growTextAsBefore(curves);
	}

	@Test
	public void everythingFitsInEveryLanguage() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			screen(language);
			String at = language + " ";
			tune(NUMBER, "0.06");
			check(at + "number");
			int height = bar.getHeight();
			setStep("0.00001");
			check(at + "long step");
			setStep("0.01");
			press();
			before(true);
			check(at + "before");
			tune(VECTOR, "0.80");
			check(at + "vec4");
			assertEquals(at + "one height", height, bar.getHeight());
			press();
			view(R.id.tuning_colour).performClick();
			idle();
			check(at + "colour");
			before(true);
			check(at + "colour before");
		}
	}

	@Test
	public void theValueStandsOverTheRulerAndTheStep() {
		screen("de");
		for (String text : new String[]{NUMBER, VECTOR}) {
			tune(text, text == NUMBER ? "0.06" : "0.80");
			Rect field = at(R.id.tuning_value);
			Rect ruler = at(R.id.tuning_ruler);
			if (sideways) {
				// Width to drag, also where the phone is small.
				assertTrue(ruler.toString(), ruler.width() >=
						(width < 600 && font == 2 ? 120 : 160));
				continue;
			}
			int content = Math.min(width, 600);
			int left = (width - content) / 2;
			// As before the row had a menu: 48 and 8 beside it.
			assertEquals(left + 16, at(R.id.tuning_decrease).left);
			assertEquals(new Rect(left + 72, field.top,
					left + content - 72, field.bottom), field);
			assertEquals(left + content - 16,
					at(R.id.tuning_increase).right);
			assertEquals(left + 16, ruler.left);
			assertEquals(left + content - 16, ruler.right);
			assertEquals(ruler.centerX(), at(R.id.tuning_step).centerX(), 1);
		}
	}

	@Test
	public void nothingMovesWhileANumberChanges() {
		screen("de");
		for (String text : new String[]{NUMBER, VECTOR}) {
			tune(text, text == NUMBER ? "0.06" : "0.80");
			Map<String, Rect> places = places();
			press();
			assertEquals(places, places());
			type("-123.4567891");
			assertEquals(places, places());
			before(true);
			Map<String, Rect> before = places();
			// Compare has its word over the place of the menu.
			for (String own : new String[]{"tuning_before", "tuning_more"}) {
				before.remove(own);
				places.remove(own);
			}
			assertEquals(places, before);
			before(false);
			places = places();
			press();
			assertEquals(places, places());
		}
	}

	private void screen(String language) {
		RuntimeEnvironment.setQualifiers(language + "-" + size + "-" + density);
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ShaderEditorApp.preferences.init(activity);
		FrameLayout parent = new FrameLayout(activity);
		activity.setContentView(parent);
		LayoutInflater.from(activity).inflate(R.layout.tuning_bar, parent);
		bar = activity.findViewById(R.id.tuning_bar);
	}

	// A session whose builds never come: the bar alone is looked at.
	private void tune(String text, String number) {
		var listener = (TuningSession.Listener) none(
				TuningSession.Listener.class);
		if (session != null) {
			session.drop();
		}
		TunedPlace place = TunedPlace.at(text, text.indexOf(number));
		session = TuningSession.begin((TuningSession.Host) none(
						TuningSession.Host.class), Runnable::run, task -> {
				}, new Document(Text.of(text)), ProjectPath.parse("main.frag").value(),
				place, listener);
		bar.open(place, number, session,
				(TuningBar.Host) none(TuningBar.Host.class));
		idle();
	}

	private static Object none(Class<?> type) {
		return Proxy.newProxyInstance(type.getClassLoader(),
				new Class<?>[]{type}, (proxy, method, arguments) ->
						method.getReturnType() == int.class ? -1
								: method.getReturnType() == boolean.class
										? false : null);
	}

	private void press() {
		view(R.id.tuning_increase).performClick();
		idle();
	}

	private void type(String typed) {
		((TextView) view(R.id.tuning_value)).setText(typed);
		bar.settle();
		idle();
	}

	private void before(boolean on) {
		ReflectionHelpers.callInstanceMethod(bar, "setBefore",
				ClassParameter.from(boolean.class, on));
		idle();
		assertEquals(on, ((MaterialButton) view(R.id.tuning_before))
				.isChecked());
	}

	private void setStep(String step) {
		bar.setStep(new BigDecimal(step));
		idle();
	}

	private void check(String state) {
		Map<String, Rect> places = places();
		List<String> names = new ArrayList<>(places.keySet());
		for (int i = 0; i < names.size(); ++i) {
			String name = state + ": " + names.get(i) + " ";
			Rect at = places.get(names.get(i));
			assertTrue(name + at, at.left >= 0 && at.right <= width);
			assertTrue(name + at, at.height() >= 48 ||
					names.get(i).equals("tuning_line"));
			assertTrue(name + at, at.width() >= 48);
			for (int j = 0; j < i; ++j) {
				assertTrue(name + at + " over " + names.get(j) +
						places.get(names.get(j)),
						!Rect.intersects(at, places.get(names.get(j))));
			}
		}
		for (int id : new int[]{R.id.tuning_before, R.id.tuning_step,
				R.id.tuning_done}) {
			MaterialButton button = (MaterialButton) view(id);
			if (!button.isShown()) {
				continue;
			}
			String name = state + ": " + button.getText();
			var words = button.getLayout();
			assertEquals(name, 1, words.getLineCount());
			assertEquals(name, 0, words.getEllipsisCount(0));
			int sign = button.getIcon() != null
					? button.getIconSize() + button.getIconPadding() : 0;
			assertTrue(name + " is cut", words.getLineWidth(0) + sign <=
					button.getWidth() - button.getPaddingLeft() -
							button.getPaddingRight() + 1);
			assertTrue(name + " is too high",
					words.getHeight() <= button.getHeight());
			assertTrue(name + " says nothing", button.length() > 0 ||
					button.getIcon() != null &&
							button.getContentDescription() != null);
		}
	}

	private Map<String, Rect> places() {
		Map<String, Rect> places = new LinkedHashMap<>();
		for (int id : CONTROLS) {
			if (view(id).isShown()) {
				places.put(bar.getResources().getResourceEntryName(id),
						at(id));
			}
		}
		return places;
	}

	private Rect at(int id) {
		View view = view(id);
		Rect at = new Rect(0, 0, view.getWidth(), view.getHeight());
		((ViewGroup) bar.getParent()).offsetDescendantRectToMyCoords(view, at);
		// A field of one line is scrolled within itself.
		at.offset(view.getScrollX(), view.getScrollY());
		return at;
	}

	private View view(int id) {
		return bar.findViewById(id);
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
	}
}
