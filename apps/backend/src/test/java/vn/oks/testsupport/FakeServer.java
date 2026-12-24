package vn.oks.testsupport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** An HTTP server that answers as a test tells it to, and notes every request in a journal that several servers can share. */
public final class FakeServer implements AutoCloseable {

    /** @param server the name of the server that got it */
    public record Request(String server, String method, String path, Map<String, String> headers, String body) {

        /** For assertions on what happened in which order. */
        public String line() {
            return server + " " + method + " " + path;
        }
    }

    public record Answer(int status, String body, Map<String, String> headers) {

        public static Answer status(int status) {
            return new Answer(status, "", Map.of());
        }

        public static Answer of(int status, String body) {
            return new Answer(status, body, Map.of());
        }
    }

    @FunctionalInterface
    public interface Behaviour {

        Answer answer(Request request) throws InterruptedException;
    }

    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final CountDownLatch closing = new CountDownLatch(1);
    private volatile Behaviour behaviour;

    /** @param journal has to stand being used by several threads */
    public FakeServer(String name, List<Request> journal, Behaviour behaviour) throws IOException {
        this.behaviour = behaviour;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/", exchange -> handle(name, journal, exchange));
        server.start();
    }

    public String origin() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void behave(Behaviour next) {
        behaviour = next;
    }

    /** Leaves the client waiting for as long as this server lives. */
    public Answer never() throws InterruptedException {
        closing.await();
        return Answer.status(503);
    }

    private void handle(String name, List<Request> journal, HttpExchange exchange) throws IOException {
        try (exchange) {
            Map<String, String> headers = new TreeMap<>();
            exchange.getRequestHeaders()
                    .forEach(
                            (header, values) -> headers.put(header.toLowerCase(Locale.ROOT), String.join(",", values)));
            Request request = new Request(
                    name,
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().toString(),
                    headers,
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            journal.add(request);
            Answer answer = behaviour.answer(request);
            answer.headers().forEach(exchange.getResponseHeaders()::add);
            byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(answer.status(), body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        threads.shutdownNow();
    }
}
