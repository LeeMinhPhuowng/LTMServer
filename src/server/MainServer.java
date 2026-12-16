package server;

import server.core.ProblemRegistry;
import server.rmi.RmiServerManager;
import server.tcp.*;
import server.udp.*;
import server.web.WebServer;

import java.nio.file.Paths;

public class MainServer {
    public static void main(String[] args) throws Exception {
        System.out.println("====================================================");
        System.out.println("  LTM JUDGE SERVER - PTIT Network Programming");
        System.out.println("====================================================");

        ProblemRegistry.load(Paths.get("data", "problems.json"));
        System.out.println("[Core] Loaded " + ProblemRegistry.getAll().size() + " exercises from data/problems.json");
        server.core.StatePersistence.load();
        Runtime.getRuntime().addShutdownHook(new Thread(server.core.StatePersistence::saveNow));

        String preferredIp = server.core.ExamSession.getServerIp();
        if (System.getProperty("java.rmi.server.hostname") == null && preferredIp != null && !preferredIp.isBlank()) {
            System.setProperty("java.rmi.server.hostname", preferredIp);
        }
        System.out.println("[Network] Preferred Server IP (Radmin/LAN): " + preferredIp
                + " | RMI hostname: " + System.getProperty("java.rmi.server.hostname"));

        // Part 1: TCP Servers
        new TcpByteServer(2206).start();
        new TcpDataServer(2207).start();
        new TcpCharServer(2208).start();
        new TcpObjectServer(2209).start();

        // Part 2: UDP Servers
        new UdpDataServer(2207).start();
        new UdpCharServer(2208).start();
        new UdpObjectServer(2209).start();

        // Part 3: RMI Registry & Services
        new RmiServerManager(1099).start();

        // Part 4: SOAP Web Services + Web UI Dashboard
        new WebServer(8080).start();

        System.out.println("====================================================");
        System.out.println("  Open Web UI: http://localhost:8080");
        System.out.println("====================================================");

        // Keep main thread alive
        Thread.currentThread().join();
    }
}
