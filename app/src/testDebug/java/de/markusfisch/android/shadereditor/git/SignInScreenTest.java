package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import android.content.res.Configuration;
import android.text.InputType;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputLayout;

import org.robolectric.RuntimeEnvironment;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class SignInScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	private boolean opened;
	private Level shown;
	private File served;
	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private Projects projects;
	private DrawerGit first;

	@Before
	public void open() throws Exception {
		// First, or JGit keeps the configuration of who runs the test.
		FS.DETECTED.setUserHome(temporary.getRoot());
		served = temporary.newFolder("served");
		File source = temporary.newFolder("source");
		try (Git git = Git.init().setDirectory(source).call()) {
			commit(source, "a.frag");
		}
		Git.cloneRepository().setBare(true).setURI(source.toURI().toString())
				.setDirectory(new File(served, "sky.git")).call().close();
		screen(null);
		projects = new Projects(activity);
		first = attach(activity, projects);
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until("the library", () -> opened);
	}

	@After
	public void forget() {
		EndedProcess.end();
	}

	@Test
	public void gitHubIsAskedForATokenAloneAndOpensItsFormFilledIn()
			throws Exception {
		ask(Repo.Problem.SIGN_IN, R.string.git_clone, null);
		assertEquals("Sign in", title());
		assertEquals("anna/sky is private or does not exist. Create a token " +
				"at GitHub, choose sky there and paste it here.", how());
		assertEquals(View.GONE,
				find(R.id.git_sign_in_user_layout).getVisibility());
		EditText secret = find(R.id.git_sign_in_secret);
		assertEquals(InputType.TYPE_CLASS_TEXT |
				InputType.TYPE_TEXT_VARIATION_PASSWORD, secret.getInputType());
		assertEquals(View.IMPORTANT_FOR_AUTOFILL_YES,
				secret.getImportantForAutofill());
		assertEquals("password", secret.getAutofillHints()[0]);
		assertFalse(confirm().isEnabled());
		assertEquals("Clone", ((TextView) confirm()).getText().toString());
		this.<TextView>find(R.id.git_sign_in_page).performClick();
		assertEquals("https://github.com/settings/personal-access-tokens/new" +
				"?name=ShaderEditor&target_name=anna&expires_in=366" +
				"&contents=write", shadowOf(activity).getNextStartedActivity()
				.getDataString());
		secret.setText("tok");
		assertTrue(confirm().isEnabled());

		// A turn keeps what was typed.
		first.destroy();
		attach(activity, projects);
		until("shown again", () -> dialog().isShowing());
		assertEquals("tok", this.<EditText>find(R.id.git_sign_in_secret)
				.getText().toString());
		// And saves none of it.
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		assertFalse(dump(state), dump(state).contains("tok"));
	}

	@Test
	public void theStatesOfATokenGitHubTookOrDidNot() throws Exception {
		ask(Repo.Problem.REFUSED, R.string.git_clone,
				new Login(null, "x", "bad"));
		assertEquals("GitHub does not take this token", error());
		assertEquals("bad", this.<EditText>find(R.id.git_sign_in_secret)
				.getText().toString());
		cancel();

		ask(Repo.Problem.EXPIRED, R.string.git_pull, null);
		assertEquals("GitHub does not take your token any more. It has " +
				"expired or was deleted.", problem());
		assertEquals(View.GONE, find(R.id.git_sign_in_how).getVisibility());
		assertEquals("Renew the token at GitHub",
				text(R.id.git_sign_in_page));
		assertEquals("New token", this.<TextInputLayout>find(
				R.id.git_sign_in_secret_layout).getHint().toString());
		cancel();

		ask(Repo.Problem.MAY_NOT_WRITE, R.string.git_push, null);
		assertEquals("No push", title());
		assertEquals("Your token may not write to anna/sky, or was not given " +
				"it.", problem());
		assertTrue(how(), how().startsWith("At GitHub, add the repository"));
		assertEquals("Change the token at GitHub", text(R.id.git_sign_in_page));
		assertEquals(View.GONE, find(R.id.git_sign_in_secret_layout)
				.getVisibility());
		assertTrue(confirm().isEnabled());
		this.<View>find(R.id.git_sign_in_other).performClick();
		until("a field", () -> dialog().isShowing() && find(
				R.id.git_sign_in_secret_layout).getVisibility() ==
				View.VISIBLE);
		assertEquals("Sign in", title());
		assertEquals("Create a token at GitHub, choose sky there and paste " +
				"it here.", how());
		assertFalse(confirm().isEnabled());
		cancel();

		ask(Repo.Problem.NOT_FOR_REPOSITORY, R.string.git_clone, null);
		assertEquals("No access", title());
		assertEquals("Your token does not cover anna/sky, or the repository " +
				"does not exist.", problem());
		assertEquals("Add sky to your token at GitHub. Nothing needs to be " +
				"entered here afterwards.", how());
		cancel();

		ask(Repo.Problem.SIGN_IN, R.string.git_push, null);
		assertEquals("To push, GitHub needs a sign-in. Create a token there, " +
				"choose sky and paste it here.", how());
	}

	// The title has no room for it, and a password goes there.
	@Test
	public void whereverSomethingIsTypedTheTextNamesTheWholeHost() {
		String host = "git.a-very-long-name-of-a-host.example.org:8443";
		String url = "https://" + host + "/anna/sky";
		for (Repo.Problem problem : List.of(Repo.Problem.SIGN_IN,
				Repo.Problem.REFUSED, Repo.Problem.EXPIRED,
				Repo.Problem.MAY_NOT_WRITE,
				Repo.Problem.NOT_FOR_REPOSITORY)) {
			for (int go : new int[]{R.string.git_clone, R.string.git_push}) {
				ask(url, problem, go, null);
				if (find(R.id.git_sign_in_other).getVisibility() ==
						View.VISIBLE) {
					find(R.id.git_sign_in_other).performClick();
					until("a field", () -> find(R.id.git_sign_in_secret_layout)
							.getVisibility() == View.VISIBLE);
				}
				String text = "";
				for (int id : new int[]{R.id.git_sign_in_how,
						R.id.git_sign_in_problem}) {
					text += find(id).getVisibility() == View.VISIBLE
							? text(id) : "";
				}
				assertTrue(problem + ": " + text, text.contains(host));
				cancel();
			}
		}
	}

	@Test
	public void aTokenTypedAsTheNameIsNotSaved() {
		ask("https://git.example.org/anna/sky", Repo.Problem.SIGN_IN,
				R.string.git_clone, null);
		fill("glpat-1234567890abcdef", "hunter2");
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		assertFalse(dump(state), dump(state).contains("1234567890"));
		assertFalse(dump(state), dump(state).contains("hunter2"));
	}

	// Another app may have deleted it meanwhile.
	@Test
	public void nothingIsAskedForARepositoryThatIsGone() throws Exception {
		File sea = new File(first.library, "sea");
		Git.init().setDirectory(sea).call().close();
		PullMessage.Again push = PullMessage.Again.of(pushOf("sea"));
		Https https = Https.of("https://github.com/anna/sea", first.logins,
				null);
		AccessScreen.ask(new Repo.Failure(Repo.Problem.SIGN_IN, null, https),
				push.go(), null, push);
		until("asked", () -> dialog() != null && dialog().isShowing());
		Repo.delete(sea);
		endTheProcess("nothing typed");
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(AccessScreen.asks());
	}

	private static Bundle pushOf(String path) {
		Bundle saved = new Bundle();
		saved.putString("path", path);
		saved.putString("task", "PUSH");
		return saved;
	}

	// The form saves an address only up to what may be a token.
	@Test
	public void aCloneGoesOnWithTheWholeAddress() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good_1234567890abcdef", "rw");
			assertTrue(new File(served, "sky.git").renameTo(
					new File(served, "gho_st.git")));
			type(server.url("gho_st.git"));
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			endTheProcess("good_1234567890abcdef");
			until("asked again", () -> dialog().isShowing() &&
					find(R.id.git_sign_in_secret) != null);
			fill("anna", "good_1234567890abcdef");
			confirm().performClick();
			until("the clone shown", () -> shown != null);
			assertEquals("gho_st", shown.path());
		}
	}

	// Android may end the app while a token is made in the browser.
	@Test
	public void theQuestionAboutAPushOutlivesTheProcess() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good_1234567890abcdef", "rw");
			File sea = new File(first.library, "sea");
			try (Git git = Git.init().setDirectory(sea).call()) {
				git.getRepository().getConfig().setString("remote", "origin",
						"url", server.url("sky.git"));
				git.getRepository().getConfig().save();
			}
			commit(sea, "b.frag");
			// Somebody else's history there would be asked about first.
			Repo.delete(new File(served, "sky.git"));
			Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
					.call().close();
			first.pull.push("sea");
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			fill("anna", "good_1234567890abcdef");

			endTheProcess("good_1234567890abcdef");

			until("asked again", () -> dialog().isShowing() &&
					find(R.id.git_sign_in_secret) != null);
			assertEquals("Sign in", title());
			assertEquals("anna", text(R.id.git_sign_in_user));
			assertEquals("", text(R.id.git_sign_in_secret));
			assertEquals("Push", ((TextView) confirm()).getText().toString());
			assertFalse(confirm().isEnabled());
			fill("anna", "good_1234567890abcdef");
			confirm().performClick();
			until("pushed", () -> told().startsWith("Pushed"));
		}
	}

	@Test
	public void theQuestionAboutACloneOutlivesTheProcess() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good_1234567890abcdef", "rw");
			type(server.url("sky.git"));
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			fill("anna", "good_1234567890abcdef");

			endTheProcess("good_1234567890abcdef");

			until("asked again", () -> dialog().isShowing() &&
					find(R.id.git_sign_in_secret) != null);
			assertEquals("Clone", ((TextView) confirm()).getText().toString());
			assertEquals("", text(R.id.git_sign_in_secret));
			fill("anna", "good_1234567890abcdef");
			confirm().performClick();
			until("the clone shown", () -> shown != null);
		}
	}

	// Save what Android saves, which may not hold the secret, and start anew.
	private void endTheProcess(String secret) throws Exception {
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		assertFalse(dump(state), dump(state).contains(secret));
		first.destroy();
		EndedProcess.end();
		screen(state);
		first = attach(activity, projects);
	}

	// The whole way of a private repository of a host of its own.
	@Test
	public void aNameAndPasswordAreAskedForAndTheCloneGoesOn()
			throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good", "rw");
			type(server.url("sky.git"));
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			assertEquals("Sign in", title());
			assertEquals(address(server) + "/sky is private or does not exist.",
					how());
			assertEquals(View.VISIBLE,
					find(R.id.git_sign_in_user_layout).getVisibility());
			fill("anna", "bad");
			confirm().performClick();
			until("refused", () -> find(R.id.git_sign_in_secret) != null &&
					!error().isEmpty());
			assertEquals(address(server) + " does not take this password or token",
					error());
			assertEquals("bad", this.<EditText>find(R.id.git_sign_in_secret)
					.getText().toString());
			fill("anna", "good");
			confirm().performClick();
			until("the clone shown", () -> shown != null);
			assertEquals("good", first.logins.of(
					Login.originOf(server.url("sky.git"))).secret);
		}
	}

	// Pasted or typed, a token never stands in the field.
	@Test
	public void aTokenInTheAddressGoesTheWayOfATypedOne() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good_1234567890abcdef", "rw");
			String url = server.url("sky.git");
			String with = url.replace("//", "//good_1234567890abcdef@");
			Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
			first.addClone(menu);
			menu.performIdentifierAction(R.string.git_clone_more, 0);
			EditText address = find(R.id.git_address);
			List<String> seen = new ArrayList<>();
			address.addTextChangedListener(watch(() -> seen.add(
					address.getText().toString())));
			address.getText().replace(0, 0, with);
			assertEquals(url, address.getText().toString());
			assertFalse(seen.toString(),
					seen.toString().contains("good_1234567890abcdef"));
			// Letter by letter it goes once it is one.
			address.setText("");
			for (char c : with.toCharArray()) {
				address.append(String.valueOf(c));
			}
			assertEquals(url, address.getText().toString());
			Bundle state = new Bundle();
			controller.saveInstanceState(state);
			assertFalse(dump(state), dump(state).contains("good_1234"));
			until("OK enabled", () -> confirm().isEnabled());
			confirm().performClick();
			until("the clone shown", () -> shown != null);
			assertFalse(new String(Files.readAllBytes(new File(first.library,
					"sky/.git/config").toPath())).contains("good_"));
		}
	}

	@Test
	public void aPushAsksForATokenAndOffersTheKey() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good", "rw");
			File sea = new File(first.library, "sea");
			Repo.delete(sea);
			try (Git git = Git.init().setDirectory(sea).call()) {
				git.getRepository().getConfig().setString("remote", "origin",
						"url", server.url("sky.git"));
				git.getRepository().getConfig().save();
			}
			commit(sea, "a.frag");
			first.pull.push("sea");
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			assertTrue(how(), how().startsWith("To push, " + address(server) + " needs"));
			assertEquals("Push", ((TextView) confirm()).getText().toString());
			this.<View>find(R.id.git_sign_in_key).performClick();
			until("the key's page", () -> find(R.id.git_key) != null);
			cancel();
			// Nothing was written: the next push asks for a token again.
			try (Git git = Git.open(sea)) {
				assertNull(git.getRepository().getConfig()
						.getString("remote", "origin", "pushurl"));
			}
			first.pull.push("sea");
			until("asked", () -> dialog().isShowing() &&
					find(R.id.git_sign_in_secret) != null);
		}
	}

	// As Bitbucket writes them.
	@Test
	public void aNameInTheAddressIsFilledIn() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good", "rw");
			type(server.url("sky.git").replace("//", "//anna@"));
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			assertEquals("anna", text(R.id.git_sign_in_user));
		}
	}

	// What was typed for one host is not taken along to another.
	@Test
	public void aTokenStaysWithTheHostItWasTypedFor() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good", "rw");
			type("https://x:good@git.example.invalid/sky");
			confirm().performClick();
			until("not reached", () -> find(R.id.git_address) != null &&
					find(R.id.git_problem).getVisibility() == View.VISIBLE);
			this.<TextView>find(R.id.git_address)
					.setText(server.url("sky.git"));
			until("OK enabled", () -> confirm().isEnabled());
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			assertEquals(List.of(), server.came);
		}
	}

	@Test
	public void aTokenTypedLetterByLetterStaysWithTheHostTypedAfterIt()
			throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			server.tokens.put("good", "rw");
			Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
			first.addClone(menu);
			menu.performIdentifierAction(R.string.git_clone_more, 0);
			EditText address = find(R.id.git_address);
			for (char c : "https://x:good@git.example.invalid/sky"
					.toCharArray()) {
				address.getText().append(c);
				Bundle state = new Bundle();
				controller.saveInstanceState(state);
				assertFalse(dump(state), dump(state).contains("goo"));
			}
			address.setText(server.url("sky.git"));
			until("OK enabled", () -> confirm().isEnabled());
			confirm().performClick();
			until("asked", () -> find(R.id.git_sign_in_secret) != null);
			assertEquals(List.of(), server.came);
		}
	}

	@Test
	public void aNameTypedWithoutASchemeIsKept() throws Exception {
		try (GitServer server = new GitServer(served, true)) {
			Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
			first.addClone(menu);
			menu.performIdentifierAction(R.string.git_clone_more, 0);
			EditText address = find(R.id.git_address);
			for (char c : "anna:good@".toCharArray()) {
				address.getText().append(c);
			}
			address.getText().append(server.url("sky.git").substring(8));
			server.tokens.put("good", "rw");
			until("OK enabled", () -> confirm().isEnabled());
			confirm().performClick();
			until("the clone shown", () -> shown != null);
			assertEquals("good", server.came.get(0));
		}
	}


	@Test
	@Config(qualifiers = "de-w360dp-h740dp", fontScale = 2f, sdk = 35)
	public void atTwiceTheFontBothButtonsStayInView() throws Exception {
		ask(Repo.Problem.SIGN_IN, R.string.git_clone, null);
		View window = dialog().getWindow().getDecorView();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(confirm().getHeight() > 0);
		int[] at = new int[2];
		confirm().getLocationInWindow(at);
		assertTrue(at[1] + confirm().getHeight() <= window.getHeight());
		assertTrue(window.getHeight() <= activity.getResources()
				.getDisplayMetrics().heightPixels);
		View scroll = (View) find(R.id.git_sign_in_how).getParent()
				.getParent();
		assertTrue(scroll.canScrollVertically(1));
	}

	private static String address(GitServer server) {
		return server.url("").substring("https://".length()).replace("/", "");
	}

	private void ask(Repo.Problem problem, int go, Login given) {
		ask("https://github.com/anna/sky", problem, go, given);
	}

	private void ask(String url, Repo.Problem problem, int go, Login given) {
		Https https = Https.of(url, first.logins, given);
		AccessScreen.ask(new Repo.Failure(problem, null, https), go, given,
				(git, typed, key) -> {
				});
		until("asked", () -> dialog() != null && dialog().isShowing() &&
				find(R.id.git_sign_in_secret) != null);
	}

	private void cancel() {
		dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void fill(String user, String secret) {
		this.<TextView>find(R.id.git_sign_in_user).setText(user);
		this.<TextView>find(R.id.git_sign_in_secret).setText(secret);
	}

	private String text(int id) {
		return this.<TextView>find(id).getText().toString();
	}

	private String how() {
		return text(R.id.git_sign_in_how);
	}

	private String problem() {
		return text(R.id.git_sign_in_problem);
	}

	private String error() {
		CharSequence error = this.<TextInputLayout>find(
				R.id.git_sign_in_secret_layout).getError();
		return error != null ? error.toString() : "";
	}

	private String title() {
		TextView title = find(androidx.appcompat.R.id.alertTitle);
		return title.getText().toString();
	}

	private String told() {
		TextView text = activity.findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : "";
	}

	private static String dump(Object value) {
		if (value instanceof Bundle bundle) {
			StringBuilder all = new StringBuilder();
			for (String key : bundle.keySet()) {
				all.append(key).append('=').append(dump(bundle.get(key)))
						.append(' ');
			}
			return all.toString();
		} else if (value instanceof android.util.SparseArray<?> array) {
			StringBuilder all = new StringBuilder();
			for (int i = 0; i < array.size(); ++i) {
				all.append(dump(array.valueAt(i))).append(' ');
			}
			return all.toString();
		}
		return String.valueOf(value);
	}

	private static android.text.TextWatcher watch(Runnable then) {
		return new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
				then.run();
			}

			@Override
			public void afterTextChanged(android.text.Editable s) {
			}
		};
	}

	private static void commit(File folder, String name) throws Exception {
		Files.writeString(new File(folder, name).toPath(), name);
		Changes.commit(folder, Changes.look(folder, Set.of()).files(), name,
				new Changes.Author("anna", "anna@example.org"));
	}

	private void type(String url) {
		Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
		first.addClone(menu);
		menu.performIdentifierAction(R.string.git_clone_more, 0);
		this.<TextView>find(R.id.git_address).setText(url);
		until("OK enabled", () -> confirm().isEnabled());
	}

	private void screen(Bundle state) {
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = (state != null ? controller.setup(state)
				: controller.setup()).get();
	}

	private DrawerGit attach(AppCompatActivity activity, Projects projects)
			throws Exception {
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
						shown = level;
					}

					@Override
					public void relist() {
					}

					@Override
					public void readAgain() {
					}

					@Override
					public void edit(ProjectPath path) {
					}

					@Override
					public boolean isCodeCovered() {
						return false;
					}

					@Override
					public void buildAgain() {
					}

					@Override
					public CodeView code() {
						return null;
					}
				});
		FS.DETECTED.setUserHome(temporary.getRoot());
		return git;
	}

	private static AlertDialog dialog() {
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private <T extends View> T find(int id) {
		return dialog() != null ? dialog().findViewById(id) : null;
	}

	private static View confirm() {
		return dialog().getButton(AlertDialog.BUTTON_POSITIVE);
	}

	private String message() {
		TextView message = find(android.R.id.message);
		return message != null ? message.getText().toString() : "";
	}
}
