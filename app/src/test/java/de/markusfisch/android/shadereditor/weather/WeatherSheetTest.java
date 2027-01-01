package de.markusfisch.android.shadereditor.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.location.LocationManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.activity.managers.WeatherOffer;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Address;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;

// The rows of the settings, the sheet they open and the offer of it, on a
// real screen; who is asked is the test.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class WeatherSheetTest {
	private static final Town SPRINGE = new Town("Springe",
			"Lower Saxony, Germany", 52.2, 9.6);
	private static final Town SPRINGFIELD = new Town("Springfield",
			"Illinois, United States", 39.8, -89.6);

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	@Rule
	public final Screens screens = new Screens();

	private final Application app = RuntimeEnvironment.getApplication();
	private final List<String> searched = new CopyOnWriteArrayList<>();
	private final Map<String, List<Town>> known = new HashMap<>();
	private final Map<String, CountDownLatch> hangs = new HashMap<>();
	private WeatherKeeper keeper;
	private ActivityController<PreferencesActivity> screen;

	@Before
	public void start() {
		shadowOf(app).grantPermissions(Manifest.permission.INTERNET);
		known.put("Spring", List.of(SPRINGFIELD, SPRINGE));
		known.put("Springe", List.of(SPRINGE));
		known.put("Qqq", List.of());
		keeper = new WeatherKeeper(new File(folder.getRoot(), "weather"),
				new WeatherKeeper.Service() {
					@Override
					public String forecast(Town town) throws IOException {
						throw new IOException("no net");
					}

					@Override
					public List<Town> towns(String name, String language)
							throws IOException {
						searched.add(name + " " + language);
						var hang = hangs.get(name);
						try {
							if (hang != null) {
								hang.await();
							}
						} catch (InterruptedException e) {
							throw new IOException(e);
						}
						if (!known.containsKey(name)) {
							throw new IOException("no net");
						}
						return known.get(name);
					}
				}, () -> null, Runnable::run, System::currentTimeMillis);
		ReflectionHelpers.setStaticField(WeatherKeeper.class, "keeper",
				keeper);
	}

	@After
	public void end() {
		ReflectionHelpers.setStaticField(WeatherKeeper.class, "keeper", null);
	}

	private void open() {
		screen = screens.build(PreferencesActivity.class).setup();
		idle();
	}

	private void openSheet() {
		open();
		row("weather_place").performClick();
		idle();
		assertNotNull(sheet());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private Preference row(String key) {
		idle();
		for (Fragment at : screen.get().getSupportFragmentManager()
				.getFragments()) {
			if (at instanceof PreferenceFragmentCompat settings) {
				return settings.findPreference(key);
			}
		}
		throw new AssertionError("no settings");
	}

	private BottomSheetDialogFragment sheet() {
		return (BottomSheetDialogFragment) screen.get()
				.getSupportFragmentManager().findFragmentByTag("WeatherSheet");
	}

	private <V extends View> V view(int id) {
		return sheet().requireView().findViewById(id);
	}

	private boolean shows(int id) {
		return view(id).getVisibility() == View.VISIBLE;
	}

	// And the time that passes until it is searched for.
	private void type(String text) {
		((TextView) view(R.id.weather_town)).setText(text);
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
	}

	private List<String> found() {
		ViewGroup towns = view(R.id.weather_towns);
		var names = new ArrayList<String>();
		for (int i = 0; i < towns.getChildCount(); ++i) {
			names.add(text(towns.getChildAt(i), R.id.town_name) + ", " +
					text(towns.getChildAt(i), R.id.town_region));
		}
		return names;
	}

	private static String text(View in, int id) {
		return ((TextView) in.findViewById(id)).getText().toString();
	}

	@Test
	public void aTownIsTypedAndTapped() {
		openSheet();
		assertEquals("Off", row("weather_place").getSummary().toString());
		assertFalse(shows(R.id.weather_place));
		assertFalse(shows(R.id.weather_off));

		type("Spring ");
		Screens.until("two towns", () -> found().size() == 2);
		assertEquals(List.of("Springfield, Illinois, United States",
				"Springe, Lower Saxony, Germany"), found());
		assertFalse(shows(R.id.weather_status));
		((ViewGroup) view(R.id.weather_towns)).getChildAt(1).performClick();
		idle();
		assertNull(sheet());
		assertEquals(SPRINGE, keeper.town());
		assertEquals("Springe, Lower Saxony, Germany",
				row("weather_place").getSummary().toString());
	}

	@Test
	public void whatIsSetStandsOnTopUntilOneTypesAndIsTurnedOff() {
		keeper.setTown(SPRINGE);
		openSheet();
		View place = view(R.id.weather_place);
		assertTrue(shows(R.id.weather_place));
		assertEquals("Springe", text(place, R.id.town_name));
		type("S");
		assertFalse(shows(R.id.weather_place));
		type("");
		assertTrue(shows(R.id.weather_place));
		assertEquals("one letter is not sent", List.of(), searched);

		view(R.id.weather_off).performClick();
		idle();
		assertNull(sheet());
		assertNull(keeper.town());
		assertEquals("Off", row("weather_place").getSummary().toString());
	}

	@Test
	public void onlyWhatStandsAWhileIsSent() {
		openSheet();
		((TextView) view(R.id.weather_town)).setText("Sp");
		type("Spring");
		Screens.until("two towns", () -> found().size() == 2);
		assertEquals(List.of("Spring en"), searched);
	}

	// The one before answers after it.
	@Test
	public void theNewestSearchIsWhatShows() {
		var hang = new CountDownLatch(1);
		hangs.put("Spring", hang);
		openSheet();
		type("Spring");
		type("Springe");
		Screens.until("one town", () -> found().size() == 1);
		hang.countDown();
		Screens.settle(screen.get());
		assertEquals(List.of("Springe, Lower Saxony, Germany"), found());
	}

	@Test
	public void noTownAndNoAnswerAreSaid() {
		openSheet();
		type("Qqq");
		Screens.until("none", () -> shows(R.id.weather_status));
		assertEquals(app.getString(R.string.weather_no_town),
				text(sheet().requireView(), R.id.weather_status));
		type("Nowhere");
		String failed = app.getString(R.string.weather_search_failed);
		Screens.until("no answer", () -> failed.equals(
				text(sheet().requireView(), R.id.weather_status)));
		type("");
		assertFalse(shows(R.id.weather_status));
	}

	@Test
	public void aTurnKeepsWhatWasFound() {
		openSheet();
		type("Spring");
		Screens.until("two towns", () -> found().size() == 2);
		var turned = new Configuration(
				screen.get().getResources().getConfiguration());
		turned.orientation = Configuration.ORIENTATION_LANDSCAPE;
		screen.configurationChange(turned);
		screen.recreate();
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
		Screens.until("again", () -> found().size() == 2);
		assertFalse(shows(R.id.weather_place));
	}

	@Test
	public void anotherServerHasToBeHttps() {
		open();
		EditTextPreference server = (EditTextPreference) row("weather_server");
		assertEquals("api.open-meteo.com", server.getSummary().toString());
		assertFalse(server.callChangeListener("http://weather.example"));
		assertTrue(server.callChangeListener("https://weather.example/x"));
		server.setText("https://weather.example/x");
		idle();
		assertEquals("weather.example", server.getSummary().toString());
		assertEquals("https://weather.example/x",
				ShaderEditorApp.preferences.getWeatherServer());
		assertTrue(server.callChangeListener(""));
		server.setText("");
		assertEquals("https://api.open-meteo.com",
				ShaderEditorApp.preferences.getWeatherServer());
	}

	@Test
	public void withoutTheNetworkNothingIsOffered() {
		shadowOf(app).denyPermissions(Manifest.permission.INTERNET);
		open();
		assertFalse(row("weather").isVisible());
	}

	private static List<ProjectDiagnostic> lacks(Said.Kind kind) {
		return List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, Said.of(kind), null, 0));
	}

	private View bar() {
		return screen.get().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	@Test
	public void theOfferOpensTheSheetAndIsKnownThen() {
		open();
		var offer = new WeatherOffer(screen.get());
		assertFalse(offer.isDue(lacks(Said.Kind.WEATHER_NO_ANSWER)));
		assertTrue(offer.isDue(lacks(Said.Kind.WEATHER_NO_PLACE)));
		offer.show();
		idle();
		assertFalse("once a screen",
				offer.isDue(lacks(Said.Kind.WEATHER_NO_PLACE)));
		assertFalse(ShaderEditorApp.preferences.isWeatherKnown());
		assertEquals("Set place", ((TextView) bar()).getText().toString());
		bar().performClick();
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
		assertNotNull(sheet());
		assertTrue("taken", ShaderEditorApp.preferences.isWeatherKnown());
		open();
		assertFalse(new WeatherOffer(screen.get())
				.isDue(lacks(Said.Kind.WEATHER_NO_PLACE)));
	}

	// The process ended with the sheet open: it is back before the file is read.
	@Test
	public void broughtBackBeforeTheFileIsReadItHasThePlace() {
		keeper.setTown(SPRINGE);
		var jobs = new ArrayList<Runnable>();
		keeper = new WeatherKeeper(new File(folder.getRoot(), "weather"),
				null, null, jobs::add, System::currentTimeMillis);
		ReflectionHelpers.setStaticField(WeatherKeeper.class, "keeper", keeper);
		openSheet();
		jobs.forEach(Runnable::run);
		idle();
		assertEquals(SPRINGE, keeper.town());
		((TextView) view(R.id.weather_town)).setText("S");
		((TextView) view(R.id.weather_town)).setText("");
		idle();
		assertEquals("Springe", text(view(R.id.weather_place), R.id.town_name));
		assertTrue(shows(R.id.weather_off));
	}

	@Test
	public void spacesForAServerAreTheDefault() {
		open();
		EditTextPreference server = (EditTextPreference) row("weather_server");
		if (server.callChangeListener(" ")) {
			server.setText(" ");
		}
		idle();
		assertEquals("api.open-meteo.com",
				String.valueOf(server.getSummary()));
		assertNotNull(Address
				.root(ShaderEditorApp.preferences.getWeatherServer()));
	}

	@Test
	public void aRefusedServerIsToldWhatIsAllowed() {
		open();
		EditTextPreference server = (EditTextPreference) row("weather_server");
		assertFalse(server.callChangeListener("https://me:pw@weather.example"));
		idle();
		TextView said = screen.get().findViewById(
				com.google.android.material.R.id.snackbar_text);
		assertEquals("Only https://, without a name, password, ? or #",
				said.getText().toString());
	}

	@Test
	public void whatIsSetIsOneStopWithItsState() {
		keeper.setTown(SPRINGE);
		openSheet();
		View place = view(R.id.weather_place);
		assertTrue("its state is on a view TalkBack does not stop at",
				place.isFocusable() || ViewCompat
						.isScreenReaderFocusable(place));
	}

	private void answer(boolean allowed) {
		var asked = shadowOf(screen.get()).getLastRequestedPermission();
		assertEquals(List.of(Manifest.permission.ACCESS_COARSE_LOCATION),
				List.of(asked.requestedPermissions));
		screen.get().onRequestPermissionsResult(asked.requestCode,
				asked.requestedPermissions, new int[]{allowed
						? PackageManager.PERMISSION_GRANTED
						: PackageManager.PERMISSION_DENIED});
		idle();
	}

	@Test
	public void refusedATownIsTheOtherWay() {
		openSheet();
		assertTrue(shows(R.id.weather_phone));
		assertNull(shadowOf(screen.get()).getLastRequestedPermission());
		view(R.id.weather_phone).performClick();
		answer(false);
		assertNotNull("a town is the other way", sheet());
		assertNull(keeper.town());
		assertEquals(app.getString(R.string.weather_phone_refused),
				text(sheet().requireView(), R.id.weather_status));
	}

	@Test
	public void allowedThePhonesPlaceIsSet() {
		openSheet();
		view(R.id.weather_phone).performClick();
		answer(true);
		assertNull(sheet());
		assertTrue(keeper.town().isPhone());
		assertEquals("This phone's place",
				row("weather_place").getSummary().toString());
	}

	@Test
	public void thePhonesPlaceIsMarkedWhereItIsSet() {
		keeper.setTown(Town.PHONE);
		openSheet();
		assertFalse(shows(R.id.weather_place));
		View phone = view(R.id.weather_phone);
		assertEquals("This phone's place", text(phone, R.id.town_name));
		assertEquals(View.VISIBLE,
				phone.findViewById(R.id.town_set).getVisibility());
		assertEquals("On", String.valueOf(
				ViewCompat.getStateDescription(phone)));
		type("S");
		assertFalse(shows(R.id.weather_phone));
		type("");
		keeper.setTown(SPRINGE);
		idle();
		assertTrue(shows(R.id.weather_place));
		assertEquals(View.GONE,
				phone.findViewById(R.id.town_set).getVisibility());
	}

	// Allowed, but Location is switched off in Android.
	@Test
	public void withLocationOffTheSheetSaysSo() {
		shadowOf((LocationManager) app.getSystemService(
				Context.LOCATION_SERVICE))
				.setLocationEnabled(false);
		openSheet();
		view(R.id.weather_phone).performClick();
		answer(true);
		assertNotNull("it closes as if all were well", sheet());
		assertTrue(shows(R.id.weather_status));
	}
}
