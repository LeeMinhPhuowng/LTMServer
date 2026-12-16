package server.ws;

import server.core.*;
import server.core.StreakTracker.Profile;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class WsObjectHandler {
    private static final long TIMEOUT_MS = 5000L;
    private static final double EPS = 1e-3;
    private record PendingWs(ProblemInfo p, Profile profile, String sentDesc, String expectedNorm, String expectedDisplay, long startMs) {}
    private final Map<String, PendingWs> pending = new ConcurrentHashMap<>();

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    public String handleRequestObject(String studentCode, String qCode) {
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("WS_OBJECT", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_OBJECT", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc Object Web Service");
            return "<return/>";
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        StringBuilder xml = new StringBuilder();
        String sentDesc, expNorm, expDisp;

        switch (p.qNum) {
            case 1 -> {
                float price = profile == Profile.EDGE ? 100.0f : RandomUtil.nextInt(50, 500);
                float tax = profile == Profile.EDGE ? 0.0f : RandomUtil.nextInt(5, 15);
                float disc = profile == Profile.EDGE ? 10.0f : RandomUtil.nextInt(5, 20);
                float fp = price * (1f + tax / 100f) * (1f - disc / 100f);
                xml.append("<return><price>").append(price).append("</price><taxRate>").append(tax)
                   .append("</taxRate><discount>").append(disc).append("</discount><finalPrice>0.0</finalPrice></return>");
                sentDesc = String.format("ProductY{price=%.1f, taxRate=%.1f, discount=%.1f}", price, tax, disc);
                expNorm = String.valueOf(fp);
                expDisp = String.format(Locale.US, "finalPrice=%.4f", fp);
            }
            case 2 -> {
                LocalDate sd = profile == Profile.EDGE ? LocalDate.of(2024, 6, 1) // Saturday!
                        : LocalDate.of(2024, RandomUtil.nextInt(1, 10), RandomUtil.nextInt(1, 15));
                LocalDate ed = sd.plusDays(profile == Profile.EDGE ? 1 : profile == Profile.STRESS ? 45 : RandomUtil.nextInt(5, 18));
                int wd = 0;
                for (LocalDate d = sd; !d.isAfter(ed); d = d.plusDays(1)) {
                    DayOfWeek dow = d.getDayOfWeek();
                    if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) wd++;
                }
                xml.append("<return><startDate>").append(sd).append("T00:00:00Z</startDate>")
                   .append("<endDate>").append(ed).append("T00:00:00Z</endDate><workingDays>0</workingDays></return>");
                sentDesc = "Employee{startDate=" + sd + ", endDate=" + ed + "}";
                expNorm = String.valueOf(wd);
                expDisp = "workingDays=" + wd;
            }
            case 3 -> {
                int cnt = profile == Profile.STRESS ? 10 : 5;
                List<String[]> emps = new ArrayList<>();
                LocalDate shared = LocalDate.of(2020, 5, 15);
                for (int i = 0; i < cnt; i++) {
                    String name = "Emp_" + i + "_" + RandomUtil.randomUpper(2);
                    LocalDate d = (profile == Profile.EDGE && i < 2) ? shared // tie: must preserve original order!
                            : LocalDate.of(RandomUtil.nextInt(2016, 2023), RandomUtil.nextInt(1, 12), RandomUtil.nextInt(1, 28));
                    emps.add(new String[]{name, d.toString()});
                    xml.append("<return><name>").append(name).append("</name><startDate>").append(d).append("T00:00:00Z</startDate></return>");
                }
                List<String[]> sorted = new ArrayList<>(emps);
                sorted.sort(Comparator.comparing(a -> a[1]));
                sentDesc = emps.stream().map(a -> a[0] + "(" + a[1] + ")").collect(Collectors.joining(", "));
                expNorm = sorted.stream().map(a -> a[0]).collect(Collectors.joining(","));
                expDisp = sorted.stream().map(a -> a[0] + "(" + a[1] + ")").collect(Collectors.joining(", "));
            }
            case 4 -> { // Exact A/B/C/D student groups
                List<String> names = List.of("An", "Binh", "Cuong", "Dung", "Hoa", "Minh");
                float[] edgeScores = {8.0f, 6.5f, 5.0f, 4.9f, 9.5f, 7.9f};
                List<String> sentList = new ArrayList<>();
                Map<String, List<String>> groups = new LinkedHashMap<>();
                groups.put("A", new ArrayList<>());
                groups.put("B", new ArrayList<>());
                groups.put("C", new ArrayList<>());
                groups.put("D", new ArrayList<>());
                for (int i = 0; i < names.size(); i++) {
                    String n = names.get(i);
                    float sc = profile == Profile.EDGE ? edgeScores[i] : RandomUtil.nextInt(35, 98) / 10f;
                    xml.append("<return><name>").append(n).append("</name><score>").append(sc).append("</score></return>");
                    sentList.add(n + ":" + sc);
                    String g = sc >= 8.0f ? "A" : sc >= 6.5f ? "B" : sc >= 5.0f ? "C" : "D";
                    groups.get(g).add(n);
                }
                sentDesc = sentList.toString();
                expDisp = groups.toString();
                // Canonical: A:[...];B:[...];C:[...];D:[...]
                expNorm = groups.entrySet().stream()
                        .map(e -> e.getKey() + ":" + String.join(",", e.getValue()))
                        .collect(Collectors.joining(";"));
            }
            case 5 -> {
                String[] cids = {"C01", "C02", "C03"};
                String[] sts = {"completed", "pending", "canceled"};
                Map<String, Float> totals = new HashMap<>();
                List<String[]> orders = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 0; i < cnt; i++) {
                    String cid = cids[RandomUtil.nextInt(0, 2)];
                    float amt = RandomUtil.nextInt(100, 900);
                    String st = sts[RandomUtil.nextInt(0, 2)];
                    orders.add(new String[]{cid, String.valueOf(amt), st});
                    totals.merge(cid, amt, Float::sum);
                    xml.append("<return><customerId>").append(cid).append("</customerId><amount>").append(amt)
                       .append("</amount><status>").append(st).append("</status></return>");
                }
                String bestCid = totals.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
                long expCnt = orders.stream().filter(o -> o[0].equals(bestCid)).count();
                sentDesc = orders.stream().map(Arrays::toString).collect(Collectors.joining(", "));
                expNorm = bestCid + ":" + expCnt;
                expDisp = "customerId=" + bestCid + " (" + expCnt + " orders)";
            }
            case 6 -> {
                LocalDate today = LocalDate.now();
                String[] sts = {"pending", "processing", "completed"};
                List<String> expectedIds = new ArrayList<>(), sentList = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 1; i <= cnt; i++) {
                    String oid = "ORD" + i, cid = "C0" + RandomUtil.nextInt(1, 3);
                    String st = sts[RandomUtil.nextInt(0, 2)];
                    LocalDate od = (profile == Profile.EDGE && i == 1) ? today.minusDays(30) // exact boundary 30d
                            : (profile == Profile.EDGE && i == 2) ? today.minusDays(31) // just outside!
                            : today.minusDays(RandomUtil.nextInt(1, 60));
                    xml.append("<return><orderId>").append(oid).append("</orderId><orderDate>").append(od)
                       .append("T00:00:00Z</orderDate><status>").append(st).append("</status><customerId>")
                       .append(cid).append("</customerId></return>");
                    sentList.add(oid + "(" + st + "," + od + ")");
                    if ((st.equals("pending") || st.equals("processing")) && !od.isBefore(today.minusDays(30))) {
                        expectedIds.add(oid);
                    }
                }
                sentDesc = sentList.toString();
                expNorm = String.join(",", expectedIds);
                expDisp = expectedIds.toString();
            }
            case 7 -> {
                String[] subs = {"Math", "Physics", "Network"};
                Map<String, String> bestId = new LinkedHashMap<>();
                Map<String, Float> bestScore = new HashMap<>();
                List<String> sentList = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 1; i <= cnt; i++) {
                    String sid = "SV" + i, name = "Student" + i, sub = subs[i % subs.length];
                    float sc = RandomUtil.nextInt(50, 100) / 10f;
                    xml.append("<return><studentId>").append(sid).append("</studentId><name>").append(name)
                       .append("</name><subject>").append(sub).append("</subject><score>").append(sc).append("</score></return>");
                    sentList.add(sid + "(" + sub + ":" + sc + ")");
                    if (!bestScore.containsKey(sub) || sc > bestScore.get(sub)) {
                        bestScore.put(sub, sc);
                        bestId.put(sub, sid);
                    }
                }
                sentDesc = sentList.toString();
                expNorm = new TreeSet<>(bestId.values()).stream().collect(Collectors.joining(","));
                expDisp = bestId.toString();
            }
            case 8 -> {
                LocalDate today = LocalDate.now();
                List<String> expectedIds = new ArrayList<>(), sentList = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 1; i <= cnt; i++) {
                    String pid = "PRJ" + i, pname = "Project " + i;
                    float pct = (profile == Profile.EDGE && i == 1) ? 80.0f : RandomUtil.nextInt(60, 99);
                    LocalDate due = (profile == Profile.EDGE && i == 1) ? today.plusDays(15)
                            : (profile == Profile.EDGE && i == 2) ? today.plusDays(16)
                            : today.plusDays(RandomUtil.nextInt(2, 30));
                    xml.append("<return><projectId>").append(pid).append("</projectId><projectName>").append(pname)
                       .append("</projectName><completionPercentage>").append(pct).append("</completionPercentage><dueDate>")
                       .append(due).append("T00:00:00Z</dueDate></return>");
                    sentList.add(pid + "(" + pct + "%," + due + ")");
                    if (pct >= 80f && !due.isBefore(today) && !due.isAfter(today.plusDays(15))) expectedIds.add(pid);
                }
                sentDesc = sentList.toString();
                expNorm = String.join(",", expectedIds);
                expDisp = expectedIds.toString();
            }
            case 9 -> {
                String[] locs = {"Hanoi", "HCM", "Danang"};
                List<String> expectedIds = new ArrayList<>(), sentList = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 1; i <= cnt; i++) {
                    String cid = "CUS" + i, loc = locs[i % locs.length];
                    int pCnt = (profile == Profile.EDGE && i == 1) ? 5 : RandomUtil.nextInt(2, 10);
                    float spent = (profile == Profile.EDGE && i == 1) ? 5000.0f : RandomUtil.nextInt(2000, 9000); // > 5000 strict!
                    xml.append("<return><customerId>").append(cid).append("</customerId><location>").append(loc)
                       .append("</location><purchaseCount>").append(pCnt).append("</purchaseCount><totalSpent>")
                       .append(spent).append("</totalSpent></return>");
                    sentList.add(cid + "(" + loc + ",cnt=" + pCnt + ",spent=" + spent + ")");
                    if (spent > 5000f && pCnt >= 5) expectedIds.add(cid);
                }
                sentDesc = sentList.toString();
                expNorm = String.join(",", expectedIds);
                expDisp = expectedIds.toString();
            }
            case 10 -> {
                LocalDate today = LocalDate.now();
                LocalDate cutoff = today.minusMonths(6);
                List<String> expectedIds = new ArrayList<>(), sentList = new ArrayList<>();
                int cnt = profile == Profile.STRESS ? 12 : 6;
                for (int i = 1; i <= cnt; i++) {
                    String cid = "CY" + i;
                    LocalDate last = today.minusMonths(RandomUtil.nextInt(1, 14));
                    xml.append("<return><customerId>").append(cid).append("</customerId><lastTransactionDate>")
                       .append(last).append("T00:00:00Z</lastTransactionDate></return>");
                    sentList.add(cid + "(" + last + ")");
                    if (last.isBefore(cutoff)) expectedIds.add(cid);
                }
                sentDesc = sentList.toString();
                expNorm = String.join(",", expectedIds);
                expDisp = expectedIds.toString();
            }
            default -> { return "<return/>"; }
        }

        pending.put(key(studentCode, qCode), new PendingWs(p, profile, sentDesc, expNorm, expDisp, System.currentTimeMillis()));
        return xml.toString();
    }

    public void handleSubmitObject(String studentCode, String qCode, Map<String, List<String>> fields,
                                   List<List<String>> rows2D, String rawXml) {
        PendingWs sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "WS_OBJECT", "ERROR", Profile.STANDARD, "", "",
                    rawXml, 0, "Chưa gọi requestObject hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "WS_OBJECT", "TIMEOUT", sess.profile,
                    sess.sentDesc, sess.expectedDisplay, fields.toString(), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        boolean pass = false;
        String recSummary = fields.toString();
        try {
            switch (sess.p.qNum) {
                case 1 -> {
                    String fpStr = firstVal(fields, "finalPrice");
                    double expected = Double.parseDouble(sess.expectedNorm);
                    double actual = Double.parseDouble(fpStr);
                    pass = Math.abs(expected - actual) <= EPS;
                    recSummary = "finalPrice=" + fpStr;
                }
                case 2 -> {
                    String wd = firstVal(fields, "workingDays");
                    pass = sess.expectedNorm.equals(wd);
                    recSummary = "workingDays=" + wd;
                }
                case 3 -> {
                    List<String> names = fields.getOrDefault("name", List.of());
                    pass = String.join(",", names).equals(sess.expectedNorm);
                    recSummary = names.toString();
                }
                case 4 -> { // Strict exact A/B/C/D grouping check
                    String[] expectedGroups = sess.expectedNorm.split(";");
                    recSummary = rows2D.toString();
                    if (rows2D.size() == 4) {
                        boolean ok = true;
                        for (int i = 0; i < 4; i++) {
                            String[] kv = expectedGroups[i].split(":", -1);
                            List<String> expNames = kv[1].isEmpty() ? List.of() : Arrays.asList(kv[1].split(","));
                            List<String> got = rows2D.get(i);
                            // Allow either [name1, name2] or [groupLabel, name1, name2]
                            List<String> gotClean = (!got.isEmpty() && got.get(0).equals(kv[0]))
                                    ? got.subList(1, got.size()) : got;
                            if (!gotClean.equals(expNames)) ok = false;
                        }
                        pass = ok;
                    }
                }
                case 5 -> {
                    List<String> cids = fields.getOrDefault("customerId", List.of());
                    String[] exp = sess.expectedNorm.split(":");
                    pass = cids.size() == Integer.parseInt(exp[1]) && cids.stream().allMatch(c -> c.equals(exp[0]));
                    recSummary = "customerIds=" + cids;
                }
                case 6 -> {
                    List<String> oids = fields.getOrDefault("orderId", List.of());
                    pass = String.join(",", oids).equals(sess.expectedNorm);
                    recSummary = oids.toString();
                }
                case 7 -> {
                    List<String> sids = fields.getOrDefault("studentId", List.of());
                    pass = new TreeSet<>(sids).stream().collect(Collectors.joining(",")).equals(sess.expectedNorm);
                    recSummary = sids.toString();
                }
                case 8 -> {
                    List<String> pids = fields.getOrDefault("projectId", List.of());
                    pass = String.join(",", pids).equals(sess.expectedNorm);
                    recSummary = pids.toString();
                }
                case 9, 10 -> {
                    List<String> cids = fields.getOrDefault("customerId", List.of());
                    pass = String.join(",", cids).equals(sess.expectedNorm);
                    recSummary = cids.toString();
                }
            }
        } catch (Exception ignored) {
            pass = false;
        }
        SubmissionStore.record(studentCode, qCode, sess.p, "WS_OBJECT",
                pass ? "PASS" : "FAIL", sess.profile, sess.sentDesc, sess.expectedDisplay, recSummary, dur,
                pass ? "Chính xác" : "Đối tượng gửi lên chưa khớp chính xác với đáp án kỳ vọng");
    }

    private String firstVal(Map<String, List<String>> map, String key) {
        List<String> l = map.get(key);
        return (l == null || l.isEmpty()) ? "" : l.get(0).trim();
    }
}
