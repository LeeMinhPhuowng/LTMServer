package server.tcp;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class TcpDataServer {
    private static final float FLOAT_EPS = 1e-4f;
    private final int port;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public TcpDataServer(int port) {
        this.port = port;
    }

    public void start() {
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(port)) {
                System.out.println("[TCP Data] Listening on port " + port + " (STRICT MODE)");
                while (true) {
                    Socket s = ss.accept();
                    pool.submit(() -> handleClient(s));
                }
            } catch (IOException e) {
                System.err.println("[TCP Data] Error: " + e.getMessage());
            }
        }, "tcp-data-server");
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
            DataInputStream dis = new DataInputStream(socket.getInputStream());
            DataOutputStream dos = new DataOutputStream(socket.getOutputStream());

            String header = dis.readUTF();
            String[] parts = header.split(";");
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                SubmissionStore.record(header, "", null, "TCP_DATA", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Sai định dạng studentCode;qCode");
                return;
            }
            studentCode = parts[0].trim();
            qCode = parts[1].trim();
            String scErr = ExamSession.validateStudentCode(studentCode);
            if (scErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_DATA", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, scErr);
                return;
            }
            String ipErr = ExamSession.validateLocalIpForStudent(studentCode, socket.getLocalAddress());
            if (ipErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_DATA", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, ipErr);
                return;
            }
            problem = ProblemRegistry.findByCategoryAndQCode("TCP_DATA", qCode);
            if (problem == null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_DATA", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Không tìm thấy qCode thuộc TCP Data Stream");
                return;
            }

            profile = StreakTracker.nextProfile(studentCode, qCode);
            boolean pass = false;
            String failMsg = "Kết quả chưa khớp với đáp án kỳ vọng";

            switch (problem.qNum) {
                case 1 -> {
                    int a = profile == Profile.EDGE ? -45 : profile == Profile.STRESS ? RandomUtil.nextInt(1000, 9999) : RandomUtil.nextInt(5, 100);
                    int b = profile == Profile.EDGE ? 0 : profile == Profile.STRESS ? RandomUtil.nextInt(1000, 9999) : RandomUtil.nextInt(5, 100);
                    dos.writeInt(a); dos.writeInt(b); dos.flush();
                    sent = "a=" + a + ", b=" + b;
                    int expSum = a + b, expProd = a * b;
                    expected = "sum=" + expSum + ", prod=" + expProd;
                    int rSum = dis.readInt(), rProd = dis.readInt();
                    received = "sum=" + rSum + ", prod=" + rProd;
                    pass = (rSum == expSum && rProd == expProd);
                }
                case 2 -> {
                    int a = profile == Profile.EDGE ? 17 : profile == Profile.STRESS ? RandomUtil.nextInt(200, 1000) : RandomUtil.nextInt(6, 80);
                    int b = profile == Profile.EDGE ? 19 : profile == Profile.STRESS ? RandomUtil.nextInt(200, 1000) : RandomUtil.nextInt(6, 80);
                    dos.writeInt(a); dos.writeInt(b); dos.flush();
                    sent = "a=" + a + ", b=" + b;
                    int g = RandomUtil.gcd(a, b);
                    int l = (a / g) * b;
                    int sum = a + b, prod = a * b;
                    expected = g + ", " + l + ", " + sum + ", " + prod;
                    int rg = dis.readInt(), rl = dis.readInt(), rs = dis.readInt(), rp = dis.readInt();
                    received = rg + ", " + rl + ", " + rs + ", " + rp;
                    pass = (rg == g && rl == l && rs == sum && rp == prod);
                }
                case 3 -> {
                    int n = profile == Profile.EDGE ? 16 : profile == Profile.STRESS ? RandomUtil.nextInt(100000, 999999) : RandomUtil.nextInt(100, 30000);
                    dos.writeInt(n); dos.flush();
                    sent = String.valueOf(n);
                    expected = Integer.toBinaryString(n) + ";" + Integer.toHexString(n).toUpperCase();
                    received = dis.readUTF();
                    pass = received.equals(expected);
                }
                case 4 -> {
                    int len = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 16);
                    String orig = profile == Profile.EDGE ? "AZBYCX" : RandomUtil.randomUpper(len);
                    int s = profile == Profile.EDGE ? 25 : RandomUtil.nextInt(1, 15);
                    String encoded = RandomUtil.caesarShift(orig, -s);
                    dos.writeUTF(encoded); dos.writeInt(s); dos.flush();
                    sent = "encoded=" + encoded + ", s=" + s;
                    expected = orig;
                    received = dis.readUTF();
                    pass = received.equals(expected);
                }
                case 5 -> {
                    int n = profile == Profile.STRESS ? 35 : profile == Profile.EDGE ? 5 : RandomUtil.nextInt(5, 10);
                    int[] arr = new int[n];
                    dos.writeInt(n);
                    int sum = 0;
                    for (int i = 0; i < n; i++) {
                        arr[i] = profile == Profile.EDGE ? 7 : RandomUtil.nextInt(1, 50); // EDGE: zero variance
                        dos.writeInt(arr[i]);
                        sum += arr[i];
                    }
                    dos.flush();
                    sent = "n=" + n + ", arr=" + Arrays.toString(arr);
                    float mean = (float) sum / n;
                    float var = 0f;
                    for (int v : arr) var += (v - mean) * (v - mean);
                    var /= n;
                    expected = sum + ", " + mean + ", " + var;
                    int rSum = dis.readInt();
                    float rMean = dis.readFloat();
                    float rVar = dis.readFloat();
                    received = rSum + ", " + rMean + ", " + rVar;
                    pass = rSum == sum && Math.abs(rMean - mean) <= FLOAT_EPS && Math.abs(rVar - var) <= FLOAT_EPS;
                }
                case 6 -> {
                    int n = profile == Profile.STRESS ? 100 : profile == Profile.EDGE ? 12 : RandomUtil.nextInt(15, 30);
                    int[] rolls = new int[n];
                    int[] cnt = new int[7];
                    dos.writeInt(n);
                    for (int i = 0; i < n; i++) {
                        // EDGE: face 3 and 5 never appear (prob = 0.0f)
                        rolls[i] = profile == Profile.EDGE ? (new int[]{1, 2, 4, 6})[i % 4] : RandomUtil.nextInt(1, 6);
                        cnt[rolls[i]]++;
                        dos.writeInt(rolls[i]);
                    }
                    dos.flush();
                    sent = "n=" + n + ", rolls=" + Arrays.toString(rolls);
                    float[] expP = new float[6], recP = new float[6];
                    for (int i = 0; i < 6; i++) expP[i] = (float) cnt[i + 1] / n;
                    expected = Arrays.toString(expP);
                    boolean ok = true;
                    for (int i = 0; i < 6; i++) {
                        recP[i] = dis.readFloat();
                        if (Math.abs(recP[i] - expP[i]) > FLOAT_EPS) ok = false;
                    }
                    received = Arrays.toString(recP);
                    pass = ok;
                }
                case 7 -> {
                    int n = profile == Profile.EDGE ? 1 : profile == Profile.STRESS ? RandomUtil.nextInt(100000, 999999) : RandomUtil.nextInt(10, 5000);
                    dos.writeInt(n); dos.flush();
                    sent = String.valueOf(n);
                    expected = Integer.toBinaryString(n);
                    received = dis.readUTF();
                    pass = received.equals(expected);
                }
                case 8 -> {
                    int n = profile == Profile.EDGE ? 8 : profile == Profile.STRESS ? RandomUtil.nextInt(100000, 999999) : RandomUtil.nextInt(50, 5000);
                    dos.writeInt(n); dos.flush();
                    sent = String.valueOf(n);
                    String oct = Integer.toOctalString(n);
                    String hex = Integer.toHexString(n).toUpperCase();
                    expected = oct + " | " + hex;
                    String rOct = dis.readUTF(), rHex = dis.readUTF();
                    received = rOct + " | " + rHex;
                    pass = rOct.equals(oct) && rHex.equals(hex);
                }
                case 9 -> {
                    int n = profile == Profile.STRESS ? 25 : RandomUtil.nextInt(7, 11);
                    int[] arr = profile == Profile.EDGE ? new int[]{9, 8, 7, 6, 5} : new int[n];
                    if (profile != Profile.EDGE) for (int i = 0; i < n; i++) arr[i] = RandomUtil.nextInt(1, 50);
                    String csv = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(","));
                    dos.writeUTF(csv); dos.flush();
                    sent = csv;
                    int[] dp = new int[arr.length], prev = new int[arr.length];
                    Arrays.fill(dp, 1); Arrays.fill(prev, -1);
                    int bestIdx = 0;
                    for (int i = 1; i < arr.length; i++) {
                        for (int j = 0; j < i; j++) {
                            if (arr[j] < arr[i] && dp[j] + 1 > dp[i]) { dp[i] = dp[j] + 1; prev[i] = j; }
                        }
                        if (dp[i] > dp[bestIdx]) bestIdx = i;
                    }
                    List<Integer> lis = new ArrayList<>();
                    for (int cur = bestIdx; cur != -1; cur = prev[cur]) lis.add(arr[cur]);
                    Collections.reverse(lis);
                    String expLis = lis.stream().map(String::valueOf).collect(Collectors.joining(","));
                    int expLen = lis.size();
                    expected = expLis + " (len=" + expLen + ")";
                    String rLis = dis.readUTF();
                    int rLen = dis.readInt();
                    received = rLis + " (len=" + rLen + ")";
                    pass = (rLen == expLen) && isValidSubsequence(arr, rLis, expLen);
                }
                case 10 -> {
                    int n = profile == Profile.STRESS ? 30 : RandomUtil.nextInt(5, 10);
                    int k = profile == Profile.EDGE ? n * 3 + 2 : RandomUtil.nextInt(1, n + 5);
                    int[] arr = new int[n];
                    for (int i = 0; i < n; i++) arr[i] = RandomUtil.nextInt(1, 100);
                    String csv = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(","));
                    dos.writeInt(k); dos.writeUTF(csv); dos.flush();
                    sent = "k=" + k + ", arr=" + csv;
                    int shift = k % n;
                    int[] rot = new int[n];
                    for (int i = 0; i < n; i++) rot[(i + shift) % n] = arr[i];
                    expected = Arrays.stream(rot).mapToObj(String::valueOf).collect(Collectors.joining(","));
                    received = dis.readUTF();
                    pass = received.equals(expected);
                }
            }

            if (pass && dis.available() > 0) {
                pass = false;
                failMsg = "Dư " + dis.available() + " byte thừa chưa đọc trong luồng DataInputStream";
            }

            SubmissionStore.record(studentCode, qCode, problem, "TCP_DATA",
                    pass ? "PASS" : "FAIL", profile, sent, expected, received,
                    System.currentTimeMillis() - start, pass ? "Chính xác" : failMsg);
        } catch (SocketTimeoutException e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_DATA", "TIMEOUT", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Quá thời gian 5 giây");
        } catch (Exception e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_DATA", "ERROR", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Lỗi: " + e.getMessage());
        }
    }

    private boolean isValidSubsequence(int[] arr, String rLis, int expLen) {
        try {
            String[] ps = rLis.split(",");
            if (ps.length != expLen) return false;
            int[] sub = new int[expLen];
            for (int i = 0; i < expLen; i++) sub[i] = Integer.parseInt(ps[i]);
            for (int i = 1; i < expLen; i++) if (sub[i] <= sub[i - 1]) return false;
            int idx = 0;
            for (int v : arr) if (idx < expLen && v == sub[idx]) idx++;
            return idx == expLen;
        } catch (Exception e) {
            return false;
        }
    }
}
