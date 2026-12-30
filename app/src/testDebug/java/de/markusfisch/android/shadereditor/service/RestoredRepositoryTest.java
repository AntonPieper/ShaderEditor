package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.eclipse.jgit.api.Git;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What a repository is after it went to the cloud and came back. */
@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class RestoredRepositoryTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void itComesBackAsAnOrdinaryFolderWithoutTheSecret()
			throws Exception {
		File root = temp.newFolder("data");
		File pond = new File(root, "user-files/Pond");
		pond.mkdirs();
		Files.writeString(new File(pond, "main.frag").toPath(), "water");
		try (Git git = Git.init().setDirectory(pond).call()) {
			git.add().addFilepattern(".").call();
			git.commit().setMessage("first").setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
			var config = git.getRepository().getConfig();
			config.setString("remote", "origin", "url",
					"https://ann:s3cret@example.org/pond.git");
			config.save();
		}

		File restored = temp.newFolder("restored");
		for (File file : SavedStatesAgent.kept(root, false, 25_000_000)) {
			File to = new File(restored,
					file.getPath().substring(root.getPath().length() + 1));
			if (file.isDirectory()) {
				to.mkdirs();
			} else {
				to.getParentFile().mkdirs();
				Files.copy(file.toPath(), to.toPath());
			}
		}

		try (var all = Files.walk(restored.toPath())) {
			for (var path : all.filter(Files::isRegularFile)
					.collect(Collectors.toList())) {
				assertFalse(path.toString(), new String(
						Files.readAllBytes(path), StandardCharsets.ISO_8859_1)
						.contains("s3cret"));
			}
		}
		File folder = new File(restored, "user-files/Pond");
		assertFalse(new File(folder, ".git").exists());
		// The folder opens as any other does, its file as it was.
		var opened = new DirectoryProjectFiles(folder);
		var main = ProjectPath.parse("main.frag").value();
		assertEquals("water", new String(((DirectoryProjectFiles.Content)
				opened.read(main)).bytes(), StandardCharsets.UTF_8));
	}
}
