package client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.GsonBuilder;
import java.io.*;
import java.net.*;

public class ClientThread implements Runnable {
    private final Socket socket;
    private final BufferedReader in;
    private final Gson gson;
    private final ClientStatus status;

    public ClientThread(Socket socket, BufferedReader in, ClientStatus status) {
        this.socket = socket;
        this.in = in;
        this.gson = new Gson();
        this.status = status;
    }

    @Override
    public void run() {
        try {
            while (isSocketOpen() && status.isRunning()) {
                responseHandler();
            }
        } catch (SocketException e) {
            System.err.println("Connessione al server persa: " + e.getMessage());
            handleServerDisconnection();
        } catch (IOException e) {
            System.err.println("Errore nella comunicazione: " + e.getMessage());
            handleServerDisconnection();
        } finally {
            closeSocket();
        }
    }

    private boolean isSocketOpen() {
        return !socket.isClosed();
    }

    private void closeSocket() {
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            System.err.println("Errore nella chiusura del socket: " + e.getMessage());
        }
    }

    private void printResponse(String message) {
        synchronized (System.out) {
            System.out.println(message);
        }
    }

    private void responseHandler() throws IOException {
        String response = in.readLine();
        
        if (response == null) {
            throw new IOException("Server ha chiuso la connessione (response null)");
        }

        JsonObject jsonResponse = gson.fromJson(response, JsonObject.class);

        // Caso disconnessione per inattività
        if (jsonResponse.has("response") && jsonResponse.get("response").getAsInt() == 106) {
            printResponse("Disconnesso dal server per inattività: " + jsonResponse.get("message").getAsString());
            status.setRunning(false);
            closeSocket();
            System.exit(0);
            return;
        }

        // Pretty printing se è una risposta di price history
        if (jsonResponse.has("priceHistory")) {
            Gson prettyGson = new GsonBuilder().setPrettyPrinting().create();
            String formattedHistory = prettyGson.toJson(jsonResponse.get("priceHistory"));
            printResponse("Storico prezzi ricevuto:\n" + formattedHistory);
        } else {
            // Stampa normale per tutte le altre risposte
            printResponse("Risposta server: " + response);
        }
    }

    private void handleServerDisconnection() {
        status.setRunning(false);
        closeSocket();
        System.exit(0);
    }

}