package client;

public class ClientStatus {
    private boolean isRunning = true;
    
    public synchronized boolean isRunning() {
        return isRunning;
    }
    
    public synchronized void setRunning(boolean running) {
        this.isRunning = running;
    }
}
