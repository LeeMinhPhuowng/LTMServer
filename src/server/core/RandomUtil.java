package server.core;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class RandomUtil {
    private static final String ALPHA_NUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final String ALPHA_LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String ALPHA_UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String SPECIAL = "@#$%^&*!~?+-=";

    private static final String[] FIRST_NAMES = {
        "nguyen", "tran", "le", "pham", "hoang", "phan", "vu", "dang", "bui", "do"
    };
    private static final String[] MIDDLE_NAMES = {
        "van", "thi", "minh", "quoc", "duc", "ngoc", "thanh", "hoang", "gia", "xuan"
    };
    private static final String[] LAST_NAMES = {
        "an", "binh", "cuong", "duong", "hai", "hung", "khanh", "linh", "nam", "tuan", "vy", "anh"
    };
    private static final String[] WORDS = {
        "apple", "banana", "cherry", "dragon", "elephant", "flower", "garden", "hello",
        "island", "jungle", "kiwi", "lemon", "mango", "network", "orange", "programming",
        "quick", "river", "server", "socket", "tiger", "umbrella", "violet", "world",
        "book", "room", "look", "is", "an", "a", "at", "the", "fun", "example", "java",
        "protocol", "client", "packet", "stream", "thread", "pear", "grape", "fig", "pineapple",
        "ou", "ae", "io", "ai", "eu"
    };

    public static ThreadLocalRandom rnd() {
        return ThreadLocalRandom.current();
    }

    public static int nextInt(int min, int maxInclusive) {
        return rnd().nextInt(min, maxInclusive + 1);
    }

    public static String randomAlphaNum(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(ALPHA_NUM.charAt(rnd().nextInt(ALPHA_NUM.length())));
        return sb.toString();
    }

    public static String randomLower(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(ALPHA_LOWER.charAt(rnd().nextInt(ALPHA_LOWER.length())));
        return sb.toString();
    }

    public static String randomUpper(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(ALPHA_UPPER.charAt(rnd().nextInt(ALPHA_UPPER.length())));
        return sb.toString();
    }

    public static String randomMixedWithSpecial(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            int t = rnd().nextInt(10);
            if (t < 6) sb.append(ALPHA_NUM.charAt(rnd().nextInt(ALPHA_NUM.length())));
            else sb.append(SPECIAL.charAt(rnd().nextInt(SPECIAL.length())));
        }
        return sb.toString();
    }

    public static String randomRequestId() {
        return randomAlphaNum(8);
    }

    public static String randomVietnameseNameLower() {
        int words = nextInt(3, 4);
        String f = FIRST_NAMES[rnd().nextInt(FIRST_NAMES.length)];
        String m1 = MIDDLE_NAMES[rnd().nextInt(MIDDLE_NAMES.length)];
        String l = LAST_NAMES[rnd().nextInt(LAST_NAMES.length)];
        if (words == 3) return f + " " + m1 + " " + l;
        String m2 = MIDDLE_NAMES[rnd().nextInt(MIDDLE_NAMES.length)];
        return f + " " + m1 + " " + m2 + " " + l;
    }

    public static String randomMixedCaseName() {
        String base = randomVietnameseNameLower();
        StringBuilder sb = new StringBuilder();
        for (char c : base.toCharArray()) {
            if (Character.isLetter(c) && rnd().nextBoolean()) sb.append(Character.toUpperCase(c));
            else sb.append(c);
        }
        return sb.toString();
    }

    public static List<String> randomWords(int count) {
        List<String> res = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            res.add(WORDS[rnd().nextInt(WORDS.length)]);
        }
        return res;
    }

    public static boolean isPrime(int n) {
        if (n < 2) return false;
        if (n == 2) return true;
        if (n % 2 == 0) return false;
        for (int i = 3; i * i <= n; i += 2) {
            if (n % i == 0) return false;
        }
        return true;
    }

    public static int gcd(int a, int b) {
        a = Math.abs(a);
        b = Math.abs(b);
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return a == 0 ? 1 : a;
    }

    public static String capitalizeWords(String s) {
        String[] parts = s.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(" ");
            String w = parts[i].toLowerCase();
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    public static String caesarShift(String s, int shift) {
        StringBuilder sb = new StringBuilder();
        int sh = ((shift % 26) + 26) % 26;
        for (char c : s.toCharArray()) {
            if (c >= 'A' && c <= 'Z') {
                sb.append((char) ('A' + (c - 'A' + sh) % 26));
            } else if (c >= 'a' && c <= 'z') {
                sb.append((char) ('a' + (c - 'a' + sh) % 26));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static int countVowels(String s) {
        int c = 0;
        for (char ch : s.toLowerCase().toCharArray()) {
            if (ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u') c++;
        }
        return c;
    }
}
