package server.rmi;

import RMI.DataService;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class DataServiceImpl extends UnicastRemoteObject implements DataService {
    private static final long TIMEOUT_MS = 5000L;
    private record PendingData(ProblemInfo p, Profile profile, Object sent, Object expected, String expectedType, long startMs) {}
    private final Map<String, PendingData> pending = new ConcurrentHashMap<>();

    public DataServiceImpl() throws RemoteException { super(1100); }

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    @Override
    public Object requestData(String studentCode, String qCode) throws RemoteException {
        String scErr = ExamSession.validateStudentCode(studentCode);
        if (scErr != null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_DATA", "ERROR", Profile.STANDARD, "", "", "", 0, scErr);
            return null;
        }
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("RMI_DATA", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_DATA", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc RMI Data");
            return null;
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        Object[] tc = generate(p.qNum, profile);
        pending.put(key(studentCode, qCode), new PendingData(p, profile, tc[0], tc[1], (String) tc[2], System.currentTimeMillis()));
        return tc[0];
    }

    @Override
    public void submitData(String studentCode, String qCode, Object data) throws RemoteException {
        PendingData sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_DATA", "ERROR", Profile.STANDARD, "", "",
                    String.valueOf(data), 0, "Chưa gọi requestData hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_DATA", "TIMEOUT", sess.profile,
                    String.valueOf(sess.sent), String.valueOf(sess.expected), String.valueOf(data), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        if (data == null) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_DATA", "FAIL", sess.profile,
                    String.valueOf(sess.sent), String.valueOf(sess.expected), "null", dur,
                    "Dữ liệu gửi lên là null (kỳ vọng " + sess.expectedType + ")");
            return;
        }

        // STRICT runtime Java type check (no String fallback!)
        String typeErr = checkStrictType(sess.expectedType, data);
        if (typeErr != null) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_DATA", "FAIL", sess.profile,
                    String.valueOf(sess.sent), String.valueOf(sess.expected) + " (" + sess.expectedType + ")",
                    String.valueOf(data) + " (" + data.getClass().getSimpleName() + ")", dur, typeErr);
            return;
        }

        boolean pass = Objects.equals(sess.expected, data);
        SubmissionStore.record(studentCode, qCode, sess.p, "RMI_DATA",
                pass ? "PASS" : "FAIL", sess.profile,
                String.valueOf(sess.sent), String.valueOf(sess.expected), String.valueOf(data), dur,
                pass ? "Chính xác" : "Giá trị trả về chưa khớp chính xác");
    }

    private String checkStrictType(String expectedType, Object data) {
        switch (expectedType) {
            case "Integer" -> {
                if (!(data instanceof Integer))
                    return "Sai kiểu dữ liệu: kỳ vọng Integer, nhận được " + data.getClass().getSimpleName();
            }
            case "String" -> {
                if (!(data instanceof String))
                    return "Sai kiểu dữ liệu: kỳ vọng String, nhận được " + data.getClass().getSimpleName();
            }
            case "List<Integer>" -> {
                if (!(data instanceof List<?> list))
                    return "Sai kiểu dữ liệu: kỳ vọng List<Integer>, nhận được " + data.getClass().getSimpleName();
                for (Object item : list) {
                    if (!(item instanceof Integer))
                        return "Sai kiểu phần tử trong List: kỳ vọng Integer, nhận được " + (item == null ? "null" : item.getClass().getSimpleName());
                }
            }
            case "List<List<Integer>>" -> {
                if (!(data instanceof List<?> outer))
                    return "Sai kiểu dữ liệu: kỳ vọng List<List<Integer>>, nhận được " + data.getClass().getSimpleName();
                for (Object rowObj : outer) {
                    if (!(rowObj instanceof List<?> row))
                        return "Sai kiểu phần tử trong List ngoài: kỳ vọng List<Integer>, nhận được " + (rowObj == null ? "null" : rowObj.getClass().getSimpleName());
                    for (Object item : row) {
                        if (!(item instanceof Integer))
                            return "Sai kiểu phần tử trong List con: kỳ vọng Integer";
                    }
                }
            }
        }
        return null;
    }

    private Object[] generate(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> {
                int n = profile == Profile.EDGE ? 2 : profile == Profile.STRESS ? 250 : RandomUtil.nextInt(20, 80);
                List<Integer> primes = new ArrayList<>();
                for (int i = 2; i <= n; i++) if (RandomUtil.isPrime(i)) primes.add(i);
                return new Object[]{n, primes, "List<Integer>"};
            }
            case 2 -> {
                int n = profile == Profile.STRESS ? 30 : RandomUtil.nextInt(6, 10);
                int k = profile == Profile.EDGE ? 1 : RandomUtil.nextInt(1, n);
                List<Integer> arr = new ArrayList<>();
                for (int i = 0; i < n; i++) arr.add(RandomUtil.nextInt(1, 100));
                String in = arr.stream().map(String::valueOf).collect(Collectors.joining(", ")) + "; " + k;
                List<Integer> sorted = new ArrayList<>(arr);
                Collections.sort(sorted);
                return new Object[]{in, sorted.get(n - k), "Integer"};
            }
            case 3 -> {
                int n = profile == Profile.EDGE ? 97 : profile == Profile.STRESS ? 720720 : RandomUtil.nextInt(30, 500);
                List<Integer> factors = new ArrayList<>();
                int t = n;
                for (int i = 2; i * i <= t; i++) while (t % i == 0) { factors.add(i); t /= i; }
                if (t > 1) factors.add(t);
                return new Object[]{n, factors, "List<Integer>"};
            }
            case 4 -> {
                int n = profile == Profile.STRESS ? 7 : RandomUtil.nextInt(4, 6);
                int k = profile == Profile.EDGE ? 1 : RandomUtil.nextInt(2, 3);
                List<Integer> arr = new ArrayList<>();
                for (int i = 1; i <= n; i++) arr.add(i);
                String in = arr.stream().map(String::valueOf).collect(Collectors.joining(", ")) + "; " + k;
                List<List<Integer>> combs = new ArrayList<>();
                genCombs(arr, k, 0, new ArrayList<>(), combs);
                return new Object[]{in, combs, "List<List<Integer>>"};
            }
            case 5 -> {
                int n = profile == Profile.STRESS ? 25 : RandomUtil.nextInt(5, 8);
                double[] arr = new double[n];
                double sum = 0;
                for (int i = 0; i < n; i++) {
                    arr[i] = profile == Profile.EDGE ? 5.0 : RandomUtil.nextInt(1, 20) * 1.0;
                    sum += arr[i];
                }
                double mean = sum / n, var = 0;
                for (double v : arr) var += (v - mean) * (v - mean);
                var /= n;
                double sd = Math.sqrt(var);
                String in = Arrays.stream(arr).mapToObj(String::valueOf).collect(Collectors.joining(", "));
                return new Object[]{in, String.format(Locale.US, "%.2f : %.2f", var, sd), "String"};
            }
            case 6 -> {
                int n = profile == Profile.EDGE ? 25 : profile == Profile.STRESS ? 500 : RandomUtil.nextInt(25, 150);
                List<Integer> sq = new ArrayList<>();
                for (int i = 1; i * i < n; i++) sq.add(i * i);
                return new Object[]{n, sq, "List<Integer>"};
            }
            case 7 -> {
                int n = profile == Profile.EDGE ? 10 : RandomUtil.nextInt(10, 60);
                int k = n + (profile == Profile.STRESS ? 400 : RandomUtil.nextInt(60, 120));
                List<Integer> pals = new ArrayList<>();
                for (int i = n; i < k; i++) {
                    String s = String.valueOf(i);
                    if (s.equals(new StringBuilder(s).reverse().toString())) pals.add(i);
                }
                return new Object[]{n + ";" + k, pals, "List<Integer>"};
            }
            case 8 -> {
                int n = profile == Profile.EDGE ? 5 : profile == Profile.STRESS ? 60 : RandomUtil.nextInt(15, 35);
                List<List<Integer>> triples = new ArrayList<>();
                for (int a = 1; a <= n; a++) {
                    for (int b = a + 1; b <= n; b++) {
                        int c2 = a * a + b * b, c = (int) Math.sqrt(c2);
                        if (c <= n && c * c == c2) triples.add(Arrays.asList(a, b, c));
                    }
                }
                return new Object[]{n, triples, "List<List<Integer>>"};
            }
            case 9 -> {
                int amount = profile == Profile.EDGE ? 1 : profile == Profile.STRESS ? 287 : RandomUtil.nextInt(12, 65);
                int[] coins = {10, 5, 2, 1};
                List<Integer> used = new ArrayList<>();
                int rem = amount;
                for (int c : coins) while (rem >= c) { used.add(c); rem -= c; }
                String exp = used.size() + "; " + used.stream().map(String::valueOf).collect(Collectors.joining(","));
                return new Object[]{amount, exp, "String"};
            }
            case 10 -> {
                int n = profile == Profile.STRESS ? 8 : RandomUtil.nextInt(4, 6);
                List<Integer> arr = new ArrayList<>();
                if (profile == Profile.EDGE) {
                    for (int i = n; i >= 1; i--) arr.add(i); // Max permutation -> wraps to min!
                } else {
                    for (int i = 1; i <= n; i++) arr.add(i);
                    Collections.shuffle(arr);
                }
                String in = arr.stream().map(String::valueOf).collect(Collectors.joining(", "));
                int[] a = arr.stream().mapToInt(Integer::intValue).toArray();
                nextPermutation(a);
                String exp = Arrays.stream(a).mapToObj(String::valueOf).collect(Collectors.joining(", "));
                return new Object[]{in, exp, "String"};
            }
            default -> throw new IllegalArgumentException("Unknown RMI_DATA qNum: " + qNum);
        }
    }

    private void genCombs(List<Integer> arr, int k, int idx, List<Integer> cur, List<List<Integer>> res) {
        if (cur.size() == k) { res.add(new ArrayList<>(cur)); return; }
        for (int i = idx; i < arr.size(); i++) {
            cur.add(arr.get(i));
            genCombs(arr, k, i + 1, cur, res);
            cur.remove(cur.size() - 1);
        }
    }

    private void nextPermutation(int[] a) {
        int i = a.length - 2;
        while (i >= 0 && a[i] >= a[i + 1]) i--;
        if (i >= 0) {
            int j = a.length - 1;
            while (a[j] <= a[i]) j--;
            int t = a[i]; a[i] = a[j]; a[j] = t;
        }
        for (int l = i + 1, r = a.length - 1; l < r; l++, r--) {
            int t = a[l]; a[l] = a[r]; a[r] = t;
        }
    }
}
