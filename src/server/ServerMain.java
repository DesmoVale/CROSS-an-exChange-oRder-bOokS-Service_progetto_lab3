package server;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import model.*;

public class ServerMain {
    public static int PORT;
    public static int TIMEOUT;
    public static String ORDERID_FILE;
    public static final String serverConfig = "data/serverconfig.properties";

    public static void main(String[] args) {

        // Inizializzo dal file properties
        loadConfig(serverConfig);

        // Inizializza ID da file all'avvio
        Order.initializeIDFromFile(ORDERID_FILE);


        UserManager userManager = new UserManager();
        ExecutorService threadPool = Executors.newCachedThreadPool();
        OrderBook orderBook = new OrderBook();

        // Hook per salvataggio ID a chiusura del server
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Order.saveLastOrderIdToFile(ORDERID_FILE);
            threadPool.shutdown();
            // System.out.println("Shutdown hook: ID ordine salvato e thread pool chiuso.");
        }));

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            // System.out.println("CROSSServer avviato sulla porta " + PORT);

            while (true) {
                Socket clientSocket = serverSocket.accept();
                // System.out.println("Connessione accettata da: " + clientSocket.getRemoteSocketAddress());
                threadPool.execute(new ClientHandler(clientSocket, userManager, orderBook, TIMEOUT));
            }

        } catch (IOException e) {
            System.err.println("Errore avvio server: " + e.getMessage());
        } finally {
            // Salvataggio finale ID
            Order.saveLastOrderIdToFile(ORDERID_FILE);

            // Arresto ordinato del pool di thread
            threadPool.shutdown();
            // System.out.println("Server chiuso correttamente. ID ordine salvato.");
        }
    }

    public static void loadConfig(String filePath) {

        File configFile = new File(filePath);

        try(
            BufferedReader reader = new BufferedReader(new FileReader(configFile))) {
            Properties props = new Properties();
            props.load(reader);
            PORT = Integer.parseInt(props.getProperty("tcpPort"));
            TIMEOUT = Integer.parseInt(props.getProperty("timeout"));
            ORDERID_FILE = props.getProperty("orderIdFile");

        } catch (IOException e){
            System.err.println("Errore nel caricamento del file properties: " + e.getMessage());
        }
    }
}
