package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;

import de.markusfisch.android.shadereditor.R;

// The line under the path in Community, and its sign.
public class CommunityLineTest {
	@Test
	public void whatIsOnThePhoneIsNotCalledOnline() {
		assertEquals(R.string.nav_community_line_kept,
				OtherShaders.communityLine(true, false));
		assertEquals(R.string.nav_community_line_kept,
				OtherShaders.communityLine(true, true));
		assertEquals(R.string.nav_community_line,
				OtherShaders.communityLine(false, false));
		assertEquals(R.string.nav_community_line_offline,
				OtherShaders.communityLine(false, true));
	}

	@Test
	public void theSignStandsApartFromTheLine() throws Exception {
		var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		NodeList texts = factory.newDocumentBuilder()
				.parse(new File("src/main/res/layout/navigation_path.xml"))
				.getElementsByTagName("TextView");
		assertFalse(((Element) texts.item(0))
				.getAttribute("android:drawablePadding").isEmpty());
	}
}
