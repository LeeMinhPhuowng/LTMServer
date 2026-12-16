package server.core;

import java.net.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ExamSession {
    private static final String serverIp = detectPreferredIp();
    // Maps studentCode (UPPER) -> expected server IP they opened the Web UI on (e.g. 26.96.30.99 or 127.0.0.1)
    private static final Map<String, String> registeredStudents = new ConcurrentHashMap<>();

    static {
        registeredStudents.put("B21DCCN001", "127.0.0.1");
    }

    public static String getServerIp() {
        return serverIp;
    }

    public static String getLanIp() {
        return serverIp;
    }

    public static void registerStudent(String studentCode, String expectedIp) {
        if (studentCode == null || studentCode.isBlank()) return;
        String sc = studentCode.trim().toUpperCase();
        String ip = normalizeIp(expectedIp);
        if (ip == null || ip.isBlank()) ip = serverIp;
        String prev = registeredStudents.put(sc, ip);
        if (!ip.equals(prev)) {
            StatePersistence.saveAsync();
        }
    }

    public static Map<String, String> exportState() {
        return new LinkedHashMap<>(registeredStudents);
    }

    public static void importState(Map<String, Object> m) {
        for (var e : m.entrySet()) {
            if (e.getValue() != null) {
                registeredStudents.put(e.getKey().trim().toUpperCase(), normalizeIp(String.valueOf(e.getValue())));
            }
        }
    }

    public static Set<String> getRegisteredStudents() {
        return Collections.unmodifiableSet(registeredStudents.keySet());
    }

    public static String validateStudentCode(String studentCode) {
        if (studentCode == null || studentCode.isBlank()) {
            return "Mã sinh viên không được để trống";
        }
        String sc = studentCode.trim().toUpperCase();
        if (!registeredStudents.containsKey(sc)) {
            return "Mã sinh viên '" + studentCode.trim() + "' chưa đăng ký trên Web UI (hãy nhập MSV và nhấn Áp dụng trên trang Web)";
        }
        return null;
    }

    public static String validateLocalIpForStudent(String studentCode, InetAddress localAddress) {
        if (localAddress == null || studentCode == null) return null;
        String actual = normalizeIp(localAddress.getHostAddress());
        String expected = registeredStudents.get(studentCode.trim().toUpperCase());
        if (expected == null) return null;
        if (!actual.equals(expected)) {
            return "Sai IP Exam Server: sinh viên '" + studentCode.trim() + "' đang cấu hình kết nối tới "
                    + expected + ", nhưng client kết nối tới " + actual;
        }
        return null;
    }

    private static String normalizeIp(String ip) {
        if (ip == null) return "";
        ip = ip.trim();
        if ("localhost".equalsIgnoreCase(ip) || "0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip)) {
            return "127.0.0.1";
        }
        return ip;
    }

    // Prioritize Radmin VPN (26.x.x.x), then private LAN (192.168.x.x / 10.x.x.x / 172.16-31.x.x), fallback 127.0.0.1
    private static String detectPreferredIp() {
        String radminIp = null;
        String lanIp = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String host = a.getHostAddress();
                        if (host.startsWith("26.")) {
                            radminIp = host;
                        } else if (lanIp == null) {
                            lanIp = host;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        if (radminIp != null) return radminIp;
        if (lanIp != null) return lanIp;
        return "127.0.0.1";
    }
}
