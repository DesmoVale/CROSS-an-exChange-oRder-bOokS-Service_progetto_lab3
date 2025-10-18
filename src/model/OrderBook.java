package model;

import comparator.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.PriorityBlockingQueue;
import com.google.gson.*;
import java.time.*;
import com.google.gson.stream.JsonReader;
import java.net.*;
import java.util.concurrent.ConcurrentHashMap;

public class OrderBook {
    // Thread-safe queues ordinate secondo price/time priority
    private final PriorityBlockingQueue<Order> bidOrders;
    private final PriorityBlockingQueue<Order> askOrders;
    private final BlockingQueue<Order> stopOrders;

    private DatagramSocket socketUdp;
    private final Map<String, UdpAddress> udpUtils;


    private final String historyFile = "data/storicoOrdini.json";
    private final String orderBookFile = "data/orderBook.json";
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    // Tiene traccia di ogni transazione parziale
    private final BlockingQueue<Order> executedOrders;
    
    // Storico degli ordini completamente evasi
    private final BlockingQueue<Order> historicalOrders;

    // Costruttore
    public OrderBook() {
        // BID: prezzo decrescente, poi timestamp crescente
        bidOrders = new PriorityBlockingQueue<>(11, new BidOrderComparator());

        // ASK: prezzo crescente, poi timestamp crescente
        askOrders = new PriorityBlockingQueue<>(11, new AskOrderComparator());

        stopOrders = new LinkedBlockingQueue<>();
        
        executedOrders = new LinkedBlockingQueue<>();
        
        historicalOrders = new LinkedBlockingQueue<>();

        udpUtils = new ConcurrentHashMap<>();

        loadHistoricalOrders();

        loadOrderBook();

        try {
            this.socketUdp = new DatagramSocket();
        } catch (Exception e) {
            System.err.println("Errore inizializzazione socketUdp: " + e.getMessage());
        }
    }

    // Metodo per inserire info per notifiche con udp
    public void addUdpInfo(String username, UdpAddress data) {
        // Va sostituito data se username già presente
        udpUtils.put(username, data);
    }

    // Metodo per il caricamento dello storico ordini dal file json
    private void loadHistoricalOrders() {

        try (JsonReader reader = new JsonReader(new FileReader(historyFile))) {
            reader.beginArray();
            while (reader.hasNext()) {
                Order order = parseOrderFromJson(reader);
                if (order != null) {
                    historicalOrders.add(order);
                }
            }
            reader.endArray();
            // System.out.println("Caricati " + historicalOrders.size() + " ordini dallo storico.");
        } catch (IOException e) {
            System.err.println("Errore durante il caricamento dello storico ordini: " + e.getMessage());
        }
    }

    private Order parseOrderFromJson(JsonReader reader) {
        int orderId = -1;
        String user = null;
        OrderSide type = null;
        OrderType orderType = null;
        int size = 0;
        int price = 0;
        long timestamp = 0;

        try {
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                switch (name) {
                    case "orderId":
                        orderId = reader.nextInt();
                        break;
                    case "user":
                        user = reader.nextString();
                        break;
                    case "type":
                        try {
                            type = OrderSide.valueOf(reader.nextString());
                        } catch (IllegalArgumentException e) {
                            System.err.println("Tipo di ordine non valido: " + e.getMessage());
                            reader.skipValue();
                        }
                        break;
                    case "orderType":
                        try {
                            orderType = OrderType.valueOf(reader.nextString());
                        } catch (IllegalArgumentException e) {
                            System.err.println("Tipo di orderType non valido: " + e.getMessage());
                            reader.skipValue();
                        }
                        break;
                    case "size":
                        size = reader.nextInt();
                        break;
                    case "price":
                        price = reader.nextInt();
                        break;
                    case "timestamp":
                        timestamp = reader.nextLong();
                        break;
                    default:
                        reader.skipValue();
                        break;
                }
            }
            reader.endObject();
        } catch (Exception e) {
            System.err.println("Errore durante il parsing dell'ordine: " + e.getMessage());
            return null;
        }

        if (user != null && type != null && orderType != null) {
            return new Order(orderId, type, orderType, size, price, user, timestamp);
        } else {
            System.err.println("Campi obbligatori mancanti o non validi.");
            return null;
        }
    }

    // Metodo per aggiungere una transazione
    public void addExecutedOrder(Order order) {
        executedOrders.add(order);
    }

    // Metodo per il salvataggio nella lista degli ordini completamente evasi di un ordine finito
    public synchronized void saveExecutedOrder(Order order) {
        // Prelevo le parti eseguite dalla coda per questo ordine specifico
        List<Order> newOrders = new ArrayList<>();
        Iterator<Order> iterator = executedOrders.iterator();
        
        while (iterator.hasNext()) {
            Order executed = iterator.next();
            if (executed.getOrderId() == order.getOrderId()) {
                newOrders.add(executed);
                iterator.remove();
            }
        }

        if (newOrders.isEmpty()) {
            return;
        }

        // Aggiungo i nuovi ordini completamente evasi
        historicalOrders.addAll(newOrders);

        // Scrivo tutto il contenuto aggiornato nel file
        saveHistoricalOrdersToFile();
        
        // System.out.println("Salvati " + newOrders.size() + " ordini eseguiti per orderId #" + order.getOrderId());
    }

    // Metodo per la scrittura sul file dello storico ordini
    private void saveHistoricalOrdersToFile() {
        try {
            // Creo la directory se non esiste
            File file = new File(historyFile);
            file.getParentFile().mkdirs();
            
            try (Writer writer = new FileWriter(historyFile)) {
                gson.toJson(historicalOrders, writer);
            }
        } catch (IOException e) {
            System.err.println("Errore durante il salvataggio dello storico ordini: " + e.getMessage());
        }
    }

    // Metodo per aggiungere un ordine limit all'orderbook
    public synchronized void addOrder(Order order) {
        matchingAlgorithm(order);
        checkStopOrders();

        saveOrderBookToFile();
    }

    // Metodo per l'esecuzione di un order di tipo market
    public synchronized int executeMarketOrder(Order marketOrder) {
        int remainingSize = marketOrder.getSize();

        if (marketOrder.getType() == OrderSide.BID) {
            // Market BID: compra crypto, consuma le migliori ASK
            if (getTotalCryptoAsk(marketOrder.getUser()) < remainingSize) {
                return -1;
            }

            List<Order> skippedAsks = new ArrayList<>();

            while (remainingSize > 0) {
                Order bestAsk = askOrders.peek();

                if (bestAsk == null) {
                    break;
                }

                if (bestAsk.getUser().equals(marketOrder.getUser())) {
                    skippedAsks.add(askOrders.poll());
                    continue;
                }

                if (bestAsk.getSize() <= remainingSize) {
                    // Consumo tutto il bestAsk
                    remainingSize -= bestAsk.getSize();

                    Order executedTransaction = new Order(
                        marketOrder.getOrderId(),
                        marketOrder.getType(),
                        marketOrder.getOrderType(),
                        bestAsk.getSize(),
                        bestAsk.getPrice(),
                        marketOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedAsk = new Order(
                        bestAsk.getOrderId(),
                        bestAsk.getType(),
                        bestAsk.getOrderType(),
                        bestAsk.getSize(),
                        bestAsk.getPrice(),
                        bestAsk.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedAsk);
                    saveExecutedOrder(bestAsk);

                    notify(bestAsk);

                    askOrders.poll();
                } else {
                    // Consumo completamente il marketorder
                    Order executedTransaction = new Order(
                        marketOrder.getOrderId(),
                        marketOrder.getType(),
                        marketOrder.getOrderType(),
                        remainingSize,
                        bestAsk.getPrice(),
                        marketOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedAsk = new Order(
                        bestAsk.getOrderId(),
                        bestAsk.getType(),
                        bestAsk.getOrderType(),
                        remainingSize,
                        bestAsk.getPrice(),
                        bestAsk.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedAsk);

                    bestAsk.setSize(bestAsk.getSize() - remainingSize);
                    remainingSize = 0;
                }
            }

            askOrders.addAll(skippedAsks);

        } else if (marketOrder.getType() == OrderSide.ASK) {
            // Market ASK: vende crypto, consuma le migliori BID
            if (getTotalCryptoBid(marketOrder.getUser()) < remainingSize) {
                return -1;
            }

            List<Order> skippedBids = new ArrayList<>();

            while (remainingSize > 0) {
                Order bestBid = bidOrders.peek();

                if (bestBid == null) {
                    break;
                }

                if (bestBid.getUser().equals(marketOrder.getUser())) {
                    skippedBids.add(bidOrders.poll());
                    continue;
                }

                if (bestBid.getSize() <= remainingSize) {
                    // Consumo completamente la bestBid
                    remainingSize -= bestBid.getSize();

                    Order executedTransaction = new Order(
                        marketOrder.getOrderId(),
                        marketOrder.getType(),
                        marketOrder.getOrderType(),
                        bestBid.getSize(),
                        bestBid.getPrice(),
                        marketOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedBid = new Order(
                        bestBid.getOrderId(),
                        bestBid.getType(),
                        bestBid.getOrderType(),
                        bestBid.getSize(),
                        bestBid.getPrice(),
                        bestBid.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedBid);
                    saveExecutedOrder(bestBid);
                    notify(bestBid);


                    bidOrders.poll();
                } else {
                    // Consumo completamente il marketorder
                    Order executedTransaction = new Order(
                        marketOrder.getOrderId(),
                        marketOrder.getType(),
                        marketOrder.getOrderType(),
                        remainingSize,
                        bestBid.getPrice(),
                        marketOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedBid = new Order(
                        bestBid.getOrderId(),
                        bestBid.getType(),
                        bestBid.getOrderType(),
                        remainingSize,
                        bestBid.getPrice(),
                        bestBid.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedBid);

                    bestBid.setSize(bestBid.getSize() - remainingSize);
                    remainingSize = 0;
                }
            }

            bidOrders.addAll(skippedBids);
        }

        saveExecutedOrder(marketOrder);
        return marketOrder.getOrderId();
    }

    // Metodo per la rimozione di un ordine
    public synchronized int cancelOrder(int orderId, String user) {
        // Cerca negli ordini ASK
        Iterator<Order> askIterator = askOrders.iterator();
        while (askIterator.hasNext()) {
            Order order = askIterator.next();
            if (order.getOrderId() == orderId && order.getUser().equals(user)) {
                askIterator.remove();
                removeExecutedOrder(order);
                saveOrderBookToFile();
                return 100;
            }
        }

        // Cerca negli ordini BID
        Iterator<Order> bidIterator = bidOrders.iterator();
        while (bidIterator.hasNext()) {
            Order order = bidIterator.next();
            if (order.getOrderId() == orderId && order.getUser().equals(user)) {
                bidIterator.remove();
                removeExecutedOrder(order);
                // System.out.println("Ordine BID #" + orderId + " cancellato per utente: " + user);
                saveOrderBookToFile();
                return 100;
            }
        }

        // Cerca negli stop orders
        Iterator<Order> stopIterator = stopOrders.iterator();
        while (stopIterator.hasNext()) {
            Order order = stopIterator.next();
            if (order.getOrderId() == orderId && order.getUser().equals(user)) {
                stopIterator.remove();
                removeExecutedOrder(order);
                // System.out.println("Stop order #" + orderId + " cancellato per utente: " + user);
                saveOrderBookToFile();
                return 100;
            }
        }

        // System.out.println("Ordine #" + orderId + " non trovato o non autorizzato per utente: " + user);
        return 101; // Ordine non trovato o non autorizzato
    }

    // Metodo per rimuovere le transazioni parziali di un ordine che è stato cancellato
    public synchronized void removeExecutedOrder(Order order) {
        Iterator<Order> iterator = executedOrders.iterator();

        while(iterator.hasNext()) {
            if(iterator.next().getOrderId() == order.getOrderId()) {
                iterator.remove();
            }
        }

    }

    // Metodi per calcolare il totale delle Crypto (ask/bid) escludendo quelle di un determinato user
    public synchronized int getTotalCryptoAsk(String username) {
        int res = 0;
        for(Order order: askOrders) {
            if(!order.getUser().equals(username)) {
                res += order.getSize();
            }
        }
        return res;
    }

    public synchronized int getTotalCryptoBid(String username) {
        int res = 0;
        for(Order order: bidOrders) {
            if(!order.getUser().equals(username)) {
                res += order.getSize();
            }
        }
        return res;
    }

    // Funzione di debug per stampare lo stato corrente dell'orderbook
    public synchronized void printDebugOrderBook() {
        System.out.println("=== ORDER BOOK DEBUG ===");

        System.out.println("-- ASK ORDERS (sell) --");
        askOrders.stream()
            .sorted(new AskOrderComparator())
            .forEach(order -> System.out.printf(
                "ID: %d | Size: %.3f BTC | Price: %.2f USD | Time: %d\n",
                order.getOrderId(),
                order.getSize() / 1000.0,
                order.getPrice() / 1000.0,
                order.getTimestamp()
            ));

        System.out.println("-- BID ORDERS (buy) --");
        bidOrders.stream()
            .sorted(new BidOrderComparator())
            .forEach(order -> System.out.printf(
                "ID: %d | Size: %.3f BTC | Price: %.2f USD | Time: %d\n",
                order.getOrderId(),
                order.getSize() / 1000.0,
                order.getPrice() / 1000.0,
                order.getTimestamp()
            ));

        System.out.println("========================\n");
    }

    // Algoritmo di matching per gli ordini di tipo limit
    public synchronized void matchingAlgorithm(Order limitOrder) {
        if (limitOrder.getType() == OrderSide.BID) {
            int remainingSize = limitOrder.getSize();
            List<Order> skippedAsks = new ArrayList<>();

            while (remainingSize > 0) {
                Order bestAsk = askOrders.peek();
                if (bestAsk == null || bestAsk.getPrice() > limitOrder.getPrice()) {
                    break;
                }

                if (bestAsk.getUser().equals(limitOrder.getUser())) {
                    skippedAsks.add(askOrders.poll());
                    continue;
                }

                if (bestAsk.getSize() <= remainingSize) {
                    // Consumo completamente il bestAsk
                    remainingSize -= bestAsk.getSize();

                    Order executedTransaction = new Order(
                        limitOrder.getOrderId(),
                        limitOrder.getType(),
                        limitOrder.getOrderType(),
                        bestAsk.getSize(),
                        bestAsk.getPrice(),
                        limitOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedAsk = new Order(
                        bestAsk.getOrderId(),
                        bestAsk.getType(),
                        bestAsk.getOrderType(),
                        bestAsk.getSize(),
                        bestAsk.getPrice(),
                        bestAsk.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedAsk);
                    saveExecutedOrder(bestAsk);

                    notify(bestAsk);

                    askOrders.poll();
                    // System.out.println("Ordine eseguito: BID ha acquistato " + bestAsk.getSize() / 1000.0 + " BTC da ASK #" + bestAsk.getOrderId());
                } else {
                    Order executedTransaction = new Order(
                        limitOrder.getOrderId(),
                        limitOrder.getType(),
                        limitOrder.getOrderType(),
                        remainingSize,
                        bestAsk.getPrice(),
                        limitOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedAsk = new Order(
                        bestAsk.getOrderId(),
                        bestAsk.getType(),
                        bestAsk.getOrderType(),
                        remainingSize,
                        bestAsk.getPrice(),
                        bestAsk.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedAsk);

                    bestAsk.setSize(bestAsk.getSize() - remainingSize);
                    // System.out.println("Ordine parzialmente eseguito: BID ha acquistato " + remainingSize / 1000.0 + " BTC da ASK #" + bestAsk.getOrderId());
                    remainingSize = 0;
                }
            }

            askOrders.addAll(skippedAsks);

            if (remainingSize > 0) {
                limitOrder.setSize(remainingSize);
                bidOrders.add(limitOrder);
                // System.out.println("Ordine BID residuo inserito nel book: " + remainingSize / 1000.0 + " BTC");
            } else {
                // System.out.println("Ordine BID completamente eseguito.");
                saveExecutedOrder(limitOrder);
                notify(limitOrder);
            }

        } else if (limitOrder.getType() == OrderSide.ASK) {
            int remainingSize = limitOrder.getSize();
            List<Order> skippedBids = new ArrayList<>();

            while (remainingSize > 0) {
                Order bestBid = bidOrders.peek();
                if (bestBid == null || bestBid.getPrice() < limitOrder.getPrice()) {
                    break;
                }

                if (bestBid.getUser().equals(limitOrder.getUser())) {
                    skippedBids.add(bidOrders.poll());
                    continue;
                }

                if (bestBid.getSize() <= remainingSize) {
                    // Consumo completamente la bestBid
                    remainingSize -= bestBid.getSize();

                    Order executedTransaction = new Order(
                        limitOrder.getOrderId(),
                        limitOrder.getType(),
                        limitOrder.getOrderType(),
                        bestBid.getSize(),
                        bestBid.getPrice(),
                        limitOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedBid = new Order(
                        bestBid.getOrderId(),
                        bestBid.getType(),
                        bestBid.getOrderType(),
                        bestBid.getSize(),
                        bestBid.getPrice(),
                        bestBid.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedBid);
                    saveExecutedOrder(bestBid);

                    notify(bestBid);

                    bidOrders.poll();
                    // System.out.println("Ordine eseguito: ASK ha venduto " + bestBid.getSize() / 1000.0 + " BTC a BID #" + bestBid.getOrderId());
                } else {
                    Order executedTransaction = new Order(
                        limitOrder.getOrderId(),
                        limitOrder.getType(),
                        limitOrder.getOrderType(),
                        remainingSize,
                        bestBid.getPrice(),
                        limitOrder.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedTransaction);

                    Order executedBid = new Order(
                        bestBid.getOrderId(),
                        bestBid.getType(),
                        bestBid.getOrderType(),
                        remainingSize,
                        bestBid.getPrice(),
                        bestBid.getUser(),
                        Instant.now().getEpochSecond()
                    );
                    addExecutedOrder(executedBid);

                    bestBid.setSize(bestBid.getSize() - remainingSize);
                    // System.out.println("Ordine parzialmente eseguito: ASK ha venduto " + remainingSize / 1000.0 + " BTC a BID #" + bestBid.getOrderId());
                    remainingSize = 0;
                }
            }

            bidOrders.addAll(skippedBids);

            if (remainingSize > 0) {
                limitOrder.setSize(remainingSize);
                askOrders.add(limitOrder);
                // System.out.println("Ordine ASK residuo inserito nel book: " + remainingSize / 1000.0 + " BTC");
            } else {
                // System.out.println("Ordine ASK completamente eseguito.");
                saveExecutedOrder(limitOrder);
                notify(limitOrder);
            }
        }
    }

    // Metodo per l'inserimento di uno stoporder nella lista degli stop order
    public synchronized int addStopOrder(Order order) {
        if (order == null || order.getSize() <= 0 || order.getOrderType() != OrderType.STOP) {
            return -1;
        }

        int res = -1;
        // Provo ad eseguire subito lo stoporder come market, se possibile
        if(order.getType() == OrderSide.ASK) {
            
            if (!bidOrders.isEmpty() && bidOrders.peek().getPrice() >= order.getPrice()) {
                res = executeMarketOrder(order);
            }
        } else {
            if(order.getType() == OrderSide.BID) {
                
                if (!askOrders.isEmpty() && askOrders.peek().getPrice() <= order.getPrice()) {
                    res = executeMarketOrder(order);
                }
            }
        }
        

        if(res == -1) {
            stopOrders.add(order);
            System.out.println("Stop order registrato: " + order.getOrderId() + " (" + order.getType() + " @ " + order.getPrice() / 1000.0 + ")");
        }

        saveOrderBookToFile();
        return order.getOrderId();
    }

    // Metodo per controllare se uno stop order possa essere eseguito
    public synchronized void checkStopOrders() {
        Iterator<Order> iterator = stopOrders.iterator();

        while(iterator.hasNext()) {
            Order stopOrder = iterator.next();
            boolean shouldTrigger = false;

            if(stopOrder.getType() == OrderSide.ASK) {

                Order bestBid = bidOrders.peek();
                if(bestBid != null && bestBid.getPrice() >= stopOrder.getPrice()) {
                    shouldTrigger = true;
                    System.out.println("Stop-Loss ASK attivato: prezzo mercato " + 
                        bestBid.getPrice()/1000.0 + " >= trigger " + stopOrder.getPrice()/1000.0);
                }
            } else if(stopOrder.getType() == OrderSide.BID) {

                Order bestAsk = askOrders.peek();
                if(bestAsk != null && bestAsk.getPrice() <= stopOrder.getPrice()) {
                    shouldTrigger = true;
                    System.out.println("Stop-Buy BID attivato: prezzo mercato " + 
                        bestAsk.getPrice()/1000.0 + " <= trigger " + stopOrder.getPrice()/1000.0);
                }
            }

            if(shouldTrigger) {
                iterator.remove();

                int result = executeMarketOrder(stopOrder);
                if(result != -1) {
                    notify(stopOrder);
                    System.out.println("Stop order " + stopOrder.getOrderId() + 
                        " eseguito come market order #" + result);
                } else {
                    System.out.println("Stop order " + stopOrder.getOrderId() + 
                        " non può essere eseguito");
                }
            }
        }
    }

    // Metodo di debug per la stampa dello stato corrente degli stoporder
    public synchronized void printDebugStopOrders() {
        System.out.println("=== STOP ORDERS DEBUG ===");
        if (stopOrders.isEmpty()) {
            System.out.println("No stop orders currently active.");
            return;
        }

        List<Order> currentStopOrders = new ArrayList<>(stopOrders);
        currentStopOrders.forEach(order -> System.out.printf(
            "ID: %d | Type: %s | Size: %.3f BTC | Stop Price: %.2f USD | Time: %d\n",
            order.getOrderId(),
            order.getType(),
            order.getSize() / 1000.0,
            order.getPrice() / 1000.0,
            order.getTimestamp()
        ));
        System.out.println("========================\n");
    }

    // Metodo per la generazione delle statistiche mensili
    public synchronized JsonObject getMonthStat(String date) {
        JsonObject response = new JsonObject();
        JsonObject data = new JsonObject();

        if (date.length() != 6) {
            response.addProperty("message", "Formato data non valido (MMYYYY)");
            return response;
        }

        int monthInt = Integer.parseInt(date.substring(0, 2));
        int yearInt = Integer.parseInt(date.substring(2, 6));

        if (monthInt < 1 || monthInt > 12) {
            response.addProperty("message", "Il mese deve essere compreso tra 1 e 12");
            return response;
        }

        // Map con giorno e ordini evasi in quel giorno
        Map<String, List<Order>> orderDay = new HashMap<>();

        // Raggruppa gli ordini per giorno del mese
        for (Order order : historicalOrders) {
            Instant instant = Instant.ofEpochSecond(order.getTimestamp());
            ZonedDateTime zdt = instant.atZone(ZoneId.of("GMT"));

            if (zdt.getMonthValue() == monthInt && zdt.getYear() == yearInt) {
                String dayKey = String.format("%02d", zdt.getDayOfMonth());
                orderDay.putIfAbsent(dayKey, new ArrayList<>());
                // Aggiunta dell'ordine alla lista del giorno
                orderDay.get(dayKey).add(order);
            }
        }

        // Per ogni giorno calcola OHLC
        for (Map.Entry<String, List<Order>> entry : orderDay.entrySet()) {
            String day = entry.getKey();
            List<Order> orders = entry.getValue();

            if (orders.isEmpty()) continue;

            orders.sort(Comparator.comparingLong(Order::getTimestamp));

            int open = orders.get(0).getPrice();
            int close = orders.get(orders.size() - 1).getPrice();
            int high = orders.stream().mapToInt(Order::getPrice).max().orElse(open);
            int low = orders.stream().mapToInt(Order::getPrice).min().orElse(open);

            JsonObject ohlc = new JsonObject();
            ohlc.addProperty("open", open / 1000.0);   // conversione da millesimi di USD
            ohlc.addProperty("high", high / 1000.0);
            ohlc.addProperty("low", low / 1000.0);
            ohlc.addProperty("close", close / 1000.0);

            data.add(day, ohlc);
        }

        response.addProperty("message", "OK");
        response.add("data", data);
        return response;
    }

    // Metodo per salvare l'orderbook su file
    public synchronized void saveOrderBookToFile() {
        try {
            // Creo la directory se non esiste
            File file = new File(orderBookFile);
            file.getParentFile().mkdirs(); // Assicura che le directory genitore esistano
            
            // Creo un oggetto JSON che contiene tutto lo stato dell'orderbook
            JsonObject orderBookData = new JsonObject();

            // Converto le code in liste per la serializzazione
            List<Order> bidOrdersList = new ArrayList<>(bidOrders);
            List<Order> askOrdersList = new ArrayList<>(askOrders);
            List<Order> stopOrdersList = new ArrayList<>(stopOrders);
            List<Order> executedOrdersList = new ArrayList<>(executedOrders);

            // Aggiungo gli array al JSON principale
            orderBookData.add("bidOrders", gson.toJsonTree(bidOrdersList));
            orderBookData.add("askOrders", gson.toJsonTree(askOrdersList));
            orderBookData.add("stopOrders", gson.toJsonTree(stopOrdersList));
            orderBookData.add("executedOrders", gson.toJsonTree(executedOrdersList));

            // Aggiungo timestamp di salvataggio
            orderBookData.addProperty("savedAt", Instant.now().getEpochSecond());

            // Scrivo sul file
            try (Writer writer = new FileWriter(orderBookFile)) {
                gson.toJson(orderBookData, writer);
            }
            // System.out.println("OrderBook salvato con successo nel file: " + orderBookFile);

        } catch (IOException e) {
            System.err.println("Errore durante il salvataggio dell'orderbook: " + e.getMessage());
        }
    }

    // Metodo per caricare l'orderbook dal file
    private void loadOrderBook() {
        File file = new File(orderBookFile);

        if (!file.exists()) {
            System.out.println("File orderbook non trovato, inizializzazione con orderbook vuoto.");
            return;
        }

        try (JsonReader reader = new JsonReader(new FileReader(orderBookFile))) {
            reader.beginObject();

            while (reader.hasNext()) {
                String name = reader.nextName();

                switch (name) {
                    case "bidOrders":
                        loadOrdersIntoQueue(reader, bidOrders);
                        break;
                    case "askOrders":
                        loadOrdersIntoQueue(reader, askOrders);
                        break;
                    case "stopOrders":
                        loadOrdersIntoQueue(reader, stopOrders);
                        break;
                    case "executedOrders":
                        loadOrdersIntoQueue(reader, executedOrders);
                        break;
                    case "savedAt":
                        long savedTimestamp = reader.nextLong();
                        System.out.println("OrderBook caricato da salvataggio del: " + 
                            new java.util.Date(savedTimestamp * 1000));
                        break;
                    default:
                        reader.skipValue();
                        break;
                }
            }

            reader.endObject();

            // System.out.println("OrderBook caricato con successo:");
            // System.out.println("- Ordini BID: " + bidOrders.size());
            // System.out.println("- Ordini ASK: " + askOrders.size());
            // System.out.println("- Stop Orders: " + stopOrders.size());
            // System.out.println("- Ordini Eseguiti: " + executedOrders.size());

        } catch (IOException e) {
            System.err.println("Errore durante il caricamento dell'orderbook (potrebbe semplicemente essere vuoto): " + e.getMessage());
            // System.out.println("Inizializzazione con orderbook vuoto.");
        }
    }

    // Metodo helper per caricare gli ordini nelle rispettive code
    private void loadOrdersIntoQueue(JsonReader reader, BlockingQueue<Order> queue) {
        try {
            reader.beginArray();
            while (reader.hasNext()) {
                Order order = parseOrderFromJson(reader);
                if (order != null) {
                    queue.add(order);
                } else {
                    System.err.println("Ordine non valido, ignorato.");
                }
            }
            reader.endArray();
        } catch (Exception e) {
            System.err.println("Errore durante il caricamento degli ordini nella coda: " + e.getMessage());
        }
    }

    // Invio notifica
    private synchronized void notify(Order notifyOrder) {
        JsonObject notify = new JsonObject();
        JsonArray tradesArray = new JsonArray();

        notify.addProperty("notification", "executedTrades");

        for (Order order : historicalOrders) {
            if (order.getOrderId() == notifyOrder.getOrderId()) {
                JsonObject tradeJson = new JsonObject();
                tradeJson.addProperty("orderId", order.getOrderId());
                tradeJson.addProperty("type", order.getType().toString());              // "ask" o "bid"
                tradeJson.addProperty("orderType", order.getOrderType().toString());    // "limit", "market", "stop"
                tradeJson.addProperty("size", order.getSize());
                tradeJson.addProperty("price", order.getPrice());
                tradeJson.addProperty("timestamp", order.getTimestamp());
                tradesArray.add(tradeJson);
            }
        }

        notify.add("trades", tradesArray);
        

        try {
            String notifica = gson.toJson(notify);
            UdpAddress udp = udpUtils.get(notifyOrder.getUser());
            byte[] data = notifica.getBytes();
            DatagramPacket packet = new DatagramPacket(data, data.length, udp.getAddress(), udp.getPort());
            this.socketUdp.send(packet);
        } catch (IOException e) {
            System.err.println("Errore nell'invio della notifica UDP: " + e.getMessage());
        }
    }

}

