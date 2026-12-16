package server.ws;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class WsDataHandler {
    private static final long TIMEOUT_MS = 5000L;
    private record PendingWs(ProblemInfo p, Profile profile, String sentDesc,
                             boolean expect2D, String expectedNorm, String expectedDisplay, long startMs) {}
    private final Map<String, PendingWs> pending = new ConcurrentHashMap<>();

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    public String handleGetData(String studentCode, String qCode) {
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("WS_DATA", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_DATA", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc Data Web Service");
            return "<return/>";
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        StringBuilder xml = new StringBuilder();
        String sentDesc;
        String expNorm;
        String expDisp;
        boolean expect2D = false;

        switch (p.qNum) {
            case 1 -> {
                int[] arr = profile == Profile.EDGE ? new int[]{-10, 0, 10, -5, 5}
                        : randArr(profile == Profile.STRESS ? 30 : 6, 1, 100);
                int sum = Arrays.stream(arr).sum();
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = String.valueOf(sum);
                expDisp = expNorm;
            }
            case 2 -> {
                int n = profile == Profile.STRESS ? 25 : RandomUtil.nextInt(6, 9);
                int k = profile == Profile.EDGE ? 1 : RandomUtil.nextInt(2, n - 1);
                int[] rest = randUniqueArr(n, 1, 200);
                int[] arr = new int[n + 1];
                arr[0] = k;
                System.arraycopy(rest, 0, arr, 1, n);
                int[] sorted = rest.clone();
                Arrays.sort(sorted);
                int kthMax = sorted[n - k], kthMin = sorted[k - 1];
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = kthMax + "," + kthMin;
                expDisp = "[" + kthMax + ", " + kthMin + "]";
            }
            case 3 -> { // int[][] frequency pairs
                expect2D = true;
                int[] arr = randArr(profile == Profile.STRESS ? 25 : 8, 1, 5);
                Map<Integer, Integer> freq = new LinkedHashMap<>();
                for (int v : arr) freq.merge(v, 1, Integer::sum);
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                List<String> rows = new ArrayList<>();
                for (var e : freq.entrySet()) rows.add("[" + e.getKey() + "," + e.getValue() + "]");
                expNorm = String.join(";", rows);
                expDisp = "[" + String.join(", ", rows) + "]";
            }
            case 4 -> {
                int[] arr = profile == Profile.EDGE ? new int[]{5, 5, 5, 5} : randArr(profile == Profile.STRESS ? 30 : 10, 1, 6);
                List<Integer> uniq = new ArrayList<>(new LinkedHashSet<>(Arrays.stream(arr).boxed().toList()));
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = uniq.stream().map(String::valueOf).collect(Collectors.joining(","));
                expDisp = uniq.toString();
            }
            case 5 -> {
                int[] arr = randArr(profile == Profile.STRESS ? 24 : 8, 1, 50);
                List<Integer> ev = new ArrayList<>(), od = new ArrayList<>();
                for (int v : arr) if (v % 2 == 0) ev.add(v); else od.add(v);
                List<Integer> res = new ArrayList<>();
                int i = 0, j = 0;
                while (i < ev.size() || j < od.size()) {
                    if (i < ev.size()) res.add(ev.get(i++));
                    if (j < od.size()) res.add(od.get(j++));
                }
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = res.stream().map(String::valueOf).collect(Collectors.joining(","));
                expDisp = res.toString();
            }
            case 6 -> {
                int[] arr = profile == Profile.EDGE ? new int[]{1, 2, 16, 255} : randArr(profile == Profile.STRESS ? 15 : 5, 5, 500);
                List<String> bins = Arrays.stream(arr).mapToObj(Integer::toBinaryString).toList();
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = String.join(",", bins);
                expDisp = bins.toString();
            }
            case 7 -> { // int[][] prime factors
                expect2D = true;
                int[] arr = profile == Profile.EDGE ? new int[]{2, 97, 64} : randArr(profile == Profile.STRESS ? 10 : 4, 12, 200);
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                List<String> rows = new ArrayList<>();
                for (int v : arr) {
                    List<Integer> fs = factorize(v);
                    rows.add("[" + fs.stream().map(String::valueOf).collect(Collectors.joining(",")) + "]");
                }
                expNorm = String.join(";", rows);
                expDisp = "[" + String.join(", ", rows) + "]";
            }
            case 8 -> { // String[][] [octal, HEX]
                expect2D = true;
                int[] arr = profile == Profile.EDGE ? new int[]{8, 16, 255} : randArr(profile == Profile.STRESS ? 10 : 4, 20, 500);
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                List<String> rows = new ArrayList<>();
                for (int v : arr) {
                    rows.add("[" + Integer.toOctalString(v) + "," + Integer.toHexString(v).toUpperCase() + "]");
                }
                expNorm = String.join(";", rows);
                expDisp = "[" + String.join(", ", rows) + "]";
            }
            case 9 -> {
                int[] dens = {4, 5, 8, 10, 20, 25};
                int den = dens[RandomUtil.nextInt(0, dens.length - 1)];
                int num = RandomUtil.nextInt(1, den * 3);
                double val = (double) num / den;
                int g = RandomUtil.gcd(num, den);
                int rn = num / g, rd = den / g;
                xml.append("<return>").append(val).append("</return>");
                sentDesc = String.valueOf(val);
                expNorm = rn + "," + rd;
                expDisp = "[" + rn + ", " + rd + "]";
            }
            case 10 -> {
                int n = profile == Profile.EDGE ? 1 : profile == Profile.STRESS ? 360 : RandomUtil.nextInt(12, 60);
                double val = n + RandomUtil.nextInt(1, 9) / 10.0;
                List<Integer> divs = new ArrayList<>();
                for (int i = 1; i <= n; i++) if (n % i == 0) divs.add(i);
                List<Integer> res = new ArrayList<>();
                res.add(divs.size());
                res.addAll(divs);
                xml.append("<return>").append(val).append("</return>");
                sentDesc = String.valueOf(val);
                expNorm = res.stream().map(String::valueOf).collect(Collectors.joining(","));
                expDisp = res.toString();
            }
            case 11 -> {
                int[] arr = profile == Profile.EDGE ? new int[]{3, 30, 34, 5, 9} : randArr(profile == Profile.STRESS ? 15 : 6, 10, 999);
                for (int v : arr) xml.append("<return>").append(v).append("</return>");
                sentDesc = Arrays.toString(arr);
                List<String> strs = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.toList());
                strs.sort((a, b) -> (b + a).compareTo(a + b));
                expNorm = String.join("", strs);
                expDisp = expNorm;
            }
            default -> { return "<return/>"; }
        }

        pending.put(key(studentCode, qCode), new PendingWs(p, profile, sentDesc, expect2D, expNorm, expDisp, System.currentTimeMillis()));
        return xml.toString();
    }

    public void handleSubmitData(String studentCode, String qCode, List<String> flatValues, List<List<String>> rows2D) {
        PendingWs sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_DATA", "ERROR", Profile.STANDARD, "", "",
                    flatValues.toString(), 0, "Chưa gọi getData hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "WS_DATA", "TIMEOUT", sess.profile,
                    sess.sentDesc, sess.expectedDisplay, flatValues.toString(), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }

        boolean pass;
        String receivedDisp;
        String failMsg = "Kết quả gửi lên chưa khớp chính xác";
        if (sess.expect2D) {
            if (rows2D.isEmpty()) {
                pass = false;
                receivedDisp = flatValues.toString();
                failMsg = "Sai cấu trúc XML: yêu cầu mảng 2 chiều (các phần tử lồng trong thẻ con), không chấp nhận mảng 1 chiều phẳng";
            } else {
                String recNorm = rows2D.stream()
                        .map(r -> "[" + String.join(",", r) + "]")
                        .collect(Collectors.joining(";"));
                receivedDisp = rows2D.toString();
                pass = recNorm.equals(sess.expectedNorm);
            }
        } else {
            String recNorm = String.join(",", flatValues);
            receivedDisp = flatValues.toString();
            pass = recNorm.equals(sess.expectedNorm);
        }

        SubmissionStore.record(studentCode, qCode, sess.p, "WS_DATA",
                pass ? "PASS" : "FAIL", sess.profile, sess.sentDesc, sess.expectedDisplay, receivedDisp, dur,
                pass ? "Chính xác" : failMsg);
    }

    private int[] randArr(int n, int min, int max) {
        int[] a = new int[n];
        for (int i = 0; i < n; i++) a[i] = RandomUtil.nextInt(min, max);
        return a;
    }

    private int[] randUniqueArr(int n, int min, int max) {
        Set<Integer> s = new LinkedHashSet<>();
        while (s.size() < n) s.add(RandomUtil.nextInt(min, max));
        return s.stream().mapToInt(Integer::intValue).toArray();
    }

    private List<Integer> factorize(int n) {
        List<Integer> res = new ArrayList<>();
        int t = n;
        for (int i = 2; i * i <= t; i++) while (t % i == 0) { res.add(i); t /= i; }
        if (t > 1) res.add(t);
        return res;
    }
}
