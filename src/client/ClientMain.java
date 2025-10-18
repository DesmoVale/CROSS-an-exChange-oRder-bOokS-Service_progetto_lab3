package client;

import java.io.*;
import java.net.*;
import java.util.Scanner;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.Properties;

public class ClientMain {
    private static String SERVER_HOST;
    private static int SERVER_PORT;
    private static Socket socket;
    private static Scanner scanner;
    private static PrintWriter out;
    private static ClientStatus status;
    private static DatagramSocket udpSocket;
    private static Thread udpListener;
    private static ClientUdpThread udpThreadInstance;
    private static final String clientConfig = "data/clientconfig.properties";
    

    public static void main(String[] args) {

        loadConfig(clientConfig);

        try {
            socket = new Socket(SERVER_HOST, SERVER_PORT);
            out = new PrintWriter(socket.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            scanner = new Scanner(System.in);

            System.out.println("Connesso al CROSSServer su " + SERVER_HOST + ":" + SERVER_PORT);

            status = new ClientStatus();

            setupUDPConnection();

            // Avvio del thread che gestisce la comunicazione TCP
            ClientThread handler = new ClientThread(socket, in, status);
            Thread clientThread = new Thread(handler);
            clientThread.start();

            // Avvio del thread che gestisce la comunicazione UDP
            udpThreadInstance = new ClientUdpThread(udpSocket, status);
            udpListener = new Thread(udpThreadInstance);
            udpListener.start();


            while(status.isRunning() && isSocketConnected()) {
                commandHandler();
            }

        } catch (IOException e) {
            System.err.println("Errore connessione client: " + e.getMessage());
        }
    }

    private static void setupUDPConnection() throws IOException {

        // Crea socket UDP e ottiene porta automatica
        udpSocket = new DatagramSocket(0);
        int udpPort = udpSocket.getLocalPort();
        
        System.out.println("Socket UDP creato sulla porta: " + udpPort);

        // Invia i dati UDP al server
        JsonObject udpRequest = new JsonObject();
        JsonObject udpValues = new JsonObject();
        
        udpValues.addProperty("port", udpPort);
        udpRequest.addProperty("operation", "udp");
        udpRequest.add("values", udpValues);

        System.out.println("Invio configurazione UDP al server...");
        sendRequest(udpRequest);
    }

    private static boolean isSocketConnected() {
        return socket.isConnected() && !socket.isClosed();
    }

    private static void closeSocket() {
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            System.err.println("Errore durante la chiusura del socket: " + e.getMessage());
        }
    }

    private static String getInput(String prompt) {
        synchronized (System.out) {
            System.out.print(prompt);   
        }
        return scanner.nextLine().trim();
    }

    private static int getIntInput(String prompt) {
        while (true) {
            synchronized (System.out) {
                System.out.print(prompt);   
            }
            String input = scanner.nextLine().trim();
            try {
                return Integer.parseInt(input);
            } catch (NumberFormatException e) {
                synchronized (System.out) {
                    System.out.println("Errore: inserisci un numero intero valido.");                    
                }
            }
        }
    }

    private static void sendRequest(JsonObject request) {
        out.println(new Gson().toJson(request));
    }

    public static void commandHandler() {
        String command = getInput("===COMANDI DISPONIBILI===\n-login\n-register\n-logout\n-updatecredentials\n-insertlimitorder\n-insertstoporder\n-insertmarketorder\n-cancelorder\n-getpricehistory\n===========================\n");
        command = command.toLowerCase();
        
        JsonObject request = new JsonObject();
        JsonObject values = new JsonObject();

        switch (command) {
            case "register":
                values.addProperty("username", getInput("Username: "));
                values.addProperty("password", getInput("Password: "));
                request.addProperty("operation", "register");
                request.add("values", values);
                break;

            case "login":
                values.addProperty("username", getInput("Username: "));
                values.addProperty("password", getInput("Password: "));
                request.addProperty("operation", "login");
                request.add("values", values);
                break;

            case "logout":
                request.addProperty("operation", "logout");
                request.add("values", values); // empty object
                break;

            case "updatecredentials":
                values.addProperty("username", getInput("Username: "));
                values.addProperty("old_password", getInput("Password attuale: "));
                values.addProperty("new_password", getInput("Nuova password: "));
                request.addProperty("operation", "updateCredentials");
                request.add("values", values);
                break;

            case "exit":
                System.out.println("Disconnessione...");
                status.setRunning(false);
                closeSocket();
                if (udpThreadInstance != null) {
                    udpThreadInstance.stop();
                }
                return;

            case "insertlimitorder":
                values.addProperty("type", getInput("Type: "));
                values.addProperty("size", getIntInput("Size: "));
                values.addProperty("price", getIntInput("Price: "));
                request.addProperty("operation", "insertLimitOrder");
                request.add("values", values);
                break;

            case "insertmarketorder":
                values.addProperty("type", getInput("Type: "));
                values.addProperty("size", getIntInput("Size: "));
                request.addProperty("operation", "insertMarketOrder");
                request.add("values", values);
                break;

            case "insertstoporder":
                values.addProperty("type", getInput("Type: "));
                values.addProperty("size", getIntInput("Size: "));
                values.addProperty("price", getIntInput("Price: "));
                request.addProperty("operation", "insertStopOrder");
                request.add("values", values);
                break;

            case "cancelorder":
                values.addProperty("orderId", getInput("orderId: "));
                request.addProperty("operation", "cancelOrder");
                request.add("values", values);
                break;

            case "getpricehistory":
                values.addProperty("month", getInput("Mese e anno (MMYYYY): "));
                request.addProperty("operation", "getPriceHistory");
                request.add("values", values);
                break;

            case "seebook":
                request.addProperty("operation", "seeBook");
                break;

            case "seestop":
                request.addProperty("operation", "seeStop");
                break;

            default:
                System.out.println("Comando non riconosciuto.");
                return;
        }

        sendRequest(request);
    }

    public static void loadConfig(String filePath) {

        File configFile = new File(filePath);

        try(
            BufferedReader reader = new BufferedReader(new FileReader(configFile))) {
            Properties props = new Properties();
            props.load(reader);
            SERVER_PORT = Integer.parseInt(props.getProperty("tcpPort"));
            SERVER_HOST = props.getProperty("host");

        } catch (IOException e){
            System.err.println("Errore nel caricamento del file properties: " + e.getMessage());
        }
    }

}