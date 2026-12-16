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

public class UdpDataServer {
    private static final long TIMEOUT_MS = 5000L;
    private final int port;
    private final Map<String, PendingUdp> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService sweeper = Executors.newSingleThreadScheduledExecutor();

    private record PendingUdp(String studentCode, String qCode, ProblemInfo problem, Profile profile,
                              String sent, String expected, long startMs) {}

    public UdpDataServer(int port) {
        this.port = port;
    }

    public void start() {
        sweeper.scheduleAtFixedRate(this::sweepExpired, 1, 1, TimeUnit.SECONDS);
        Thread t = new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket(port)) {
                System.out.println("[UDP Data] Listening on port " + port + " (STRICT MODE, 5s timeout)");
                byte[] buf = new byte[16384];
                while (true) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    socket.receive(pkt);
                    String msg = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8);
                    handlePacket(socket, pkt.getAddress(), pkt.getPort(), msg);
                }
            } catch (IOException e) {
                System.err.println("[UDP Data] Error: " + e.getMessage());
            }
        }, "udp-data-server");
        t.setDaemon(true);
        t.start();
    }

    private void sweepExpired() {
        long now = System.currentTimeMillis();
        for (var e : pending.entrySet()) {
            if (now - e.getValue().startMs > TIMEOUT_MS) {
                PendingUdp s = pending.remove(e.getKey());
                if (s != null) {
                    SubmissionStore.record(s.studentCode, s.qCode, s.problem, "UDP_DATA", "TIMEOUT", s.profile,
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
                    SubmissionStore.record(msg, "", null, "UDP_DATA", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "Sai định dạng ;studentCode;qCode");
                    return;
                }
                String studentCode = parts[1].trim();
                String qCode = parts[2].trim();
                String scErr = ExamSession.validateStudentCode(studentCode);
                if (scErr != null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_DATA", "ERROR", Profile.STANDARD, "", "", msg, 0, scErr);
                    return;
                }
                ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("UDP_DATA", qCode);
                if (p == null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_DATA", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "Không tìm thấy qCode thuộc UDP Data type");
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
                    SubmissionStore.record("", reqId, null, "UDP_DATA", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "requestId không tồn tại hoặc đã hết hạn 5 giây");
                    return;
                }
                long dur = System.currentTimeMillis() - session.startMs;
                if (dur > TIMEOUT_MS) {
                    SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_DATA",
                            "TIMEOUT", session.profile, session.sent, session.expected, msg, dur,
                            "Quá thời gian 5 giây (" + dur + "ms)");
                    return;
                }
                boolean pass = msg.equals(session.expected);
                SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_DATA",
                        pass ? "PASS" : "FAIL", session.profile, session.sent, session.expected, msg, dur,
                        pass ? "Chính xác" : "Kết quả chưa khớp chính xác với đáp án kỳ vọng");
            }
        } catch (Exception e) {
            System.err.println("[UDP Data] Packet error: " + e.getMessage());
        }
    }

    private String[] generateTestCase(int qNum, String reqId, Profile profile) {
        switch (qNum) {
            case 1 -> {
                int n = profile == Profile.STRESS ? 80 : RandomUtil.nextInt(12, 25);
                List<Integer> all = new ArrayList<>();
                for (int i = 1; i <= n; i++) all.add(i);
                Collections.shuffle(all);
                int m = profile == Profile.EDGE ? n - 2 : RandomUtil.nextInt(n / 2, n - 3);
                List<Integer> present = all.subList(0, m);
                Set<Integer> presentSet = new HashSet<>(present);
                List<Integer> missing = new ArrayList<>();
                for (int i = 1; i <= n; i++) if (!presentSet.contains(i)) missing.add(i);
                String sent = reqId + ";" + n + ";" + present.stream().map(String::valueOf).collect(Collectors.joining(","));
                String exp = reqId + ";" + missing.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new String[]{sent, exp};
            }
            case 2 -> {
                int count = profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8);
                List<String> orig = new ArrayList<>(), tagged = new ArrayList<>();
                for (int i = 1; i <= count; i++) {
                    String s = RandomUtil.randomAlphaNum(RandomUtil.nextInt(5, 8));
                    orig.add(s);
                    tagged.add(s + ":" + i);
                }
                Collections.shuffle(tagged);
                return new String[]{reqId + ";" + String.join(",", tagged), reqId + ";" + String.join("", orig)};
            }
            case 3 -> {
                int digits = profile == Profile.STRESS ? 60 : RandomUtil.nextInt(15, 25);
                StringBuilder num = new StringBuilder();
                int sum = 0;
                for (int i = 0; i < digits; i++) {
                    int d = (i == 0) ? RandomUtil.nextInt(1, 9) : (profile == Profile.EDGE && i % 2 == 0 ? 0 : RandomUtil.nextInt(0, 9));
                    num.append(d);
                    sum += d;
                }
                return new String[]{reqId + ";" + num, reqId + ";" + sum};
            }
            case 4 -> {
                int n = profile == Profile.STRESS ? 80 : RandomUtil.nextInt(12, 25);
                int m = RandomUtil.nextInt(n / 2, n);
                List<Integer> present = new ArrayList<>();
                Set<Integer> set = new HashSet<>();
                for (int i = 0; i < m; i++) {
                    int v = RandomUtil.nextInt(1, n);
                    present.add(v);
                    set.add(v);
                }
                List<Integer> missing = new ArrayList<>();
                for (int i = 1; i <= n; i++) if (!set.contains(i)) missing.add(i);
                String sent = reqId + ";" + n + ";" + present.stream().map(String::valueOf).collect(Collectors.joining(","));
                String exp = reqId + ";" + missing.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new String[]{sent, exp};
            }
            case 5 -> {
                List<Integer> list = new ArrayList<>();
                int max = Integer.MIN_VALUE, min = Integer.MAX_VALUE;
                for (int i = 0; i < 50; i++) {
                    int v = profile == Profile.EDGE ? RandomUtil.nextInt(-10000, -1) : RandomUtil.nextInt(-5000, 5000);
                    list.add(v);
                    if (v > max) max = v;
                    if (v < min) min = v;
                }
                String sent = reqId + ";" + list.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new String[]{sent, reqId + ";" + max + "," + min};
            }
            case 6 -> {
                String orig = profile == Profile.EDGE ? "AZBYCX" : RandomUtil.randomUpper(profile == Profile.STRESS ? 35 : RandomUtil.nextInt(8, 16));
                int s = profile == Profile.EDGE ? 25 : RandomUtil.nextInt(1, 15);
                String encoded = RandomUtil.caesarShift(orig, -s);
                return new String[]{reqId + ";" + encoded + ";" + s, reqId + ";" + orig};
            }
            case 7 -> {
                Set<Integer> set = new LinkedHashSet<>();
                while (set.size() < 50) set.add(profile == Profile.EDGE ? RandomUtil.nextInt(-1000, -1) : RandomUtil.nextInt(-5000, 5000));
                List<Integer> list = new ArrayList<>(set);
                List<Integer> sorted = new ArrayList<>(list);
                Collections.sort(sorted);
                int secMin = sorted.get(1), secMax = sorted.get(sorted.size() - 2);
                String sent = reqId + ";" + list.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new String[]{sent, reqId + ";" + secMax + "," + secMin};
            }
            case 8 -> {
                int n = profile == Profile.EDGE ? 1 : profile == Profile.STRESS ? 95 : RandomUtil.nextInt(8, 25);
                List<Integer> primes = new ArrayList<>();
                int cur = 2;
                while (primes.size() < n) {
                    if (RandomUtil.isPrime(cur)) primes.add(cur);
                    cur++;
                }
                return new String[]{reqId + ";" + n, reqId + ";" + primes.stream().map(String::valueOf).collect(Collectors.joining(","))};
            }
            case 9 -> {
                int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 14);
                int k = profile == Profile.EDGE ? 2 : RandomUtil.nextInt(2, 6);
                int[] arr = new int[n];
                for (int i = 0; i < n; i++) arr[i] = profile == Profile.EDGE ? RandomUtil.nextInt(-50, -1) : RandomUtil.nextInt(1, 100);
                List<Integer> maxes = new ArrayList<>();
                for (int i = 0; i <= n - k; i++) {
                    int mx = arr[i];
                    for (int j = i + 1; j < i + k; j++) mx = Math.max(mx, arr[j]);
                    maxes.add(mx);
                }
                String sent = reqId + ";" + n + ";" + k + ";" + Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(","));
                return new String[]{sent, reqId + ";" + maxes.stream().map(String::valueOf).collect(Collectors.joining(","))};
            }
            case 10 -> {
                int d = profile == Profile.STRESS ? 30 : 12;
                StringBuilder sa = new StringBuilder(), sb = new StringBuilder();
                for (int i = 0; i < d; i++) {
                    sa.append(i == 0 ? RandomUtil.nextInt(5, 9) : RandomUtil.nextInt(0, 9));
                    sb.append(i == 0 ? RandomUtil.nextInt(1, 4) : RandomUtil.nextInt(0, 9));
                }
                BigInteger a = new BigInteger(sa.toString()), b = new BigInteger(sb.toString());
                return new String[]{reqId + ";" + a + ";" + b, reqId + ";" + a.add(b) + ";" + a.subtract(b)};
            }
            default -> throw new IllegalArgumentException("Unknown UDP_DATA qNum: " + qNum);
        }
    }
}
