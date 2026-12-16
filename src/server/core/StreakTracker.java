package server.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class StreakTracker {
    public static final int REQUIRED_STREAK = 3;

    public enum Profile {
        STANDARD, EDGE, STRESS
    }

    private static final Map<String, Integer> streaks = new ConcurrentHashMap<>();
    // Permanent AC set per studentCode (UPPER) -> Set of qCode (UPPER), shared across normal & 5-question exam mode
    private static final Map<String, Set<String>> acceptedByStudent = new ConcurrentHashMap<>();

    private static String norm(String s) {
        return s == null ? "" : s.trim().toUpperCase();
    }

    private static String key(String studentCode, String qCode) {
        return norm(studentCode) + ":" + norm(qCode);
    }

    public static Profile nextProfile(String studentCode, String qCode) {
        int cur = streaks.getOrDefault(key(studentCode, qCode), 0);
        int stage = cur % REQUIRED_STREAK;
        return switch (stage) {
            case 0 -> Profile.STANDARD;
            case 1 -> Profile.EDGE;
            default -> Profile.STRESS;
        };
    }

    public static int recordResult(String studentCode, String qCode, boolean pass) {
        String sc = norm(studentCode);
        String qc = norm(qCode);
        String k = sc + ":" + qc;
        if (!pass) {
            streaks.put(k, 0);
            return 0;
        }
        int next = streaks.merge(k, 1, (oldVal, one) -> Math.min(REQUIRED_STREAK, oldVal + 1));
        if (next >= REQUIRED_STREAK && !sc.isEmpty() && !qc.isEmpty()) {
            acceptedByStudent.computeIfAbsent(sc, x -> ConcurrentHashMap.newKeySet()).add(qc);
        }
        return next;
    }

    public static void resetStreakOnly(String studentCode, String qCode) {
        streaks.put(key(studentCode, qCode), 0);
    }

    public static int getStreak(String studentCode, String qCode) {
        return streaks.getOrDefault(key(studentCode, qCode), 0);
    }

    public static Set<String> getAcceptedForStudent(String studentCode) {
        Set<String> s = acceptedByStudent.get(norm(studentCode));
        return s == null ? Collections.emptySet() : Collections.unmodifiableSet(s);
    }

    public static Map<String, Integer> getStreaksForStudent(String studentCode) {
        String prefix = norm(studentCode) + ":";
        Map<String, Integer> out = new LinkedHashMap<>();
        for (var e : streaks.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                out.put(e.getKey().substring(prefix.length()), e.getValue());
            }
        }
        return out;
    }

    public static Map<String, Integer> exportStreaks() {
        return new LinkedHashMap<>(streaks);
    }

    public static Map<String, List<String>> exportAccepted() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (var e : acceptedByStudent.entrySet()) {
            out.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        return out;
    }

    public static void importStreaks(Map<String, Object> m) {
        streaks.clear();
        for (var e : m.entrySet()) {
            if (e.getValue() instanceof Number n) {
                streaks.put(e.getKey(), n.intValue());
            }
        }
    }

    public static void importAccepted(Map<String, Object> m) {
        acceptedByStudent.clear();
        for (var e : m.entrySet()) {
            if (e.getValue() instanceof Collection<?> col) {
                Set<String> set = ConcurrentHashMap.newKeySet();
                for (Object item : col) {
                    if (item != null) set.add(norm(String.valueOf(item)));
                }
                acceptedByStudent.put(norm(e.getKey()), set);
            }
        }
    }

    public static void clear() {
        streaks.clear();
        acceptedByStudent.clear();
    }
}
