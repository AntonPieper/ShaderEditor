package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.community.ShaderLink;

/**
 * What the manifest lets an intent address in, against what the app
 * takes in: the filter and ShaderLink have to be for the same pages.
 */
public class ShaderLinkManifestTest {
	private static final String ANDROID =
			"http://schemas.android.com/apk/res/android";
	private static final String PAGE =
			"https://antonpieper.github.io/shadereditor-community/shaders/";

	private static List<Element> filters(String file) throws Exception {
		var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		NodeList nodes = factory.newDocumentBuilder()
				.parse(new File(file))
				.getElementsByTagName("intent-filter");
		var list = new ArrayList<Element>();
		for (int i = 0; i < nodes.getLength(); ++i) {
			var filter = (Element) nodes.item(i);
			NodeList data = filter.getElementsByTagName("data");
			for (int j = 0; j < data.getLength(); ++j) {
				if ("https".equals(((Element) data.item(j))
						.getAttributeNS(ANDROID, "scheme"))) {
					list.add(filter);
					break;
				}
			}
		}
		return list;
	}

	private static boolean has(Element filter, String tag, String name) {
		NodeList nodes = filter.getElementsByTagName(tag);
		for (int i = 0; i < nodes.getLength(); ++i) {
			if (name.equals(((Element) nodes.item(i))
					.getAttributeNS(ANDROID, "name"))) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void theDebugAppTakesTheWebAddressOfAPageAndNothingMore()
			throws Exception {
		List<Element> filters = filters("src/debug/AndroidManifest.xml");
		assertEquals(1, filters.size());
		Element filter = filters.get(0);
		assertTrue(has(filter, "action", "android.intent.action.VIEW"));
		assertTrue(has(filter, "category", "android.intent.category.DEFAULT"));
		// What Chrome asks of an activity that an intent: address opens.
		assertTrue(has(filter, "category",
				"android.intent.category.BROWSABLE"));
		NodeList data = filter.getElementsByTagName("data");
		assertEquals(1, data.getLength());
		Element address = (Element) data.item(0);
		assertEquals("antonpieper.github.io",
				address.getAttributeNS(ANDROID, "host"));
		assertEquals(CommunityHold.HOME.getRawPath() + "shaders/",
				address.getAttributeNS(ANDROID, "pathPrefix"));
		assertEquals(CommunityHold.HOME.getHost(),
				address.getAttributeNS(ANDROID, "host"));
		// Not verified: the host has no assetlinks.json to ours.
		assertEquals("", filter.getAttributeNS(ANDROID, "autoVerify"));
	}

	@Test
	public void theAppOfTheStoreTakesNoWebAddressOfCommunity()
			throws Exception {
		assertTrue(filters("src/main/AndroidManifest.xml").isEmpty());
	}

	@Test
	public void theAddressThePagesOpenWithIsAPageOfTheSite() {
		assertEquals("AntonPieper/Aurora",
				ShaderLink.idOf(CommunityHold.HOME,
						PAGE + "AntonPieper/Aurora/"));
		assertNotNull(CommunityHold.HOME.getHost());
		assertFalse(CommunityHold.HOME.getRawPath().isEmpty());
	}
}
