package server.rmi;

import RMI.*;
import server.core.*;
import server.core.StreakTracker.Profile;

import java.io.Serializable;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ObjectServiceImpl extends UnicastRemoteObject implements ObjectService {
    private static final long TIMEOUT_MS = 5000L;
    private static final double EPS = 1e-4;
    private record PendingObj(ProblemInfo p, Profile profile, Serializable sent, Serializable expected, long startMs) {}
    private final Map<String, PendingObj> pending = new ConcurrentHashMap<>();

    public ObjectServiceImpl() throws RemoteException { super(1100); }

    private String key(String sc, String qc) {
        return (sc == null ? "" : sc.trim().toUpperCase()) + ":" + (qc == null ? "" : qc.trim().toUpperCase());
    }

    @Override
    public Serializable requestObject(String studentCode, String qCode) throws RemoteException {
        String scErr = ExamSession.validateStudentCode(studentCode);
        if (scErr != null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_OBJECT", "ERROR", Profile.STANDARD, "", "", "", 0, scErr);
            return null;
        }
        ProblemInfo p = ProblemRegistry.findByCategoryAndQCode("RMI_OBJECT", qCode);
        if (p == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_OBJECT", "ERROR", Profile.STANDARD, "", "", "", 0,
                    "Không tìm thấy qCode thuộc RMI Object");
            return null;
        }
        Profile profile = StreakTracker.nextProfile(studentCode, qCode);
        Serializable[] tc = generate(p.qNum, profile);
        pending.put(key(studentCode, qCode), new PendingObj(p, profile, tc[0], tc[1], System.currentTimeMillis()));
        return tc[0];
    }

    @Override
    public void submitObject(String studentCode, String qCode, Serializable object) throws RemoteException {
        PendingObj sess = pending.remove(key(studentCode, qCode));
        if (sess == null) {
            SubmissionStore.record(studentCode, qCode, null, "RMI_OBJECT", "ERROR", Profile.STANDARD, "", "",
                    String.valueOf(object), 0, "Chưa gọi requestObject hoặc phiên đã hết hạn");
            return;
        }
        long dur = System.currentTimeMillis() - sess.startMs;
        if (dur > TIMEOUT_MS) {
            SubmissionStore.record(studentCode, qCode, sess.p, "RMI_OBJECT", "TIMEOUT", sess.profile,
                    String.valueOf(sess.sent), String.valueOf(sess.expected), String.valueOf(object), dur,
                    "Quá thời gian 5 giây (" + dur + "ms)");
            return;
        }
        boolean pass = verify(sess.p.qNum, sess.expected, object);
        SubmissionStore.record(studentCode, qCode, sess.p, "RMI_OBJECT",
                pass ? "PASS" : "FAIL", sess.profile,
                String.valueOf(sess.sent), String.valueOf(sess.expected), String.valueOf(object), dur,
                pass ? "Chính xác" : "Đối tượng trả về chưa khớp (hoặc đã sửa đổi trường cố định)");
    }

    private Serializable[] generate(int qNum, Profile profile) {
        switch (qNum) {
            case 1 -> {
                String id = "E" + RandomUtil.nextInt(100, 999);
                double base = RandomUtil.nextInt(10, 50) * 100.0;
                int expY = profile == Profile.EDGE ? 12 : profile == Profile.STRESS ? 36 : RandomUtil.nextInt(4, 25);
                Employee in = new Employee(id, "Employee " + RandomUtil.randomUpper(3), base, expY);
                int sumD = 0, t = expY; while (t > 0) { sumD += t % 10; t /= 10; }
                int divs = 0; for (int i = 1; i <= expY; i++) if (expY % i == 0) divs++;
                double factor = (expY + sumD + divs) / 100.0;
                Employee exp = new Employee(id, in.getName(), base, expY);
                exp.setFinalSalary(base * (1.0 + factor));
                return new Serializable[]{in, exp};
            }
            case 2 -> {
                String id = "B" + RandomUtil.nextInt(100, 999);
                String[] authors = {"Jane Austen", "John Doe", "Mark Twain", "Robert Martin"};
                String author = authors[RandomUtil.nextInt(0, authors.length - 1)];
                String title = "Java Network " + RandomUtil.randomUpper(4);
                int year = profile == Profile.EDGE ? 2000 : RandomUtil.nextInt(1950, 2024);
                int pages = profile == Profile.EDGE ? 9 : RandomUtil.nextInt(45, 500);
                Book in = new Book(id, title, author, year, pages);
                String[] aw = author.split("\\s+");
                String initials = "" + Character.toUpperCase(aw[0].charAt(0)) + Character.toUpperCase(aw[aw.length - 1].charAt(0));
                String yy = String.format("%02d", year % 100);
                int letters = title.replaceAll("\\s+", "").length();
                Book exp = new Book(id, title, author, year, pages);
                exp.setCode(initials + yy + letters + String.format("%03d", pages));
                return new Serializable[]{in, exp};
            }
            case 3 -> {
                String id = "BX" + RandomUtil.nextInt(100, 999);
                String[] authors = {"Mark Twain", "Jane Austen", "Alan Turing"};
                String author = authors[RandomUtil.nextInt(0, authors.length - 1)];
                String[] genres = {"Fiction", "Science", "History", "Drama"};
                String genre = genres[RandomUtil.nextInt(0, genres.length - 1)];
                String title = "Programming Guide " + RandomUtil.randomAlphaNum(5);
                int year = RandomUtil.nextInt(1960, 2024);
                BookX in = new BookX(id, title, author, year, genre);
                String[] aw = author.split("\\s+");
                String initials = "" + Character.toUpperCase(aw[0].charAt(0)) + Character.toUpperCase(aw[aw.length - 1].charAt(0));
                BookX exp = new BookX(id, title, author, year, genre);
                exp.setCode(initials + String.format("%02d", year % 100) + genre.length() + (title.length() % 10));
                return new Serializable[]{in, exp};
            }
            case 4 -> {
                String id = "ST" + RandomUtil.nextInt(100, 999);
                String rawName = RandomUtil.randomMixedCaseName();
                int year = profile == Profile.EDGE ? 2005 : RandomUtil.nextInt(2019, 2024);
                Student in = new Student(id, rawName, year);
                String[] ws = rawName.trim().toLowerCase().split("\\s+");
                String last = ws[ws.length - 1];
                StringBuilder code = new StringBuilder("B").append(String.format("%02d", year % 100))
                        .append(last.toUpperCase()).append("_");
                StringBuilder norm = new StringBuilder();
                for (int i = 0; i < ws.length - 1; i++) {
                    code.append(Character.toUpperCase(ws[i].charAt(0)));
                    norm.append(Character.toUpperCase(ws[i].charAt(0))).append(ws[i].substring(1)).append(" ");
                }
                norm.append(last.toUpperCase());
                Student exp = new Student(id, norm.toString(), year);
                exp.setCode(code.toString());
                return new Serializable[]{in, exp};
            }
            case 5 -> {
                String id = "EV" + RandomUtil.nextInt(100, 999);
                String[] names = {"Charity Run", "Tech Summit", "Music Fest", "Code Jam"};
                String name = names[RandomUtil.nextInt(0, names.length - 1)];
                int mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28);
                String date = String.format("2024-%02d-%02d", mm, dd);
                int att = profile == Profile.EDGE ? 500 : RandomUtil.nextInt(200, 1500);
                Event in = new Event(id, name, date, att);
                String size = att >= 1000 ? "L" : att >= 500 ? "M" : "S";
                String fl = ("" + name.charAt(0) + name.charAt(name.length() - 1)).toUpperCase();
                Event exp = new Event(id, name, date, att);
                exp.setEventCode(size + fl + String.format("%02d%02d", dd, mm));
                return new Serializable[]{in, exp};
            }
            case 6 -> {
                String id = "OD" + RandomUtil.nextInt(100, 999);
                String cust = "C" + RandomUtil.nextInt(100000, 999999);
                String[] ships = {"Express", "Standard", "Priority"};
                String ship = ships[RandomUtil.nextInt(0, ships.length - 1)];
                int mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28);
                String date = String.format("2024-%02d-%02d", mm, dd);
                Order in = new Order(id, cust, date, ship);
                Order exp = new Order(id, cust, date, ship);
                exp.setOrderCode(ship.substring(0, 2).toUpperCase() + cust.substring(cust.length() - 3) + String.format("%02d%02d", dd, mm));
                return new Serializable[]{in, exp};
            }
            case 7 -> {
                String id = "TK" + RandomUtil.nextInt(100, 999);
                String[] names = {"Charity Concert", "Rock Show", "Jazz Night"};
                String name = names[RandomUtil.nextInt(0, names.length - 1)];
                int mm = RandomUtil.nextInt(1, 12), dd = RandomUtil.nextInt(1, 28);
                String date = String.format("%02d/%02d/2024", dd, mm);
                Ticket in = new Ticket(id, name, date);
                String fl = ("" + name.charAt(0) + name.charAt(name.length() - 1)).toUpperCase();
                int maxMissing = -1, minMissing = 10;
                for (int d = 0; d <= 9; d++) {
                    if (!date.contains(String.valueOf(d))) {
                        maxMissing = Math.max(maxMissing, d);
                        minMissing = Math.min(minMissing, d);
                    }
                }
                Ticket exp = new Ticket(id, name, date);
                exp.setTicketCode(fl + String.format("%02d%02d", mm, dd) + maxMissing + minMissing);
                return new Serializable[]{in, exp};
            }
            default -> throw new IllegalArgumentException("Unknown RMI_OBJECT qNum: " + qNum);
        }
    }

    private boolean verify(int qNum, Serializable expected, Serializable actual) {
        if (actual == null || !expected.getClass().equals(actual.getClass())) return false;
        return switch (qNum) {
            case 1 -> {
                Employee e = (Employee) expected, a = (Employee) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getName(), a.getName())
                        && Math.abs(e.getBaseSalary() - a.getBaseSalary()) < EPS
                        && e.getExperienceYears() == a.getExperienceYears()
                        && Math.abs(e.getFinalSalary() - a.getFinalSalary()) < EPS;
            }
            case 2 -> {
                Book e = (Book) expected, a = (Book) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getTitle(), a.getTitle())
                        && Objects.equals(e.getAuthor(), a.getAuthor()) && e.getYearPublished() == a.getYearPublished()
                        && e.getPageCount() == a.getPageCount() && Objects.equals(e.getCode(), a.getCode());
            }
            case 3 -> {
                BookX e = (BookX) expected, a = (BookX) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getTitle(), a.getTitle())
                        && Objects.equals(e.getAuthor(), a.getAuthor()) && e.getYearPublished() == a.getYearPublished()
                        && Objects.equals(e.getGenre(), a.getGenre()) && Objects.equals(e.getCode(), a.getCode());
            }
            case 4 -> {
                Student e = (Student) expected, a = (Student) actual;
                yield Objects.equals(e.getId(), a.getId()) && e.getEnrollmentYear() == a.getEnrollmentYear()
                        && Objects.equals(e.getName(), a.getName()) && Objects.equals(e.getCode(), a.getCode());
            }
            case 5 -> {
                Event e = (Event) expected, a = (Event) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getEventName(), a.getEventName())
                        && Objects.equals(e.getEventDate(), a.getEventDate())
                        && e.getExpectedAttendance() == a.getExpectedAttendance()
                        && Objects.equals(e.getEventCode(), a.getEventCode());
            }
            case 6 -> {
                Order e = (Order) expected, a = (Order) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getCustomerCode(), a.getCustomerCode())
                        && Objects.equals(e.getOrderDate(), a.getOrderDate())
                        && Objects.equals(e.getShippingType(), a.getShippingType())
                        && Objects.equals(e.getOrderCode(), a.getOrderCode());
            }
            case 7 -> {
                Ticket e = (Ticket) expected, a = (Ticket) actual;
                yield Objects.equals(e.getId(), a.getId()) && Objects.equals(e.getEventName(), a.getEventName())
                        && Objects.equals(e.getSaleDate(), a.getSaleDate())
                        && Objects.equals(e.getTicketCode(), a.getTicketCode());
            }
            default -> false;
        };
    }
}
