package app.pedal;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.WindowManager;
import android.webkit.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Hosts the WebView and exposes the phone features to the page through the Bridge class. */
public final class MainActivity extends Activity implements LocationListener {
  static final String HOME = "https://pedal.invalid/";
  private WebView web;
  private ValueCallback<Uri[]> chooser;
  private boolean looking;
  private final Handler ui = new Handler(Looper.getMainLooper());

  @Override
  protected void onCreate(Bundle b) {
    super.onCreate(b);
    Rec.load(this);
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setTextZoom(100);
    web.setBackgroundColor(
        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES
            ? 0xff0b1420
            : 0xfff4f7fb);
    web.addJavascriptInterface(new Bridge(), "Phone");
    web.setWebViewClient(
        new WebViewClient() {
          // Serves app assets and map tiles. Every other request is blocked.
          @Override
          public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            String u = r.getUrl().toString();
            if (u.startsWith("blob:") || u.startsWith("data:")) return null;
            try {
              if (u.startsWith(HOME)) {
                String p = r.getUrl().getPath().substring(1);
                if (p.isEmpty()) p = "index.html";
                if (p.matches("tile/\\d{1,2}/\\d{1,7}/\\d{1,7}\\.png"))
                  return new WebResourceResponse(
                      "image/png", null, new FileInputStream(tile(p.substring(5, p.length() - 4))));
                if (p.matches("[\\w.]+"))
                  return new WebResourceResponse(
                      p.endsWith(".js")
                          ? "text/javascript"
                          : p.endsWith(".css")
                              ? "text/css"
                              : p.endsWith(".woff2") ? "font/woff2" : "text/html",
                      p.endsWith(".woff2") ? null : "utf-8",
                      getAssets().open(p));
              }
            } catch (IOException e) {
            }
            return new WebResourceResponse(
                "text/plain",
                "utf-8",
                404,
                "Not found",
                new HashMap<>(),
                new ByteArrayInputStream(new byte[0]));
          }

          @Override
          public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String u = r.getUrl().toString();
            if (u.startsWith(HOME)) return false;
            if (u.startsWith("https://www.openstreetmap.org/"))
              open(new Intent(Intent.ACTION_VIEW, r.getUrl()));
            return true;
          }

          @Override
          public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            recreate();
            return true;
          }
        });
    web.setWebChromeClient(
        new WebChromeClient() {
          @Override
          public boolean onShowFileChooser(
              WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (chooser != null) chooser.onReceiveValue(null);
            chooser = cb;
            try {
              startActivityForResult(
                  new Intent(Intent.ACTION_GET_CONTENT)
                      .addCategory(Intent.CATEGORY_OPENABLE)
                      .setType("*/*"),
                  1);
            } catch (ActivityNotFoundException e) {
              chooser = null;
              return false;
            }
            return true;
          }
        });
    web.loadUrl(HOME);
  }

  /** Returns a map tile, from the 30 day cache or from OpenStreetMap. */
  private File tile(String zxy) throws IOException {
    File d = new File(getCacheDir(), "map"), f = new File(d, zxy.replace('/', '_'));
    d.mkdirs();
    boolean have = f.length() > 0;
    if (have && System.currentTimeMillis() - f.lastModified() < 30L * 86400000) return f;
    HttpURLConnection c =
        (HttpURLConnection)
            new URL("https://tile.openstreetmap.org/" + zxy + ".png").openConnection();
    File t = File.createTempFile("t", null, d);
    try {
      c.setRequestProperty("User-Agent", "PedalRideTracker/1.0 (Android)");
      c.setConnectTimeout(8000);
      c.setReadTimeout(12000);
      if (c.getResponseCode() != 200) throw new IOException("map");
      try (InputStream in = c.getInputStream();
          OutputStream o = new FileOutputStream(t)) {
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
      }
      if (!t.renameTo(f)) throw new IOException("map");
      return f;
    } catch (IOException e) {
      if (have) return f;
      throw e;
    } finally {
      t.delete();
      c.disconnect();
    }
  }

  /** Trims the tile cache to the newest 5000 files. */
  private void tidy() {
    new Thread(
            () -> {
              File[] l = new File(getCacheDir(), "map").listFiles();
              if (l == null || l.length < 6000) return;
              Arrays.sort(l, Comparator.comparingLong(File::lastModified));
              for (int i = 0; i < l.length - 5000; i++) l[i].delete();
            })
        .start();
  }

  /** True when precise location is allowed. */
  private boolean may() {
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        == PackageManager.PERMISSION_GRANTED;
  }

  private boolean gps() {
    return getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER);
  }

  /** Follows the position while the app is open. Recording itself is done by RideService. */
  private void look(boolean want) {
    LocationManager m = getSystemService(LocationManager.class);
    if (want && !looking && may())
      try {
        Location l = m.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (Rec.here == null && l != null) Rec.here = l;
        m.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 2000, 0, this, Looper.getMainLooper());
        looking = true;
      } catch (RuntimeException e) {
      }
    else if (!want && looking) {
      m.removeUpdates(this);
      looking = false;
    }
  }

  @Override
  public void onLocationChanged(Location l) {
    if (!Rec.on || Rec.paused) {
      Rec.here = l;
      Rec.hereAt = System.currentTimeMillis();
    }
  }

  @Override
  public void onProviderEnabled(String p) {}

  @Override
  public void onProviderDisabled(String p) {}

  @Override
  protected void onResume() {
    super.onResume();
    look(true);
  }

  @Override
  protected void onPause() {
    look(false);
    super.onPause();
  }

  @Override
  public void onRequestPermissionsResult(int q, String[] p, int[] r) {
    look(true);
    boolean ok = may();
    ui.post(() -> {
      if (web != null) web.evaluateJavascript("window.allowed&&allowed(" + ok + ")", null);
    });
  }

  @Override
  protected void onActivityResult(int q, int r, Intent d) {
    super.onActivityResult(q, r, d);
    if (chooser != null) {
      chooser.onReceiveValue(
          r == RESULT_OK && d != null && d.getData() != null ? new Uri[] {d.getData()} : null);
      chooser = null;
    }
  }

  @Override
  public void onBackPressed() {
    web.evaluateJavascript(
        "!!(window.goBack&&goBack())",
        r -> {
          if (!"true".equals(r)) moveTaskToBack(true);
        });
  }

  @Override
  protected void onDestroy() {
    tidy();
    if (web != null) {
      WebView w = web;
      web = null;
      w.destroy();
    }
    super.onDestroy();
  }

  private boolean open(Intent i) {
    try {
      startActivity(i);
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private SharedPreferences prefs() {
    return getSharedPreferences("pedal", MODE_PRIVATE);
  }

  /** File of a saved ride. Ids are digits only, which blocks path traversal. */
  private File ride(String id, String end) {
    if (!id.matches("\\d{1,16}")) throw new IllegalArgumentException();
    return new File(Rec.dir(this), id + end);
  }

  /** Saves a file to Downloads/Pedal. */
  private Uri download(String name, String type, String text) throws IOException {
    ContentValues v = new ContentValues();
    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
    v.put(MediaStore.MediaColumns.MIME_TYPE, type);
    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Pedal");
    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
    if (u == null) throw new IOException("download");
    try (OutputStream o = getContentResolver().openOutputStream(u)) {
      o.write(text.getBytes(StandardCharsets.UTF_8));
    }
    return u;
  }

  private String[] pts(String id) throws IOException {
    String s = Rec.read(ride(id, ".pts"));
    return s.isEmpty() ? new String[0] : s.split(";");
  }

  /** Methods available to the page as window.Phone. */
  final class Bridge {
    private final MainActivity me = MainActivity.this;

    /** State of the recording as JSON, with route points from the given index on. */
    @JavascriptInterface
    public String live(int from) {
      synchronized (Rec.class) {
        try {
          JSONObject o = new JSONObject().put("may", may()).put("gps", gps());
          Location h = Rec.here;
          if (h != null)
            o.put("here", new JSONArray().put(h.getLatitude()).put(h.getLongitude()))
                .put("acc", h.getAccuracy())
                .put(
                    "age",
                    Rec.hereAt == 0 ? 999 : (System.currentTimeMillis() - Rec.hereAt) / 1000);
          Ride r = Rec.ride;
          o.put("state", r == null ? "idle" : !Rec.on ? "cut" : Rec.paused ? "paused" : "riding");
          if (r != null) {
            boolean old = System.currentTimeMillis() - Rec.hereAt > 6000;
            o.put("ride", Rec.sum(r))
                .put("speed", Rec.r(old || Rec.paused ? 0 : r.speed * 3.6, 1))
                .put("weak", Rec.weak || old)
                .put("n", r.pts.size())
                .put("pts", Rec.points(r, from));
          }
          return o.toString();
        } catch (JSONException e) {
          return "{}";
        }
      }
    }

    @JavascriptInterface
    public void allow() {
      ui.post(() -> {
        if (Build.VERSION.SDK_INT >= 33)
          requestPermissions(
              new String[] {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                "android.permission.POST_NOTIFICATIONS"
              },
              1);
        else
          requestPermissions(
              new String[] {
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
              },
              1);
      });
    }

    @JavascriptInterface
    public void start() {
      ui.post(() -> {
        float kg = prefs().getFloat("kg", 0);
        if (!may() || kg <= 0 || Rec.ride != null) return;
        Rec.begin(me, kg);
        go("go");
      });
    }

    @JavascriptInterface
    public void pause() {
      ui.post(() -> {
        if (Rec.ride != null) go("pause");
      });
    }

    @JavascriptInterface
    public void resume() {
      ui.post(() -> {
        if (Rec.ride != null && may()) go("go");
      });
    }

    private void go(String what) {
      try {
        RideService.go(me, what);
        look(true);
      } catch (RuntimeException e) {
        Rec.on = false;
      }
    }

    /** Saves the ride. Returns its summary, "" if it was too short, or "error". */
    @JavascriptInterface
    public String finish() {
      try {
        JSONObject o = Rec.finish(me);
        ui.post(() -> stopService(new Intent(me, RideService.class)));
        return o == null ? "" : o.toString();
      } catch (Exception e) {
        return "error";
      }
    }

    @JavascriptInterface
    public String rides() {
      JSONArray a = new JSONArray();
      File[] l = Rec.dir(me).listFiles((d, n) -> n.endsWith(".json"));
      if (l != null) {
        Arrays.sort(l, Comparator.comparing(File::getName).reversed());
        for (File f : l)
          try {
            a.put(new JSONObject(Rec.read(f)));
          } catch (Exception e) {
          }
      }
      return a.toString();
    }

    @JavascriptInterface
    public String points(String id) {
      try {
        return Rec.read(ride(id, ".pts"));
      } catch (IOException e) {
        return "";
      }
    }

    @JavascriptInterface
    public boolean remove(String id) {
      ride(id, ".pts").delete();
      return ride(id, ".json").delete();
    }

    /** Restores a ride from a backup. Existing rides are never replaced. */
    @JavascriptInterface
    public boolean put(String sum, String points) {
      try {
        JSONObject o = new JSONObject(sum);
        File f = ride(o.getString("id"), ".json");
        if (f.exists() || !points.matches("[-\\d.,;]*")) return false;
        Rec.write(ride(o.getString("id"), ".pts"), points);
        Rec.write(f, o.toString());
        return true;
      } catch (Exception e) {
        return false;
      }
    }

    @JavascriptInterface
    public float weight() {
      return prefs().getFloat("kg", 0);
    }

    @JavascriptInterface
    public void setWeight(float kg) {
      if (kg >= 25 && kg <= 250) prefs().edit().putFloat("kg", kg).apply();
    }

    @JavascriptInterface
    public boolean keepOn() {
      return prefs().getBoolean("on", false);
    }

    @JavascriptInterface
    public void setKeepOn(boolean on) {
      prefs().edit().putBoolean("on", on).apply();
    }

    @JavascriptInterface
    public void screen(boolean on) {
      ui.post(() -> {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      });
    }

    @JavascriptInterface
    public boolean save(String name, String text) {
      try {
        download(name.replaceAll("[^\\w .-]", ""), "application/json", text);
        return true;
      } catch (Exception e) {
        return false;
      }
    }

    /** Exports a ride as GPX and opens the share sheet. */
    @JavascriptInterface
    public boolean gpx(String id) {
      try {
        SimpleDateFormat z = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        z.setTimeZone(TimeZone.getTimeZone("UTC"));
        long t0 = Long.parseLong(id);
        StringBuilder s =
            new StringBuilder(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<gpx version=\"1.1\" creator=\"Pedal\""
                    + " xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Bike ride</name>");
        String seg = "";
        for (String p : pts(id)) {
          String[] a = p.split(",");
          if (!a[4].equals(seg)) {
            s.append(seg.isEmpty() ? "<trkseg>" : "</trkseg><trkseg>");
            seg = a[4];
          }
          s.append("<trkpt lat=\"")
              .append(a[0])
              .append("\" lon=\"")
              .append(a[1])
              .append("\"><time>")
              .append(z.format(new Date(t0 + Long.parseLong(a[2]) * 1000)))
              .append("</time></trkpt>\n");
        }
        s.append(seg.isEmpty() ? "" : "</trkseg>").append("</trk></gpx>");
        Uri u =
            download(
                "Ride "
                    + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(new Date(t0))
                    + ".gpx",
                "application/gpx+xml",
                s.toString());
        ui.post(() ->
            open(
                Intent.createChooser(
                    new Intent(Intent.ACTION_SEND)
                        .setType("application/gpx+xml")
                        .putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    "Send ride file")));
        return true;
      } catch (Exception e) {
        return false;
      }
    }

    @JavascriptInterface
    public void maps(String url) {
      if (url.startsWith("https://www.google.com/maps/"))
        ui.post(() -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(url))));
    }

    @JavascriptInterface
    public void gpsSettings() {
      ui.post(() -> open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
    }

    @JavascriptInterface
    public void appSettings() {
      ui.post(() ->
          open(
              new Intent(
                  Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                  Uri.parse("package:" + getPackageName()))));
    }

    @JavascriptInterface
    public boolean unlimited() {
      return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }

    /** Asks the system to exempt the app from battery optimisation. */
    @JavascriptInterface
    public void battery() {
      ui.post(() -> {
        if (!open(
            new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName())))) appSettings();
      });
    }
  }
}
