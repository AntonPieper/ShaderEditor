package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Google Play offers the app only to devices with every feature it
 * requires, and requires some without being told: those its permissions
 * imply, and a touchscreen. A laptop may have none of them.
 * https://developer.android.com/guide/topics/manifest/uses-feature-element
 */
public class FeaturesManifestTest {
	private static final String ANDROID =
			"http://schemas.android.com/apk/res/android";
	// Of the permissions that the page lists, those that are ours, and
	// any of the same kind that may come.
	private static final Map<String, List<String>> IMPLIED = Map.of(
			"CAMERA", List.of("camera", "camera.autofocus"),
			"RECORD_AUDIO", List.of("microphone"),
			"ACCESS_COARSE_LOCATION", List.of("location"),
			"ACCESS_FINE_LOCATION", List.of("location", "location.gps"));

	private static List<Element> tags(String manifest, String tag)
			throws Exception {
		var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		NodeList nodes = factory.newDocumentBuilder()
				.parse(new File("src/" + manifest + "/AndroidManifest.xml"))
				.getElementsByTagName(tag);
		var list = new ArrayList<Element>();
		for (int i = 0; i < nodes.getLength(); ++i) {
			list.add((Element) nodes.item(i));
		}
		return list;
	}

	@Test
	public void noDeviceIsShutOutByWhatItLacks() throws Exception {
		for (String build : List.of("main", "debug")) {
			var optional = new ArrayList<String>();
			var needed = new ArrayList<String>();
			needed.add("android.hardware.touchscreen");
			// The debug build has the release's manifest too.
			for (String manifest : List.of("main", build)) {
				for (Element feature : tags(manifest, "uses-feature")) {
					if ("false".equals(
							feature.getAttributeNS(ANDROID, "required"))) {
						optional.add(feature.getAttributeNS(ANDROID, "name"));
					}
				}
				for (Element use : tags(manifest, "uses-permission")) {
					String name = use.getAttributeNS(ANDROID, "name")
							.replace("android.permission.", "");
					for (String feature : IMPLIED.getOrDefault(
							name, List.of())) {
						needed.add("android.hardware." + feature);
					}
				}
			}
			for (String feature : needed) {
				assertTrue(build + " requires " + feature,
						optional.contains(feature));
			}
		}
	}
}
