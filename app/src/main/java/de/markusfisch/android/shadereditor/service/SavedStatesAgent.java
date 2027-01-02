package de.markusfisch.android.shadereditor.service;

import android.app.backup.BackupAgent;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.app.backup.FullBackupDataOutput;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Ran;

/**
 * The app's backup: everything in its data folder, but in the cloud nothing
 * that shaders keep or were and no repository's .git, and of the rest what Android
 * takes, the smallest files first: it skips the whole backup of an app over
 * 25 MB, every shader with it. A transfer from phone to phone takes all.
 * <p>
 * .git goes as a whole: its config may hold the password of an address, and
 * a part of it is no repository. Without it the folder is an ordinary one.
 */
public class SavedStatesAgent extends BackupAgent {
	// What Android takes where it does not say.
	private static final long QUOTA = 25_000_000;
	// At most what stands before a file in a backup, and what it is filled
	// up to.
	private static final long HEAD = 2048;
	private static final long BLOCK = 512;
	// What Android adds of its own, generously.
	private static final long REST = 100_000;

	@Override
	public void onBackup(ParcelFileDescriptor oldState, BackupDataOutput data,
			ParcelFileDescriptor newState) {
		// Only full backups.
	}

	@Override
	public void onRestore(BackupDataInput data, int appVersionCode,
			ParcelFileDescriptor newState) {
		// Only full backups.
	}

	// Android hands over the seconds of its archive and sets them as
	// milliseconds (FullBackup.restoreFile): every file came back as of
	// January 1970. The bound keeps what is in milliseconds already.
	@Override
	public void onRestoreFile(ParcelFileDescriptor data, long size,
			File destination, int type, long mode, long mtime)
			throws IOException {
		super.onRestoreFile(data, size, destination, type, mode,
				mtime < 100_000_000_000L ? mtime * 1000 : mtime);
	}

	@Override
	public void onFullBackup(FullBackupDataOutput data) throws IOException {
		boolean transfer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
				(data.getTransportFlags() & FLAG_DEVICE_TO_DEVICE_TRANSFER) != 0;
		long quota = transfer ? Long.MAX_VALUE
				: Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
				? data.getQuota() : QUOTA;
		for (File file : kept(getFilesDir().getParentFile(), transfer,
				quota)) {
			fullBackupFile(file, data);
		}
	}

	// The files and folders of the app's data folder that are backed up, in
	// at most quota bytes.
	static List<File> kept(File root, boolean transfer, long quota) {
		List<File> kept = new ArrayList<>();
		// What Android never backs up.
		List<String> never = Arrays.asList("cache", "code_cache",
				"no_backup", "lib");
		for (File file : list(root)) {
			if (!never.contains(file.getName())) {
				add(file, transfer, kept);
			}
		}
		// Asked once: a file may grow meanwhile. Folders have no length
		// here, and stay before what is in them.
		Map<File, Long> lengths = new HashMap<>();
		for (File file : kept) {
			lengths.put(file, file.isDirectory() ? 0 : file.length());
		}
		Collections.sort(kept, (a, b) -> lengths.get(a).compareTo(
				lengths.get(b)));
		long left = quota - REST;
		for (int i = 0; i < kept.size(); ++i) {
			left -= HEAD + (lengths.get(kept.get(i)) + BLOCK - 1) / BLOCK * BLOCK;
			if (left < 0) {
				return kept.subList(0, i);
			}
		}
		return kept;
	}

	private static void add(File file, boolean transfer, List<File> kept) {
		// Films lie there for a day, until somebody took them.
		// How the wallpapers ran is of this phone.
		if (file.getPath().endsWith("/files/film") ||
				file.getName().equals(Ran.FILE)) {
			return;
		}
		if (!transfer && (file.getPath().endsWith("/files/library/kept") ||
				file.getPath().endsWith("/files/library/versions") ||
				file.getName().equals(".git"))) {
			return;
		}
		kept.add(file);
		for (File child : list(file)) {
			add(child, transfer, kept);
		}
	}

	private static File[] list(File folder) {
		File[] files = folder.listFiles();
		return files != null ? files : new File[0];
	}
}
