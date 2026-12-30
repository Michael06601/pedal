import app.pedal.Tiles;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.*;

/** Map tile cache against a local server. Pass "online" to fetch one real tile as well. */
public class TilesTest {
  static int bad, hits, status = 200;

  static void t(String what, boolean ok) {
    System.out.println((ok ? "ok   " : "FAIL ") + what);
    if (!ok) bad++;
  }

  public static void main(String[] a) throws Exception {
    File d = Files.createTempDirectory("tiles").toFile();
    HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    s.createContext("/", x -> {
      hits++;
      byte[] b = ("tile " + hits).getBytes();
      x.sendResponseHeaders(status, b.length);
      x.getResponseBody().write(b);
      x.close();
    });
    s.start();
    String url = "http://127.0.0.1:" + s.getAddress().getPort() + "/";
    Tiles m = new Tiles(new File(d, "map"), url);

    File f = m.get("16/1/2");
    t("downloads a new tile", Files.readString(f.toPath()).equals("tile 1"));
    m.get("16/1/2");
    t("uses the saved tile", hits == 1);
    f.setLastModified(System.currentTimeMillis() - 31L * 86400000);
    t("renews after 30 days", Files.readString(m.get("16/1/2").toPath()).equals("tile 2"));

    status = 500;
    f.setLastModified(System.currentTimeMillis() - 31L * 86400000);
    t("keeps the old tile when the server fails", Files.readString(m.get("16/1/2").toPath()).equals("tile 2"));
    t("reports a missing tile", fails(m, "16/3/4"));
    s.stop(0);
    t("reports no internet", fails(m, "16/5/6"));
    t("leaves no temporary files", new File(d, "map").list().length == 1);

    for (int i = 0; i < 9; i++) Files.writeString(new File(d, "map/x" + i).toPath(), "x");
    m.tidy(10, 4);
    t("trims the cache", new File(d, "map").list().length == 4);

    if (a.length > 0) {
      byte[] b = Files.readAllBytes(new Tiles(d, "https://tile.openstreetmap.org/").get("16/33388/32187").toPath());
      t("fetches a real map picture", b.length > 100 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G');
    }
    System.out.println(bad == 0 ? "ALL OK" : bad + " FAILED");
  }

  static boolean fails(Tiles m, String zxy) {
    try {
      m.get(zxy);
      return false;
    } catch (IOException e) {
      return true;
    }
  }
}
