package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/** The manifest is the list of icons; each has what it needs. */
public class AppIconsTest {
	private static final String ANDROID =
			"http://schemas.android.com/apk/res/android";
	private static final File RES = new File("src/main/res");
	private static final String[] LANGUAGES = {
			"values", "values-ru", "values-uk", "values-zh", "values-zh-rTW"};
	private static final String[] DENSITIES = {
			"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
	// Home screens of older versions point to the first.
	private static final List<String> RELEASED = List.of(
			".activity.SplashActivity", ".activity.IconCall",
			".activity.IconFold", ".activity.IconClassic");

	private static Element manifest() throws Exception {
		var factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		return factory.newDocumentBuilder()
				.parse(new File("src/main/AndroidManifest.xml"))
				.getDocumentElement();
	}

	private static List<Element> elements(Element root, String tag) {
		NodeList nodes = root.getElementsByTagName(tag);
		var list = new ArrayList<Element>();
		for (int i = 0; i < nodes.getLength(); ++i) {
			list.add((Element) nodes.item(i));
		}
		return list;
	}

	private static String attr(Element e, String name) {
		return e.getAttributeNS(ANDROID, name);
	}

	private static boolean isLauncher(Element component) {
		for (Element category : elements(component, "category")) {
			if (attr(category, "name").equals(
					"android.intent.category.LAUNCHER")) {
				return true;
			}
		}
		return false;
	}

	private static List<Element> icons() throws Exception {
		var icons = new ArrayList<Element>();
		for (Element alias : elements(manifest(), "activity-alias")) {
			for (Element data : elements(alias, "meta-data")) {
				if (attr(data, "name").equals(AppIcons.NAME)) {
					icons.add(alias);
				}
			}
		}
		return icons;
	}

	private static String resource(String reference) {
		return reference.substring(reference.indexOf('/') + 1);
	}

	private static boolean exists(String folderPrefix, String name) {
		File[] folders = RES.listFiles(
				f -> f.getName().startsWith(folderPrefix));
		assertNotNull(folders);
		for (File folder : folders) {
			File[] files = folder.listFiles(
					f -> f.getName().replaceFirst("\\.[a-z]+$", "")
							.equals(name));
			if (files != null && files.length > 0) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void everyReleasedIconIsStillThere() throws Exception {
		var names = new ArrayList<String>();
		for (Element icon : icons()) {
			names.add(attr(icon, "name"));
		}
		assertEquals(RELEASED, names);
	}

	@Test
	public void everyIconIsALauncherEntryOfTheStartActivity() throws Exception {
		for (Element icon : icons()) {
			String name = attr(icon, "name");
			assertTrue(name, isLauncher(icon));
			assertEquals(name, ".activity.StartActivity",
					attr(icon, "targetActivity"));
			assertEquals(name, "true", attr(icon, "exported"));
		}
	}

	@Test
	public void exactlyOneEntryIsEnabledByDefaultAndItIsTheOldName()
			throws Exception {
		var enabled = new ArrayList<String>();
		for (Element icon : icons()) {
			if (!attr(icon, "enabled").equals("false")) {
				enabled.add(attr(icon, "name"));
			}
		}
		assertEquals(List.of(".activity.SplashActivity"), enabled);
	}

	@Test
	public void noOtherComponentIsALauncherEntry() throws Exception {
		assertEquals(elements(manifest(), "activity-alias").size(),
				icons().size());
		for (String tag : new String[]{"activity", "activity-alias"}) {
			for (Element component : elements(manifest(), tag)) {
				if (attr(component, "name").equals(
						".activity.SplashActivity")) {
					continue;
				}
				boolean icon = tag.equals("activity-alias");
				assertEquals(attr(component, "name"), icon,
						isLauncher(component));
			}
		}
	}

	@Test
	public void theApplicationIconIsTheDefaultIcon() throws Exception {
		Element application = elements(manifest(), "application").get(0);
		assertEquals(attr(icons().get(0), "icon"), attr(application, "icon"));
	}

	@Test
	public void everyIconHasItsLayersItsPicturesAndItsName() throws Exception {
		for (Element icon : icons()) {
			String id = attr(icon, "name");
			String mipmap = resource(attr(icon, "icon"));

			// Android 8 and later: the three layers of the adaptive icon.
			File adaptive = new File(RES,
					"mipmap-anydpi-v26/" + mipmap + ".xml");
			assertTrue(adaptive + " is missing", adaptive.isFile());
			String xml = Files.readString(adaptive.toPath());
			for (String layer : new String[]{"background", "foreground",
					"monochrome"}) {
				Matcher m = Pattern.compile("<" + layer
						+ " android:drawable=\"@drawable/(\\w+)\"/>")
						.matcher(xml);
				assertTrue(id + " has no " + layer, m.find());
				assertTrue(id + ": " + m.group(1) + " is missing",
						exists("drawable", m.group(1)));
			}

			// Android 6 and 7: a picture for each density.
			for (String density : DENSITIES) {
				assertTrue(id + " has no picture for " + density,
						exists("mipmap-" + density, mipmap));
			}

			// Its name, in every language.
			String name = null;
			for (Element data : elements(icon, "meta-data")) {
				name = resource(attr(data, "resource"));
			}
			assertNotNull(name);
			for (String language : LANGUAGES) {
				String strings = Files.readString(new File(RES,
						language + "/strings.xml").toPath());
				assertTrue(id + " has no name in " + language,
						strings.contains("<string name=\"" + name + "\">"));
			}
		}
	}

	@Test
	public void theNamesDifferSoTheyCanBeTold() throws Exception {
		var seen = new ArrayList<String>();
		for (Element icon : icons()) {
			String mipmap = attr(icon, "icon");
			assertFalse(mipmap, seen.contains(mipmap));
			seen.add(mipmap);
		}
	}
}
