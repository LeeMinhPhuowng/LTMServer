package server.core;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class SubmissionStore {
    private static final int MAX_RECORDS = 1000;
    private static final AtomicLong idGen = new AtomicLong(1);
    private static final Deque<SubmissionRecord> records = new ConcurrentLinkedDeque<>();
    private static final CopyOnWriteArrayList<Consumer<SubmissionRecord>> listeners = new CopyOnWriteArrayList<>();

    public static SubmissionRecord record(String studentCode, String qCode, ProblemInfo p,
                                          String protocol, String status, String sentData,
                                          String expectedData, String receivedData, long durationMs, String message) {
        return record(studentCode, qCode, p, protocol, status, StreakTracker.Profile.STANDARD,
                sentData, expectedData, receivedData, durationMs, message);
    }

    public static SubmissionRecord record(String studentCode, String qCode, ProblemInfo p,
                                          String protocol, String status, StreakTracker.Profile profile,
                                          String sentData, String expectedData, String receivedData,
                                          long durationMs, String message) {
        int streak = 0;
        if (p != null) {
            boolean isPass = "PASS".equals(status);
            streak = StreakTracker.recordResult(studentCode, qCode, isPass);
            ExamManager.onSubmission(studentCode, qCode, isPass, streak);
        }
        String finalMsg = message;
        if ("PASS".equals(status) && streak >= StreakTracker.REQUIRED_STREAK) {
            finalMsg = message + " (Đạt AC 3/3 test case)";
        } else if ("PASS".equals(status)) {
            finalMsg = message + " (Tiến độ: " + streak + "/" + StreakTracker.REQUIRED_STREAK + ")";
        }

        SubmissionRecord rec = new SubmissionRecord(
                idGen.getAndIncrement(), studentCode, qCode, p, protocol,
                status, profile != null ? profile.name() : "STANDARD", streak,
                sentData, expectedData, receivedData, durationMs, finalMsg
        );
        records.addFirst(rec);
        while (records.size() > MAX_RECORDS) {
            records.pollLast();
        }
        StatePersistence.saveAsync();
        System.out.printf("[%s] [%s][%s %d/3] %s | %s (%s) | %dms | %s%n",
                rec.timestamp, rec.status, rec.testProfile, rec.streak,
                rec.protocol, rec.studentCode, rec.qCode, rec.durationMs, rec.message);
        for (Consumer<SubmissionRecord> listener : listeners) {
            try {
                listener.accept(rec);
            } catch (Exception ignored) {}
        }
        return rec;
    }

    public static List<SubmissionRecord> getAll() {
        return new ArrayList<>(records);
    }

    public static List<Map<String, Object>> exportRecords() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SubmissionRecord r : records) list.add(r.toMap());
        return list;
    }

    @SuppressWarnings("unchecked")
    public static void importRecords(List<Object> list) {
        records.clear();
        long maxId = 0;
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                SubmissionRecord r = SubmissionRecord.fromMap((Map<String, Object>) m);
                records.addLast(r);
                if (r.id > maxId) maxId = r.id;
            }
        }
        idGen.set(maxId + 1);
    }

    public static void clearForStudent(String studentCode) {
        if (studentCode == null || studentCode.isBlank()) {
            records.clear();
        } else {
            String sc = studentCode.trim().toUpperCase();
            records.removeIf(r -> r.studentCode != null && r.studentCode.trim().toUpperCase().equals(sc));
        }
        StatePersistence.saveAsync();
    }

    public static void clear() {
        records.clear();
        StatePersistence.saveAsync();
    }

    public static void addListener(Consumer<SubmissionRecord> listener) {
        listeners.add(listener);
    }

    public static void removeListener(Consumer<SubmissionRecord> listener) {
        listeners.remove(listener);
    }
}
