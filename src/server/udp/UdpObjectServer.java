package server.udp;

import UDP.*;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class UdpObjectServer {
    private static final long TIMEOUT_MS = 5000L;
    private static final double EPS = 1e-4;
    private final int port;
    private final Map<String, PendingObj> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService sweeper = Executors.newSingleThreadScheduledExecutor();

    private record PendingObj(String studentCode, String qCode, ProblemInfo problem, Profile profile,
                              String sent, String expectedDesc, Object expectedObj, long startMs) {}

    public UdpObjectServer(int port) {
        this.port = port;
    }

    public void start() {
        sweeper.scheduleAtFixedRate(this::sweepExpired, 1, 1, TimeUnit.SECONDS);
        Thread t = new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket(port)) {
                System.out.println("[UDP Object] Listening on port " + port + " (STRICT MODE, 5s timeout)");
                byte[] buf = new byte[16384];
                while (true) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    socket.receive(pkt);
                    byte[] data = Arrays.copyOf(pkt.getData(), pkt.getLength());
                    handlePacket(socket, pkt.getAddress(), pkt.getPort(), data);
                }
            } catch (IOException e) {
                System.err.println("[UDP Object] Error: " + e.getMessage());
            }
        }, "udp-object-server");
        t.setDaemon(true);
        t.start();
    }

    private void sweepExpired() {
        long now = System.currentTimeMillis();
        for (var e : pending.entrySet()) {
            if (now - e.getValue().startMs > TIMEOUT_MS) {
                PendingObj s = pending.remove(e.getKey());
                if (s != null) {
                    SubmissionStore.record(s.studentCode, s.qCode, s.problem, "UDP_OBJECT", "TIMEOUT", s.profile,
                            s.sent, s.expectedDesc, "", now - s.startMs, "Quá thời gian 5 giây (không nhận được đối tượng)");
                }
            }
        }
    }

    private void handlePacket(DatagramSocket socket, InetAddress addr, int clientPort, byte[] data) {
        try {
            if (data.length > 0 && data[0] == ';') {
                String msg = new String(data, StandardCharsets.UTF_8).trim();
                String[] parts = msg.split(";");
                if (parts.length != 3 || parts[1].isBlank() || parts[2].isBlank()) return;
                String studentCode = parts[1].trim();
                String qCode = parts[2].trim();
                String scErr = ExamSession.validateStudentCode(studentCode);
                if (scErr != null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_OBJECT", "ERROR", Profile.STANDARD, "", "", msg, 0, scErr);
                    return;
                }
                ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("UDP_OBJECT", qCode);
                if (p == null) {
                    SubmissionStore.record(studentCode, qCode, null, "UDP_OBJECT", "ERROR", Profile.STANDARD, "", "", msg, 0,
                            "Không tìm thấy qCode thuộc UDP Object");
                    return;
                }
                Profile profile = StreakTracker.nextProfile(studentCode, qCode);
                String reqId = RandomUtil.randomRequestId();
                Object[] pair = generateObjectTestCase(p.qNum, profile);
                Object toSend = pair[0], expectedObj = pair[1];

                pending.put(reqId, new PendingObj(studentCode, qCode, p, profile,
                        "requestId=" + reqId + ", " + toSend, expectedObj.toString(), expectedObj, System.currentTimeMillis()));

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                baos.write(reqId.getBytes(StandardCharsets.UTF_8));
                try (ObjectOutputStream oos = new ObjectOutputStream(baos)) { oos.writeObject(toSend); }
                byte[] out = baos.toByteArray();
                socket.send(new DatagramPacket(out, out.length, addr, clientPort));
            } else if (data.length > 8) {
                String reqId = new String(data, 0, 8, StandardCharsets.UTF_8);
                PendingObj session = pending.remove(reqId);
                if (session == null) {
                    SubmissionStore.record("", reqId, null, "UDP_OBJECT", "ERROR", Profile.STANDARD, "", "", "reqId=" + reqId, 0,
                            "requestId không tồn tại hoặc đã hết hạn 5 giây");
                    return;
                }
                long dur = System.currentTimeMillis() - session.startMs;
                if (dur > TIMEOUT_MS) {
                    SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_OBJECT",
                            "TIMEOUT", session.profile, session.sent, session.expectedDesc, "", dur,
                            "Quá thời gian 5 giây (" + dur + "ms)");
                    return;
                }
                Object receivedObj;
                try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(data, 8, data.length - 8))) {
                    receivedObj = ois.readObject();
                }
                boolean pass = verifyObject(session.problem.qNum, session.expectedObj, receivedObj);
                SubmissionStore.record(session.studentCode, session.qCode, session.problem, "UDP_OBJECT",
                        pass ? "PASS" : "FAIL", session.profile, session.sent, session.expectedDesc, String.valueOf(receivedObj), dur,
                        pass ? "Chính xác" : "Đối tượng trả về chưa khớp (hoặc đã sửa trường cố định id/code)");
            }
        } catch (Exception e) {
            System.err.println("[UDP Object] Packet error: " + e.getMessage());
        }
    }

    private Object[] generateObjectTestCase(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> {
                String rawName = RandomUtil.randomMixedCaseName();
                String id = "SV" + RandomUtil.nextInt(100, 999);
                String code = "B21DCCN" + RandomUtil.nextInt(100, 999);
                Student in = new Student(id, code, rawName, "");
                String normName = RandomUtil.capitalizeWords(rawName);
                String[] ws = normName.toLowerCase().split("\\s+");
                StringBuilder email = new StringBuilder(ws[ws.length - 1]);
                for (int i = 0; i < ws.length - 1; i++) email.append(ws[i].charAt(0));
                email.append("@ptit.edu.vn");
                return new Object[]{in, new Student(id, code, normName, email.toString())};
            }
            case 2 -> {
                String rawName = RandomUtil.randomVietnameseNameLower();
                int year = profile == Profile.EDGE ? 2000 : RandomUtil.nextInt(2015, 2024);
                int month = RandomUtil.nextInt(1, 12), day = RandomUtil.nextInt(1, 28);
                String rawDate = String.format("%04d-%02d-%02d", year, month, day);
                double sal = RandomUtil.nextInt(10, 50) * 100.0;
                String id = "EMP" + RandomUtil.nextInt(100, 999);
                Employee in = new Employee(id, rawName, sal, rawDate);
                int x = 0, y = year;
                while (y > 0) { x += y % 10; y /= 10; }
                Employee exp = new Employee(id, RandomUtil.capitalizeWords(rawName), sal * (1.0 + x / 100.0),
                        String.format("%02d/%02d/%04d", day, month, year));
                return new Object[]{in, exp};
            }
            case 3 -> {
                String rawName = RandomUtil.randomVietnameseNameLower();
                int mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28), yyyy = RandomUtil.nextInt(1990, 2005);
                String rawDob = String.format("%02d-%02d-%04d", mm, dd, yyyy);
                String id = "C" + RandomUtil.nextInt(100, 999), code = "CUS" + RandomUtil.nextInt(100, 999);
                Customer in = new Customer(id, code, rawName, rawDob, "");
                String[] ws = rawName.split(" ");
                String last = ws[ws.length - 1];
                StringBuilder expName = new StringBuilder(last.toUpperCase()).append(", ");
                StringBuilder expUser = new StringBuilder();
                for (int i = 0; i < ws.length - 1; i++) {
                    if (i > 0) expName.append(" ");
                    expName.append(Character.toUpperCase(ws[i].charAt(0))).append(ws[i].substring(1));
                    expUser.append(ws[i].charAt(0));
                }
                expUser.append(last);
                return new Object[]{in, new Customer(id, code, expName.toString(), String.format("%02d/%02d/%04d", dd, mm, yyyy), expUser.toString())};
            }
            case 4 -> {
                String[] brands = {"lenovo", "dell", "asus", "hp", "acer"};
                String[] series = {"thinkpad", "inspiron", "zenbook", "pavilion", "swift"};
                String[] models = {"T520", "X1", "G15", "Pro14", "M2024"};
                String origName = profile == Profile.STRESS
                        ? brands[RandomUtil.nextInt(0, 4)] + " " + series[RandomUtil.nextInt(0, 4)] + " ultra " + models[RandomUtil.nextInt(0, 4)]
                        : brands[RandomUtil.nextInt(0, 4)] + " " + series[RandomUtil.nextInt(0, 4)] + " " + models[RandomUtil.nextInt(0, 4)];
                String[] ws = origName.split(" ");
                String tmp = ws[0]; ws[0] = ws[ws.length - 1]; ws[ws.length - 1] = tmp;
                int origQty = RandomUtil.nextInt(111, 9899);
                while (origQty % 10 == 0) origQty++;
                int brokenQty = Integer.parseInt(new StringBuilder(String.valueOf(origQty)).reverse().toString());
                String id = "P" + RandomUtil.nextInt(100, 999), code = "PRD" + RandomUtil.nextInt(100, 999);
                return new Object[]{new Product(id, code, String.join(" ", ws), brokenQty), new Product(id, code, origName, origQty)};
            }
            case 5 -> {
                String id = "BK" + RandomUtil.nextInt(100, 999);
                String rawTitle = "java network programming guide";
                String rawAuthor = RandomUtil.randomVietnameseNameLower();
                String rawIsbn = "978" + RandomUtil.nextInt(1, 9) + RandomUtil.nextInt(10, 99) + RandomUtil.nextInt(100000, 999999) + RandomUtil.nextInt(0, 9);
                int yyyy = RandomUtil.nextInt(2015, 2025), mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28);
                String rawDate = String.format("%04d-%02d-%02d", yyyy, mm, dd);
                Book in = new Book(id, rawTitle, rawAuthor, rawIsbn, rawDate);
                String[] ws = rawAuthor.split(" ");
                StringBuilder expAuthor = new StringBuilder(ws[0].toUpperCase()).append(", ");
                for (int i = 1; i < ws.length; i++) {
                    if (i > 1) expAuthor.append(" ");
                    expAuthor.append(Character.toUpperCase(ws[i].charAt(0))).append(ws[i].substring(1));
                }
                String expIsbn = rawIsbn.substring(0, 3) + "-" + rawIsbn.substring(3, 4) + "-"
                        + rawIsbn.substring(4, 6) + "-" + rawIsbn.substring(6, 12) + "-" + rawIsbn.substring(12);
                return new Object[]{in, new Book(id, RandomUtil.capitalizeWords(rawTitle), expAuthor.toString(), expIsbn, String.format("%02d/%04d", mm, yyyy))};
            }
            default -> throw new IllegalArgumentException("Unknown UDP_OBJECT qNum: " + qNum);
        }
    }

    private boolean verifyObject(int qNum, Object expectedObj, Object receivedObj) {
        if (receivedObj == null || !expectedObj.getClass().equals(receivedObj.getClass())) return false;
        return switch (qNum) {
            case 1 -> {
                Student e = (Student) expectedObj, r = (Student) receivedObj;
                yield Objects.equals(e.getId(), r.getId()) && Objects.equals(e.getCode(), r.getCode())
                        && Objects.equals(e.getName(), r.getName()) && Objects.equals(e.getEmail(), r.getEmail());
            }
            case 2 -> {
                Employee e = (Employee) expectedObj, r = (Employee) receivedObj;
                yield Objects.equals(e.getId(), r.getId()) && Objects.equals(e.getName(), r.getName())
                        && Math.abs(e.getSalary() - r.getSalary()) < EPS && Objects.equals(e.getHireDate(), r.getHireDate());
            }
            case 3 -> {
                Customer e = (Customer) expectedObj, r = (Customer) receivedObj;
                yield Objects.equals(e.getId(), r.getId()) && Objects.equals(e.getCode(), r.getCode())
                        && Objects.equals(e.getName(), r.getName()) && Objects.equals(e.getDayOfBirth(), r.getDayOfBirth())
                        && Objects.equals(e.getUserName(), r.getUserName());
            }
            case 4 -> {
                Product e = (Product) expectedObj, r = (Product) receivedObj;
                yield Objects.equals(e.getId(), r.getId()) && Objects.equals(e.getCode(), r.getCode())
                        && Objects.equals(e.getName(), r.getName()) && e.getQuantity() == r.getQuantity();
            }
            case 5 -> {
                Book e = (Book) expectedObj, r = (Book) receivedObj;
                yield Objects.equals(e.getId(), r.getId()) && Objects.equals(e.getTitle(), r.getTitle())
                        && Objects.equals(e.getAuthor(), r.getAuthor()) && Objects.equals(e.getIsbn(), r.getIsbn())
                        && Objects.equals(e.getPublishDate(), r.getPublishDate());
            }
            default -> false;
        };
    }
}
