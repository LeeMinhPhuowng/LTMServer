package server.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ExamManager {
    public static final int EXAM_DURATION_SECONDS = 60 * 60; // 60 minutes

    private static class StudentExam {
        volatile boolean active = false;
        volatile boolean finished = false;
        String studentCode;
        long startTimeMs;
        long endTimeMs;
        List<ProblemInfo> problems = Collections.emptyList();
        final Map<String, Integer> streaks = new ConcurrentHashMap<>();
        final Set<String> accepted = ConcurrentHashMap.newKeySet();
    }

    private static final Map<String, StudentExam> exams = new ConcurrentHashMap<>();

    private static String norm(String sc) {
        return (sc == null || sc.isBlank()) ? "B21DCCN001" : sc.trim().toUpperCase();
    }

    public static Map<String, Object> startNewExam(String studentCode, String expectedIp) {
        String sc = norm(studentCode);
        ExamSession.registerStudent(sc, expectedIp);

        List<ProblemInfo> all = ProblemRegistry.getAll();
        List<ProblemInfo> tcp = all.stream().filter(p -> "TCP".equals(p.protocol)).toList();
        List<ProblemInfo> udp = all.stream().filter(p -> "UDP".equals(p.protocol)).toList();
        List<ProblemInfo> rmi = all.stream().filter(p -> "RMI".equals(p.protocol)).toList();
        List<ProblemInfo> ws = all.stream().filter(p -> "WS".equals(p.protocol)).toList();

        List<ProblemInfo> picked = new ArrayList<>();
        Set<String> pickedIds = new HashSet<>();
        pickOne(tcp, picked, pickedIds);
        pickOne(udp, picked, pickedIds);
        pickOne(rmi, picked, pickedIds);
        pickOne(ws, picked, pickedIds);

        List<ProblemInfo> remaining = new ArrayList<>();
        for (ProblemInfo p : all) if (!pickedIds.contains(p.id)) remaining.add(p);
        pickOne(remaining, picked, pickedIds);
        Collections.shuffle(picked, RandomUtil.rnd());

        StudentExam ex = new StudentExam();
        ex.studentCode = sc;
        ex.problems = Collections.unmodifiableList(picked);
        ex.startTimeMs = System.currentTimeMillis();
        ex.endTimeMs = ex.startTimeMs + EXAM_DURATION_SECONDS * 1000L;
        ex.active = true;
        ex.finished = false;

        for (ProblemInfo p : picked) {
            StreakTracker.resetStreakOnly(sc, p.qCode);
        }
        exams.put(sc, ex);
        StatePersistence.saveAsync();

        System.out.println("[Exam] Started 60-min 5-question exam for " + sc + ": "
                + picked.stream().map(p -> p.id + "(" + p.qCode + ")").toList());
        return toStatusMap(sc, ex);
    }

    private static void pickOne(List<ProblemInfo> pool, List<ProblemInfo> picked, Set<String> pickedIds) {
        if (pool.isEmpty()) return;
        ProblemInfo chosen = pool.get(RandomUtil.nextInt(0, pool.size() - 1));
        picked.add(chosen);
        pickedIds.add(chosen.id);
    }

    public static Map<String, Object> finishExam(String studentCode) {
        String sc = norm(studentCode);
        StudentExam ex = exams.get(sc);
        if (ex != null && ex.active) {
            ex.finished = true;
            StatePersistence.saveAsync();
        }
        return toStatusMap(sc, ex);
    }

    public static Map<String, Object> exitExam(String studentCode) {
        String sc = norm(studentCode);
        exams.remove(sc);
        StatePersistence.saveAsync();
        return toStatusMap(sc, null);
    }

    public static Map<String, Object> exportExams() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (var e : exams.entrySet()) {
            StudentExam ex = e.getValue();
            if (!ex.active) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("active", ex.active);
            m.put("finished", ex.finished);
            m.put("studentCode", ex.studentCode);
            m.put("startTimeMs", ex.startTimeMs);
            m.put("endTimeMs", ex.endTimeMs);
            m.put("problemIds", ex.problems.stream().map(p -> p.id).toList());
            m.put("streaks", new LinkedHashMap<>(ex.streaks));
            m.put("accepted", new ArrayList<>(ex.accepted));
            out.put(e.getKey(), m);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static void importExams(Map<String, Object> map) {
        exams.clear();
        for (var e : map.entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> raw)) continue;
            Map<String, Object> m = (Map<String, Object>) raw;
            StudentExam ex = new StudentExam();
            ex.active = Boolean.TRUE.equals(m.get("active"));
            ex.finished = Boolean.TRUE.equals(m.get("finished"));
            ex.studentCode = norm(String.valueOf(m.get("studentCode")));
            ex.startTimeMs = m.get("startTimeMs") instanceof Number n ? n.longValue() : 0L;
            ex.endTimeMs = m.get("endTimeMs") instanceof Number n ? n.longValue() : 0L;
            List<ProblemInfo> probs = new ArrayList<>();
            if (m.get("problemIds") instanceof Collection<?> ids) {
                for (Object id : ids) {
                    ProblemInfo p = ProblemRegistry.findById(String.valueOf(id));
                    if (p != null) probs.add(p);
                }
            }
            ex.problems = Collections.unmodifiableList(probs);
            if (m.get("streaks") instanceof Map<?, ?> sm) {
                for (var se : sm.entrySet()) {
                    if (se.getValue() instanceof Number n) ex.streaks.put(String.valueOf(se.getKey()), n.intValue());
                }
            }
            if (m.get("accepted") instanceof Collection<?> acs) {
                for (Object a : acs) if (a != null) ex.accepted.add(String.valueOf(a));
            }
            if (ex.active && !ex.problems.isEmpty()) {
                exams.put(norm(e.getKey()), ex);
            }
        }
    }

    public static void onSubmission(String studentCode, String qCode, boolean pass, int currentStreak) {
        if (studentCode == null || qCode == null) return;
        StudentExam ex = exams.get(norm(studentCode));
        if (ex == null || !ex.active || ex.finished) return;
        if (System.currentTimeMillis() > ex.endTimeMs) {
            ex.finished = true;
            return;
        }
        String qc = qCode.trim().toUpperCase();
        boolean inExam = ex.problems.stream().anyMatch(p -> p.qCode.equalsIgnoreCase(qc));
        if (!inExam) return;

        if (pass) {
            ex.streaks.put(qc, currentStreak);
            if (currentStreak >= StreakTracker.REQUIRED_STREAK) ex.accepted.add(qc);
        } else {
            ex.streaks.put(qc, 0);
        }
    }

    public static Map<String, Object> getStatusMap(String studentCode) {
        String sc = norm(studentCode);
        return toStatusMap(sc, exams.get(sc));
    }

    private static Map<String, Object> toStatusMap(String sc, StudentExam ex) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (ex == null || !ex.active) {
            m.put("active", false);
            m.put("finished", false);
            m.put("studentCode", sc);
            m.put("remainingSeconds", 0);
            m.put("durationSeconds", EXAM_DURATION_SECONDS);
            m.put("score", 0);
            m.put("total", 0);
            m.put("problems", Collections.emptyList());
            return m;
        }
        long now = System.currentTimeMillis();
        long remSec = 0;
        if (!ex.finished) {
            long remMs = ex.endTimeMs - now;
            if (remMs <= 0) {
                ex.finished = true;
                remSec = 0;
            } else {
                remSec = (remMs + 999) / 1000;
            }
        }
        List<Map<String, Object>> qList = new ArrayList<>();
        for (int i = 0; i < ex.problems.size(); i++) {
            ProblemInfo p = ex.problems.get(i);
            String qc = p.qCode.toUpperCase();
            Map<String, Object> pm = new LinkedHashMap<>(p.toMap());
            pm.put("examOrder", i + 1);
            pm.put("examStreak", ex.streaks.getOrDefault(qc, 0));
            pm.put("examAccepted", ex.accepted.contains(qc));
            qList.add(pm);
        }
        m.put("active", ex.active);
        m.put("finished", ex.finished);
        m.put("studentCode", ex.studentCode);
        m.put("startTimeMs", ex.startTimeMs);
        m.put("endTimeMs", ex.endTimeMs);
        m.put("remainingSeconds", remSec);
        m.put("durationSeconds", EXAM_DURATION_SECONDS);
        m.put("score", ex.accepted.size());
        m.put("total", ex.problems.size());
        m.put("problems", qList);
        return m;
    }
}
