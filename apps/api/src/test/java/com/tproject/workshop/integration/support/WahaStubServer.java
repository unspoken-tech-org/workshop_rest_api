package com.tproject.workshop.integration.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * In-memory WAHA stand-in for the integration tests: speaks the handful of routes the adapters use
 * ({@code sendText}, {@code contacts/check-exists}, session state/start/stop/logout, session
 * creation and the pairing QR Code) and records every request so the tests can assert the method,
 * the path, the {@code X-Api-Key} header and the JSON body. Defaults describe a working session;
 * {@link #respond} overrides a route for a test and {@link #reset} restores the defaults.
 */
public final class WahaStubServer implements AutoCloseable {

    /** A request the API sent to WAHA, with the body already decoded as UTF-8. */
    public record Request(String method, String path, String apiKey, String body) {}

    private record StubResponse(int status, String body) {}

    private static final String JSON = "application/json";

    private static final Pattern SESSION = Pattern.compile("/api/sessions/(?<session>[^/]+)");
    private static final Pattern SESSION_ACTION =
            Pattern.compile("/api/sessions/(?<session>[^/]+)/(?<action>start|restart|stop|logout)");
    private static final Pattern CREATE_SESSION = Pattern.compile("/api/sessions");
    private static final Pattern QR = Pattern.compile("/api/(?<session>[^/]+)/auth/qr");
    private static final Pattern SEND_TEXT = Pattern.compile("/api/sendText");
    private static final Pattern CHECK_EXISTS = Pattern.compile("/api/contacts/check-exists");
    private static final Pattern PHONE_QUERY = Pattern.compile("(?:^|&)phone=(?<phone>\\d+)");

    private final HttpServer server;
    private final ExecutorService executor;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Map<String, StubResponse> overrides = new ConcurrentHashMap<>();

    private WahaStubServer(HttpServer server, ExecutorService executor) {
        this.server = server;
        this.executor = executor;
    }

    /** Starts the stub on a free loopback port. */
    public static WahaStubServer start() {
        try {
            HttpServer server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            ExecutorService executor =
                    Executors.newFixedThreadPool(
                            2,
                            runnable -> {
                                Thread thread = new Thread(runnable, "waha-stub");
                                thread.setDaemon(true);
                                return thread;
                            });
            WahaStubServer stub = new WahaStubServer(server, executor);
            server.createContext("/", stub::handle);
            server.setExecutor(executor);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the WAHA stub server", e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Overrides one route until the next {@link #reset()}. */
    public void respond(String method, String path, int status, String body) {
        overrides.put(key(method, path), new StubResponse(status, body));
    }

    /** Overrides one route with an empty body. */
    public void respond(String method, String path, int status) {
        respond(method, path, status, "");
    }

    /** Restores the default routes and forgets the recorded requests. */
    public void reset() {
        overrides.clear();
        requests.clear();
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public List<Request> requestsTo(String path) {
        return requests.stream().filter(request -> request.path().equals(path)).toList();
    }

    public Request lastRequest() {
        return requests.isEmpty() ? null : requests.get(requests.size() - 1);
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String apiKey = exchange.getRequestHeaders().getFirst("X-Api-Key");
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(method, path, apiKey, body));

        StubResponse response =
                overrides.getOrDefault(
                        key(method, path),
                        defaultResponse(method, path, exchange.getRequestURI().getQuery()));
        byte[] payload = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", JSON);
        exchange.sendResponseHeaders(response.status(), payload.length == 0 ? -1 : payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }

    private static StubResponse defaultResponse(String method, String path, String query) {
        if (CHECK_EXISTS.matcher(path).matches() && "GET".equals(method)) {
            // Echoes the queried number as an existing chat, like a number registered as typed.
            var phone = PHONE_QUERY.matcher(query == null ? "" : query);
            return phone.find()
                    ? new StubResponse(
                            200,
                            "{\"numberExists\":true,\"chatId\":\""
                                    + phone.group("phone")
                                    + "@c.us\"}")
                    : new StubResponse(400, "{}");
        }
        if (SEND_TEXT.matcher(path).matches() && "POST".equals(method)) {
            return new StubResponse(201, "");
        }
        if (CREATE_SESSION.matcher(path).matches() && "POST".equals(method)) {
            return new StubResponse(201, "");
        }
        if (SESSION_ACTION.matcher(path).matches() && "POST".equals(method)) {
            return new StubResponse(200, "");
        }
        if (SESSION.matcher(path).matches() && "GET".equals(method)) {
            return new StubResponse(
                    200,
                    """
                    {"status":"WORKING","me":{"id":"5511987654321@c.us","pushName":"Oficina"}}
                    """);
        }
        if (QR.matcher(path).matches() && "GET".equals(method)) {
            return new StubResponse(
                    200,
                    """
                    {"mimetype":"image/png","data":"iVBORw0KGgo="}
                    """);
        }
        return new StubResponse(404, "{}");
    }

    private static String key(String method, String path) {
        return method + " " + path;
    }
}
