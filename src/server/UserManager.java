// File: server/UserManager.java
package server;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import model.User;
import com.google.gson.stream.JsonReader;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;


public class UserManager {
    private final Map<String, User> users = new ConcurrentHashMap<>();
    private final String userFile = "data/users.json";
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public UserManager() {
        loadUsers();
    }

    public int register(String username, String password) {
        if (password == null || password.isEmpty() || password.length() < 8) return 101;
        if (users.containsKey(username)) return 102;

        User user = new User(username, password, false);
        users.put(username, user);
        saveUsers();
        return 100;
    }

    public int login(String username, String password) {
        User user = users.get(username);
        if (user == null || !user.getPassword().equals(password)) return 101;
        if (user.isLoggedIn()) return 102;

        user.setLoggedIn(true);
        return 100;
    }

    public int logout(String username) {
        User user = users.get(username);
        if (user == null || !user.isLoggedIn()) return 101;

        user.setLoggedIn(false);
        return 100;
    }

    public int updateCredentials(String username, String oldPwd, String newPwd) {
        User user = users.get(username);
        if(user == null) return 105;
        if(user.isLoggedIn()) return 104;
        if(user.getPassword().length() < 8) return 101;
        if(!user.getPassword().equals(oldPwd)) return 102;
        if(oldPwd.equals(newPwd)) return 103;

        user.setPassword(newPwd);
        saveUsers();
        return 100;
    }

    private void loadUsers() {
        try (JsonReader reader = new JsonReader(new FileReader(userFile))) {
            reader.beginArray();
            while (reader.hasNext()) {
                String username = null;
                String password = null;
                boolean loggedIn = false;

                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    switch (key) {
                        case "username":
                            username = reader.nextString();
                            break;
                        case "password":
                            password = reader.nextString();
                            break;
                        case "loggedIn":
                            loggedIn = reader.nextBoolean();
                            break;
                        default:
                            reader.skipValue();
                            break;
                    }
                }
                reader.endObject();

                if (username != null && password != null) {
                    User newUser = new User(username, password, loggedIn);
                    users.putIfAbsent(username, newUser);
                }
            }
            reader.endArray();
        } catch (IOException e) {
            System.err.println("Errore nel caricamento degli utenti: " + e.getMessage());
        }
    }

    private void saveUsers() {
        List<User> userList = new ArrayList<>(users.values()); // Lista di oggetti User
        try(FileWriter writer = new FileWriter(userFile)) {
            String user = gson.toJson(userList);
            writer.write(user);
        } catch (IOException e) {
            System.err.println("Errore nel salvataggio utente: " + e.getMessage());
        }
    }
}
