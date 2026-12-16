package server.rmi;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class RmiServerManager {
    private final int port;

    public RmiServerManager(int port) {
        this.port = port;
    }

    public void start() {
        try {
            Registry registry = LocateRegistry.createRegistry(port);
            registry.rebind("RMIByteService", new ByteServiceImpl());
            registry.rebind("RMIDataService", new DataServiceImpl());
            registry.rebind("RMICharacterService", new CharacterServiceImpl());
            registry.rebind("RMIObjectService", new ObjectServiceImpl());
            System.out.println("[RMI] Registry running on port " + port + " (RMIByteService, RMIDataService, RMICharacterService, RMIObjectService)");
        } catch (Exception e) {
            System.err.println("[RMI] Failed to start: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
