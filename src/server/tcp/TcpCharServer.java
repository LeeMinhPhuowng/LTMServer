package server.tcp;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class TcpCharServer {
    private final int port;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public TcpCharServer(int port) {
        this.port = port;
    }

    public void start() {
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(port)) {
                System.out.println("[TCP Char] Listening on port " + port + " (STRICT MODE)");
                while (true) {
                    Socket s = ss.accept();
                    pool.submit(() -> handleClient(s));
                }
            } catch (IOException e) {
                System.err.println("[TCP Char] Error: " + e.getMessage());
            }
        }, "tcp-char-server");
        t.setDaemon(true);
        t.start();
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
            BufferedReader br = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            String header = br.readLine();
            if (header == null || !header.contains(";")) {
                SubmissionStore.record(header == null ? "" : header, "", null, "TCP_CHAR", "ERROR", profile, "", "",
                        header == null ? "" : header, System.currentTimeMillis() - start, "Sai định dạng studentCode;qCode");
                return;
            }
            String[] parts = header.trim().split(";");
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                SubmissionStore.record(header, "", null, "TCP_CHAR", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Sai định dạng studentCode;qCode");
                return;
            }
            studentCode = parts[0].trim();
            qCode = parts[1].trim();
            String scErr = ExamSession.validateStudentCode(studentCode);
            if (scErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_CHAR", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, scErr);
                return;
            }
            String ipErr = ExamSession.validateLocalIpForStudent(studentCode, socket.getLocalAddress());
            if (ipErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_CHAR", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, ipErr);
                return;
            }
            problem = ProblemRegistry.findByCategoryAndQCode("TCP_CHAR", qCode);
            if (problem == null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_CHAR", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Không tìm thấy qCode thuộc TCP Character Stream");
                return;
            }

            profile = StreakTracker.nextProfile(studentCode, qCode);
            boolean pass = false;
            switch (problem.qNum) {
                case 1 -> {
                    String[] tlds = {".io", ".vn", ".com", ".edu", ".org", ".edu.vn"};
                    List<String> domains = new ArrayList<>();
                    int n = profile == Profile.STRESS ? 25 : RandomUtil.nextInt(8, 12);
                    for (int i = 0; i < n; i++) {
                        String tld = (i < 2) ? ".edu"
                                : (profile == Profile.EDGE && i == 2) ? ".edu.vn" // trap: .edu.vn is NOT .edu!
                                : tlds[RandomUtil.nextInt(0, 4)];
                        domains.add(RandomUtil.randomAlphaNum(RandomUtil.nextInt(5, 12)) + tld);
                    }
                    Collections.shuffle(domains);
                    List<String> edus = domains.stream().filter(d -> d.endsWith(".edu")).toList();
                    sent = String.join(", ", domains);
                    expected = String.join(", ", edus);
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 2 -> {
                    List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(6, 10));
                    sent = String.join(" ", words);
                    String longest = "";
                    for (String w : words) if (w.length() > longest.length()) longest = w;
                    int pos = sent.indexOf(longest);
                    expected = longest + " | " + pos;
                    bw.write(sent); bw.newLine(); bw.flush();
                    String r1 = readLineExact(br);
                    String r2 = readLineExact(br);
                    received = r1 + " | " + r2;
                    pass = r1.equals(longest) && r2.equals(String.valueOf(pos));
                }
                case 3 -> {
                    sent = RandomUtil.randomMixedWithSpecial(profile == Profile.STRESS ? 60 : RandomUtil.nextInt(15, 25));
                    StringBuilder alnum = new StringBuilder(), spec = new StringBuilder();
                    for (char c : sent.toCharArray()) {
                        if (Character.isLetterOrDigit(c)) alnum.append(c);
                        else spec.append(c);
                    }
                    expected = alnum + " | " + spec;
                    bw.write(sent); bw.newLine(); bw.flush();
                    String r1 = readLineExact(br), r2 = readLineExact(br);
                    received = r1 + " | " + r2;
                    pass = r1.equals(alnum.toString()) && r2.equals(spec.toString());
                }
                case 4 -> {
                    sent = RandomUtil.randomMixedWithSpecial(profile == Profile.STRESS ? 65 : RandomUtil.nextInt(18, 28));
                    StringBuilder out = new StringBuilder();
                    Set<Character> seen = new HashSet<>();
                    for (char c : sent.toCharArray()) if (Character.isLetter(c) && seen.add(c)) out.append(c);
                    expected = out.toString();
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 5 -> {
                    String base = "abcdeABCDE12345 ";
                    StringBuilder sb = new StringBuilder();
                    int len = profile == Profile.STRESS ? 55 : RandomUtil.nextInt(18, 26);
                    for (int i = 0; i < len; i++) sb.append(base.charAt(RandomUtil.nextInt(0, base.length() - 1)));
                    sent = sb.toString().trim();
                    Map<Character, Integer> freq = new LinkedHashMap<>();
                    for (char c : sent.toCharArray()) if (Character.isLetterOrDigit(c)) freq.merge(c, 1, Integer::sum);
                    StringBuilder exp = new StringBuilder();
                    for (var e : freq.entrySet()) if (e.getValue() > 1) exp.append(e.getKey()).append(":").append(e.getValue()).append(",");
                    expected = exp.toString();
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 6 -> {
                    String s1 = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 50 : RandomUtil.nextInt(14, 22));
                    String s2 = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(6, 12));
                    sent = s1 + " | " + s2;
                    Set<Character> ban = new HashSet<>();
                    for (char c : s2.toCharArray()) ban.add(c);
                    StringBuilder out = new StringBuilder();
                    for (char c : s1.toCharArray()) if (!ban.contains(c)) out.append(c);
                    expected = out.toString();
                    bw.write(s1); bw.newLine(); bw.write(s2); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 7 -> {
                    List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(6, 10));
                    for (int i = 0; i < words.size(); i++) {
                        if (RandomUtil.rnd().nextBoolean()) {
                            String w = words.get(i);
                            words.set(i, Character.toUpperCase(w.charAt(0)) + w.substring(1));
                        }
                    }
                    sent = String.join(" ", words);
                    List<String> sorted = new ArrayList<>(words);
                    Collections.sort(sorted);
                    expected = String.join(" ", sorted);
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 8 -> {
                    List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(7, 11));
                    sent = String.join(" ", words);
                    List<String> g1 = words.stream().filter(w -> w.length() < 4).collect(Collectors.toList());
                    List<String> g2 = words.stream().filter(w -> w.length() >= 4 && w.length() <= 7).collect(Collectors.toList());
                    List<String> g3 = words.stream().filter(w -> w.length() > 7).collect(Collectors.toList());
                    expected = g1 + "," + g2 + "," + g3;
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 9 -> {
                    List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(5, 9));
                    sent = String.join(" ", words);
                    expected = words.stream().map(w -> new StringBuilder(w).reverse().toString()).collect(Collectors.joining(" "));
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
                case 10 -> {
                    List<String> words = RandomUtil.randomWords(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(6, 10));
                    sent = String.join(" ", words);
                    expected = words.stream().filter(w -> RandomUtil.countVowels(w) >= 2).collect(Collectors.joining(", "));
                    bw.write(sent); bw.newLine(); bw.flush();
                    received = readLineExact(br);
                    pass = received.equals(expected);
                }
            }

            SubmissionStore.record(studentCode, qCode, problem, "TCP_CHAR",
                    pass ? "PASS" : "FAIL", profile, sent, expected, received,
                    System.currentTimeMillis() - start,
                    pass ? "Chính xác" : "Kết quả chưa khớp chính xác (kiểm tra cả khoảng trắng/hoa thường)");
        } catch (SocketTimeoutException e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_CHAR", "TIMEOUT", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Quá thời gian 5 giây");
        } catch (Exception e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_CHAR", "ERROR", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Lỗi: " + e.getMessage());
        }
    }

    private String readLineExact(BufferedReader br) throws IOException {
        String s = br.readLine();
        return s == null ? "" : s;
    }
}
