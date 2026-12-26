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
		assertEquals("https://xn--bcher-kva.example/a/Небо",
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
				"git@GitHub.com:/Anna/Sky/", "org-1@github.com:anna/sky",
				"ssh://git@ssh.github.com:443/anna/Sky.git",
				"git@www.github.com:anna/sky", "https://github.com/anna/sky",
				"ssh://git@github.com/anna/sky.git",
				"SSH://github.com:22/anna/sky"}) {
			Address address = Address.of(typed);
			assertEquals(typed, !typed.startsWith("https"), address.ssh());
			assertEquals(typed, "github.com/anna/sky", address.repository());
			assertEquals(typed, "GitHub", address.forge());
			assertEquals(typed, "sky", address.folder().toLowerCase());
			assertEquals(typed,
					"https://github.com/anna/sky/settings/keys/new",
					address.keyPage().toLowerCase());
		}
		assertEquals("ssh://git@github.com/anna/sky",
				Address.of("ssh://github.com/anna/sky").url());
		Address other = Address.of("ssh://anna@git.example.org:2222/~/a/sky");
		assertEquals("anna@git.example.org:2222/~/a/sky", other.repository());
		// Elsewhere a user and the case may name another repository.
		assertEquals("bob@git.example.org/Sky",
				Address.of("bob@git.example.org:Sky").repository());
		assertEquals("Sky", Address.of("git@github.com:a/Sky").folder());
		assertEquals("ssh://anna@git.example.org:2222/~/a/sky", other.url());
		assertEquals("https://git.example.org/~/a/sky", other.keyPage());
		assertEquals("git@github.com:anna/sky", Address.of(
				"https://anna@www.github.com:443/anna/sky.git").overSsh()
				.url());
	}

	// The second letter is Cyrillic.
	@Test
	public void aNameThatOnlyLooksLikeAnotherIsShownAsWhatItIs()
			throws Exception {
		for (String typed : new String[]{"g\u0456thub.com/anna/sky",
				"git@g\u0456thub.com:anna/sky",
				"ssh://git@g\u0456thub.com:22/anna/sky"}) {
			Address address = Address.of(typed);
			assertEquals("xn--gthub-n2e.com", address.host());
			assertEquals("xn--gthub-n2e.com", address.forge());
			assertTrue(address.url(),
					address.url().contains("xn--gthub-n2e.com"));
			assertTrue(Address.shown(typed), Address.shown(
					typed.startsWith("g\u0456") ? "https://" + typed : typed)
					.startsWith("xn--gthub-n2e.com"));
		}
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

	@Test
	public void whatIsNotAllTypedYetGoesNoFurther() {
		assertEquals("", Address.folderOf("https://x:ghp_secret"));
		assertEquals("sky", Address.folderOf("https://host.org/sky?token=ab"));
		assertEquals("https://x:",
				Address.toSave("https://x:secret"));
		assertEquals("https://", Address.toSave(
				"https://abcdefghij0123456789abc"));
		assertEquals("", Address.toSave("ghp_secret"));
		assertEquals("host.org/a?token=",
				Address.toSave("host.org/a?token=secret"));
		for (String kept : new String[]{"https://host.org:8443/a",
				"git@github.com:anna/sky", "ssh://git@host.org/a"}) {
			assertEquals(kept, Address.toSave(kept));
		}
		String hex = "0123456789abcdef0123456789abcdef01234567";
		assertEquals("", Address.toSave(hex + "@codeberg.org"));
		assertEquals("host.org:3000/a",
				Address.takeOut(hex + "@host.org:3000/a").text());
		assertEquals("h.org:3000/a", Address.takeOut(
				"ghp_0123456789abcdefghij@h.org:3000/a").text());
		// A port as it is typed, and a token with dots.
		assertEquals("ghp_0123@h.org:", Address.takeOutTyped(
				"ghp_0123@h.org:").text());
		assertEquals("ghp_0123@h.org:30", Address.takeOutTyped(
				"ghp_0123@h.org:30").text());
		assertEquals("h.org:3000/a", Address.takeOut(
				"glpat-ab.01.cd@h.org:3000/a").text());
		assertEquals("git@h.org:anna", Address.takeOut(
				"ghp_0123@h.org:anna").text());
		assertEquals("host.org/a?token=ab", Address.takeOutTyped(
				"host.org/a?token=ab").text());
		assertEquals("host.org/a", Address.takeOut(
				"host.org/a#access_token=ab").text());
		assertEquals("ttps://host.org/a", Address.takeOut(
				"ttps://x:secret@host.org/a").text());
		assertEquals("https:///host.org/a", Address.takeOut(
				"https:///x:secret@host.org/a").text());
		assertEquals("ssh://git@host.org/a", Address.takeOut(
				"ssh://git@host.org/a").text());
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
