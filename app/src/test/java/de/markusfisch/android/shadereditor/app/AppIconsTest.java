package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class AppIconsTest {
	private static final String ANDROID =
			"http://schemas.android.com/apk/res/android";
	private static final List<String> NAMES = List.of("a", "b", "c", "d");

	private static List<Element> aliases() throws Exception {
		var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		NodeList nodes = factory.newDocumentBuilder()
				.parse(new File("src/main/AndroidManifest.xml"))
				.getElementsByTagName("activity-alias");
		var list = new ArrayList<Element>();
		for (int i = 0; i < nodes.getLength(); ++i) {
			list.add((Element) nodes.item(i));
		}
		return list;
	}

	private static String attr(Element e, String name) {
		return e.getAttributeNS(ANDROID, name);
	}

	private static boolean has(Element alias, String tag, String name) {
		NodeList nodes = alias.getElementsByTagName(tag);
		for (int i = 0; i < nodes.getLength(); ++i) {
			if (attr((Element) nodes.item(i), "name").equals(name)) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void everyAliasIsAnIconWithAnAppLauncherEntry() throws Exception {
		assertTrue(aliases().size() > 1);
		for (Element alias : aliases()) {
			String name = attr(alias, "name");
			assertTrue(name, has(alias, "meta-data", AppIcons.NAME));
			assertTrue(name, !attr(alias, "icon").isEmpty());
			assertTrue(name, has(alias, "category",
					"android.intent.category.LAUNCHER"));
			assertEquals(name, "true", attr(alias, "exported"));
		}
	}

	@Test
	public void exactlyOneEntryIsEnabledAsDeliveredAndItKeepsTheOldName()
			throws Exception {
		var enabled = new ArrayList<String>();
		for (Element alias : aliases()) {
			if (!attr(alias, "enabled").equals("false")) {
				enabled.add(attr(alias, "name"));
			}
		}
		assertEquals(List.of(".activity.SplashActivity"), enabled);
	}

	private static List<String> apply(List<String> enabled,
			Map<String, Boolean> settings, boolean[] neverNone) {
		var state = new ArrayList<>(enabled);
		for (var setting : settings.entrySet()) {
			if (setting.getValue()) {
				if (!state.contains(setting.getKey())) {
					state.add(setting.getKey());
				}
			} else {
				state.remove(setting.getKey());
			}
			neverNone[0] &= !state.isEmpty();
		}
		return state;
	}

	@Test
	public void aChoiceLeavesOnlyTheTargetFromAnyStateBefore() {
		for (String to : NAMES) {
			// every non-empty set of enabled entries, as a kill leaves them
			for (int bits = 1; bits < 1 << NAMES.size(); ++bits) {
				var before = new ArrayList<String>();
				for (int i = 0; i < NAMES.size(); ++i) {
					if ((bits >> i & 1) != 0) {
						before.add(NAMES.get(i));
					}
				}
				var never = new boolean[]{true};
				var after = apply(before, AppIcons.settings(NAMES, to), never);
				assertEquals(List.of(to), after);
				assertTrue(before + " to " + to, never[0]);
			}
		}
	}

	@Test
	public void theTargetIsEnabledBeforeAnyEntryIsDisabled() {
		var settings = AppIcons.settings(NAMES, "c").entrySet().iterator();
		assertEquals("c", settings.next().getKey());
		while (settings.hasNext()) {
			assertEquals(false, settings.next().getValue());
		}
	}
}
