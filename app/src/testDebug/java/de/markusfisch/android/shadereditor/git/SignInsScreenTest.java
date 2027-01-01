package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.nio.file.Files;
import java.security.UnrecoverableKeyException;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "de")
public class SignInsScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

	private Logins logins;
	private HostKeys hosts;
	private SignInsActivity activity;

	@Before
	public void stores() {
		Application app = RuntimeEnvironment.getApplication();
		app.setTheme(R.style.Theme_ShaderEditor);
		logins = Logins.in(app);
		hosts = new HostKeys(new File(SignInsFragment.userHome(app),
				"known_hosts"));
	}

	private void keepOneOfEach() throws Exception {
		logins.keep(new Login("https://github.com", "git", "secret-token"));
		logins.keep(new Login("https://git.example.org", "anna", "secret"));
		PhoneKey.of();
		hosts.check("git.example.org", hostKey());
		hosts.trust();
	}

	// An ssh host key as it comes: its kind, then the key.
	private static byte[] hostKey() {
		byte[] type = "ssh-ed25519".getBytes();
		byte[] key = new byte[4 + type.length + 4 + 32];
		key[3] = (byte) type.length;
		System.arraycopy(type, 0, key, 4, type.length);
		key[4 + type.length + 3] = 32;
		return key;
	}

	private void open() {
		activity = screens.build(SignInsActivity.class).setup().get();
	}

	@Test
	public void listsWhatIsKeptAndNoSecret() throws Exception {
		keepOneOfEach();
		open();
		until("listed", () -> texts().contains("GitHub"));
		List<String> texts = texts();
		assertTrue(texts.toString(), texts.containsAll(List.of(
				"Angemeldet bei", "git.example.org",
				"anna, Passwort oder Token",
				"SSH-Schlüssel", "Dieses Gerät", PhoneKey.of().fingerprint(),
				"Bekannte SSH-Hosts")));
		assertTrue(texts.toString(), texts.stream()
				.anyMatch(text -> text.startsWith("Token vom ")));
		assertTrue(texts.stream()
				.anyMatch(text -> text.startsWith("SHA256:")));
		assertTrue(texts.stream()
				.noneMatch(text -> text.contains("secret")));
	}

	@Test
	public void signingOutAsksAndForgetsThatHostOnly() throws Exception {
		keepOneOfEach();
		open();
		until("listed", () -> texts().contains("GitHub"));
		action("Abmelden, GitHub").performClick();
		shadowOf(Looper.getMainLooper()).idle();
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals("Abmelden?", String.valueOf(
				shadowOf(dialog).getTitle()));
		assertNotNull(logins.of("https://github.com"));
		dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until("gone", () -> action("Abmelden, GitHub") == null &&
				action("Abmelden, git.example.org") != null);
		assertNull(logins.of("https://github.com"));
		assertNotNull(logins.of("https://git.example.org"));
	}

	@Test
	public void aKeyIsDeletedOnceAskedAndAHostForgotten() throws Exception {
		keepOneOfEach();
		open();
		until("listed", () -> texts().contains("Dieses Gerät"));
		action("Löschen, SSH-Schlüssel").performClick();
		shadowOf(Looper.getMainLooper()).idle();
		AlertDialog asked = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals("Schlüssel löschen?", String.valueOf(
				shadowOf(asked).getTitle()));
		assertTrue(((TextView) asked.findViewById(android.R.id.message))
				.getText().toString().startsWith("Klonen, Pull und Push"));
		asked.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until("gone", () -> !texts().contains("Dieses Gerät") &&
				action("Vergessen, git.example.org") != null);
		assertNull(PhoneKey.kept());
		action("Vergessen, git.example.org").performClick();
		until("forgotten", () -> texts().contains("git.example.org") &&
				!texts().contains("Bekannte SSH-Hosts"));
		assertEquals(List.of(), hosts.known());
		// The sign-ins and their key stay.
		assertNotNull(logins.of("https://git.example.org"));
	}

	@Test
	@Config(qualifiers = "de-w360dp-h740dp", fontScale = 2f, sdk = 35)
	public void atTwiceTheFontEveryButtonStaysInTheScreen() throws Exception {
		keepOneOfEach();
		open();
		until("listed", () -> texts().contains("GitHub"));
		shadowOf(Looper.getMainLooper()).idle();
		ViewGroup list = activity.findViewById(R.id.git_sign_ins);
		View button = action("Vergessen, git.example.org");
		View row = (View) button.getParent();
		assertTrue(button.getWidth() > 0);
		assertTrue(button.getRight() <= row.getWidth());
		assertTrue(row.getWidth() <= list.getWidth());
		assertTrue(row.findViewById(R.id.git_row_title).getWidth() > 0);
	}

	@Test
	public void aKeyThatCannotBeReadCanBeDeleted() throws Exception {
		keepOneOfEach();
		FakeKeyStore.fault = new UnrecoverableKeyException();
		open();
		until("listed", () -> texts().contains(
				"Androids Schlüsselspeicher antwortet nicht"));
		action("Löschen, SSH-Schlüssel").performClick();
		shadowOf(Looper.getMainLooper()).idle();
		((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until("gone", () -> texts().contains("GitHub") &&
				!texts().contains("Dieses Gerät"));
		FakeKeyStore.fault = null;
		assertNull(PhoneKey.kept());
	}

	@Test
	public void theKeyIsStillAskedAboutAfterATurn() throws Exception {
		keepOneOfEach();
		ActivityController<SignInsActivity> controller =
				screens.build(SignInsActivity.class).setup();
		activity = controller.get();
		until("listed", () -> texts().contains("Dieses Gerät"));
		action("Löschen, SSH-Schlüssel").performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog first = ShadowDialog.getLatestDialog();
		controller.recreate();
		activity = controller.get();
		until("asked again", () -> ShadowDialog.getLatestDialog() != first);
		((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		until("gone", () -> texts().contains("GitHub") &&
				!texts().contains("Dieses Gerät"));
		assertNull(PhoneKey.kept());
		assertNotNull(logins.of("https://github.com"));
	}

	@Test
	public void theQuestionStaysOverATurn() throws Exception {
		keepOneOfEach();
		ActivityController<SignInsActivity> controller =
				screens.build(SignInsActivity.class).setup();
		activity = controller.get();
		until("listed", () -> texts().contains("GitHub"));
		action("Abmelden, GitHub").performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog first = ShadowDialog.getLatestDialog();
		controller.recreate();
		activity = controller.get();
		until("asked again", () -> ShadowDialog.getLatestDialog() != first &&
				ShadowDialog.getLatestDialog().isShowing());
		assertEquals("Abmelden?", String.valueOf(shadowOf(
				(AlertDialog) ShadowDialog.getLatestDialog()).getTitle()));
		assertNotNull(logins.of("https://github.com"));
	}

	@Test
	public void aLineThatIsNoKeyHidesNoHost() throws Exception {
		keepOneOfEach();
		File file = new File(SignInsFragment.userHome(
				RuntimeEnvironment.getApplication()), "known_hosts");
		List<String> lines = new ArrayList<>(Files.readAllLines(file.toPath()));
		lines.add(0, "");
		lines.add(1, "host ssh-ed25519 !!!");
		Files.write(file.toPath(), lines);
		assertEquals(1, hosts.known().size());
	}

	@Test
	public void saysSoWhereNothingIsKept() {
		open();
		until("told", () -> texts().contains("Noch nichts gespeichert."));
	}

	private View action(String spoken) {
		View list = activity.findViewById(R.id.git_sign_ins);
		return list != null ? find(list, spoken) : null;
	}

	private static View find(View view, String spoken) {
		if (view.getContentDescription() != null &&
				spoken.contentEquals(view.getContentDescription())) {
			return view;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View found = find(group.getChildAt(i), spoken);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private List<String> texts() {
		List<String> texts = new ArrayList<>();
		View list = activity.findViewById(R.id.git_sign_ins);
		if (list != null) {
			collect(list, texts);
		}
		return texts;
	}

	private static void collect(View view, List<String> into) {
		if (view instanceof TextView text &&
				view.getVisibility() == View.VISIBLE) {
			into.add(text.getText().toString());
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), into);
			}
		}
	}
}
