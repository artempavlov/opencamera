package net.sourceforge.opencamera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.ActivityManager;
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
    public void foregroundServiceKeepsSavingAfterLeavingCamera() {
        Context context = ApplicationProvider.getApplicationContext();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        byte[] jpeg = createJpeg();
        try( ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class) ) {
            scenario.onActivity(activity -> enqueuePhotos(activity, jpeg, 5));
            awaitForegroundService(context, true);

            scenario.moveToState(Lifecycle.State.CREATED);
            assertTrue(isForegroundServiceRunning(context));
            awaitSaveStatus(manager, context.getString(R.string.image_saving_remaining, 1));
            awaitForegroundService(context, false);
            awaitSaveStatus(manager, null);
        }
    }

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
            scenario.onActivity(activity -> enqueuePhotos(activity, jpeg, 2));
            awaitSaveStatus(manager, context.getString(R.string.image_saving_remaining, 2));
            awaitSaveStatus(manager, context.getString(R.string.image_saving_remaining, 1));
            awaitSaveStatus(manager, null);
        }
    }

    private static void enqueuePhotos(MainActivity activity, byte[] jpeg, int count) {
        MyApplicationInterface app = activity.getApplicationInterface();
        app.getImageSaver().test_slow_saving = true;
        long now = System.currentTimeMillis();
        for( int i = 0; i < count; i++ ) {
            assertTrue(app.onPictureTaken(jpeg, new Date(now + i * 1000L), null));
        }
        assertEquals(count, app.getImageSaver().getNRealImagesToSave());
    }

    @SuppressWarnings("deprecation") // Android still returns running services of the caller's own app.
    private static boolean isForegroundServiceRunning(Context context) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        for( ActivityManager.RunningServiceInfo info : manager.getRunningServices(Integer.MAX_VALUE) ) {
            if( info.service.getClassName().equals(PhotoSavingService.class.getName()) ) {
                return info.foreground;
            }
        }
        return false;
    }

    private static void awaitForegroundService(Context context, boolean expected) {
        long deadline = SystemClock.elapsedRealtime() + 5000;
        while( isForegroundServiceRunning(context) != expected && SystemClock.elapsedRealtime() < deadline ) {
            SystemClock.sleep(25);
        }
        assertEquals(expected, isForegroundServiceRunning(context));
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
            if( PhotoSavingService.CHANNEL_ID.equals(notification.getNotification().getChannelId()) ) {
                return notification.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT);
            }
        }
        return null;
    }

    private static void awaitSaveStatus(NotificationManager manager, String expected) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        CharSequence actual = getSaveStatus(manager);
        while( !Objects.equals(expected, actual) && SystemClock.elapsedRealtime() < deadline ) {
            SystemClock.sleep(25);
            actual = getSaveStatus(manager);
        }
        assertEquals(expected, actual);
    }
}
