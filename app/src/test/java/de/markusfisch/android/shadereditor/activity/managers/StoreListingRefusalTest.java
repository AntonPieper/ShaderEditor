package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.R;

// Why a folder was not listed is said in the reader's language.
@RunWith(RobolectricTestRunner.class)
public class StoreListingRefusalTest extends DrawerOnScreen {
	@Test
	public void aFolderThatCannotBeListedIsSaidInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Locked/main.frag", "void main() { }\n", 1);
		File folder = new File(library, "Locked");
		assertTrue(folder.setReadable(false));
		try {
			assumeTrue(folder.list() == null);
			enter("Locked");
			TextView reason = screen.findViewById(
					R.id.navigation_notice_reason);
			assertEquals("Locked lässt sich nicht auflisten",
					String.valueOf(reason.getText()));
		} finally {
			assertTrue(folder.setReadable(true));
		}
	}
}
