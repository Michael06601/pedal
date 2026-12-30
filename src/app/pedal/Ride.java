package app.pedal;

import java.util.*;

/** Converts GPS fixes into distance, riding time, speed and calories. Free of Android classes so it can be unit tested. */
public final class Ride {
  /** {km/h, MET} pairs from the 2011 Compendium of Physical Activities. 1 MET = 1 kcal per kg per hour. */
  static final double[][] MET = {
    {3, 3}, {8.9, 3.5}, {15.1, 5.8}, {17.7, 6.8}, {20.9, 8}, {24.1, 10}, {28.2, 12}, {32.2, 15.8}
  };

  /** Speed limits in m/s: below STILL the rider is standing, above TOO_FAST the fix is a GPS jump. */
  static final double STILL = 0.8, TOO_FAST = 28;

  /** A route point: position, speed in m/s, time in ms and segment number. */
  static final class Pt {
    double lat, lon, v;
    long ms;
    int seg;
  }

  public final long start;
  public final double kg;
  public double dist, kcal, max;
  public long moving, last;
  public final List<Pt> pts = new ArrayList<>();
  public double speed, smooth = -1;
  private Pt anchor, prev;
  private boolean cut = true;
  private int seg = -1, odd;
  private final double[] three = new double[3];
  private int nThree;

  public Ride(long start, double kg) {
    this.start = start;
    this.kg = kg;
    last = start;
  }

  /** Interpolates the MET value for a speed in km/h. */
  static double met(double kmh) {
    if (kmh <= MET[0][0]) return MET[0][1];
    for (int i = 1; i < MET.length; i++)
      if (kmh <= MET[i][0]) {
        double[] a = MET[i - 1], b = MET[i];
        return a[1] + (b[1] - a[1]) * (kmh - a[0]) / (b[0] - a[0]);
      }
    return MET[MET.length - 1][1];
  }

  /** Great-circle distance in metres. */
  static double metres(double la1, double lo1, double la2, double lo2) {
    double r = Math.PI / 180, a = Math.sin((la2 - la1) * r / 2), b = Math.sin((lo2 - lo1) * r / 2);
    return 12742017.6
        * Math.asin(Math.min(1, Math.sqrt(a * a + Math.cos(la1 * r) * Math.cos(la2 * r) * b * b)));
  }

  /** Starts a new segment at the next fix. Used on pause and after an interruption. */
  public void cut() {
    cut = true;
    speed = 0;
    nThree = 0;
  }

  /** Adds a point to the route. */
  private void put(Pt p, boolean fresh) {
    if (fresh) seg++;
    p.seg = seg;
    pts.add(p);
    anchor = p;
  }

  /** Adds a fix. acc is the accuracy in metres, v the GPS speed in m/s or -1. Returns false if the fix is rejected. */
  public boolean add(double lat, double lon, long ms, double acc, double v) {
    if (acc > 30 || Double.isNaN(lat + lon) || ms <= (prev == null ? 0 : prev.ms)) return false;
    Pt p = new Pt();
    p.lat = lat;
    p.lon = lon;
    p.ms = ms;
    p.v = Math.max(0, v);
    last = Math.max(last, ms);
    if (cut || prev == null) {
      cut = false;
      prev = p;
      odd = 0;
      put(p, true);
      return true;
    }
    double dt = (ms - prev.ms) / 1000.0, step = metres(prev.lat, prev.lon, lat, lon);
    // Ignore single jumps. After five in a row the new position is accepted as a new segment.
    if (step / dt > TOO_FAST) {
      if (++odd < 5) return false;
      odd = 0;
      prev = p;
      put(p, true);
      return true;
    }
    odd = 0;
    // After a signal gap, count the straight line if a bicycle could have covered it.
    if (dt > 20) {
      double d = metres(anchor.lat, anchor.lon, lat, lon), mean = step / dt;
      prev = p;
      if (mean >= STILL && mean < 14) {
        dist += d;
        moving += (long) (dt * 1000);
        kcal += met(mean * 3.6) * kg * dt / 3600;
        p.v = mean;
        put(p, false);
      } else put(p, true);
      return true;
    }
    if (v < 0) v = p.v = step / dt;
    prev = p;
    // Skip movement while standing, so GPS drift does not add distance.
    if (v < STILL) {
      speed = 0;
      nThree = 0;
      return true;
    }
    speed = v;
    smooth = smooth < 0 ? v : smooth + (v - smooth) * Math.min(1, dt / 8);
    moving += (long) (dt * 1000);
    kcal += met(smooth * 3.6) * kg * dt / 3600;
    // Top speed must hold for three fixes.
    three[nThree++ % 3] = v;
    if (nThree >= 3) max = Math.max(max, Math.min(three[0], Math.min(three[1], three[2])));
    double d = metres(anchor.lat, anchor.lon, lat, lon);
    if (d >= Math.max(5, acc * .4)) {
      dist += d;
      put(p, false);
    }
    return true;
  }

  /** Average speed over riding time, in m/s. */
  public double average() {
    return moving < 1000 ? 0 : dist / (moving / 1000.0);
  }
}
