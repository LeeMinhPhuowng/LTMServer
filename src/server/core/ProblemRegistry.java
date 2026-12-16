package server.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class ProblemRegistry {
    private static final List<ProblemInfo> allProblems = new ArrayList<>();
    private static final Map<String, ProblemInfo> byQCode = new LinkedHashMap<>();
    private static final Map<String, ProblemInfo> byId = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    public static void load(Path jsonPath) throws IOException {
        allProblems.clear();
        byQCode.clear();
        byId.clear();
        String content = Files.readString(jsonPath, StandardCharsets.UTF_8);
        List<Object> list = (List<Object>) JsonUtil.parse(content);
        for (Object item : list) {
            Map<String, Object> m = (Map<String, Object>) item;
            ProblemInfo p = new ProblemInfo();
            p.id = (String) m.get("id");
            p.qCode = (String) m.get("qCode");
            p.index = ((Number) m.get("index")).intValue();
            p.part = (String) m.get("part");
            p.category = (String) m.get("category");
            p.catCode = (String) m.get("catCode");
            p.protocol = (String) m.get("protocol");
            p.port = ((Number) m.get("port")).intValue();
            p.qNum = ((Number) m.get("qNum")).intValue();
            p.title = (String) m.get("title");
            p.description = (String) m.get("description");
            p.endpoint = (String) m.get("endpoint");
            allProblems.add(p);
            byQCode.put(p.qCode.toUpperCase(), p);
            byId.put(p.id, p);
        }
    }

    public static List<ProblemInfo> getAll() {
        return Collections.unmodifiableList(allProblems);
    }

    public static ProblemInfo findByQCode(String qCode) {
        if (qCode == null) return null;
        return byQCode.get(qCode.trim().toUpperCase());
    }

    public static ProblemInfo findById(String id) {
        if (id == null) return null;
        return byId.get(id.trim());
    }

    public static ProblemInfo findByCategoryAndQCode(String expectedCatCode, String qCode) {
        ProblemInfo p = findByQCode(qCode);
        if (p != null && p.catCode.equals(expectedCatCode)) {
            return p;
        }
        return null;
    }

    public static String getModelSourceForProblem(ProblemInfo p) {
        if (p == null) return "";
        List<String> files = new ArrayList<>();
        switch (p.id) {
            case "TCP_OBJECT_1" -> files.add("src/TCP/Student.java");
            case "TCP_OBJECT_2" -> files.add("src/TCP/Laptop.java");
            case "TCP_OBJECT_3" -> files.add("src/TCP/Product.java");
            case "TCP_OBJECT_4" -> files.add("src/TCP/Customer.java");
            case "TCP_OBJECT_5" -> files.add("src/TCP/Address.java");
            case "TCP_OBJECT_6" -> files.add("src/TCP/EmployeePerformance.java");
            case "TCP_OBJECT_7" -> files.add("src/TCP/BankAccount.java");
            case "UDP_OBJECT_1" -> files.add("src/UDP/Student.java");
            case "UDP_OBJECT_2" -> files.add("src/UDP/Employee.java");
            case "UDP_OBJECT_3" -> files.add("src/UDP/Customer.java");
            case "UDP_OBJECT_4" -> files.add("src/UDP/Product.java");
            case "UDP_OBJECT_5" -> files.add("src/UDP/Book.java");
            default -> {
                if (p.catCode.equals("RMI_BYTE")) files.add("src/RMI/ByteService.java");
                else if (p.catCode.equals("RMI_DATA")) files.add("src/RMI/DataService.java");
                else if (p.catCode.equals("RMI_CHAR")) files.add("src/RMI/CharacterService.java");
                else if (p.catCode.equals("RMI_OBJECT")) {
                    files.add("src/RMI/ObjectService.java");
                    switch (p.qNum) {
                        case 1 -> files.add("src/RMI/Employee.java");
                        case 2 -> files.add("src/RMI/Book.java");
                        case 3 -> files.add("src/RMI/BookX.java");
                        case 4 -> files.add("src/RMI/Student.java");
                        case 5 -> files.add("src/RMI/Event.java");
                        case 6 -> files.add("src/RMI/Order.java");
                        case 7 -> files.add("src/RMI/Ticket.java");
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String f : files) {
            try {
                Path path = Paths.get(f);
                if (Files.exists(path)) {
                    if (sb.length() > 0) sb.append("\n// ==========================================\n\n");
                    sb.append("// File: ").append(f).append("\n");
                    sb.append(Files.readString(path, StandardCharsets.UTF_8));
                }
            } catch (IOException ignored) {}
        }
        return sb.toString();
    }
}
