package app.pedal;

import java.io.*;
import java.net.*;
import java.util.*;

/** Downloads map tiles and keeps them for 30 days. Free of Android classes so it can be unit tested. */
public final class Tiles {
  private static final long KEEP = 30L * 86400000;
  private final File dir;
  private final String server;

  public Tiles(File dir, String server) {
    this.dir = dir;
    this.server = server;
  }

  /** Returns the tile "z/x/y". An expired tile is still used when the download fails. */
  public File get(String zxy) throws IOException {
    dir.mkdirs();
    File f = new File(dir, zxy.replace('/', '_'));
    boolean have = f.length() > 0;
    if (have && System.currentTimeMillis() - f.lastModified() < KEEP) return f;
    // Download to a temporary file, so a broken download is never shown.
    // createTempFile needs a prefix of at least three characters.
    File t = File.createTempFile("tile", null, dir);
    HttpURLConnection c = (HttpURLConnection) new URL(server + zxy + ".png").openConnection();
    try {
      c.setRequestProperty("User-Agent", "PedalRideTracker/1.0 (Android)");
      c.setConnectTimeout(8000);
      c.setReadTimeout(12000);
      if (c.getResponseCode() != 200) throw new IOException("Map server: " + c.getResponseCode());
      try (InputStream in = c.getInputStream();
          OutputStream o = new FileOutputStream(t)) {
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
      }
      f.delete();
      if (!t.renameTo(f)) throw new IOException("Cannot save the tile");
      return f;
    } catch (IOException e) {
      if (f.length() > 0) return f;
      throw e;
    } finally {
      t.delete();
      c.disconnect();
    }
  }

  /** Trims the cache to the newest files once it is over the limit. */
  public void tidy(int limit, int keep) {
    File[] l = dir.listFiles();
    if (l == null || l.length < limit) return;
    Arrays.sort(l, Comparator.comparingLong(File::lastModified));
    for (int i = 0; i < l.length - keep; i++) l[i].delete();
  }
}
