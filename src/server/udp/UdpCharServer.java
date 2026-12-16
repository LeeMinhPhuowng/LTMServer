package server.udp;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.IOException;
import java.math.BigInteger;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class UdpCharServer {
    private static final long TIMEOUT_MS = 5000L;
    private final int port;
    private final Map<String, PendingUdp> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService sweeper = Executors.newSingleThreadScheduledExecutor();

    private record PendingUdp(String studentCode, String qCode, ProblemInfo problem, Profile profile,
                              String sent, String expected, long startMs) {}

    public UdpCharServer(int port) {
        this.port = port;
    }

    public void start() {
        sweeper.scheduleAtFixedRate(this::sweepExpired, 1, 1, TimeUnit.SECONDS);
        Thread t = new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket(port)) {
                System.out.println("[UDP Char] Listening on port " + port + " (STRICT MODE, 5s timeout)");
                byte[] buf = new byte[16384];
                while (true) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    socket.receive(pkt);
                    String msg = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8);
                    handlePacket(socket, pkt.getAddress(), pkt.getPort(), msg);
                }
            } catch (IOException e) {
                System.err.println("[UDP Char] Error: " + e.getMessage());
            }
        }, "udp-char-server");
        t.setDaemon(true);
        t.start();
    }

    private void sweepExpired() {
        long now = System.currentTimeMillis();
        for (var e : pending.entrySet()) {
            if (now - e.getValue().startMs > TIMEOUT_MS) {
                PendingUdp s = pending.remove(e.getKey());
                if (s != null) {
                    SubmissionStore.record(s.studentCode, s.qCode, s.problem, "UDP_CHAR", "TIMEOUT", s.profile,
                            s.sent, s.expected, "", now - s.startMs, "Quá thời gian 5 giây (không nhận được gói trả lời)");
                }
            }
        }
    }

    private void handlePacket(DatagramSocket socket, InetAddress addr, int clientPort, String rawMsg) {
        try {
            String msg = rawMsg.replaceAll("[\\r\\n]+$", "");
            if (msg.startsWith(";")) {
                String[] parts = msg.split(";");
                if (parts.length != 3 || parts[1].isBlank() || parts[2].isBlank()) {
                    SubmissionStore.record(msg, "", null, "UDP_CHAR", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "Sai định dạng ;studentCode;qCode");
                    return;
                }
                String studentCode = parts[1].trim();
                String qCode = parts[2].trim();
                String scErr = ExamSession.validateStudentCode(studentCode);
                if (scErr != null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_CHAR", "ERROR", Profile.STANDARD, "", "", msg, 0, scErr);
                    return;
                }
                ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("UDP_CHAR", qCode);
                if (p == null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_CHAR", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "Không tìm thấy qCode thuộc UDP Character");
                    return;
                }
                Profile profile = StreakTracker.nextProfile(studentCode, qCode);
                String reqId = RandomUtil.randomRequestId();
                String[] tc = generateTestCase(p.qNum, reqId, profile);
                pending.put(reqId, new PendingUdp(studentCode, qCode, p, profile, tc[0], tc[1], System.currentTimeMillis()));
                byte[] out = tc[0].getBytes(StandardCharsets.UTF_8);
                socket.send(new DatagramPacket(out, out.length, addr, clientPort));
            } else {
                int sep = msg.indexOf(';');
                if (sep <= 0) return;
                String reqId = msg.substring(0, sep);
                PendingUdp session = pending.remove(reqId);
                if (session == null) {
                    SubmissionStore.record("", reqId, null, "UDP_CHAR", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "requestId không tồn tại hoặc đã hết hạn 5 giây");
                    return;
                }
                long dur = System.currentTimeMillis() - session.startMs;
                if (dur > TIMEOUT_MS) {
                    SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_CHAR",
                            "TIMEOUT", session.profile, session.sent, session.expected, msg, dur,
                            "Quá thời gian 5 giây (" + dur + "ms)");
                    return;
                }
                boolean pass = msg.equals(session.expected);
                SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_CHAR",
                        pass ? "PASS" : "FAIL", session.profile, session.sent, session.expected, msg, dur,
                        pass ? "Chính xác" : "Kết quả chưa khớp chính xác với đáp án kỳ vọng");
            }
        } catch (Exception e) {
            System.err.println("[UDP Char] Packet error: " + e.getMessage());
        }
    }

    private String[] generateTestCase(int qNum, String reqId, Profile profile) {
        switch (qNum) {
            case 1 -> { // 1-based positions per docx example ("8:4,9,")
                String pool = "abcd1234AB";
                int len = profile == Profile.STRESS ? 50 : 20;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(pool.charAt(RandomUtil.nextInt(0, pool.length() - 1)));
                String data = sb.toString();
                Map<Character, List<Integer>> pos = new LinkedHashMap<>();
                for (int i = 0; i < data.length(); i++) {
                    pos.computeIfAbsent(data.charAt(i), k -> new ArrayList<>()).add(i + 1);
                }
                char bestC = data.charAt(0);
                int bestCnt = 0;
                for (var e : pos.entrySet()) {
                    if (e.getValue().size() > bestCnt) { bestCnt = e.getValue().size(); bestC = e.getKey(); }
                }
                StringBuilder p1 = new StringBuilder();
                for (int idx : pos.get(bestC)) p1.append(idx).append(",");
                return new String[]{reqId + ";" + data, reqId + ";" + bestC + ":" + p1};
            }
            case 2 -> {
                int bits = profile == Profile.STRESS ? 48 : 16;
                StringBuilder b1 = new StringBuilder("1"), b2 = new StringBuilder("1");
                for (int i = 1; i < bits; i++) {
                    b1.append(RandomUtil.nextInt(0, 1));
                    b2.append(RandomUtil.nextInt(0, 1));
                }
                BigInteger sum = new BigInteger(b1.toString(), 2).add(new BigInteger(b2.toString(), 2));
                return new String[]{reqId + ";" + b1 + "," + b2, reqId + ";" + sum};
            }
            case 3 -> {
                String s1 = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 50 : RandomUtil.nextInt(14, 22));
                String s2 = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(6, 10));
                Set<Character> ban = new HashSet<>();
                for (char c : s2.toCharArray()) ban.add(c);
                StringBuilder out = new StringBuilder();
                for (char c : s1.toCharArray()) if (!ban.contains(c)) out.append(c);
                return new String[]{reqId + ";" + s1 + ";" + s2, reqId + ";" + out};
            }
            case 4 -> {
                String raw = profile == Profile.EDGE ? "nGuYeN vAn   tUaN" : RandomUtil.randomMixedCaseName();
                return new String[]{reqId + ";" + raw, reqId + ";" + RandomUtil.capitalizeWords(raw)};
            }
            case 5 -> {
                String raw = RandomUtil.randomMixedWithSpecial(profile == Profile.STRESS ? 60 : RandomUtil.nextInt(18, 28));
                StringBuilder out = new StringBuilder();
                Set<Character> seen = new HashSet<>();
                for (char c : raw.toCharArray()) if (Character.isLetter(c) && seen.add(c)) out.append(c);
                return new String[]{reqId + ";" + raw, reqId + ";" + out};
            }
            case 6 -> {
                String pool = "aAbBcCdDeEfFgG";
                int len = profile == Profile.STRESS ? 60 : 24;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(pool.charAt(RandomUtil.nextInt(0, pool.length() - 1)));
                String data = sb.toString();
                Map<Character, Integer> freq = new LinkedHashMap<>();
                for (char c : data.toCharArray()) freq.merge(c, 1, Integer::sum);
                StringBuilder out = new StringBuilder();
                for (var e : freq.entrySet()) out.append(e.getValue()).append(e.getKey());
                return new String[]{reqId + ";" + data, reqId + ";" + out};
            }
            case 7 -> {
                String pool = "abcdefg";
                int len = profile == Profile.STRESS ? 50 : 16;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(pool.charAt(RandomUtil.nextInt(0, pool.length() - 1)));
                String data = sb.toString();
                Map<Character, Integer> freq = new HashMap<>();
                for (char c : data.toCharArray()) freq.merge(c, 1, Integer::sum);
                List<Map.Entry<Character, Integer>> entries = new ArrayList<>(freq.entrySet());
                entries.sort((e1, e2) -> {
                    int cmp = Integer.compare(e2.getValue(), e1.getValue());
                    return cmp != 0 ? cmp : Character.compare(e1.getKey(), e2.getKey());
                });
                String out = entries.stream().map(e -> e.getKey() + ":" + e.getValue()).collect(Collectors.joining(","));
                return new String[]{reqId + ";" + data, reqId + ";" + out};
            }
            case 8 -> {
                List<String> words = new ArrayList<>(RandomUtil.randomWords(profile == Profile.STRESS ? 15 : 5));
                String[] vowelWords = {"a", "ae", "io", "ou", "ai", "eu", "i"};
                words.add(vowelWords[RandomUtil.nextInt(0, vowelWords.length - 1)]);
                words.add(vowelWords[RandomUtil.nextInt(0, vowelWords.length - 1)]);
                Collections.shuffle(words);
                String data = String.join(" ", words);
                String out = words.stream().filter(w -> w.toLowerCase().matches("[aeiou]+")).collect(Collectors.joining(","));
                return new String[]{reqId + ";" + data, reqId + ";" + out};
            }
            case 9 -> {
                List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8));
                String data = String.join(" ", words);
                List<String> sorted = new ArrayList<>(words);
                sorted.sort(Comparator.reverseOrder());
                return new String[]{reqId + ";" + data, reqId + ";" + String.join(",", sorted)};
            }
            default -> throw new IllegalArgumentException("Unknown UDP_CHAR qNum: " + qNum);
        }
    }
}
