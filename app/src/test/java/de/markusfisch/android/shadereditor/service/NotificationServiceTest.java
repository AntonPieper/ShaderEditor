package de.markusfisch.android.shadereditor.service;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Notification;
import android.os.Process;
import android.service.notification.StatusBarNotification;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class NotificationServiceTest {
	public static class Counting extends NotificationService {
		StatusBarNotification[] all = {};
		int asked;

		@Override
		public StatusBarNotification[] getActiveNotifications() {
			++asked;
			return all;
		}
	}

	private static StatusBarNotification posted(int id, long time) {
		return new StatusBarNotification("p", "p", id, null, 1, 1, 0,
				new Notification(), Process.myUserHandle(), time);
	}

	// A message and its group's summary: both are active when Android
	// tells of the first. And each event asks Android once.
	@Test
	public void twoPostedTogetherComeOnceEach() {
		NotificationList.sync(List.of());
		var rows = new ArrayList<String>();
		var listener = new NotificationList.Listener() {
			@Override
			public void row(int number, int what, int colour,
					boolean ongoing) {
				rows.add(number + ":" + what);
			}

			@Override
			public void changed() {
			}
		};
		NotificationList.add(listener);
		var service = Robolectric.setupService(Counting.class);
		service.all = new StatusBarNotification[]{posted(1, 100),
				posted(2, 101)};
		service.onNotificationPosted(service.all[0]);
		service.onNotificationPosted(service.all[1]);
		assertEquals(List.of("0:1", "1:1"), rows);
		assertEquals(2, service.asked);
		NotificationList.remove(listener);
		NotificationList.sync(List.of());
	}

	@Test
	public void listsAsManyAsItCountsWithColourAndOngoingAlone() {
		var service = Robolectric.setupService(NotificationService.class);
		var rows = new ArrayList<String>();
		var listener = new NotificationList.Listener() {
			@Override
			public void row(int number, int what, int colour,
					boolean ongoing) {
				rows.add(what + " " + Integer.toHexString(colour) + " " +
						ongoing);
			}

			@Override
			public void changed() {
			}
		};
		NotificationList.sync(List.of());
		NotificationList.add(listener);
		var coloured = new Notification();
		coloured.color = 0xff112233;
		coloured.flags = Notification.FLAG_ONGOING_EVENT;
		var summary = new Notification();
		summary.flags = Notification.FLAG_GROUP_SUMMARY;
		shadowOf(service).addActiveNotification("one", 1, coloured);
		shadowOf(service).addActiveNotification("two", 2, summary);

		service.onNotificationPosted(service.getActiveNotifications()[0]);

		assertEquals(2, NotificationService.getCount());
		assertEquals(List.of("1 ff112233 true", "1 0 false"), rows);
		rows.clear();
		service.onDestroy();
		assertEquals(List.of("3 ff112233 true", "3 0 false"), rows);
		NotificationList.remove(listener);
	}
}
