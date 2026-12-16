package server.tcp;

import TCP.*;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class TcpObjectServer {
    private static final double EPS = 1e-4;
    private final int port;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public TcpObjectServer(int port) {
        this.port = port;
    }

    public void start() {
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(port)) {
                System.out.println("[TCP Object] Listening on port " + port + " (STRICT MODE)");
                while (true) {
                    Socket s = ss.accept();
                    pool.submit(() -> handleClient(s));
                }
            } catch (IOException e) {
                System.err.println("[TCP Object] Error: " + e.getMessage());
            }
        }, "tcp-object-server");
        t.setDaemon(true);
        t.start();
    }

    private void handleClient(Socket socket) {
        long start = System.currentTimeMillis();
        String studentCode = "";
        String qCode = "";
        ProblemInfo problem = null;
        Profile profile = Profile.STANDARD;
        String sent = "";
        String expected = "";
        String received = "";
        try (socket) {
            socket.setSoTimeout(5000);
            ObjectOutputStream oos = new ObjectOutputStream(socket.getOutputStream());
            oos.flush();
            ObjectInputStream ois = new ObjectInputStream(socket.getInputStream());

            Object headerObj = ois.readObject();
            if (!(headerObj instanceof String header)) {
                SubmissionStore.record("", "", null, "TCP_OBJECT", "ERROR", profile, "", "",
                        String.valueOf(headerObj), System.currentTimeMillis() - start,
                        "Đối tượng đầu tiên gửi lên phải là String studentCode;qCode");
                return;
            }
            String[] parts = header.trim().split(";");
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                SubmissionStore.record(header, "", null, "TCP_OBJECT", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Sai định dạng studentCode;qCode");
                return;
            }
            studentCode = parts[0].trim();
            qCode = parts[1].trim();
            String scErr = ExamSession.validateStudentCode(studentCode);
            if (scErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_OBJECT", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, scErr);
                return;
            }
            String ipErr = ExamSession.validateLocalIpForStudent(studentCode, socket.getLocalAddress());
            if (ipErr != null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_OBJECT", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, ipErr);
                return;
            }
            problem = ProblemRegistry.findByCategoryAndQCode("TCP_OBJECT", qCode);
            if (problem == null) {
                SubmissionStore.record(studentCode, qCode, null, "TCP_OBJECT", "ERROR", profile, "", "", header,
                        System.currentTimeMillis() - start, "Không tìm thấy qCode thuộc TCP Object Stream");
                return;
            }

            profile = StreakTracker.nextProfile(studentCode, qCode);
            boolean pass = false;
            String failMsg = "Đối tượng trả về chưa khớp với đáp án kỳ vọng (hoặc đã sửa đổi trường cố định)";

            switch (problem.qNum) {
                case 1 -> {
                    float[] edgeGpas = {1.0f, 2.0f, 3.0f, 3.7f, 4.0f};
                    float gpa = profile == Profile.EDGE ? edgeGpas[RandomUtil.nextInt(0, edgeGpas.length - 1)]
                            : Math.round(RandomUtil.nextInt(5, 40) * 10f) / 100f;
                    Student st = new Student(RandomUtil.nextInt(1, 999), "B21DCCN" + RandomUtil.nextInt(100, 999), gpa, "");
                    sent = st.toString();
                    String expLetter = gpa > 3.7f ? "A" : gpa > 3.0f ? "B" : gpa > 2.0f ? "C" : gpa > 1.0f ? "D" : "F";
                    expected = "id=" + st.getId() + ", code=" + st.getCode() + ", gpa=" + gpa + ", gpaLetter=" + expLetter;
                    oos.writeObject(st); oos.flush();
                    Student r = (Student) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == st.getId() && Objects.equals(r.getCode(), st.getCode())
                            && Math.abs(r.getGpa() - gpa) < EPS && expLetter.equals(r.getGpaLetter());
                }
                case 2 -> {
                    String[] brands = {"lenovo", "dell", "asus", "hp", "acer"};
                    String[] series = {"thinkpad", "inspiron", "zenbook", "pavilion", "swift"};
                    String[] models = {"T520", "X1", "G15", "Pro14", "M2024"};
                    String origName = profile == Profile.STRESS
                            ? brands[RandomUtil.nextInt(0, 4)] + " " + series[RandomUtil.nextInt(0, 4)] + " ultra pro " + models[RandomUtil.nextInt(0, 4)]
                            : brands[RandomUtil.nextInt(0, 4)] + " " + series[RandomUtil.nextInt(0, 4)] + " " + models[RandomUtil.nextInt(0, 4)];
                    String[] ws = origName.split(" ");
                    String tmp = ws[0]; ws[0] = ws[ws.length - 1]; ws[ws.length - 1] = tmp;
                    String brokenName = String.join(" ", ws);
                    int origQty = RandomUtil.nextInt(111, 9899);
                    while (origQty % 10 == 0) origQty++;
                    int brokenQty = Integer.parseInt(new StringBuilder(String.valueOf(origQty)).reverse().toString());
                    Laptop lap = new Laptop(RandomUtil.nextInt(1, 999), "LP" + RandomUtil.nextInt(100, 999), brokenName, brokenQty);
                    sent = lap.toString();
                    expected = "name='" + origName + "', quantity=" + origQty;
                    oos.writeObject(lap); oos.flush();
                    Laptop r = (Laptop) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == lap.getId() && Objects.equals(r.getCode(), lap.getCode())
                            && origName.equals(r.getName()) && origQty == r.getQuantity();
                }
                case 3 -> {
                    double price = profile == Profile.STRESS ? RandomUtil.nextInt(100000, 999999) + 0.99 : RandomUtil.nextInt(100, 9999) + 0.5;
                    Product prod = new Product(RandomUtil.nextInt(1, 999), "Product " + RandomUtil.randomUpper(4), price, 0);
                    sent = prod.toString();
                    int expDisc = 0, pInt = (int) price;
                    while (pInt > 0) { expDisc += pInt % 10; pInt /= 10; }
                    expected = "discount=" + expDisc;
                    oos.writeObject(prod); oos.flush();
                    Product r = (Product) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == prod.getId() && Objects.equals(r.getName(), prod.getName())
                            && Math.abs(r.getPrice() - price) < EPS && r.getDiscount() == expDisc;
                }
                case 4 -> {
                    String rawName = RandomUtil.randomVietnameseNameLower();
                    int mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28), yyyy = RandomUtil.nextInt(1990, 2005);
                    String rawDob = String.format("%02d-%02d-%04d", mm, dd, yyyy);
                    Customer c = new Customer(RandomUtil.nextInt(1, 999), "CUS" + RandomUtil.nextInt(100, 999), rawName, rawDob, "");
                    sent = c.toString();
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
                    String expDob = String.format("%02d/%02d/%04d", dd, mm, yyyy);
                    expected = "name='" + expName + "', dob='" + expDob + "', user='" + expUser + "'";
                    oos.writeObject(c); oos.flush();
                    Customer r = (Customer) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == c.getId() && Objects.equals(r.getCode(), c.getCode())
                            && expName.toString().equals(r.getName()) && expDob.equals(r.getDayOfBirth())
                            && expUser.toString().equals(r.getUserName());
                }
                case 5 -> {
                    String rawAddr = RandomUtil.nextInt(1, 200) + " tran phu ha dong";
                    String rawZip = String.valueOf(RandomUtil.nextInt(100000, 999999));
                    Address addr = new Address(RandomUtil.nextInt(1, 999), "ADR" + RandomUtil.nextInt(10, 99), rawAddr, "Hanoi", rawZip);
                    sent = addr.toString();
                    String expAddr = RandomUtil.capitalizeWords(rawAddr);
                    String expZip = rawZip.substring(0, 3) + "-" + rawZip.substring(3);
                    expected = "addressLine='" + expAddr + "', postalCode='" + expZip + "'";
                    oos.writeObject(addr); oos.flush();
                    Address r = (Address) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == addr.getId() && Objects.equals(r.getCode(), addr.getCode())
                            && Objects.equals(r.getCity(), addr.getCity())
                            && expAddr.equals(r.getAddressLine()) && expZip.equals(r.getPostalCode());
                }
                case 6 -> {
                    List<Integer> scores = new ArrayList<>();
                    if (profile == Profile.EDGE) {
                        int b = (new int[]{60, 75, 90})[RandomUtil.nextInt(0, 2)];
                        scores.addAll(List.of(b, b, b, b, b, b));
                    } else {
                        int cnt = profile == Profile.STRESS ? 12 : 6;
                        for (int i = 0; i < cnt; i++) scores.add(RandomUtil.nextInt(45, 100));
                    }
                    int sum = scores.stream().mapToInt(Integer::intValue).sum();
                    float expAvg = (float) sum / scores.size();
                    String expRating = expAvg >= 90 ? "Excellent" : expAvg >= 75 ? "Good" : expAvg >= 60 ? "Average" : "Poor";
                    EmployeePerformance ep = new EmployeePerformance(RandomUtil.nextInt(1, 99), "Employee " + RandomUtil.randomUpper(3), scores, 0f, "");
                    sent = ep.toString();
                    expected = "avgScore=" + expAvg + ", rating='" + expRating + "'";
                    oos.writeObject(ep); oos.flush();
                    EmployeePerformance r = (EmployeePerformance) ois.readObject();
                    received = r.toString();
                    pass = r.getId() == ep.getId() && Objects.equals(r.getName(), ep.getName())
                            && Objects.equals(r.getMonthlyScores(), scores)
                            && Math.abs(r.getAvgScore() - expAvg) < EPS && expRating.equals(r.getRating());
                }
                case 7 -> {
                    List<Double> txs = new ArrayList<>();
                    double total = 0;
                    int cnt = profile == Profile.STRESS ? 15 : 5;
                    for (int i = 0; i < cnt; i++) {
                        double tx = profile == Profile.EDGE ? RandomUtil.nextInt(-200, 200) * 1.0 : RandomUtil.nextInt(10, 500) * 1.0;
                        txs.add(tx);
                        total += tx;
                    }
                    BankAccount ba = new BankAccount(RandomUtil.nextInt(100, 999), "User " + RandomUtil.randomUpper(3), 1000.0, txs, "");
                    sent = ba.toString();
                    String expSum = "Total Transactions: " + total;
                    expected = expSum;
                    oos.writeObject(ba); oos.flush();
                    BankAccount r = (BankAccount) ois.readObject();
                    received = r.toString();
                    pass = r.getAccountId() == ba.getAccountId()
                            && Objects.equals(r.getAccountHolder(), ba.getAccountHolder())
                            && Objects.equals(r.getTransactions(), txs)
                            && expSum.equals(r.getBalanceSummary());
                }
            }

            SubmissionStore.record(studentCode, qCode, problem, "TCP_OBJECT",
                    pass ? "PASS" : "FAIL", profile, sent, expected, received,
                    System.currentTimeMillis() - start, pass ? "Chính xác" : failMsg);
        } catch (SocketTimeoutException e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_OBJECT", "TIMEOUT", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Quá thời gian 5 giây");
        } catch (Exception e) {
            SubmissionStore.record(studentCode, qCode, problem, "TCP_OBJECT", "ERROR", profile, sent, expected, received,
                    System.currentTimeMillis() - start, "Lỗi: " + e.getMessage());
        }
    }
}
