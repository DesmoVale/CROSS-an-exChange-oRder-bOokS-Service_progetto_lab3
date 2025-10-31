# 📈 CROSS — Exchange Order Books Service

A multi-threaded client-server application for managing exchange order books, built in Java. Developed as part of the **Laboratory III** course project at the Department of Computer Science, University of Pisa.

---

## 📋 Table of Contents

- [Overview](#overview)
- [Project Structure](#project-structure)
- [Thread Architecture](#thread-architecture)
- [Data Structures](#data-structures)
- [Core Algorithms](#core-algorithms)
- [Building and Running](#building-and-running)
- [Author](#author)

---

## 🎯 Overview

CROSS (exChange oRder bOokS Service) is a sophisticated order matching system that simulates a real exchange platform. Key features include:

- **Price-Time Priority Matching** — Orders matched based on best price and arrival time
- **Multi-threaded Architecture** — Concurrent client handling with thread pools
- **Real-time Notifications** — UDP-based asynchronous updates
- **Stop Orders** — Conditional orders with automatic trigger monitoring
- **Data Persistence** — JSON-based storage for users, orders, and transaction history

---

## 📁 Project Structure

```
CROSS/
├── data/               # Configuration and persistence files
│   ├── clientconfig.properties
│   ├── serverconfig.properties
│   ├── orderBook.json
│   ├── storicoOrdini.json
│   ├── users.json
│   └── order_id.txt
├── lib/                # External libraries (Gson)
├── manifest/           # JAR manifest files
├── out/                # Compiled .class files (organized by package)
└── src/                # Source code
    ├── client/         # Client-side classes
    ├── server/         # Server-side classes
    ├── model/          # Core entity definitions
    └── comparator/     # Custom comparators for priority queues
```

---

## 🧵 Thread Architecture

### Server Side

| Thread | Description |
|--------|-------------|
| **ServerMain** | Main server thread managing initialization, configuration loading, and client connections via CachedThreadPool |
| **ClientHandler** | Handles individual client sessions, processing JSON commands received via TCP socket |

**Key Features:**
- **CachedThreadPool** for scalable client management
- **Shutdown hook** for persisting order ID state on termination
- Configuration loaded from `serverconfig.properties` (TCP port, timeout, order ID path)

### Client Side

| Thread | Description |
|--------|-------------|
| **ClientMain** | Main client thread handling configuration, TCP/UDP setup, and user command input |
| **ClientThread** | Manages TCP responses from server, interpreting and displaying JSON messages |
| **ClientUdpThread** | Asynchronously receives UDP notifications from server via DatagramSocket |

**Key Features:**
- TCP connection for command/response communication
- UDP socket on random port for real-time notifications
- Shared `ClientStatus` instance for thread coordination

---

## 🗂️ Data Structures

### Thread-Safe Collections

| Structure | Purpose |
|-----------|---------|
| **ConcurrentHashMap** | |
| `users` | Registered users database |
| `udpUtils` | UDP connection data for client notifications |
| **PriorityBlockingQueue** | |
| `askOrders` | Sell orders sorted by ascending price (time priority) |
| `bidOrders` | Buy orders sorted by descending price (time priority) |
| **LinkedBlockingQueue** | |
| `stopOrders` | Stop orders awaiting trigger conditions |
| `executedOrders` | Partial transaction tracking |
| `historicalOrders` | Complete history of executed orders |

---

## 🧮 Core Algorithms

### 📊 Order Matching Algorithm (`matchingAlgorithm`)

Implements a **price-time priority** matching system using thread-safe priority queues:

- **BID Orders** — Matched with best available ASK orders (ascending price) when `askPrice ≤ bidPrice`
- **ASK Orders** — Matched with best available BID orders (descending price) when `bidPrice ≥ askPrice`
- **Self-Trade Prevention** — Automatically skips orders from the same user
- **Partial/Full Execution** — Handles both complete and partial order fills

### 🏪 Market Order Execution (`executeMarketOrder`)

Processes market orders with:

1. **Liquidity Check** — Validates sufficient volume in order book
2. **Price Level Traversal** — Consumes orders across multiple price levels if needed
3. **Self-Trade Prevention** — Temporarily excludes same-user orders

### ⏱️ Stop Order Monitoring (`checkStopOrders`)

Automatic conditional order management:

- **Stop ASK** — Triggered when market price reaches or exceeds stop price
- **Stop BID** — Triggered when market price reaches or falls below stop price
- **Immediate Execution Attempt** — `addStopOrder` tries market execution via `executeMarketOrder`
- **Queue on Failure** — Orders added to monitoring queue if conditions not met

---

## 🛠️ Building and Running

A `Makefile` automates all compilation and execution tasks.

### Compilation

```bash
make all          # Compile all source files
make clean        # Remove compiled files and JARs
make jar          # Create server.jar and client.jar
```

### Execution (from .class files)

```bash
make server       # Run server directly
make client       # Run client directly
```

### Execution (from JAR files)

```bash
make run-server   # Run server from JAR
make run-client   # Run client from JAR
```

---

## 📡 Communication Protocol

- **TCP** — Command/response communication with JSON serialization (Gson library)
- **UDP** — Asynchronous server-to-client notifications
- **Data Format** — All messages exchanged in JSON format

---

## 🔧 Configuration

### Server Configuration (`serverconfig.properties`)
- `tcpPort` — TCP listening port
- `timeout` — Client inactivity timeout
- `orderIdFile` — Path for order ID persistence

### Client Configuration (`clientconfig.properties`)
- `host` — Server hostname
- `tcpPort` — Server TCP port

---

## 👤 Author

**Leone Valerio**  
Department of Computer Science, University of Pisa  
Student ID: 656932  
Laboratory III Course Project
