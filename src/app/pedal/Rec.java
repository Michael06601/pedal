package app.pedal;

import android.content.Context;
import android.location.Location;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Holds the active recording and the saved rides. Each fix is appended to live.csv, so a ride survives a crash. */
final class Rec {
  static Ride ride;
  static boolean on, paused;
  static Location here;
  static long hereAt;
  static boolean weak;
  private static Writer log;

  /** Log of the active recording. */
  static File live(Context c) {
    return new File(c.getFilesDir(), "live.csv");
  }

  /** Saved rides: one .json summary and one .pts route per ride. */
  static File dir(Context c) {
    File d = new File(c.getFilesDir(), "rides");
    d.mkdirs();
    return d;
  }

  static String read(File f) throws IOException {
    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
  }

  /** Writes through a temporary file, so a failed write never damages the old one. */
  static void write(File f, String s) throws IOException {
    File t = new File(f.getPath() + ".new");
    Files.write(t.toPath(), s.getBytes(StandardCharsets.UTF_8));
    Files.move(t.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
  }

  /** Appends one line to the log. */
  static synchronized void line(Context c, String s) {
    try {
      if (log == null)
        log = new OutputStreamWriter(new FileOutputStream(live(c), true), StandardCharsets.UTF_8);
      log.write(s + "\n");
      log.flush();
    } catch (IOException e) {
      log = null;
    }
  }

  /** Starts a new recording. */
  static synchronized void begin(Context c, double kg) {
    close();
    live(c).delete();
    ride = new Ride(System.currentTimeMillis(), kg);
    on = true;
    paused = false;
    line(c, "S," + ride.start + "," + kg);
  }

  /** Rebuilds an interrupted ride from its log. Returns false if there is none. */
  static synchronized boolean load(Context c) {
    if (ride != null) return true;
    if (!live(c).exists()) return false;
    Ride r = null;
    try (BufferedReader in = new BufferedReader(new FileReader(live(c)))) {
      for (String s; (s = in.readLine()) != null; ) {
        String[] a = s.split(",");
        try {
          if (a[0].equals("S")) r = new Ride(Long.parseLong(a[1]), Double.parseDouble(a[2]));
          else if (a[0].equals("P")) {
            if (r != null) r.cut();
          } else if (r != null && a.length >= 5)
            r.add(
                Double.parseDouble(a[1]),
                Double.parseDouble(a[2]),
                Long.parseLong(a[0]),
                Double.parseDouble(a[3]),
                Double.parseDouble(a[4]),
                a.length > 5 ? Double.parseDouble(a[5]) : -1);
        } catch (RuntimeException broken) {
        }
      }
    } catch (IOException e) {
      return false;
    }
    if (r == null) {
      live(c).delete();
      return false;
    }
    r.cut();
    ride = r;
    paused = true;
    // Log a pause, so the gap is not counted if the ride is rebuilt again.
    line(c, "P");
    return true;
  }

  /** Pauses the recording. */
  static synchronized void pause(Context c) {
    if (ride == null) return;
    paused = true;
    ride.cut();
    line(c, "P");
  }

  /** Receives a GPS fix, adds it to the ride and logs it. */
  static synchronized void fix(Context c, Location l) {
    here = l;
    hereAt = System.currentTimeMillis();
    if (ride == null || !on || paused) return;
    double acc = l.hasAccuracy() ? l.getAccuracy() : 50, v = l.hasSpeed() ? l.getSpeed() : -1,
        sacc = l.hasSpeedAccuracy() ? l.getSpeedAccuracyMetersPerSecond() : -1;
    weak = !ride.add(l.getLatitude(), l.getLongitude(), l.getTime(), acc, v, sacc);
    if (acc <= 60)
      line(
          c,
          String.format(
              Locale.ROOT,
              "%d,%.6f,%.6f,%.1f,%.2f,%.2f",
              l.getTime(),
              l.getLatitude(),
              l.getLongitude(),
              acc,
              v,
              sacc));
  }

  private static void close() {
    try {
      if (log != null) log.close();
    } catch (IOException e) {
    }
    log = null;
  }

  /** Rounds x to p decimals. */
  static double r(double x, int p) {
    double k = Math.pow(10, p);
    return Math.round(x * k) / k;
  }

  /** Ride summary for the page. */
  static JSONObject sum(Ride r) throws JSONException {
    return new JSONObject()
        .put("id", String.valueOf(r.start))
        .put("start", r.start)
        .put("end", r.last)
        .put("km", r(r.dist / 1000, 3))
        .put("moving", r.moving / 1000)
        .put("kcal", r(r.kcal, 1))
        .put("max", r(r.max * 3.6, 1))
        .put("avg", r(r.average() * 3.6, 1))
        .put("kg", r.kg);
  }

  /** Route points from an index on, as "lat,lon,seconds,km/h,segment;...". */
  static String points(Ride r, int from) {
    StringBuilder s = new StringBuilder();
    for (int i = Math.max(0, from); i < r.pts.size(); i++) {
      Ride.Pt p = r.pts.get(i);
      if (s.length() > 0) s.append(';');
      s.append(
          String.format(
              Locale.ROOT,
              "%.5f,%.5f,%d,%.1f,%d",
              p.lat,
              p.lon,
              (p.ms - r.start) / 1000,
              p.v * 3.6,
              p.seg));
    }
    return s.toString();
  }

  /** Saves the ride, then removes the log. Returns null for rides under 50 metres. */
  static synchronized JSONObject finish(Context c) throws Exception {
    if (ride == null) return null;
    JSONObject o = null;
    if (ride.dist >= 50) {
      o = sum(ride);
      write(new File(dir(c), ride.start + ".pts"), points(ride, 0));
      write(new File(dir(c), ride.start + ".json"), o.toString());
    }
    close();
    live(c).delete();
    ride = null;
    on = paused = false;
    return o;
  }
}
