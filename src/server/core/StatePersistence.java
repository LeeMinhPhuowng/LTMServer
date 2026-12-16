package server.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class StatePersistence {
    private static final Path STATE_PATH = Paths.get("data", "state.json");
    private static final Path TMP_PATH = Paths.get("data", "state.json.tmp");
    private static final Object LOCK = new Object();

    public static void saveAsync() {
        saveNow();
    }

    public static void saveNow() {
        synchronized (LOCK) {
            try {
                Files.createDirectories(STATE_PATH.getParent());
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("registeredStudents", ExamSession.exportState());
                root.put("streaks", StreakTracker.exportStreaks());
                root.put("accepted", StreakTracker.exportAccepted());
                root.put("submissions", SubmissionStore.exportRecords());
                root.put("exams", ExamManager.exportExams());

                String json = JsonUtil.toJson(root);
                Files.writeString(TMP_PATH, json, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                try {
                    Files.move(TMP_PATH, STATE_PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(TMP_PATH, STATE_PATH, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                System.err.println("[Persistence] Failed to save state.json: " + e.getMessage());
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static void load() {
        synchronized (LOCK) {
            if (!Files.exists(STATE_PATH)) {
                System.out.println("[Persistence] No existing data/state.json found (starting fresh)");
                return;
            }
            try {
                String json = Files.readString(STATE_PATH, StandardCharsets.UTF_8);
                if (json == null || json.isBlank()) return;
                Object parsed = JsonUtil.parse(json);
                if (!(parsed instanceof Map<?, ?> raw)) return;
                Map<String, Object> root = (Map<String, Object>) raw;

                if (root.get("registeredStudents") instanceof Map<?, ?> m) {
                    ExamSession.importState((Map<String, Object>) m);
                }
                if (root.get("streaks") instanceof Map<?, ?> m) {
                    StreakTracker.importStreaks((Map<String, Object>) m);
                }
                if (root.get("accepted") instanceof Map<?, ?> m) {
                    StreakTracker.importAccepted((Map<String, Object>) m);
                }
                if (root.get("submissions") instanceof List<?> list) {
                    SubmissionStore.importRecords((List<Object>) list);
                }
                if (root.get("exams") instanceof Map<?, ?> m) {
                    ExamManager.importExams((Map<String, Object>) m);
                }
                System.out.println("[Persistence] Restored state from data/state.json ("
                        + SubmissionStore.getAll().size() + " submissions, "
                        + ExamSession.getRegisteredStudents().size() + " students)");
            } catch (Exception e) {
                System.err.println("[Persistence] Failed to load data/state.json: " + e.getMessage());
            }
        }
    }
}
