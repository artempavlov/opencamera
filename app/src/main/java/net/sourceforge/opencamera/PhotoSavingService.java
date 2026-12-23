package net.sourceforge.opencamera;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

/** Keeps the process important to Android while ImageSaver writes captured photos. */
public class PhotoSavingService extends Service {
    private static final String TAG = "PhotoSavingService";
    static final String CHANNEL_ID = "open_camera_channel";
    private static final int NOTIFICATION_ID = 1;

    static void createNotificationChannel(Context context) {
        if( Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    context.getString(R.string.image_saving_channel), NotificationManager.IMPORTANCE_LOW);
            context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Controller controller() {
        return ((OpenCameraApplication)getApplication()).photoSaving;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Controller controller = controller();
        controller.startPending = false;
        try {
            // Promote even when the queue drained before Android delivered the start request.
            ServiceCompat.startForeground(this, NOTIFICATION_ID, controller.createNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            if( controller.remaining > 0 ) {
                controller.service = this;
            }
            else {
                stopSelf(startId);
            }
        }
        catch(IllegalStateException | SecurityException e) {
            Log.w(TAG, "Could not promote photo saving service", e);
            stopSelf(startId);
            if( controller.remaining > 0 ) {
                controller.showProgress();
            }
        }
        return START_NOT_STICKY; // The in-memory save queue cannot be restarted after process death.
    }

    @Override
    public void onTimeout(int startId, int foregroundServiceType) {
        controller().detach(this);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        controller().detach(this);
        super.onDestroy();
    }

    /** Application-wide state, read and updated on the main thread. */
    static final class Controller {
        private final Context context;
        private int remaining;
        private boolean startPending;
        private PhotoSavingService service;

        Controller(Context context) {
            this.context = context;
        }

        void onQueueChanged(int change) {
            if( change == 0 ) {
                return;
            }
            boolean wasEmpty = remaining == 0;
            remaining += change;
            if( remaining == 0 ) {
                if( service != null ) {
                    PhotoSavingService finished = service;
                    detach(finished);
                    finished.stopSelf();
                }
                else if( !startPending ) {
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
                }
                return;
            }
            if( wasEmpty ) {
                ensureStarted();
            }
            if( !startPending ) {
                showProgress();
            }
        }

        void ensureStarted() {
            if( remaining == 0 || service != null || startPending ) {
                return;
            }
            try {
                // Showing notifications is optional on Android 13+, but does not gate protection.
                Intent intent = new Intent(context, PhotoSavingService.class);
                if( Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ) {
                    startPending = context.startForegroundService(intent) != null;
                }
                else {
                    startPending = context.startService(intent) != null;
                }
            }
            catch(IllegalStateException | SecurityException e) {
                // The last capture can reach the queue after Android no longer allows a start.
                Log.w(TAG, "Could not start photo saving service", e);
            }
        }

        private void detach(PhotoSavingService instance) {
            if( service == instance ) {
                service = null;
            }
        }

        private Notification createNotification() {
            return new NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_notify_take_photo)
                    .setContentTitle(context.getString(R.string.pjd_app_name))
                    .setContentText(context.getString(R.string.image_saving_remaining, remaining))
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOnlyAlertOnce(true)
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setForegroundServiceBehavior(remaining > 0 ? NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
                            : NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
                    .build();
        }

        private void showProgress() {
            if( Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ) {
                return;
            }
            NotificationManagerCompat manager = NotificationManagerCompat.from(context);
            if( manager.areNotificationsEnabled() ) {
                manager.notify(NOTIFICATION_ID, createNotification());
            }
        }
    }
}
