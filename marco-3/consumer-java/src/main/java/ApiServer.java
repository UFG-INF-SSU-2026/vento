import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Read-only HTTP API over the weight store, plus a Server-Sent Events stream of new readings.
 * Listens on the loopback interface only, since it has no authentication.
 */
public class ApiServer {

    private static final Pattern DAILY_PATH = Pattern.compile("^/api/cells/([\\w-]+)/consumption/daily$");
    private static final int MAX_DAYS = 90;

    private final WeightStore store;
    private final List<OutputStream> streams = new CopyOnWriteArrayList<>();
    private HttpServer server;

    public ApiServer(WeightStore store) {
        this.store = store;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), Config.API_PORT), 0);
        server.createContext("/", this::handleRoot);
        server.createContext("/api/cells", this::handleCells);
        server.createContext("/api/stream", this::handleStream);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();

        store.addListener(this::broadcast);
        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sse-heartbeat");
            t.setDaemon(true);
            return t;
        });
        heartbeat.scheduleAtFixedRate(() -> send(": keep-alive\n\n"), 15, 15, TimeUnit.SECONDS);

        System.out.println("[INFO] Dashboard and API at http://localhost:" + Config.API_PORT + "/");
    }

    private void handleRoot(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestURI().getPath().equals("/")) {
            respond(exchange, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try (InputStream page = ApiServer.class.getResourceAsStream("/dashboard.html")) {
            if (page == null) {
                respond(exchange, 404, "text/plain; charset=utf-8", "Dashboard not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            respond(exchange, 200, "text/html; charset=utf-8", page.readAllBytes());
        }
    }

    private void handleCells(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equals("GET")) {
            respond(exchange, 405, "application/json", json(new JSONObject().put("error", "method not allowed")));
            return;
        }
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/api/cells")) {
            JSONArray cells = new JSONArray();
            store.latestPerCell().forEach(sample -> cells.put(sample.toJson()));
            respond(exchange, 200, "application/json", json(cells));
            return;
        }
        Matcher daily = DAILY_PATH.matcher(path);
        if (daily.matches()) {
            String entityId = daily.group(1);
            List<WeightSample> history = store.history(entityId);
            if (history.isEmpty()) {
                respond(exchange, 404, "application/json", json(new JSONObject().put("error", "unknown cell")));
                return;
            }
            int days = parseDays(exchange.getRequestURI().getQuery());
            respond(exchange, 200, "application/json", json(new JSONObject()
                    .put("entityId", entityId)
                    .put("unit", "g")
                    .put("timeZone", Config.TIME_ZONE.getId())
                    .put("days", ConsumptionCalculator.daily(history, Config.TIME_ZONE, days))));
            return;
        }
        respond(exchange, 404, "application/json", json(new JSONObject().put("error", "not found")));
    }

    private void handleStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);
        OutputStream out = exchange.getResponseBody();
        streams.add(out);
        try {
            // lets a new client show the current weights without waiting for the next window
            for (WeightSample sample : store.latestPerCell()) {
                out.write(event(sample).getBytes(StandardCharsets.UTF_8));
            }
            out.flush();
        } catch (IOException e) {
            streams.remove(out);
        }
    }

    private void broadcast(WeightSample sample) {
        send(event(sample));
    }

    private void send(String message) {
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        for (OutputStream out : streams) {
            try {
                out.write(bytes);
                out.flush();
            } catch (IOException e) {
                streams.remove(out);
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String event(WeightSample sample) {
        return "event: weight\ndata: " + sample.toJson() + "\n\n";
    }

    private static int parseDays(String query) {
        int days = 7;
        if (query != null) {
            for (String pair : query.split("&")) {
                if (pair.startsWith("days=")) {
                    try {
                        days = Integer.parseInt(pair.substring(5));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return Math.max(1, Math.min(days, MAX_DAYS));
    }

    private static byte[] json(Object value) {
        return value.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
