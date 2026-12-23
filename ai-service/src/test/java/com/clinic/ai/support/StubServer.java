package com.clinic.ai.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 測試用的最小 HTTP 伺服器（JDK 內建），用來驗證 RestClient 的實際請求與回應處理 */
public final class StubServer implements AutoCloseable {

    private record Route(int status, String body) {}

    private final HttpServer server;
    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    /** 收到的請求："METHOD /path?query" */
    public final List<String> requests = new CopyOnWriteArrayList<>();
    /** 收到的 Authorization 標頭 */
    public final List<String> authorizations = new CopyOnWriteArrayList<>();

    public StubServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", ex -> {
            String query = ex.getRequestURI().getRawQuery();
            requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getRawPath()
                    + (query == null ? "" : "?" + query));
            authorizations.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
            Route route = routes.getOrDefault(ex.getRequestMethod() + " " + ex.getRequestURI().getRawPath(),
                    new Route(404, "{\"error\":\"not found\"}"));
            byte[] body = route.body().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(route.status(), body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    public StubServer on(String method, String path, int status, String body) {
        routes.put(method + " " + path, new Route(status, body));
        return this;
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public long count(String prefix) {
        return requests.stream().filter(r -> r.startsWith(prefix)).count();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}