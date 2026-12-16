package server.rmi;

import RMI.CharacterService;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class CharacterServiceImpl extends UnicastRemoteObject implements CharacterService {
    private static final long TIMEOUT_MS = 5000L;
    private record PendingChar(ProblemInfo p, Profile profile, String sent, String expected, long startMs) {}
    private final Map<String, PendingChar> pending = new ConcurrentHashMap<>();

    public CharacterServiceImpl() throws RemoteException { super(1100); }

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    @Override
    public String requestCharacter(String studentCode, String qCode) throws RemoteException {
        String scErr = ExamSession.validateStudentCode(studentCode);
        if (scErr != null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_CHAR", "ERROR", Profile.STANDARD, "", "", "", 0, scErr);
            return "";
        }
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("RMI_CHAR", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_CHAR", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc RMI Character");
            return "";
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        String[] tc = generate(p.qNum, profile);
        pending.put(key(studentCode, qCode), new PendingChar(p, profile, tc[0], tc[1], System.currentTimeMillis()));
        return tc[0];
    }

    @Override
    public void submitCharacter(String studentCode, String qCode, String strSubmit) throws RemoteException {
        PendingChar sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_CHAR", "ERROR", Profile.STANDARD, "", "",
                    strSubmit, 0, "Chưa gọi requestCharacter hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_CHAR", "TIMEOUT", sess.profile,
                    sess.sent, sess.expected, strSubmit, dur, "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        String sub = strSubmit == null ? "" : strSubmit;
        boolean pass = sub.equals(sess.expected);
        SubmissionStore.record(studentCode, qCode, sess.p, "RMI_CHAR",
                pass ? "PASS" : "FAIL", sess.profile, sess.sent, sess.expected, sub, dur,
                pass ? "Chính xác" : "Chuỗi trả về chưa khớp chính xác (kiểm tra cả khoảng trắng/định dạng)");
    }

    private String[] generate(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> {
                int len = profile == Profile.EDGE ? 7 : profile == Profile.STRESS ? 40 : RandomUtil.nextInt(8, 15);
                String orig = RandomUtil.randomUpper(len);
                int shift = orig.length() % 7;
                String enc = RandomUtil.caesarShift(orig, shift);
                return new String[]{enc, orig};
            }
            case 2 -> {
                String key = RandomUtil.randomUpper(4);
                String plain = RandomUtil.randomUpper(profile == Profile.STRESS ? 36 : RandomUtil.nextInt(6, 12));
                StringBuilder enc = new StringBuilder();
                for (int i = 0; i < plain.length(); i++) {
                    int p = plain.charAt(i) - 'A', k = key.charAt(i % key.length()) - 'A';
                    enc.append((char) ('A' + (p + k) % 26));
                }
                return new String[]{key + ";" + plain, enc.toString()};
            }
            case 3 -> {
                String key = RandomUtil.randomUpper(RandomUtil.nextInt(1, 3));
                String plain = RandomUtil.randomUpper(profile == Profile.STRESS ? 32 : RandomUtil.nextInt(6, 12));
                StringBuilder enc = new StringBuilder();
                for (int i = 0; i < plain.length(); i++) {
                    enc.append((char) (plain.charAt(i) ^ key.charAt(i % key.length())));
                }
                return new String[]{key + ";" + plain, enc.toString()};
            }
            case 4 -> {
                String plain = RandomUtil.randomAlphaNum(profile == Profile.STRESS ? 36 : RandomUtil.nextInt(6, 12));
                return new String[]{plain, Base64.getEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8))};
            }
            case 5 -> {
                String plain = "Hello World! " + RandomUtil.randomAlphaNum(5) + " & Java";
                String enc = URLEncoder.encode(plain, StandardCharsets.UTF_8).replace("+", "%20");
                return new String[]{plain, enc};
            }
            case 6 -> {
                int num = profile == Profile.EDGE ? 1994 : profile == Profile.STRESS ? 3999 : RandomUtil.nextInt(15, 2999);
                return new String[]{toRoman(num), String.valueOf(num)};
            }
            case 7 -> {
                int num = profile == Profile.EDGE ? 1994 : profile == Profile.STRESS ? 3999 : RandomUtil.nextInt(15, 2999);
                return new String[]{String.valueOf(num), toRoman(num)};
            }
            case 8 -> {
                String in = "Hello " + RandomUtil.randomLower(profile == Profile.STRESS ? 25 : 5);
                Map<Character, Integer> freq = new LinkedHashMap<>();
                for (char c : in.toCharArray()) freq.merge(c, 1, Integer::sum);
                StringBuilder sb = new StringBuilder("{");
                boolean first = true;
                for (var e : freq.entrySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append("\"").append(e.getKey()).append("\": ").append(e.getValue());
                }
                sb.append("}");
                return new String[]{in, sb.toString()};
            }
            case 9 -> {
                String name = RandomUtil.capitalizeWords(RandomUtil.randomLower(5));
                int age = RandomUtil.nextInt(18, 40);
                String json = String.format("{\"name\": \"%s\", \"age\": %d, \"city\": \"Hanoi\", \"country\": \"Vietnam\"}", name, age);
                String exp = String.format("name: %s, city: Hanoi; age: %d, country: Vietnam", name, age);
                return new String[]{json, exp};
            }
            case 10 -> {
                String pool = "ABCDEF";
                int len = profile == Profile.STRESS ? 45 : 12;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(pool.charAt(RandomUtil.nextInt(0, pool.length() - 1)));
                String in = sb.toString();
                Map<Character, Integer> freq = new LinkedHashMap<>();
                for (char c : in.toCharArray()) freq.merge(c, 1, Integer::sum);
                StringBuilder exp = new StringBuilder();
                for (var e : freq.entrySet()) exp.append(e.getKey()).append(e.getValue());
                return new String[]{in, exp.toString()};
            }
            default -> throw new IllegalArgumentException("Unknown RMI_CHAR qNum: " + qNum);
        }
    }

    private String toRoman(int num) {
        int[] vals = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] syms = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vals.length; i++) while (num >= vals[i]) { sb.append(syms[i]); num -= vals[i]; }
        return sb.toString();
    }
}
