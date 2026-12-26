package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.RefRename;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.lib.StoredConfig;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A folder of the library becomes a repository, without Android; for the
 * queue of the projects.
 */
@RequiresApi(26)
final class Init {
	private static final String MAIN = "main";

	private Init() {
	}

	/**
	 * git init in folder. The repository is made beside it and moved in
	 * whole, so that a kill or a full disk leaves nothing half.
	 *
	 * @return the folders in it that are repositories of their own
	 */
	static List<String> init(File library, File folder) throws Repo.Failure {
		File staged = Repo.stage(library);
		try {
			if (new File(folder, Constants.DOT_GIT).exists()) {
				throw new IOException("there is a " + Constants.DOT_GIT);
			}
			// Before: once .git is there, nothing may fail.
			List<String> inside = inside(folder);
			try (Git git = Git.init().setDirectory(staged)
					.setInitialBranch(MAIN).call()) {
				StoredConfig config = git.getRepository().getConfig();
				// As a clone has them.
				config.setBoolean(ConfigConstants.CONFIG_GC_SECTION, null,
						ConfigConstants.CONFIG_KEY_AUTODETACH, false);
				config.setBoolean(ConfigConstants.CONFIG_CORE_SECTION, null,
						ConfigConstants.CONFIG_KEY_FILEMODE, false);
				config.save();
			}
			Files.move(new File(staged, Constants.DOT_GIT).toPath(),
					new File(folder, Constants.DOT_GIT).toPath(),
					StandardCopyOption.ATOMIC_MOVE);
			return inside;
		} catch (IOException | GitAPIException | RuntimeException |
				OutOfMemoryError e) {
			throw Repo.local(e);
		} finally {
			Repo.discard(staged);
		}
	}

	// The names of the repositories below folder, by the first level of
	// each.
	private static List<String> inside(File folder) throws IOException {
		List<String> found = new ArrayList<>();
		Path root = folder.toPath();
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path directory,
					BasicFileAttributes attributes) {
				if (directory.equals(root)) {
					return FileVisitResult.CONTINUE;
				}
				if (directory.getFileName().toString()
						.equals(Constants.DOT_GIT)) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				if (Files.exists(directory.resolve(Constants.DOT_GIT))) {
					found.add(root.relativize(directory).toString());
					return FileVisitResult.SKIP_SUBTREE;
				}
				return FileVisitResult.CONTINUE;
			}
		});
		Collections.sort(found);
		return found;
	}

	/**
	 * Undo of {@link #init}: remove .git, only while it holds no commit, no
	 * branch and no remote; whether it did.
	 */
	static boolean undo(File library, File folder) throws Repo.Failure {
		File git = new File(folder, Constants.DOT_GIT);
		if (!git.isDirectory()) {
			return false;
		}
		try (Repository repository = new RepositoryBuilder().setGitDir(git)
				.setMustExist(true).build()) {
			if (repository.resolve(Constants.HEAD) != null ||
					!repository.getRefDatabase()
							.getRefsByPrefix(Constants.R_REFS).isEmpty() ||
					!repository.getRemoteNames().isEmpty()) {
				return false;
			}
		} catch (IOException | RuntimeException e) {
			throw Repo.local(e);
		}
		File staged = Repo.stage(library);
		try {
			// In one step, so that no half of a repository stays.
			Files.move(git.toPath(),
					new File(staged, Constants.DOT_GIT).toPath(),
					StandardCopyOption.ATOMIC_MOVE);
			return true;
		} catch (IOException e) {
			throw Repo.local(e);
		} finally {
			Repo.discard(staged);
		}
	}

	/**
	 * Before Pull und Push of the repository at folder, never pushed, with a
	 * host that holds something on branch: the address is kept, and the
	 * branch here follows that one, under its name. From then on a merge of
	 * histories that share nothing is wanted, until a push went through.
	 */
	static void join(File folder, String url, String branch)
			throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				File joining = new File(repository.getDirectory(), Repo.JOINING);
				List<String> before = Repo.joining(repository.getDirectory());
				String was = repository.getBranch();
				String mine = was;
				if (before == null) {
					Files.write(joining.toPath(), new byte[0]);
				}
				if (!mine.equals(branch) && repository.exactRef(
						Constants.R_HEADS + branch) == null) {
					RefRename rename = repository.renameRef(
							Constants.R_HEADS + mine, Constants.R_HEADS + branch);
					if (rename.rename() != RefUpdate.Result.RENAMED) {
						throw new IOException("cannot rename " + mine);
					}
					mine = branch;
				}
				// Nobody chose a name that was taken on, or is only followed.
				if (!was.equals(branch)) {
					Files.write(joining.toPath(), (mine + "\n" + branch + "\n")
							.getBytes(StandardCharsets.UTF_8));
				} else if (before == null || before.isEmpty() ||
						!before.get(0).equals(mine)) {
					Files.write(joining.toPath(), (mine + "\n")
							.getBytes(StandardCharsets.UTF_8));
				}
				Repo.follow(repository, mine, branch);
				// Last: with a remote it is not asked about again.
				Repo.addRemote(repository, url);
			} catch (IOException | URISyntaxException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}
}
