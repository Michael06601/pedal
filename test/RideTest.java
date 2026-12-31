import java.lang.reflect.*;
import java.util.*;

/** Simulated rides with known distance, time and calories. */
public class RideTest {
  static int bad = 0;

  static void t(String n, boolean ok) {
    if (!ok) bad++;
    System.out.println((ok ? "ok   " : "FAIL ") + n);
  }

  static final double LA = 6.5, M = 1 / 111195.0;
  static Random R = new Random(4);
  static double lat, lon;
  static long ms;

  static app.pedal.Ride fresh() {
    lat = LA;
    lon = 3.35;
    ms = 1_800_000_000_000L;
    return new app.pedal.Ride(ms, 70);
  }

  /** Rides for sec seconds at v m/s with GPS noise. bend turns the path by that many radians a second. */
  static void go(app.pedal.Ride r, int sec, double v, double noise, boolean dop, double bend) {
    double a = 0;
    for (int i = 0; i < sec; i++) {
      ms += 1000;
      a += bend;
      lat += Math.cos(a) * v * M;
      lon += Math.sin(a) * v * M / Math.cos(LA * Math.PI / 180);
      wn = wn * .95 + R.nextGaussian() * noise * .31;
      we = we * .95 + R.nextGaussian() * noise * .31;
      r.add(lat + wn * M, lon + we * M, ms, 6, dop ? Math.max(0, v + R.nextGaussian() * .2) : -1);
    }
  }

  static double wn, we, fastest;

  /** One second at v m/s. One fix in twelve has a speed up to twice too high, one in forty jumps 9 metres. */
  static void one(app.pedal.Ride r, double v, boolean dop) {
    ms += 1000;
    lat += v * M;
    wn = wn * .95 + R.nextGaussian() * .9;
    we = we * .95 + R.nextGaussian() * .9;
    double jump = R.nextInt(40) == 0 ? 9 : 0,
        said = Math.max(0, v + R.nextGaussian() * .3) * (R.nextInt(12) == 0 ? 1.5 + R.nextDouble() * .5 : 1);
    r.add(lat + (wn + jump) * M, lon + we * M, ms, 9, dop ? said : -1);
    fastest = Math.max(fastest, r.speed * 3.6);
  }

  static boolean near(double a, double b, double pct) {
    return Math.abs(a - b) <= b * pct / 100;
  }

  public static void main(String[] x) {
    app.pedal.Ride r = fresh();
    go(r, 3600, 20 / 3.6, 4, true, 0);
    System.out.printf(
        "1 h at 20 km/h: %.2f km, %.1f km/h, %.0f kcal, max %.1f%n",
        r.dist / 1000, r.average() * 3.6, r.kcal, r.max * 3.6);
    t("distance within 2%", near(r.dist, 20000, 2));
    t("active calories = 6.66 MET x 70 kg", near(r.kcal, 466, 3));
    t("time", near(r.moving, 3600000, 1));
    t("top speed sane", r.max * 3.6 < 23);
    r = fresh();
    go(r, 1800, 18 / 3.6, 4, true, .02);
    t("bends, 30 min at 18: " + Math.round(r.dist) + " m", near(r.dist, 9000, 3));
    r = fresh();
    go(r, 1800, 0, 4, true, 0);
    t(
        "standing 30 min adds " + Math.round(r.dist) + " m, " + Math.round(r.kcal) + " kcal",
        r.dist < 30 && r.kcal < 2);
    r = fresh();
    go(r, 600, 5, 3, true, 0);
    double d = r.dist;
    r.cut();
    lat += 3000 * M;
    ms += 900000;
    go(r, 600, 5, 3, true, 0);
    t("pause and a lift add nothing: " + Math.round(r.dist - d), near(r.dist, 6000, 3));
    t("two lines on the map", last(r) == 1);
    r = fresh();
    go(r, 300, 5, 3, true, 0);
    lat += 300 * M;
    ms += 60000;
    go(r, 300, 5, 3, true, 0);
    t(
        "60 s with no signal is joined: " + Math.round(r.dist),
        near(r.dist, 3300, 3) && last(r) == 0);
    r = fresh();
    go(r, 300, 5, 3, true, 0);
    d = r.dist;
    r.add(lat + .05, lon, ms + 1000, 8, 5);
    t("one wild jump ignored", r.dist == d);
    go(r, 300, 5, 3, true, 0);
    t("ride goes on after it", near(r.dist, 3000, 3));
    r = fresh();
    t("poor fix refused", !r.add(LA, 3.35, ms + 1000, 80, 3));
    r = fresh();
    go(r, 1200, 5, 1, false, 0);
    t("phone that gives no speed: " + Math.round(r.dist) + " m", near(r.dist, 6000, 4));
    t("its top speed is believable: " + Math.round(r.max * 36) / 10.0, r.max * 3.6 < 22);
    // A cheap phone in a town: 14 km/h, a stop every 2 minutes, wrong speeds and small jumps.
    for (int kind = 0; kind < 2; kind++) {
      r = fresh();
      double real = 0;
      while (real < 5500) {
        for (int i = 0; i < 120; i++) {
          double v = Math.min(14 / 3.6, Math.min(i * .9, (120 - i) * 1.2));
          real += v;
          one(r, v, kind == 0);
        }
        for (int i = 0; i < 15; i++) one(r, 0, kind == 0);
      }
      System.out.printf(
          "town, %s: %.0f of %.0f m, %.1f km/h, %.0f kcal, max %.1f%n",
          kind == 0 ? "wrong speeds" : "no speeds",
          r.dist, real, r.average() * 3.6, r.kcal, r.max * 3.6);
      t("town distance within 4%", near(r.dist, real, 4));
      t("town top speed under 18, highest shown " + Math.round(fastest), r.max * 3.6 < 18 && fastest < 19);
      fastest = 0;
      t("town calories 105 to 135", r.kcal > 105 && r.kcal < 135);
    }
    r = fresh();
    go(r, 60, 4, 2, true, 0);
    go(r, 60, 9, 2, true, 0);
    t("a real sprint still counts: " + Math.round(r.max * 3.6), near(r.max * 3.6, 32.4, 6));
    double p = 0;
    boolean up = true;
    for (double k = 0; k < 50; k += .5) {
      double m = met(k);
      up &= m >= p;
      p = m;
    }
    t("effort never falls as speed rises", up);
    System.out.println(bad == 0 ? "ALL OK" : bad + " FAILED");
  }

  static double met(double k) {
    try {
      Method m = app.pedal.Ride.class.getDeclaredMethod("met", double.class);
      m.setAccessible(true);
      return (double) m.invoke(null, k);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  static int last(app.pedal.Ride r) {
    try {
      Object p = r.pts.get(r.pts.size() - 1);
      Field f = p.getClass().getDeclaredField("seg");
      f.setAccessible(true);
      return f.getInt(p);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
