package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.backup.BackupAgent;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.ParcelFileDescriptor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.Ran;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class SavedStatesAgentTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void theCloudGetsNothingKept() throws IOException {
		assertEquals(Set.of("files", "files/library", "shared_prefs",
				"shared_prefs/p.xml", "user-files", "user-files/a.frag",
				"user-files/Pond", "user-files/Pond/main.frag"),
				withoutWallpapers(kept(data(), false)));
	}

	// The lock screen's copy goes where the home screen's does.
	@Test
	public void bothScreensCopiesAreKept() throws IOException {
		for (boolean transfer : new boolean[]{false, true}) {
			Set<String> kept = kept(data(), transfer);
			assertTrue(kept.contains("files/wallpaper/current"));
			assertTrue(kept.contains("files/lockscreen/current"));
		}
	}

	@Test
	public void howTheWallpapersRanIsInNoBackup() throws IOException {
		File root = data();
		File ran = new File(root, "files/wallpaper/runtimes/ab/" + Ran.FILE);
		assertTrue(ran.getParentFile().mkdirs() && ran.createNewFile());
		for (boolean transfer : new boolean[]{false, true}) {
			Set<String> kept = kept(root, transfer);
			assertTrue(kept.contains("files/wallpaper/runtimes/ab"));
			assertFalse(kept.contains(
					"files/wallpaper/runtimes/ab/" + Ran.FILE));
		}
	}

	private static Set<String> withoutWallpapers(Set<String> kept) {
		kept.removeIf(path -> path.startsWith("files/wallpaper") ||
				path.startsWith("files/lockscreen"));
		return kept;
	}

	@Test
	public void aTransferBetweenPhonesTakesThem() throws IOException {
		Set<String> kept = kept(data(), true);
		assertEquals(true, kept.contains("files/library/kept/ab/list"));
		assertTrue(kept.contains("files/library/versions/ab/list"));
		assertEquals(false, kept.contains("cache/big"));
	}

	// By which a later ZIP finds its folder on the next phone too.
	@Test
	public void whatAZipHeldIsKept() throws IOException {
		File root = data();
		File record = new File(root, "files/library/unzipped/ab");
		assertTrue(record.getParentFile().mkdirs() && record.createNewFile());
		for (boolean transfer : new boolean[]{false, true}) {
			assertTrue(kept(root, transfer).contains(
					"files/library/unzipped/ab"));
		}
	}

	@Test
	public void noBackupTakesAFilm() throws IOException {
		File root = data();
		File film = new File(root, "files/film/1/Waves.mp4");
		assertTrue(film.getParentFile().mkdirs() && film.createNewFile());
		for (boolean transfer : new boolean[]{false, true}) {
			for (String path : kept(root, transfer)) {
				assertFalse(path, path.startsWith("files/film"));
			}
		}
	}

	// Over its limit Android would take nothing at all.
	@Test
	public void whatIsTooLargeForTheCloudLeavesTheShadersIn()
			throws IOException {
		File root = data();
		for (String path : new String[]{"files/library/before/ab/1",
				"user-files/Pond/Pond 1.state"}) {
			File file = new File(root, path);
			file.getParentFile().mkdirs();
			try (var out = new RandomAccessFile(file, "rw")) {
				out.setLength(20_000_000);
			}
		}
		Set<String> cloud = kept(root, false);
		assertTrue(cloud.contains("user-files/Pond/main.frag"));
		assertTrue(cloud.contains("shared_prefs/p.xml"));
		assertEquals(1, cloud.stream().filter(path -> path.endsWith("/1") ||
				path.endsWith(".state")).count());
		// A transfer has no limit.
		Set<String> all = kept(root, true, Long.MAX_VALUE);
		assertTrue(all.contains("files/library/before/ab/1"));
		assertTrue(all.contains("user-files/Pond/Pond 1.state"));
	}

	// Android hands over the seconds of the archive and sets them as
	// milliseconds, so every restored file was of January 1970.
	@Test
	public void aRestoredFileKeepsItsDate() throws IOException {
		Context app = RuntimeEnvironment.getApplication();
		SavedStatesAgent agent = new SavedStatesAgent();
		ReflectionHelpers.callInstanceMethod(agent, "attach",
				ReflectionHelpers.ClassParameter.from(Context.class, app));
		// Where the rules look: the storage behind the lock screen.
		File file = new File(((Context) ReflectionHelpers.callInstanceMethod(
				app, "createCredentialProtectedStorageContext")).getDataDir(),
				"a.frag").getCanonicalFile();
		file.getParentFile().mkdirs();
		long seconds = 1_798_646_400L;
		ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
		try (var out = new ParcelFileDescriptor.AutoCloseOutputStream(
				pipe[1])) {
			out.write('a');
		}
		agent.onRestoreFile(pipe[0], 1, file, BackupAgent.TYPE_FILE, 0600,
				seconds);
		assertEquals(seconds * 1000, file.lastModified());
	}

	// .git/config holds what somebody typed into the address, and half a
	// repository is none that opens.
	@Test
	public void theCloudGetsNoRepository() throws IOException {
		File root = data();
		for (String path : new String[]{"user-files/Pond/.git/config",
				"user-files/Pond/.git/HEAD", "user-files/Pond/sub/.git",
				"user-files/Pond/.gitignore"}) {
			File file = new File(root, path);
			file.getParentFile().mkdirs();
			file.createNewFile();
		}
		Set<String> cloud = kept(root, false);
		assertEquals(Set.of("user-files/Pond/.gitignore"), cloud.stream()
				.filter(path -> path.contains(".git"))
				.collect(java.util.stream.Collectors.toSet()));
		assertTrue(cloud.contains("user-files/Pond/main.frag"));
		assertTrue(kept(root, true).contains("user-files/Pond/.git/config"));
	}

	@Test
	public void theAppHasTheAgentForItsBackups() {
		ApplicationInfo app = RuntimeEnvironment.getApplication()
				.getApplicationInfo();
		assertEquals(SavedStatesAgent.class.getName(), app.backupAgentName);
		assertEquals(true, (app.flags & ApplicationInfo.FLAG_FULL_BACKUP_ONLY)
				!= 0);
	}

	private File data() throws IOException {
		File root = temp.newFolder();
		for (String path : new String[]{"cache/big", "code_cache/c",
				"no_backup/n", "lib/so", "shared_prefs/p.xml",
				"files/wallpaper/current", "files/lockscreen/current",
				"user-files/a.frag", "user-files/Pond/main.frag",
				"files/library/kept/ab/list",
				"files/library/versions/ab/list"}) {
			File file = new File(root, path);
			file.getParentFile().mkdirs();
			file.createNewFile();
		}
		return root;
	}

	private static Set<String> kept(File root, boolean transfer) {
		return kept(root, transfer, 25_000_000);
	}

	private static Set<String> kept(File root, boolean transfer, long quota) {
		Set<String> kept = new TreeSet<>();
		for (File file : SavedStatesAgent.kept(root, transfer, quota)) {
			kept.add(file.getPath().substring(root.getPath().length() + 1));
		}
		return kept;
	}
}
