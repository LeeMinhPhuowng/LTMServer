package server.rmi;

import RMI.ByteService;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ByteServiceImpl extends UnicastRemoteObject implements ByteService {
    private static final long TIMEOUT_MS = 5000L;
    private record PendingByte(ProblemInfo p, Profile profile, byte[] sent, byte[] expected, long startMs) {}
    private final Map<String, PendingByte> pending = new ConcurrentHashMap<>();

    public ByteServiceImpl() throws RemoteException { super(1100); }

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    @Override
    public byte[] requestData(String studentCode, String qCode) throws RemoteException {
        String scErr = ExamSession.validateStudentCode(studentCode);
        if (scErr != null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_BYTE", "ERROR", Profile.STANDARD, "", "", "", 0, scErr);
            return new byte[0];
        }
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("RMI_BYTE", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_BYTE", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc RMI Byte");
            return new byte[0];
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        byte[][] tc = generate(p.qNum, profile);
        pending.put(key(studentCode, qCode), new PendingByte(p, profile, tc[0], tc[1], System.currentTimeMillis()));
        return tc[0];
    }

    @Override
    public void submitData(String studentCode, String qCode, byte[] data) throws RemoteException {
        PendingByte sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_BYTE", "ERROR", Profile.STANDARD, "", "",
                    Arrays.toString(data), 0, "Chưa gọi requestData hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_BYTE", "TIMEOUT", sess.profile,
                    Arrays.toString(sess.sent), Arrays.toString(sess.expected), Arrays.toString(data), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        boolean pass = data != null && Arrays.equals(sess.expected, data);
        SubmissionStore.record(studentCode, qCode, sess.p, "RMI_BYTE",
                pass ? "PASS" : "FAIL", sess.profile,
                Arrays.toString(sess.sent), Arrays.toString(sess.expected), Arrays.toString(data), dur,
                pass ? "Chính xác" : "Mảng byte trả về chưa khớp chính xác");
    }

    private byte[][] generate(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> {
                int len = profile == Profile.STRESS ? 48 : profile == Profile.EDGE ? 4 : RandomUtil.nextInt(8, 16);
                byte[] in = RandomUtil.randomAlphaNum(len).getBytes(StandardCharsets.US_ASCII);
                byte[] k = "PTIT".getBytes(StandardCharsets.US_ASCII);
                byte[] exp = new byte[in.length];
                for (int i = 0; i < in.length; i++) exp[i] = (byte) (in[i] ^ k[i % k.length]);
                return new byte[][]{in, exp};
            }
            case 2 -> {
                int len = profile == Profile.STRESS ? 32 : RandomUtil.nextInt(6, 12);
                byte[] in = RandomUtil.randomAlphaNum(len).getBytes(StandardCharsets.US_ASCII);
                byte[] exp = new byte[in.length];
                for (int i = 0; i < in.length; i++) exp[i] = (byte) (in[i] + in.length);
                return new byte[][]{in, exp};
            }
            case 3 -> {
                List<Byte> inList = new ArrayList<>(), expList = new ArrayList<>();
                int groups = profile == Profile.STRESS ? 15 : RandomUtil.nextInt(4, 7);
                int lastVal = -1;
                for (int g = 0; g < groups; g++) {
                    int val = RandomUtil.nextInt(1, 50);
                    while (val == lastVal) val = RandomUtil.nextInt(1, 50);
                    lastVal = val;
                    int cnt = profile == Profile.EDGE ? 1 : RandomUtil.nextInt(1, 6);
                    for (int i = 0; i < cnt; i++) inList.add((byte) val);
                    expList.add((byte) val);
                    expList.add((byte) cnt);
                }
                return new byte[][]{toArr(inList), toArr(expList)};
            }
            case 4 -> {
                byte[] orig = ("Hello " + RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 32 : 8)).getBytes(StandardCharsets.US_ASCII);
                return new byte[][]{Base64.getEncoder().encode(orig), orig};
            }
            case 5 -> {
                byte[] in = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 32 : RandomUtil.nextInt(6, 10)).getBytes(StandardCharsets.US_ASCII);
                StringBuilder hex = new StringBuilder();
                for (byte b : in) hex.append(String.format("%02x", b & 0xFF));
                return new byte[][]{in, hex.toString().getBytes(StandardCharsets.US_ASCII)};
            }
            case 6 -> {
                byte[] in = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(5, 9)).getBytes(StandardCharsets.US_ASCII);
                StringBuilder oct = new StringBuilder();
                for (byte b : in) oct.append(String.format("%03o", b & 0xFF));
                return new byte[][]{in, oct.toString().getBytes(StandardCharsets.US_ASCII)};
            }
            case 7 -> {
                int n = profile == Profile.STRESS ? 30 : RandomUtil.nextInt(6, 10);
                int k = profile == Profile.EDGE ? 1 : RandomUtil.nextInt(1, n);
                byte[] in = new byte[n + 1];
                Set<Integer> used = new HashSet<>();
                for (int i = 0; i < n; i++) {
                    int v; do { v = RandomUtil.nextInt(1, 120); } while (!used.add(v));
                    in[i] = (byte) v;
                }
                in[n] = (byte) k;
                byte[] sorted = Arrays.copyOf(in, n);
                Arrays.sort(sorted);
                return new byte[][]{in, new byte[]{sorted[n - k], (byte) k}};
            }
            case 8 -> {
                int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 14);
                byte[] in = new byte[n];
                List<Byte> evens = new ArrayList<>(), odds = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    in[i] = (byte) RandomUtil.nextInt(1, 120);
                    if (in[i] % 2 == 0) evens.add(in[i]); else odds.add(in[i]);
                }
                evens.addAll(odds);
                return new byte[][]{in, toArr(evens)};
            }
            case 9 -> {
                int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(10, 16);
                byte[] in = new byte[n];
                Map<Byte, Integer> freq = new LinkedHashMap<>();
                for (int i = 0; i < n; i++) {
                    in[i] = (byte) RandomUtil.nextInt(1, 8);
                    freq.merge(in[i], 1, Integer::sum);
                }
                byte bestB = in[0]; int minC = Integer.MAX_VALUE;
                for (var e : freq.entrySet()) if (e.getValue() < minC) { minC = e.getValue(); bestB = e.getKey(); }
                return new byte[][]{in, new byte[]{bestB, (byte) minC}};
            }
            case 10 -> {
                int n = profile == Profile.STRESS ? 40 : RandomUtil.nextInt(10, 16);
                byte[] in = new byte[n];
                Map<Byte, Integer> freq = new LinkedHashMap<>();
                for (int i = 0; i < n; i++) {
                    in[i] = (byte) RandomUtil.nextInt(1, 8);
                    freq.merge(in[i], 1, Integer::sum);
                }
                byte bestB = in[0]; int maxC = -1;
                for (var e : freq.entrySet()) if (e.getValue() > maxC) { maxC = e.getValue(); bestB = e.getKey(); }
                return new byte[][]{in, new byte[]{bestB, (byte) maxC}};
            }
            default -> throw new IllegalArgumentException("Unknown RMI_BYTE qNum: " + qNum);
        }
    }

    private byte[] toArr(List<Byte> list) {
        byte[] a = new byte[list.size()];
        for (int i = 0; i < list.size(); i++) a[i] = list.get(i);
        return a;
    }
}
