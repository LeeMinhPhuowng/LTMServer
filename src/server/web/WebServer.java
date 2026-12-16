package server.web;

import com.sun.net.httpserver.*;
import server.core.*;
import server.ws.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class WebServer {
    private final int port;
    private final String serverHost;

    public WebServer(int port) {
        this.port = port;
        this.serverHost = detectLocalIp();
    }

    public void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newCachedThreadPool());

        // REST API endpoints
        server.createContext("/api/config", this::handleConfig);
        server.createContext("/api/session", this::handleSession);
        server.createContext("/api/student-state", this::handleStudentState);
        server.createContext("/api/exam", this::handleExam);
        server.createContext("/api/problems", this::handleProblems);
        server.createContext("/api/model", this::handleModelSource);
        server.createContext("/api/submissions", this::handleSubmissions);
        server.createContext("/api/events", this::handleSseEvents);

        // SOAP Web Service endpoints (Part IV)
        WsDataHandler dh = new WsDataHandler();
        WsCharHandler ch = new WsCharHandler();
        WsObjectHandler oh = new WsObjectHandler();
        server.createContext("/JNPWS/DataService", new SoapServerHandler("DataService", dh, ch, oh));
        server.createContext("/JNPWS/CharacterService", new SoapServerHandler("CharacterService", dh, ch, oh));
        server.createContext("/JNPWS/ObjectService", new SoapServerHandler("ObjectService", dh, ch, oh));

        // Static Web UI files
        server.createContext("/", this::handleStatic);

        server.start();
        System.out.println("[Web & SOAP] Listening on http://localhost:" + port + " (LAN: http://" + serverHost + ":" + port + ")");
    }

    private void handleConfig(HttpExchange ex) throws IOException {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("host", ExamSession.getServerIp());
        cfg.put("localhost", "127.0.0.1");
        cfg.put("expectedServerIp", ExamSession.getServerIp());
        cfg.put("webPort", port);
        cfg.put("tcpBytePort", 2206);
        cfg.put("tcpDataPort", 2207);
        cfg.put("tcpCharPort", 2208);
        cfg.put("tcpObjectPort", 2209);
        cfg.put("udpDataPort", 2207);
        cfg.put("udpCharPort", 2208);
        cfg.put("udpObjectPort", 2209);
        cfg.put("rmiPort", 1099);
        cfg.put("rmiObjectPort", 1100);
        sendJson(ex, 200, JsonUtil.toJson(cfg));
    }

    @SuppressWarnings("unchecked")
    private void handleSession(HttpExchange ex) throws IOException {
        String sc = "";
        String ip = ExamSession.getServerIp();
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Object parsed = JsonUtil.parse(body);
            if (parsed instanceof Map<?, ?> raw) {
                Map<String, Object> m = (Map<String, Object>) raw;
                if (m.get("studentCode") instanceof String s && !s.isBlank()) sc = s.trim();
                if (m.get("serverIp") instanceof String sip && !sip.isBlank()) ip = sip.trim();
            }
            if (!sc.isBlank()) {
                ExamSession.registerStudent(sc, ip);
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("studentCode", sc);
        res.put("serverIp", ip);
        res.put("registeredCount", ExamSession.getRegisteredStudents().size());
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private void handleStudentState(HttpExchange ex) throws IOException {
        String sc = queryParam(ex.getRequestURI().getQuery(), "studentCode");
        if (sc == null || sc.isBlank()) sc = "B21DCCN001";
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("studentCode", sc.trim().toUpperCase());
        res.put("acceptedQCodes", new ArrayList<>(StreakTracker.getAcceptedForStudent(sc)));
        res.put("streaks", StreakTracker.getStreaksForStudent(sc));
        res.put("exam", ExamManager.getStatusMap(sc));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    @SuppressWarnings("unchecked")
    private void handleExam(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        String sc = queryParam(ex.getRequestURI().getQuery(), "studentCode");
        String ip = queryParam(ex.getRequestURI().getQuery(), "serverIp");

        if ("POST".equalsIgnoreCase(method)) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (!body.isBlank()) {
                Object parsed = JsonUtil.parse(body);
                if (parsed instanceof Map<?, ?> raw) {
                    Map<String, Object> m = (Map<String, Object>) raw;
                    if (m.get("studentCode") instanceof String s && !s.isBlank()) sc = s;
                    if (m.get("serverIp") instanceof String sip && !sip.isBlank()) ip = sip;
                }
            }
        }
        if (sc == null || sc.isBlank()) sc = "B21DCCN001";
        if (ip == null || ip.isBlank()) ip = ExamSession.getServerIp();

        if ("POST".equalsIgnoreCase(method) && path.endsWith("/start")) {
            sendJson(ex, 200, JsonUtil.toJson(ExamManager.startNewExam(sc, ip)));
            return;
        }
        if ("POST".equalsIgnoreCase(method) && path.endsWith("/finish")) {
            sendJson(ex, 200, JsonUtil.toJson(ExamManager.finishExam(sc)));
            return;
        }
        if ("POST".equalsIgnoreCase(method) && path.endsWith("/exit")) {
            sendJson(ex, 200, JsonUtil.toJson(ExamManager.exitExam(sc)));
            return;
        }
        sendJson(ex, 200, JsonUtil.toJson(ExamManager.getStatusMap(sc)));
    }

    private void handleProblems(HttpExchange ex) throws IOException {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ProblemInfo p : ProblemRegistry.getAll()) {
            list.add(p.toMap());
        }
        sendJson(ex, 200, JsonUtil.toJson(list));
    }

    private void handleModelSource(HttpExchange ex) throws IOException {
        String id = queryParam(ex.getRequestURI().getQuery(), "id");
        ProblemInfo p = ProblemRegistry.findById(id);
        String code = ProblemRegistry.getModelSourceForProblem(p);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", id == null ? "" : id);
        res.put("code", code);
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private void handleSubmissions(HttpExchange ex) throws IOException {
        if ("DELETE".equalsIgnoreCase(ex.getRequestMethod())) {
            String sc = queryParam(ex.getRequestURI().getQuery(), "studentCode");
            SubmissionStore.clearForStudent(sc);
            sendJson(ex, 200, "{\"ok\":true}");
            return;
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (SubmissionRecord r : SubmissionStore.getAll()) {
            list.add(r.toMap());
        }
        sendJson(ex, 200, JsonUtil.toJson(list));
    }

    private void handleSseEvents(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=UTF-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.getResponseHeaders().set("Connection", "keep-alive");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(200, 0);

        OutputStream os = ex.getResponseBody();
        BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        Consumer<SubmissionRecord> listener = rec -> queue.offer("data: " + JsonUtil.toJson(rec.toMap()) + "\n\n");
        SubmissionStore.addListener(listener);

        try {
            os.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            while (true) {
                String msg = queue.poll(15, TimeUnit.SECONDS);
                if (msg == null) {
                    os.write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
                } else {
                    os.write(msg.getBytes(StandardCharsets.UTF_8));
                }
                os.flush();
            }
        } catch (Exception ignored) {
        } finally {
            SubmissionStore.removeListener(listener);
            try { os.close(); } catch (IOException ignored) {}
        }
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (path == null || path.equals("/")) path = "/index.html";
        if (path.contains("..")) {
            ex.sendResponseHeaders(403, -1);
            return;
        }
        Path file = Paths.get("web", path.substring(1));
        if (!Files.exists(file) || Files.isDirectory(file)) {
            ex.sendResponseHeaders(404, -1);
            return;
        }
        String ct = "application/octet-stream";
        if (path.endsWith(".html")) ct = "text/html; charset=UTF-8";
        else if (path.endsWith(".css")) ct = "text/css; charset=UTF-8";
        else if (path.endsWith(".js")) ct = "application/javascript; charset=UTF-8";
        else if (path.endsWith(".json")) ct = "application/json; charset=UTF-8";

        byte[] bytes = Files.readAllBytes(file);
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private String queryParam(String query, String key) {
        if (query == null) return null;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && kv[0].equals(key)) {
                return URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private String detectLocalIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }
}
