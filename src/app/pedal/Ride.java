package app.pedal;

import java.util.*;

/** Converts GPS fixes into distance, riding time, speed and calories. Free of Android classes so it can be unit tested. */
public final class Ride {
  /** {km/h, MET} pairs from the 2011 Compendium of Physical Activities. 1 MET = 1 kcal per kg per hour. */
  static final double[][] MET = {
    {3, 3}, {8.9, 3.5}, {15.1, 5.8}, {17.7, 6.8}, {20.9, 8}, {24.1, 10}, {28.2, 12}, {32.2, 15.8}
  };

  /** Speed limits in m/s: below STILL the rider is standing, above TOO_FAST the fix is a GPS jump. */
  static final double STILL = 0.8, TOO_FAST = 20;

  /** Fastest believable change of speed on a bicycle, in m/s per second. */
  static final double SPEED_UP = 1.2, SLOW_DOWN = 4;

  /** Fixes kept for checking the speed. Top speed must hold for all of them. */
  static final int KEEP = 5;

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
  private double run;
  private final ArrayDeque<Pt> near = new ArrayDeque<>();
  private final double[] raw = new double[KEEP], shown = new double[KEEP];
  private int nRaw, nShown;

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
    forget();
  }

  /** Clears the short history used to check the speed. */
  private void forget() {
    near.clear();
    nRaw = nShown = 0;
    run = 0;
  }

  /** Active calories for dt seconds at v m/s. The 1 MET that the body burns at rest is left out. */
  private void burn(double v, double dt) {
    kcal += (met(v * 3.6) - 1) * kg * dt / 3600;
  }

  /** Straight-line speed between the newest fix and one about sec seconds older, in m/s. */
  private double overGround(double sec) {
    Pt b = near.peekLast(), a = near.peekFirst();
    for (Pt q : near) if (b.ms - q.ms >= sec * 1000) a = q;
    return a == b ? 0 : metres(a.lat, a.lon, b.lat, b.lon) / ((b.ms - a.ms) / 1000.0);
  }

  /** Median of the last speeds, so one or two bad readings change nothing. */
  private double middle(double v) {
    raw[nRaw++ % KEEP] = v;
    double[] a = Arrays.copyOf(raw, Math.min(nRaw, KEEP));
    Arrays.sort(a);
    return a[(a.length - 1) / 2];
  }

  /** Adds a point to the route. */
  private void put(Pt p, boolean fresh) {
    if (fresh) seg++;
    p.seg = seg;
    pts.add(p);
    anchor = p;
  }

  /** Adds a fix without a known speed accuracy. */
  public boolean add(double lat, double lon, long ms, double acc, double v) {
    return add(lat, lon, ms, acc, v, -1);
  }

  /**
   * Adds a fix. acc is the accuracy in metres, v the GPS speed in m/s and sacc its accuracy, both -1 if unknown.
   * Returns false if the fix is rejected.
   */
  public boolean add(double lat, double lon, long ms, double acc, double v, double sacc) {
    if (acc > 30 || Double.isNaN(lat + lon) || ms <= (prev == null ? 0 : prev.ms)) return false;
    Pt p = new Pt();
    p.lat = lat;
    p.lon = lon;
    p.ms = ms;
    last = Math.max(last, ms);
    if (cut || prev == null) {
      cut = false;
      return restart(p, true);
    }
    double dt = (ms - prev.ms) / 1000.0, step = metres(prev.lat, prev.lon, lat, lon);
    // Ignore single jumps. After five in a row the new position is accepted as a new segment.
    if (step / dt > TOO_FAST) return ++odd >= 5 && restart(p, true);
    odd = 0;
    // After a signal gap, count the straight line if a bicycle could have covered it.
    if (dt > 20) {
      double d = metres(anchor.lat, anchor.lon, lat, lon), mean = step / dt;
      boolean rode = mean >= STILL && mean < 12;
      if (rode) {
        dist += d;
        moving += (long) (dt * 1000);
        burn(mean, dt);
        p.v = mean;
      }
      return restart(p, !rode);
    }
    prev = p;
    near.add(p);
    while (ms - near.peekFirst().ms > 10000) near.removeFirst();
    // The GPS speed may not be much higher than the movement on the map. Without one, the map decides.
    double now = v < 0 || sacc > 2 ? overGround(8) : Math.min(v, overGround(6) * 1.25 + 1.2);
    run += now * dt;
    double mid = middle(now);
    // Skip movement while standing, so GPS drift does not add distance.
    if (mid < STILL) {
      speed = 0;
      nShown = 0;
      return true;
    }
    double change = (mid - speed) * Math.min(1, dt / 3);
    speed += Math.max(-SLOW_DOWN * dt, Math.min(SPEED_UP * dt, change));
    p.v = speed;
    smooth = smooth < 0 ? speed : smooth + (speed - smooth) * Math.min(1, dt / 8);
    moving += (long) (dt * 1000);
    burn(smooth, dt);
    shown[nShown++ % KEEP] = speed;
    if (nShown >= KEEP) max = Math.max(max, Arrays.stream(shown).min().getAsDouble());
    double d = metres(anchor.lat, anchor.lon, lat, lon);
    if (d >= Math.max(8, acc * .8)) {
      // A step on the map cannot be much longer than the speed allows.
      dist += Math.min(d, run * 1.15 + 3);
      run = 0;
      put(p, false);
    }
    return true;
  }

  /** Continues from p, in a new segment or in the same one. */
  private boolean restart(Pt p, boolean fresh) {
    odd = 0;
    prev = p;
    forget();
    near.add(p);
    put(p, fresh);
    return true;
  }

  /** Average speed over riding time, in m/s. */
  public double average() {
    return moving < 1000 ? 0 : dist / (moving / 1000.0);
  }
}
