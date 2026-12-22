package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.net.URI;

public class ShaderLinkTest {
	private static final URI ROOT = URI.create(
			"https://antonpieper.github.io/shadereditor-community/");
	private static final String PAGE = ROOT + "shaders/";

	private static String id(String text) {
		return ShaderLink.idOf(ROOT, text);
	}

	private static void refused(String text) {
		assertNull(text, id(text));
	}

	@Test
	public void theAddressOfAPageIsItsId() {
		assertEquals("AntonPieper/Aurora", id(PAGE + "AntonPieper/Aurora/"));
		assertEquals("AntonPieper/Aurora", id(PAGE + "AntonPieper/Aurora"));
	}

	@Test
	public void whatABrowserOrAChatAddsAroundItIsOnlyWhiteSpace() {
		assertEquals("a/B", id("  " + PAGE + "a/B/\n"));
		// The host and the scheme do not care about case, the path does.
		assertEquals("a/B", id("HTTPS://ANTONPIEPER.github.io"
				+ "/shadereditor-community/shaders/a/B/"));
		refused("HTTPS://antonpieper.github.io"
				+ "/Shadereditor-community/shaders/a/B/");
	}

	@Test
	public void theNamePagesWriteIsTheNameOfTheId() {
		// FORMAT.md: "shadereditor/GLES 3" is at shaders/shadereditor/GLES%203/
		assertEquals("shadereditor/GLES 3",
				id(PAGE + "shadereditor/GLES%203/"));
		assertEquals("a/Café", id(PAGE + "a/Caf%C3%A9/"));
		assertEquals("a/Café", id(PAGE + "a/Café/"));
		// % # ~ and the dot of a name that ends in .html are folded.
		assertEquals("a/100%", id(PAGE + "a/100~25/"));
		assertEquals("a/#1", id(PAGE + "a/~231/"));
		assertEquals("a/x~y", id(PAGE + "a/x~7Ey/"));
		assertEquals("a/x.html", id(PAGE + "a/x~2Ehtml/"));
		// Escaped once more it is another name, which the list does not
		// have.
		assertEquals("a/100~25", id(PAGE + "a/100~7E25/"));
		assertEquals("a/50%25", id(PAGE + "a/50%2525/"));
	}

	@Test
	public void onlyThisSiteIsFollowed() {
		refused("http://antonpieper.github.io/shadereditor-community/"
				+ "shaders/a/b/");
		refused("https://github.io/shadereditor-community/shaders/a/b/");
		refused("https://antonpieper.github.io.evil.test/"
				+ "shadereditor-community/shaders/a/b/");
		refused("https://evil.test/antonpieper.github.io/"
				+ "shadereditor-community/shaders/a/b/");
		refused("https://antonpieper.github.io@evil.test/"
				+ "shadereditor-community/shaders/a/b/");
		refused("https://user@antonpieper.github.io/shadereditor-community/"
				+ "shaders/a/b/");
		refused("https://antonpieper.github.io:8443/shadereditor-community/"
				+ "shaders/a/b/");
		refused("https://antonpieper.github.io/other/shaders/a/b/");
		refused("https://antonpieper.github.io/shaders/a/b/");
		refused("intent://antonpieper.github.io/shadereditor-community/"
				+ "shaders/a/b/#Intent;scheme=https;end");
		refused("javascript:alert(1)//antonpieper.github.io/"
				+ "shadereditor-community/shaders/a/b/");
		refused("file:///shadereditor-community/shaders/a/b/");
		refused("content://antonpieper.github.io/shadereditor-community/"
				+ "shaders/a/b/");
	}

	@Test
	public void nothingBeyondTheAddressIsFollowed() {
		refused(PAGE + "a/b/?next=https://evil.test/");
		refused(PAGE + "a/b/?");
		refused(PAGE + "a/b/#run");
		refused(PAGE + "a/b/index.html");
		refused(PAGE + "a/b/extra/");
		refused(PAGE + "a/b//");
		refused(PAGE + "a/");
		refused(PAGE + "a");
		refused(PAGE);
		refused(ROOT.toString());
		refused(PAGE + "a/b/c/d");
	}

	@Test
	public void aTextThatIsMoreThanTheAddressIsNone() {
		refused("look at " + PAGE + "a/b/");
		refused(PAGE + "a/b/ and more");
		refused(PAGE + "a/b/ " + PAGE + "c/d/");
		refused(PAGE + "a/b/\n" + PAGE + "c/d/");
		refused("");
		refused("   ");
		refused(null);
		refused("void main() {}");
	}

	@Test
	public void noWayOutOfTheFolderOfShaders() {
		refused(PAGE + "a/../b/");
		refused(PAGE + "../a/b/");
		refused(PAGE + "a/%2e%2e/");
		refused(PAGE + "a/%2E%2E");
		refused(PAGE + "a/./");
		refused(PAGE + "a/.hidden/");
		refused(PAGE + "a/%2Ehidden/");
		refused(PAGE + "a/b%2Fc/");
		refused(PAGE + "a%2Fb/c/");
		refused(PAGE + "a/b%5Cc/");
		refused(PAGE + "a/b\\c/");
		refused(PAGE + "a/%2F../");
	}

	@Test
	public void anAuthorIsWhatTheListCallsOne() {
		assertEquals("a-b/c", id(PAGE + "a-b/c/"));
		assertEquals("A1/c", id(PAGE + "A1/c/"));
		refused(PAGE + "-a/c/");
		refused(PAGE + "a-/c/");
		refused(PAGE + "a_b/c/");
		refused(PAGE + "a%20b/c/");
		refused(PAGE + "x".repeat(40) + "/c/");
		assertEquals("x".repeat(39) + "/c", id(PAGE + "x".repeat(39) + "/c/"));
		refused(PAGE + "%C3%A4/c/");
		refused(PAGE + "~41/c/");
		refused(PAGE + "/c/");
	}

	@Test
	public void nothingThatIsHiddenInANameIsAName() {
		refused(PAGE + "a/%00/");
		refused(PAGE + "a/b%00c/");
		refused(PAGE + "a/b%0Ac/");
		refused(PAGE + "a/b%0D%0Ac/");
		refused(PAGE + "a/%E2%80%AEevil/");
		refused(PAGE + "a/%E2%80%8Fb/");
		refused(PAGE + "a/%E2%81%A6b/");
		refused(PAGE + "a/%20b/");
		refused(PAGE + "a/b%20/");
		refused(PAGE + "a/%20/");
		refused(PAGE + "a/%0B/");
	}

	@Test
	public void brokenEscapesAndEncodingsAreNone() {
		refused(PAGE + "a/%/");
		refused(PAGE + "a/%4/");
		refused(PAGE + "a/%zz/");
		refused(PAGE + "a/%FF/");
		refused(PAGE + "a/%C3/");
		refused(PAGE + "a/%C0%AF/");
		refused(PAGE + "a/%ED%A0%80/");
		// A "~" the pages never wrote.
		refused(PAGE + "a/~/");
		refused(PAGE + "a/~4/");
		refused(PAGE + "a/~41/");
		refused(PAGE + "a/~2e/");
		refused(PAGE + "a/~7e/");
	}

	@Test
	public void anIdIsAsLongAsTheFormatLetsItBe() {
		String name = "n".repeat(Index.ID - "a/".length());
		assertEquals("a/" + name, id(PAGE + "a/" + name + "/"));
		refused(PAGE + "a/" + name + "n/");
		refused(PAGE + "a/" + "n".repeat(5000) + "/");
	}
}
