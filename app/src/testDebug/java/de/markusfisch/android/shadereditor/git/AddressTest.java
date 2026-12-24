package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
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
		assertEquals("github.com/anna/sky",
				Address.shown("git@github.com:anna/sky.git"));
		assertEquals("git.example.org:2222/sky",
				Address.shown("ssh://anna@git.example.org:2222/sky.git"));
		assertEquals("", Address.folderOf("github.com"));
		assertEquals("sky", Address.folderOf("git@github.com:anna/sky.git"));
	}

	// Whatever way it is written, a repository has one key.
	@Test
	public void namesARepositoryTheSameHoweverItIsWritten() throws Exception {
		for (String typed : new String[]{"git@github.com:anna/sky.git",
				"git@GitHub.com:/anna/sky/", "org-1@github.com:anna/sky",
				"ssh://git@github.com/anna/sky.git",
				"SSH://github.com:22/anna/sky"}) {
			Address address = Address.of(typed);
			assertTrue(typed, address.ssh());
			assertEquals(typed, "github.com/anna/sky", address.repository());
			assertEquals(typed, "sky", address.folder());
			assertEquals(typed,
					"https://github.com/anna/sky/settings/keys/new",
					address.keyPage());
		}
		assertEquals("ssh://git@github.com/anna/sky",
				Address.of("ssh://github.com/anna/sky").url());
		Address other = Address.of("ssh://anna@git.example.org:2222/~/a/sky");
		assertEquals("git.example.org:2222/~/a/sky", other.repository());
		assertEquals("ssh://anna@git.example.org:2222/~/a/sky", other.url());
		assertEquals("https://git.example.org/~/a/sky", other.keyPage());
		assertEquals("git@github.com:anna/sky", Address.of(
				"https://anna@github.com:443/anna/sky.git").overSsh().url());
	}

	@Test
	public void saysWhatIsNoAddressAndWhatNeitherWayTakes() {
		refused(Address.Problem.OTHER_SCHEME, "git://github.com/anna/sky",
				"file:///sky", "http://github.com/anna/sky");
		refused(Address.Problem.NOT_AN_ADDRESS, "sky", "github.com",
				"github.com/", "my repository/sky", "github.com/a b",
				"https://", "github.com/a/b?tab=1", "https:///a/b", "../a",
				"git@github.com:", "git@github.com:a b/c",
				"git@sky:anna/sky", "ssh://anna:secret@github.com/anna/sky");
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
