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
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.project.FileKind;

/**
 * The app's backup: everything in its data folder, but in the cloud no
 * saved states, no pictures of what ran before one was opened and nothing
 * that shaders keep. They are large, and Android skips the whole backup of
 * an app over 25 MB, every shader with it. A transfer from phone to phone
 * takes them.
 */
public class SavedStatesAgent extends BackupAgent {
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

	@Override
	public void onFullBackup(FullBackupDataOutput data) throws IOException {
		boolean transfer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
				(data.getTransportFlags() & FLAG_DEVICE_TO_DEVICE_TRANSFER) != 0;
		for (File file : kept(getFilesDir().getParentFile(), transfer)) {
			fullBackupFile(file, data);
		}
	}

	// The files and folders of the app's data folder that are backed up.
	static List<File> kept(File root, boolean transfer) {
		List<File> kept = new ArrayList<>();
		// What Android never backs up.
		List<String> never = Arrays.asList("cache", "code_cache",
				"no_backup", "lib");
		for (File file : list(root)) {
			if (!never.contains(file.getName())) {
				add(file, transfer, kept);
			}
		}
		return kept;
	}

	private static void add(File file, boolean transfer, List<File> kept) {
		if (!transfer && (file.getName().toLowerCase(Locale.ROOT)
				.endsWith(FileKind.STATE) ||
				file.getPath().endsWith("/files/library/before") ||
				file.getPath().endsWith("/files/library/kept"))) {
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
