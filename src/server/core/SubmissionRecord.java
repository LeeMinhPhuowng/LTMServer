package server.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

public class SubmissionRecord {
    private static final DateTimeFormatter FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy").withZone(ZoneId.systemDefault());

    public long id;
    public String timestamp;
    public String studentCode;
    public String qCode;
    public String problemId;
    public String problemTitle;
    public String category;
    public String protocol;
    public String status; // PASS, FAIL, TIMEOUT, ERROR
    public String testProfile; // STANDARD, EDGE, STRESS
    public int streak; // 0..3
    public int requiredStreak; // 3
    public boolean accepted; // streak >= 3
    public String sentData;
    public String expectedData;
    public String receivedData;
    public long durationMs;
    public String message;

    public SubmissionRecord(long id, String studentCode, String qCode, ProblemInfo p,
                            String protocol, String status, String testProfile, int streak,
                            String sentData, String expectedData, String receivedData,
                            long durationMs, String message) {
        this.id = id;
        this.timestamp = FMT.format(Instant.now());
        this.studentCode = studentCode == null ? "" : studentCode;
        this.qCode = qCode == null ? "" : qCode;
        this.problemId = p != null ? p.id : "";
        this.problemTitle = p != null ? p.title : "Unknown";
        this.category = p != null ? p.category : protocol;
        this.protocol = protocol;
        this.status = status;
        this.testProfile = testProfile == null ? "STANDARD" : testProfile;
        this.streak = streak;
        this.requiredStreak = StreakTracker.REQUIRED_STREAK;
        this.accepted = streak >= StreakTracker.REQUIRED_STREAK;
        this.sentData = sentData == null ? "" : sentData;
        this.expectedData = expectedData == null ? "" : expectedData;
        this.receivedData = receivedData == null ? "" : receivedData;
        this.durationMs = durationMs;
        this.message = message == null ? "" : message;
    }

    public static SubmissionRecord fromMap(Map<String, Object> m) {
        long id = m.get("id") instanceof Number n ? n.longValue() : 1L;
        String studentCode = str(m.get("studentCode"));
        String qCode = str(m.get("qCode"));
        ProblemInfo p = ProblemRegistry.findById(str(m.get("problemId")));
        if (p == null) p = ProblemRegistry.findByQCode(qCode);
        SubmissionRecord r = new SubmissionRecord(
                id, studentCode, qCode, p,
                str(m.get("protocol")), str(m.get("status")), str(m.get("testProfile")),
                m.get("streak") instanceof Number n ? n.intValue() : 0,
                str(m.get("sentData")), str(m.get("expectedData")), str(m.get("receivedData")),
                m.get("durationMs") instanceof Number n ? n.longValue() : 0L,
                str(m.get("message"))
        );
        if (m.get("timestamp") instanceof String ts && !ts.isBlank()) r.timestamp = ts;
        if (m.get("accepted") instanceof Boolean b) r.accepted = b;
        return r;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("timestamp", timestamp);
        m.put("studentCode", studentCode);
        m.put("qCode", qCode);
        m.put("problemId", problemId);
        m.put("problemTitle", problemTitle);
        m.put("category", category);
        m.put("protocol", protocol);
        m.put("status", status);
        m.put("testProfile", testProfile);
        m.put("streak", streak);
        m.put("requiredStreak", requiredStreak);
        m.put("accepted", accepted);
        m.put("sentData", sentData);
        m.put("expectedData", expectedData);
        m.put("receivedData", receivedData);
        m.put("durationMs", durationMs);
        m.put("message", message);
        return m;
    }
}
