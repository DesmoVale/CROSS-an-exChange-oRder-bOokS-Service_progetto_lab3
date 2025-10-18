# Cartelle
SRC_DIR=src
OUT_DIR=out
LIB_DIR=lib
MANIFEST_DIR=manifest

# Classpath e sorgenti
CLASSPATH=$(OUT_DIR):$(LIB_DIR)/*
SOURCES=$(shell find $(SRC_DIR) -name "*.java")

# Nomi jar
SERVER_JAR=server.jar
CLIENT_JAR=client.jar

# Target di default
all: compile

# Compilazione
compile:
	@mkdir -p $(OUT_DIR)
	javac -cp "$(LIB_DIR)/*" -d $(OUT_DIR) $(SOURCES)

# Pulizia
clean:
	rm -rf $(OUT_DIR)/* $(SERVER_JAR) $(CLIENT_JAR)

# Esecuzione diretta dei .class
server:
	java -cp "$(CLASSPATH)" server.ServerMain

client:
	java -cp "$(CLASSPATH)" client.ClientMain

# Costruzione dei JAR
jar: $(SERVER_JAR) $(CLIENT_JAR)

$(SERVER_JAR): compile
	jar cfm $(SERVER_JAR) $(MANIFEST_DIR)/MANIFEST_SERVER.MF -C $(OUT_DIR) .

$(CLIENT_JAR): compile
	jar cfm $(CLIENT_JAR) $(MANIFEST_DIR)/MANIFEST_CLIENT.MF -C $(OUT_DIR) .

# Esecuzione dei JAR
run-server:
	java -jar $(SERVER_JAR)

run-client:
	java -jar $(CLIENT_JAR)
