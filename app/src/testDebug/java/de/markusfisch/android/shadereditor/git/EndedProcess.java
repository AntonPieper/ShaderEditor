package de.markusfisch.android.shadereditor.git;

import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;

/** What a class holds is gone with the process, which a test ends here. */
final class EndedProcess {
	private EndedProcess() {
	}

	static void end() {
		for (Class<?> type : new Class<?>[]{DrawerGit.class,
				CloneScreen.class, AccessScreen.class, PullMessage.class,
				PublishScreen.class, MergeSheet.class,
				CommitSheet.class, InTheWayPage.class}) {
			for (Field field : type.getDeclaredFields()) {
				if (!Modifier.isStatic(field.getModifiers())) {
					continue;
				}
				Object now = ReflectionHelpers.getStaticField(field);
				if (now instanceof Collection<?> all) {
					all.clear();
				} else if (!Modifier.isFinal(field.getModifiers())) {
					ReflectionHelpers.setStaticField(field,
							field.getType() == boolean.class ? false : null);
				}
			}
		}
	}
}
