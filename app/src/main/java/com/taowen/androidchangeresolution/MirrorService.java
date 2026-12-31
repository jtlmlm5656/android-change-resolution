package com.taowen.androidchangeresolution;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;

public final class MirrorService extends Service {
    private static final String CHANNEL = "dp_mirror";
    private static final int ID = 108;
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    private final Handler handler = new Handler(android.os.Looper.getMainLooper());
    private String last;

    private Notification notice(String status) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MirrorService.class).setAction("stop"), FLAGS);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("有线投屏助手 · 后台绘制同步")
                .setContentText(status).setContentIntent(open)
                .setOnlyAlertOnce(true).setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, "停止同步", stop).build())
                .build();
    }

    private final Runnable update = new Runnable() {
        @Override public void run() {
            if (!DpSession.MIRROR.running()) {
                stopSelf();
                return;
            }
            String status = DpSession.MIRROR.status;
            if (!status.equals(last)) {
                getSystemService(NotificationManager.class).notify(ID, notice(status));
                last = status;
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            DpSession.MIRROR.init(this);
            DpSession.MIRROR.stop();
            stopSelf();
            return START_NOT_STICKY;
        }
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "后台绘制同步", NotificationManager.IMPORTANCE_LOW));
        startForeground(ID, notice("正在检查外屏…"));
        try {
            DpSession.MIRROR.start(getApplicationContext());
        } catch (Exception e) {
            DpSession.MIRROR.status = "启动失败，请检查应用存储和 Root 权限";
            stopSelf();
            return START_NOT_STICKY;
        }
        handler.removeCallbacks(update);
        handler.post(update);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(update);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
