package tv.family.che;

import org.json.JSONArray;
import org.json.JSONObject;
import org.robolectric.util.ReflectionHelpers;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/** A copy of the site's structure: the list of programmes, the shows' and the episodes' pages. */
final class Site {
    static final long MINUTE = 60_000;
    final String address;
    final List<String> asked = new CopyOnWriteArrayList<>();
    /** Until it is open, nothing is answered. */
    volatile CountDownLatch gate = new CountDownLatch(0);
    private final ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    private final Map<String, String> pages = new ConcurrentHashMap<>();
    private final JSONArray items = new JSONArray();
    private final long begin;

    /** The first day's programme begins this long before now. */
    Site(int minutesAgo) throws Exception {
        begin = System.currentTimeMillis() - minutesAgo * MINUTE;
        address = "http://127.0.0.1:" + server.getLocalPort();
        new Thread(() -> {
            while (true) {
                try (Socket socket = server.accept()) {
                    answer(socket);
                } catch (IOException e) {
                    if (server.isClosed()) return;
                }
            }
        }).start();
        ReflectionHelpers.setStaticField(Schedule.class, "site", address);
        ReflectionHelpers.setStaticField(Schedule.class, "last", null);
        ReflectionHelpers.setStaticField(Shows.class, "site", address);
        ReflectionHelpers.setStaticField(Shows.class, "folder", null);
        forget();
    }

    private void answer(Socket socket) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        String full = in.readLine().split(" ")[1], path = full.split("\\?")[0];
        for (String line = in.readLine(); line != null && !line.isEmpty(); ) line = in.readLine();
        asked.add(path);
        try {
            gate.await();
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
        String page = pages.getOrDefault(full, pages.get(path));
        if (path.equals("/api/schedule")) {
            // All items are on the first day that is asked for.
            boolean first = asked.stream().filter(path::equals).count() % 2 == 1;
            page = "{\"ITEMS\":" + (first ? items : new JSONArray()) + "}";
        }
        byte[] answer = (page == null ? "" : page).getBytes(StandardCharsets.UTF_8);
        socket.getOutputStream().write(("HTTP/1.1 " + (page == null ? "404 Not Found" : "200 OK") + "\r\nContent-Length: "
                + answer.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        socket.getOutputStream().write(answer);
    }

    /** One line in the schedule: begins after so many minutes; an episode takes so many with advertising. */
    Site item(String show, int from, int minutes, String page, String episode) throws Exception {
        items.put(new JSONObject().put("id", show + from).put("title", show).put("episode_name", episode.isEmpty() ? "5 выпуск" : name(episode))
                .put("picture", JSONObject.NULL).put("url", page.isEmpty() ? "" : address + page)
                .put("episode_url", episode.isEmpty() ? "" : address + episode)
                .put("time_start", (begin + from * MINUTE) / 1000).put("time_end", (begin + (from + minutes) * MINUTE) / 1000));
        return this;
    }

    /** So many minutes pass on TV. */
    void later(int minutes) throws Exception {
        for (int i = 0; i < items.length(); i++) {
            for (String time : new String[] { "time_start", "time_end" }) {
                items.getJSONObject(i).put(time, items.getJSONObject(i).getLong(time) - minutes * 60);
            }
        }
        ReflectionHelpers.setStaticField(Schedule.class, "last", null);
    }

    private static String name(String episode) { return episode.replaceAll(".*/(\\d+)[^/]*", "$1 выпуск"); }

    /** An episode's page; its number in the player is the same as in the address. */
    Site episode(String path, int seconds) {
        pages.put(path, "<meta name=\"video:duration\" content=\"" + seconds + "\"><iframe src=\"https://odysseus.ctc.ru/player/843/"
                + path.replaceAll(".*/(\\d+)[^/]*", "$1") + "?autoplay=1\">");
        return this;
    }

    /** A show's page with the links to these episodes. */
    Site show(String path, String... episodes) {
        StringBuilder page = new StringBuilder("<a href=\"" + address + "/show\">");
        for (String episode : episodes) {
            page.append("<a href=\"").append(address).append(episode).append("\"\n data-vm-id=\"1\" class=\"card episode-link \" title=\"x\">");
        }
        pages.put(path, page.toString());
        return this;
    }

    /** With or without what comes after the question mark. */
    Site page(String path, String content) {
        pages.put(path, content);
        return this;
    }

    /** The app was closed: what it knew of the shows is only on the TV's disk. */
    static void forget() {
        ReflectionHelpers.setStaticField(Shows.class, "known", null);
        Map<?, ?> shows = ReflectionHelpers.getStaticField(Shows.class, "KNOWN");
        shows.clear();
    }

    void close() throws IOException { server.close(); }
}
