package server.ws;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class WsCharHandler {
    private static final long TIMEOUT_MS = 5000L;
    private record PendingWs(ProblemInfo p, Profile profile, String sentDesc, String expectedNorm, String expectedDisplay, long startMs) {}
    private final Map<String, PendingWs> pending = new ConcurrentHashMap<>();

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    public String handleRequest(String studentCode, String qCode) {
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("WS_CHAR", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_CHAR", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc Character Web Service");
            return "<return/>";
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        StringBuilder xml = new StringBuilder();
        String sentDesc, expNorm, expDisp;

        switch (p.qNum) {
            case 1 -> {
                String raw = RandomUtil.randomLower(profile == Profile.STRESS ? 25 : RandomUtil.nextInt(6, 10));
                char[] arr = raw.toCharArray();
                for (char c : arr) xml.append("<return>").append((int) c).append("</return>");
                char[] sorted = arr.clone();
                Arrays.sort(sorted);
                sentDesc = Arrays.toString(arr);
                expNorm = toCharListNorm(sorted);
                expDisp = Arrays.toString(sorted);
            }
            case 2 -> {
                String raw = RandomUtil.randomLower(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8));
                char[] arr = raw.toCharArray();
                for (char c : arr) xml.append("<return>").append((int) c).append("</return>");
                sentDesc = Arrays.toString(arr);
                expNorm = toCharListNorm(arr);
                expDisp = Arrays.toString(arr);
            }
            case 3 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 6 : 3);
                String raw = String.join(RandomUtil.rnd().nextBoolean() ? " " : "_", ws);
                xml.append("<return>").append(escapeXml(raw)).append("</return>");
                StringBuilder pascal = new StringBuilder(), camel = new StringBuilder(), snake = new StringBuilder();
                for (int i = 0; i < ws.size(); i++) {
                    String w = ws.get(i).toLowerCase();
                    String cap = Character.toUpperCase(w.charAt(0)) + w.substring(1);
                    pascal.append(cap);
                    camel.append(i == 0 ? w : cap);
                    if (i > 0) snake.append("_");
                    snake.append(w);
                }
                List<String> res = List.of(pascal.toString(), camel.toString(), snake.toString());
                sentDesc = raw;
                expNorm = String.join("|", res);
                expDisp = res.toString();
            }
            case 4 -> {
                String raw = RandomUtil.randomMixedWithSpecial(profile == Profile.STRESS ? 50 : RandomUtil.nextInt(14, 22));
                xml.append("<return>").append(escapeXml(raw)).append("</return>");
                StringBuilder letters = new StringBuilder();
                for (char c : raw.toCharArray()) if (Character.isLetter(c)) letters.append(c);
                String rev = letters.reverse().toString();
                sentDesc = raw; expNorm = rev; expDisp = rev;
            }
            case 5 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8));
                String raw = String.join(" ", ws);
                xml.append("<return>").append(escapeXml(raw)).append("</return>");
                String longest = ws.get(0), shortest = ws.get(0);
                for (String w : ws) {
                    if (w.length() > longest.length()) longest = w;
                    if (w.length() < shortest.length()) shortest = w;
                }
                sentDesc = raw; expNorm = longest + "; " + shortest; expDisp = expNorm;
            }
            case 6 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8));
                for (String w : ws) xml.append("<return>").append(escapeXml(w)).append("</return>");
                String longest = ws.get(0), shortest = ws.get(0);
                for (String w : ws) {
                    if (w.length() > longest.length()) longest = w;
                    if (w.length() < shortest.length()) shortest = w;
                }
                sentDesc = ws.toString(); expNorm = longest + ";" + shortest; expDisp = expNorm;
            }
            case 7 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 20 : RandomUtil.nextInt(5, 8));
                for (String w : ws) xml.append("<return>").append(escapeXml(w)).append("</return>");
                List<String> sorted = new ArrayList<>(ws);
                sorted.sort(Comparator.comparingInt(String::length));
                sentDesc = ws.toString(); expNorm = String.join("|", sorted); expDisp = sorted.toString();
            }
            case 8 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 18 : RandomUtil.nextInt(6, 9));
                for (String w : ws) xml.append("<return>").append(escapeXml(w)).append("</return>");
                Map<Integer, List<String>> groups = new TreeMap<>();
                for (String w : ws) groups.computeIfAbsent(RandomUtil.countVowels(w), k -> new ArrayList<>()).add(w);
                List<String> res = new ArrayList<>();
                for (var list : groups.values()) { Collections.sort(list); res.add(String.join(", ", list)); }
                sentDesc = ws.toString(); expNorm = String.join("|", res); expDisp = res.toString();
            }
            case 9 -> {
                List<String> ws = RandomUtil.randomWords(profile == Profile.STRESS ? 18 : RandomUtil.nextInt(5, 8));
                for (String w : ws) xml.append("<return>").append(escapeXml(w)).append("</return>");
                List<String> sorted = new ArrayList<>(ws);
                sorted.sort(Comparator.comparingInt(RandomUtil::countVowels));
                sentDesc = ws.toString(); expNorm = String.join("|", sorted); expDisp = sorted.toString();
            }
            default -> { return "<return/>"; }
        }

        pending.put(key(studentCode, qCode), new PendingWs(p, profile, sentDesc, expNorm, expDisp, System.currentTimeMillis()));
        return xml.toString();
    }

    public void handleSubmit(String studentCode, String qCode, List<String> values) {
        PendingWs sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_CHAR", "ERROR", Profile.STANDARD, "", "",
                    values.toString(), 0, "Chưa gọi request hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "WS_CHAR", "TIMEOUT", sess.profile,
                    sess.sentDesc, sess.expectedDisplay, values.toString(), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        String recNorm;
        if (sess.p.qNum == 1 || sess.p.qNum == 2) {
            recNorm = values.stream().map(v -> v.matches("\\d+") ? String.valueOf((char) Integer.parseInt(v)) : v)
                    .collect(Collectors.joining("|"));
        } else {
            recNorm = String.join("|", values);
        }
        boolean pass = recNorm.equals(sess.expectedNorm);
        SubmissionStore.record(studentCode, qCode, sess.p, "WS_CHAR",
                pass ? "PASS" : "FAIL", sess.profile, sess.sentDesc, sess.expectedDisplay, values.toString(), dur,
                pass ? "Chính xác" : "Kết quả gửi lên chưa khớp chính xác (kiểm tra cả khoảng trắng/hoa thường)");
    }

    private String toCharListNorm(char[] arr) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) { if (i > 0) sb.append("|"); sb.append(arr[i]); }
        return sb.toString();
    }

    private String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
