// File: server/ClientHandler.java
package server;

import model.*;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.net.*;
import java.net.SocketTimeoutException;

public class ClientHandler implements Runnable {
    private final Socket clientSocket;
    private final UserManager userManager;
    private final OrderBook orderBook;
    private String currentUsername = null;
    private User user = null;

    private BufferedReader in;
    private PrintWriter out;

    // Prendo porta e indirizzo per connessione udp
    private final Gson gson = new Gson();
    private final int INACTIVITY_TIMEOUT;
    private int udpPort;
    private InetAddress address;

    public ClientHandler(Socket socket, UserManager um, OrderBook ob, int timeout) {
        this.clientSocket = socket;
        this.userManager = um;
        this.orderBook = ob;
        this.INACTIVITY_TIMEOUT = timeout;

        try {
            this.in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream()));
            this.out = new PrintWriter(clientSocket.getOutputStream(), true);
        } catch (IOException e) {
            synchronized (System.err) {
                System.err.println("Errore durante l'inizializzazione dei flussi: " + e.getMessage());
            }
            // chiusura preventiva del socket se fallisce l'inizializzazione
            try {
                clientSocket.close();
            } catch (IOException ex) {
                synchronized (System.err) {
                    System.err.println("Errore durante la chiusura del socket: " + ex.getMessage());
                }
            }
            throw new RuntimeException("Impossibile inizializzare il client handler", e);
        }
    }

    @Override
    public void run() {
        try {
            String line;

            while ((line = in.readLine()) != null) {
                JsonObject request = JsonParser.parseString(line).getAsJsonObject();
                String operation = request.get("operation").getAsString();
                JsonObject values = request.getAsJsonObject("values");
                JsonObject response = new JsonObject();

                switch (operation) {
                    case "register":
                        handleRegister(values, response);
                        sendResponse(response);
                        break;

                    case "login":
                        handleLogin(values, response);
                        sendResponse(response);
                        break;

                    case "logout":
                        handleLogout(response);
                        sendResponse(response);
                        break;

                    case "updateCredentials":
                        handleUpdateCredentials(values, response);
                        sendResponse(response);
                        break;

                    case "insertLimitOrder":
                        handleInsertLimitOrder(values, response);
                        sendResponse(response);
                        break;

                    case "insertMarketOrder":
                        handleInsertMarketOrder(values, response);
                        sendResponse(response);
                        break;

                    case "insertStopOrder":
                        handleInsertStopOrder(values, response);
                        sendResponse(response);
                        break;

                    case "cancelOrder":
                        handleCancelOrder(values, response);
                        sendResponse(response);
                        break;

                    case "getPriceHistory":
                        handleGetPriceHistory(values, response);
                        sendResponse(response);
                        break;

                    case "seeBook":
                        handleSeeBook(response);
                        sendResponse(response);
                        break;

                    case "seeStop":
                        handleSeeStop(response);
                        sendResponse(response);
                        break;

                    case "udp":
                        handleUdp(values);
                        break;

                    default:
                        response.addProperty("response", 103);
                        response.addProperty("errorMessage", "Unknown operation: " + operation);
                        sendResponse(response);
                }
            }

        } catch (SocketTimeoutException timeout) {
                System.out.println("Timeout raggiunto per utente: " + getCurrentUsername());
        } catch (IOException e) {
            synchronized (System.err) {
                System.err.println("Errore comunicazione client: " + e.getMessage());
            }
        } finally {
            handleDisconnection();
        }
    }

    private void sendResponse(JsonObject response) {
        out.println(gson.toJson(response));
    }

    private String getCurrentUsername() {
        return currentUsername;
    }

    private void setCurrentUsername(String username) {
        this.currentUsername = username;
    }

    private User getCurrentUser() {
        return user;
    }

    private void setCurrentUser(User user) {
        this.user = user;
    }

    private void handleRegister(JsonObject values, JsonObject response) {
        if(getCurrentUsername() != null) {
            response.addProperty("response", 102);
            response.addProperty("message", "Utente già loggato");
            return;
        }
        int res = userManager.register(values.get("username").getAsString(), values.get("password").getAsString());
        response.addProperty("response", res);
        switch (res) {
            case 100:
                response.addProperty("message", "Registrazione avvenuta con successo");
                break;
            case 101:
                response.addProperty("message", "Password non valida: almeno 8 caratteri");
                break;
            case 102:
                response.addProperty("message", "Username non disponibile");
                break;
            default:
                response.addProperty("message", "unknown error");
        }
    }

    private void handleLogin(JsonObject values, JsonObject response) {
        if (getCurrentUsername() != null) {
            response.addProperty("response", 102);
            response.addProperty("message", "Utente già loggato");
        } else {
            int loginResult = userManager.login(values.get("username").getAsString(), values.get("password").getAsString());
            response.addProperty("response", loginResult);
            if (loginResult == 100) {
                setCurrentUsername(values.get("username").getAsString());
                setCurrentUser(new User(getCurrentUsername(), values.get("password").getAsString(), true));
                // Inserisco anche i dati per la connessione udp
                UdpAddress data = new UdpAddress(address, udpPort);
                orderBook.addUdpInfo(getCurrentUsername(), data);
                try {
                    clientSocket.setSoTimeout(this.INACTIVITY_TIMEOUT); // Timeout attivo dopo login
                } catch (Exception e) {
                    synchronized (System.err) {
                        System.err.println("Errore impostazione timeout: " + e.getMessage());
                    }
                }
            }
            switch (loginResult) {
                case 100:
                    response.addProperty("message", "Login effettuato con successo");
                    break;
                case 101:
                    response.addProperty("message", "Username o password errati");
                    break;
                case 102:
                    response.addProperty("message", "Utente già loggato");
                    break;
                default:
                    response.addProperty("message", "unknown error");
            }
        }
    }

    private void handleLogout(JsonObject response) {
        if (getCurrentUsername() == null) {
            response.addProperty("response", 101);
            response.addProperty("message", "Utente non loggato");
        } else {
            int logoutResult = userManager.logout(getCurrentUsername());
            if (logoutResult == 100) {
                setCurrentUser(null);
                setCurrentUsername(null);
                response.addProperty("response", logoutResult);
                response.addProperty("message", "Logout effettuato con successo");
            }
        }
    }

    private void handleUpdateCredentials(JsonObject values, JsonObject response) {
        int res = userManager.updateCredentials(values.get("username").getAsString(), values.get("old_password").getAsString(), values.get("new_password").getAsString());
        response.addProperty("response", res);
        switch (res) {
            case 100:
                response.addProperty("message", "Credenziali aggiornate con successo");
                break;
            case 101:
                response.addProperty("message", "La nuova password deve contenere almeno 8 caratteri");
                break;
            case 102:
                response.addProperty("message", "La vecchia password inserita risulta errata");
                break;
            case 103:
                response.addProperty("message", "La nuova password deve essere diversa dalla precedente");
                break;
            case 104:
                response.addProperty("message", "Utente loggato: effettuare logout prima di modificare le credenziali");
                break;
            case 105:
                response.addProperty("message", "Utente inesistente");
                break;
            default:
                response.addProperty("message", "unknown error");
        }
    }

    private void handleInsertLimitOrder(JsonObject values, JsonObject response) {
        if (getCurrentUsername() == null) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Utente non loggato");
            return;
        }
        try {
            Order order = new Order(
                OrderSide.valueOf(values.get("type").getAsString().toUpperCase()),
                OrderType.LIMIT,
                values.get("size").getAsInt(),
                values.get("price").getAsInt(),
                getCurrentUser().getUsername()
            );
            orderBook.addOrder(order);
            response.addProperty("orderId", order.getOrderId());
            response.addProperty("message", "Ordine correttamente inserito");
        } catch (Exception e) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Ordine non valido: " + e.getMessage());
            synchronized (System.err) {
                System.err.println("Errore inserimento limitorder: " + e.getMessage());
            }
        }
    }

    private void handleInsertMarketOrder(JsonObject values, JsonObject response) {
        if (getCurrentUsername() == null) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Utente non loggato");
            return;
        }
        try {
            Order order = new Order(
                OrderSide.valueOf(values.get("type").getAsString().toUpperCase()),
                OrderType.MARKET,
                values.get("size").getAsInt(),
                0,
                getCurrentUser().getUsername()
            );
            int resultId = orderBook.executeMarketOrder(order);
            response.addProperty("orderId", resultId);
            if (resultId == -1) {
                response.addProperty("message", "Il market order non può essere eseguito");
            } else {
                response.addProperty("message", "Il market order è stato eseguito");
            }
                
        } catch (Exception e) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Market order non valido: " + e.getMessage());
            synchronized (System.err) {
                System.err.println("Errore inserimento marketorder: " + e.getMessage());
            }
        }
    }

    private void handleInsertStopOrder(JsonObject values, JsonObject response) {
        if (getCurrentUsername() == null) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Utente non loggato");
            return;
        }
        try {
            Order order = new Order(
                OrderSide.valueOf(values.get("type").getAsString().toUpperCase()),
                OrderType.STOP,
                values.get("size").getAsInt(),
                values.get("price").getAsInt(),
                getCurrentUser().getUsername()
            );
            int resultId = orderBook.addStopOrder(order);
            response.addProperty("orderId", resultId);
            if (resultId == -1) {
                response.addProperty("message", "Stop order rifiutato");
            } else {
                response.addProperty("message", "Stop order correttamente inserito");
            }
                
        } catch (Exception e) {
            response.addProperty("orderId", -1);
            response.addProperty("message", "Stop order non valido: " + e.getMessage());
            synchronized (System.err) {
                System.err.println("Errore inserimento stoporder: " + e.getMessage());
            }
        }
    }

    private void handleCancelOrder(JsonObject values, JsonObject response) {
        if(getCurrentUsername() == null) {
            response.addProperty("response", 101);
            response.addProperty("message", "Utente non loggato");
            return;
        }

        int res = orderBook.cancelOrder(values.get("orderId").getAsInt(), getCurrentUsername());
        response.addProperty("response", res);
        switch (res) {
            case 100:
                response.addProperty("message", "Ordine rimosso con successo");
                break;
            case 101:
                response.addProperty("message", "Impossibile rimuovere ordine");
                break;
            default:
                response.addProperty("message", "unknown error");
        }
    }

    private void handleGetPriceHistory(JsonObject values, JsonObject response) {
        JsonObject monthStat = orderBook.getMonthStat(values.get("month").getAsString());
        response.add("priceHistory", monthStat);
    }

    private void handleSeeBook(JsonObject response) {
        orderBook.printDebugOrderBook();
        response.addProperty("message", "orderbook visibile sul server");
    }

    private void handleSeeStop(JsonObject response) {
        orderBook.printDebugStopOrders();
        response.addProperty("message", "stop orders visibili sul server");
    }

    private void handleDisconnection() {
        if (getCurrentUsername() != null) {
            userManager.logout(getCurrentUsername());
            JsonObject response = new JsonObject();
            response.addProperty("response", 106);
            response.addProperty("message", "utente disconnesso per inattività");
            sendResponse(response);
            System.out.println("Utente disconnesso: " + getCurrentUsername());
        }
        try {
            clientSocket.close();
        } catch (IOException e) {
            synchronized (System.err) {
                System.err.println("Errore chiusura socket: " + e.getMessage());
            }
        }
    }

    private void handleUdp(JsonObject values) {
        this.udpPort = values.get("port").getAsInt();
        this.address = this.clientSocket.getInetAddress();

        System.out.println("Porta: " + this.udpPort + "; Address: " + this.address);
    }
}