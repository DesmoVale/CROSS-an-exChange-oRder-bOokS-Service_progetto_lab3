package model;

import java.io.*;
import java.time.Instant;

public class Order {

    private static int nextOrderId = 0;

    private final int orderId;
    private OrderSide type;
    private OrderType orderType;
    private int size;
    private int price;
    private long timestamp;
    private String user;

    public Order(OrderSide type, OrderType orderType, int size, int price, String user) {
        this.orderId = generateOrderId();
        this.type = type;
        this.orderType = orderType;
        this.size = size;
        this.price = price;
        this.timestamp = Instant.now().getEpochSecond();
        this.user = user;
    }
    

    public Order(int orderId, OrderSide type, OrderType orderType, int size, int price, String user, long timestamp) {
        this.orderId = orderId;
        this.type = type;
        this.orderType = orderType;
        this.size = size;
        this.price = price;
        this.timestamp = timestamp;
        this.user = user;
    }
    
    public static void initializeIDFromFile(String filePath) {
        File file = new File(filePath);
        if (file.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                String line = reader.readLine();
                if (line != null && !line.isEmpty()) {
                    nextOrderId = Integer.parseInt(line.trim());
                    System.out.println("Inizializzato ID ordine da file: " + nextOrderId);
                }
            } catch (IOException | NumberFormatException e) {
                System.err.println("Errore durante il caricamento dell'ID ordine: " + e.getMessage());
            }
        } else {
            System.out.println("File ID non trovato, si parte da 0.");
        }
    }

    public static void saveLastOrderIdToFile(String filePath) {
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(filePath))) {
            writer.write(String.valueOf(nextOrderId));
            System.out.println("Salvato ultimo ID ordine: " + nextOrderId);
        } catch (IOException e) {
            System.err.println("Errore nel salvataggio dell'ID ordine: " + e.getMessage());
        }
    }

    private static synchronized int generateOrderId() {
        return nextOrderId++;
    }

    // Getter/setter
    public int getOrderId() { return orderId; }
    public OrderSide getType() { return type; }
    public void setType(OrderSide type) { this.type = type; }
    public OrderType getOrderType() { return orderType; }
    public void setOrderType(OrderType orderType) { this.orderType = orderType; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public int getPrice() { return price; }
    public void setPrice(int price) { this.price = price; }
    public String getUser() { return user; }
    public void setUser(String user) { this.user = user; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
