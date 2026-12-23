package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

public class AddressTest {
	@Test
	public void takesAnAddressWithOrWithoutSchemeAndEnding() throws Exception {
		for (String typed : new String[]{"github.com/anna/sky",
				" https://github.com/anna/sky.git/ ",
				"HTTPS://GitHub.com/anna/sky"}) {
			Address address = Address.of(typed);
			assertEquals(typed, "sky", address.folder());
			assertEquals(typed, "github.com", address.host());
		}
		assertEquals("https://github.com/anna/sky",
				Address.of("github.com/anna/sky/").url());
		assertEquals("https://bücher.example/a/Небо",
				Address.of("bücher.example/a/Небо").url());
		assertEquals("github.com/anna/sky",
				Address.shown("https://anna@github.com/anna/sky.git"));
		assertEquals("", Address.folderOf("github.com"));
		assertEquals("sky", Address.folderOf("git@github.com:anna/sky.git"));
	}

	@Test
	public void saysWhatIsNoAddressAndWhatIsNotHttps() {
		refused(Address.Problem.NOT_HTTPS, "git@github.com:anna/sky.git",
				"ssh://git@github.com/anna/sky", "http://github.com/anna/sky");
		refused(Address.Problem.NOT_AN_ADDRESS, "sky", "github.com",
				"github.com/", "my repository/sky", "github.com/a b",
				"https://", "github.com/a/b?tab=1", "https:///a/b", "../a");
	}

	private static void refused(Address.Problem problem, String... typed) {
		for (String text : typed) {
			try {
				Address.of(text);
				fail(text);
			} catch (Address.Refused e) {
				assertEquals(text, problem, e.problem);
			}
		}
	}
}
