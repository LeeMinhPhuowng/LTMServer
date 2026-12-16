package server.tcp;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class TcpByteServer {
    private final int port;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public TcpByteServer(int port) {
        this.port = port;
    }

    public void start() {
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(port)) {
                System.out.println("[TCP Byte] Listening on port " + port + " (STRICT MODE)");
                while (true) {
                    Socket s = ss.accept();
                    pool.submit(() -> handleClient(s));
                }
            } catch (IOException e) {
                System.err.println("[TCP Byte] Error: " + e.getMessage());
            }
        }, "tcp-byte-server");
        t.setDaemon(true);
        t.start();
    }

    private byte[] readRaw(InputStream is) throws IOException {
        byte[] buf = new byte[8192];
        int n = is.read(buf);
        if (n <= 0) return new byte[0];
        return Arrays.copyOf(buf, n);
    }

    private boolean looksLikeWriteUtf(byte[] raw) {
        if (raw.length < 3) return false;
        int len = ((raw[0] & 0xFF) << 8) | (raw[1] & 0xFF);
        return len == raw.length - 2 && raw[0] == 0;
    }

    private void handleClient(Socket socket) {
        long start = System.currentTimeMillis();
        String studentCode = "";
        String qCode = "";
        ProblemInfo problem = null;
        Profile profile = Profile.STANDARD;
        String sent = "";
        String expected = "";
        String received = "";
        try (socket) {
            socket.setSoTimeout(5000);
            InputStream is = socket.getInputStream();
            OutputStream os = socket.getOutputStream();

            byte[] headerRaw = readRaw(is);
            if (looksLikeWriteUtf(headerRaw)) {
                SubmissionStore.record("", "", null, "TCP_BYTE", "ERROR", profile, "", "",
                        Arrays.toString(headerRaw), System.currentTimeMillis() - start,
                        "Phát hiện dùng DataOutputStream.writeUTF() - phải dùng OutputStream.write(byte[])");
                return;
            }
            String header = new String(headerRaw, StandardCharsets.UTF_8).trim();
            String[] parts = header.split(";");
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                SubmissionStore.record(header, "", null, "TCP_BYTE", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Sai định dạng studentCode;qCode");
                return;
            }
            studentCode = parts[0].trim();
            qCode = parts[1].trim();
            String scErr = ExamSession.validateStudentCode(studentCode);
            if (scErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_BYTE", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, scErr);
                return;
            }
            String ipErr = ExamSession.validateLocalIpForStudent(studentCode, socket.getLocalAddress());
            if (ipErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_BYTE", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, ipErr);
                return;
            }
            problem = ProblemRegistry.findByCategoryAndQCode("TCP_BYTE", qCode);
            if (problem == null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_BYTE", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Không tìm thấy qCode thuộc TCP Byte Stream");
                return;
            }

            profile = StreakTracker.nextProfile(studentCode, qCode);
            String[] tc = generateTestCase(problem.qNum, profile);
            sent = tc[0];
            expected = tc[1];

            os.write(sent.getBytes(StandardCharsets.UTF_8));
            os.flush();

            byte[] respRaw = readRaw(is);
            long dur = System.currentTimeMillis() - start;
            if (looksLikeWriteUtf(respRaw)) {
                SubmissionStore.record(studentCode, qCode, problem, "TCP_BYTE", "FAIL", profile, sent, expected,
                        Arrays.toString(respRaw), dur,
                        "Phát hiện dùng writeUTF() khi gửi kết quả - phải dùng OutputStream.write(byte[])");
                return;
            }
            received = new String(respRaw, StandardCharsets.UTF_8);
            // Strip only optional trailing \r\n if client used println, reject leading/trailing spaces
            String recClean = received.replaceAll("[\\r\\n]+$", "");

            boolean pass = recClean.equals(expected);
            String msg = pass ? "Chính xác"
                    : (recClean.trim().equals(expected) ? "Dư khoảng trắng thừa ở đầu/cuối chuỗi kết quả"
                    : "Kết quả chưa khớp với đáp án kỳ vọng");

            SubmissionStore.record(studentCode, qCode, problem, "TCP_BYTE",
                    pass ? "PASS" : "FAIL", profile, sent, expected, recClean, dur, msg);
        } catch (SocketTimeoutException e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_BYTE", "TIMEOUT", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Quá thời gian 5 giây");
        } catch (Exception e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_BYTE", "ERROR", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Lỗi: " + e.getMessage());
        }
    }

    private String[] generateTestCase(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> { // Second largest value and its 0-based index
                int n = profile == Profile.STRESS ? 40 : profile == Profile.EDGE ? 6 : RandomUtil.nextInt(6, 12);
                Set<Integer> set = new LinkedHashSet<>();
                if (profile == Profile.EDGE) {
                    set.add(-100); set.add(-50); set.add(-1); set.add(0);
                }
                while (set.size() < n) set.add(RandomUtil.nextInt(profile == Profile.EDGE ? -200 : 1, profile == Profile.STRESS ? 9999 : 99));
                List<Integer> list = new ArrayList<>(set);
                Collections.shuffle(list);
                String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
                List<Integer> sorted = new ArrayList<>(list);
                Collections.sort(sorted);
                int second = sorted.get(sorted.size() - 2);
                int idx = list.indexOf(second);
                return new String[]{in, second + "," + idx};
            }
            case 2 -> { // Sum of |-separated ints
                int n = profile == Profile.STRESS ? 40 : profile == Profile.EDGE ? 8 : RandomUtil.nextInt(5, 10);
                List<Integer> list = new ArrayList<>();
                int sum = 0;
                for (int i = 0; i < n; i++) {
                    int v = profile == Profile.EDGE ? RandomUtil.nextInt(-50, 50)
                            : profile == Profile.STRESS ? RandomUtil.nextInt(100, 5000)
                            : RandomUtil.nextInt(1, 50);
                    list.add(v);
                    sum += v;
                }
                String in = list.stream().map(String::valueOf).collect(Collectors.joining("|"));
                return new String[]{in, String.valueOf(sum)};
            }
            case 3 -> { // Longest substring without repeating chars -> sub;len
                String s;
                if (profile == Profile.EDGE) {
                    s = "aaaaabcbdeeeee";
                } else {
                    String pool = profile == Profile.STRESS ? "abcdefghijklmnopqrstuvwxyz" : "abcdefghij";
                    int len = profile == Profile.STRESS ? 55 : RandomUtil.nextInt(10, 18);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < len; i++) sb.append(pool.charAt(RandomUtil.nextInt(0, pool.length() - 1)));
                    s = sb.toString();
                }
                int bestL = 0, bestLen = 0, l = 0;
                Map<Character, Integer> last = new HashMap<>();
                for (int r = 0; r < s.length(); r++) {
                    char c = s.charAt(r);
                    if (last.containsKey(c) && last.get(c) >= l) l = last.get(c) + 1;
                    last.put(c, r);
                    if (r - l + 1 > bestLen) {
                        bestLen = r - l + 1;
                        bestL = l;
                    }
                }
                String sub = s.substring(bestL, bestL + bestLen);
                return new String[]{s, sub + ";" + bestLen};
            }
            case 4 -> { // Collatz sequence -> "n ... 1; len"
                int n = profile == Profile.EDGE ? 3 : profile == Profile.STRESS ? 397 : RandomUtil.nextInt(6, 80);
                List<Integer> seq = new ArrayList<>();
                int cur = n;
                seq.add(cur);
                while (cur != 1) {
                    cur = (cur % 2 == 0) ? cur / 2 : 3 * cur + 1;
                    seq.add(cur);
                }
                String joined = seq.stream().map(String::valueOf).collect(Collectors.joining(" "));
                return new String[]{String.valueOf(n), joined + "; " + seq.size()};
            }
            case 5 -> { // Min distance and largest pair -> minDist,first,second
                int n = profile == Profile.STRESS ? 35 : RandomUtil.nextInt(6, 10);
                Set<Integer> set = new LinkedHashSet<>();
                if (profile == Profile.EDGE) {
                    // Create tie on min distance: (10,12) and (30,32) -> must pick largest pair (30,32)
                    set.addAll(List.of(10, 12, 20, 30, 32, 45));
                } else {
                    while (set.size() < n) set.add(RandomUtil.nextInt(1, profile == Profile.STRESS ? 500 : 50));
                }
                List<Integer> list = new ArrayList<>(set);
                Collections.shuffle(list);
                String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
                List<Integer> sorted = new ArrayList<>(list);
                Collections.sort(sorted);
                int minD = Integer.MAX_VALUE, a = 0, b = 0;
                for (int i = 1; i < sorted.size(); i++) {
                    int d = sorted.get(i) - sorted.get(i - 1);
                    if (d <= minD) { minD = d; a = sorted.get(i - 1); b = sorted.get(i); }
                }
                return new String[]{in, minD + "," + a + "," + b};
            }
            case 6 -> { // Sort evens asc, odds asc -> [2, 4];[1, 3]
                int n = profile == Profile.STRESS ? 35 : RandomUtil.nextInt(8, 12);
                List<Integer> list = new ArrayList<>();
                if (profile == Profile.EDGE) list.addAll(List.of(0, -4, -3, 2, 2, -1, 5));
                else for (int i = 0; i < n; i++) list.add(RandomUtil.nextInt(1, profile == Profile.STRESS ? 200 : 30));
                String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
                List<Integer> evens = list.stream().filter(x -> x % 2 == 0).sorted().collect(Collectors.toList());
                List<Integer> odds = list.stream().filter(x -> x % 2 != 0).sorted().collect(Collectors.toList());
                return new String[]{in, evens.toString() + ";" + odds.toString()};
            }
            case 7 -> { // LIS length
                int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 12);
                int[] arr = new int[n];
                if (profile == Profile.EDGE) {
                    arr = new int[]{10, 9, 8, 7, 7, 6, 5}; // Strictly decreasing with duplicate -> LIS = 1
                } else {
                    for (int i = 0; i < n; i++) arr[i] = RandomUtil.nextInt(1, 100);
                }
                String in = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(","));
                int[] dp = new int[arr.length];
                Arrays.fill(dp, 1);
                int best = 1;
                for (int i = 1; i < arr.length; i++) {
                    for (int j = 0; j < i; j++) if (arr[j] < arr[i]) dp[i] = Math.max(dp[i], dp[j] + 1);
                    best = Math.max(best, dp[i]);
                }
                return new String[]{in, String.valueOf(best)};
            }
            case 8 -> { // Sum of primes
                List<Integer> list = new ArrayList<>();
                if (profile == Profile.EDGE) {
                    list.addAll(List.of(0, 1, 2, -3, 4, 9, 15, 25, 29)); // 1, 0, -3, 9, 25 are traps!
                } else {
                    int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 12);
                    for (int i = 0; i < n; i++) list.add(RandomUtil.nextInt(1, profile == Profile.STRESS ? 300 : 50));
                }
                int sum = list.stream().filter(RandomUtil::isPrime).mapToInt(Integer::intValue).sum();
                String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new String[]{in, String.valueOf(sum)};
            }
            case 9 -> { // Two numbers whose sum is closest to 2 * avg
                int n = profile == Profile.STRESS ? 30 : RandomUtil.nextInt(6, 10);
                Set<Integer> set = new LinkedHashSet<>();
                while (set.size() < n) set.add(RandomUtil.nextInt(2, profile == Profile.STRESS ? 200 : 40));
                List<Integer> list = new ArrayList<>(set);
                String in = list.stream().map(String::valueOf).collect(Collectors.joining(","));
                double avg = list.stream().mapToInt(Integer::intValue).average().orElse(0);
                double target = 2 * avg;
                double bestDiff = Double.MAX_VALUE;
                int n1 = 0, n2 = 0;
                for (int i = 0; i < list.size(); i++) {
                    for (int j = i + 1; j < list.size(); j++) {
                        double diff = Math.abs((list.get(i) + list.get(j)) - target);
                        if (diff < bestDiff) {
                            bestDiff = diff;
                            n1 = Math.min(list.get(i), list.get(j));
                            n2 = Math.max(list.get(i), list.get(j));
                        }
                    }
                }
                return new String[]{in, n1 + "," + n2};
            }
            case 10 -> { // Longest contiguous subarray with sum % 3 == 0 -> start,end
                int n = profile == Profile.STRESS ? 35 : RandomUtil.nextInt(7, 12);
                int[] arr = new int[n];
                for (int i = 0; i < n; i++) arr[i] = RandomUtil.nextInt(1, 20);
                String in = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(","));
                int bestLen = -1, bestS = 0, bestE = 0;
                for (int i = 0; i < n; i++) {
                    int sum = 0;
                    for (int j = i; j < n; j++) {
                        sum += arr[j];
                        if (sum % 3 == 0 && (j - i + 1) > bestLen) {
                            bestLen = j - i + 1;
                            bestS = i;
                            bestE = j;
                        }
                    }
                }
                return new String[]{in, bestS + "," + bestE};
            }
            default -> throw new IllegalArgumentException("Unknown TCP_BYTE qNum: " + qNum);
        }
    }
}
