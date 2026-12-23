package net.sourceforge.opencamera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.rule.GrantPermissionRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.util.Date;
import java.util.Objects;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 33)
public class ImageSavingProgressTest {
    @Rule
    public final GrantPermissionRule permissions = GrantPermissionRule.grant(
            Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS);

    @Test
    public void notificationCountsPendingSavesAfterLeavingCamera() {
        Context context = ApplicationProvider.getApplicationContext();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        byte[] jpeg = createJpeg();
        try( ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class) ) {
            scenario.moveToState(Lifecycle.State.CREATED);
            assertNull(getSaveStatus(manager));

            // A capture callback may enqueue work after the camera has gone to the background.
            // Queue the fixture after stopping the activity so transition time does not eat into
            // the window for observing the first count.
            scenario.onActivity(activity -> {
                MyApplicationInterface app = activity.getApplicationInterface();
                app.getImageSaver().test_slow_saving = true;
                long now = System.currentTimeMillis();
                assertTrue(app.onPictureTaken(jpeg, new Date(now), null));
                assertTrue(app.onPictureTaken(jpeg, new Date(now + 1000), null));
                assertEquals(2, app.getImageSaver().getNRealImagesToSave());
            });
            awaitSaveStatus(manager, context.getString(R.string.image_saving_remaining, 2));
            awaitSaveStatus(manager, context.getString(R.string.image_saving_remaining, 1));
            awaitSaveStatus(manager, null);
        }
    }

    private static byte[] createJpeg() {
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, data));
        bitmap.recycle();
        return data.toByteArray();
    }

    private static CharSequence getSaveStatus(NotificationManager manager) {
        for( StatusBarNotification notification : manager.getActiveNotifications() ) {
            if( "open_camera_channel".equals(notification.getNotification().getChannelId()) ) {
                return notification.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT);
            }
        }
        return null;
    }

    private static void awaitSaveStatus(NotificationManager manager, String expected) {
        long deadline = SystemClock.elapsedRealtime() + 5000;
        CharSequence actual = getSaveStatus(manager);
        while( !Objects.equals(expected, actual) && SystemClock.elapsedRealtime() < deadline ) {
            SystemClock.sleep(25);
            actual = getSaveStatus(manager);
        }
        assertEquals(expected, actual);
    }
}
