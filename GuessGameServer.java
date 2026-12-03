
    import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuessGameServer {

    private static class GameSession {
        final int target;
        int attempts = 0;
        boolean won = false;

        GameSession(int target) {
            this.target = target;
        }
    }

    private static final Map<String, GameSession> sessions = new ConcurrentHashMap<>();
    private static final Random random = new Random();

    public static void main(String[] args) throws IOException {
        int port = 8080;
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/api/new-game", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
                return;
            }

            String gameId = UUID.randomUUID().toString();
            int secret = random.nextInt(100) + 1; // 1 to 100
            sessions.put(gameId, new GameSession(secret));

            String json = String.format("{\"gameId\":\"%s\",\"min\":1,\"max\":100,\"attempts\":0}", gameId);
            sendJson(exchange, 200, json);
        });

        server.createContext("/api/guess", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
                return;
            }

            String body = readBody(exchange.getRequestBody());
            String gameId = extractString(body, "\"gameId\"\\s*:\\s*\"([^\"]+)\"");
            Integer guess = extractInt(body, "\"guess\"\\s*:\\s*(-?\\d+)");

            if (gameId == null || guess == null || guess < 1 || guess > 100) {
                sendJson(exchange, 400, "{\"error\":\"Provide a valid gameId and guess between 1 and 100.\"}");
                return;
            }

            GameSession session = sessions.get(gameId);
            if (session == null) {
                sendJson(exchange, 404, "{\"error\":\"Game session not found. Start a new game.\"}");
                return;
            }

            session.attempts++;
            String status;
            String message;

            if (guess < session.target) {
                status = "LOW";
                message = "Too low! Aim higher.";
            } else if (guess > session.target) {
                status = "HIGH";
                message = "Too high! Aim lower.";
            } else {
                status = "WIN";
                session.won = true;
                message = "Spot on! You cracked it in " + session.attempts + (session.attempts == 1 ? " try!" : " tries!");
            }

            String json = String.format(
                "{\"status\":\"%s\",\"message\":\"%s\",\"attempts\":%d,\"won\":%b}",
                status, escapeJson(message), session.attempts, session.won
            );
            sendJson(exchange, 200, json);
        });

        server.setExecutor(null);
        server.start();
        System.out.println("GuessGameServer running at http://localhost:" + port);
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static String readBody(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String extractString(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static Integer extractInt(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (!m.find()) return null;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}

