package app.pedal;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;
import java.util.Locale;

/** Foreground service that keeps GPS recording with the screen off. */
public final class RideService extends Service implements LocationListener {
  static final String CH = "ride";
  private PowerManager.WakeLock wake;
  private long told;
  private boolean listening;

  /** Sends "go" (start or resume) or "pause" to the service. */
  static void go(Context c, String what) {
    Intent i = new Intent(c, RideService.class).setAction(what);
    if (what.equals("go")) c.startForegroundService(i);
    else c.startService(i);
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  /** A null intent means the system restarted the service, so the interrupted ride is loaded. */
  @Override
  public int onStartCommand(Intent i, int f, int id) {
    String a = i == null ? "again" : String.valueOf(i.getAction());
    if (a.equals("again") && !Rec.load(this)) {
      stopSelf();
      return START_NOT_STICKY;
    }
    try {
      getSystemService(NotificationManager.class)
          .createNotificationChannel(
              new NotificationChannel(
                  CH, "Ride being recorded", NotificationManager.IMPORTANCE_LOW));
      startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
      if (a.equals("pause")) {
        Rec.pause(this);
        quiet();
      } else {
        Rec.on = true;
        Rec.paused = false;
        listen();
      }
      told = 0;
      tell();
    } catch (RuntimeException e) {
      Rec.on = false;
      stopSelf();
      return START_NOT_STICKY;
    }
    return START_STICKY;
  }

  /** Starts GPS updates and holds a wake lock. */
  private void listen() throws SecurityException {
    if (listening) return;
    listening = true;
    if (wake == null) {
      wake =
          getSystemService(PowerManager.class)
              .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pedal:ride");
      wake.setReferenceCounted(false);
    }
    wake.acquire(12 * 3600 * 1000L);
    getSystemService(LocationManager.class)
        .requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
  }

  /** Stops GPS updates and releases the wake lock. */
  private void quiet() {
    listening = false;
    getSystemService(LocationManager.class).removeUpdates(this);
    if (wake != null && wake.isHeld()) wake.release();
  }

  /** Notification with live distance, time and calories. */
  private Notification note() {
    Ride r = Rec.ride;
    String t =
        r == null
            ? "Starting"
            : String.format(
                Locale.ROOT,
                "%.2f km  ·  %d min  ·  %.0f kcal",
                r.dist / 1000,
                r.moving / 60000,
                r.kcal);
    return new Notification.Builder(this, CH)
        .setSmallIcon(R.drawable.bike)
        .setContentTitle(Rec.paused ? "Ride paused" : "Riding")
        .setContentText(t)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setColor(0xff0b57b7)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE))
        .build();
  }

  /** Refreshes the notification at most every 5 seconds. */
  private void tell() {
    long n = SystemClock.elapsedRealtime();
    if (n - told < 5000) return;
    told = n;
    getSystemService(NotificationManager.class).notify(1, note());
  }

  @Override
  public void onLocationChanged(Location l) {
    if (!listening) return;
    Rec.fix(this, l);
    tell();
  }

  @Override
  public void onProviderEnabled(String p) {}

  @Override
  public void onProviderDisabled(String p) {}

  @Override
  public void onDestroy() {
    quiet();
    if (Rec.ride != null) Rec.on = false;
    super.onDestroy();
  }
}
