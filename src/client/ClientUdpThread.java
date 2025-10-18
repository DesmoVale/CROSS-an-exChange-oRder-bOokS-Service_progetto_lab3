package client;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;

public class ClientUdpThread implements Runnable {
    private final DatagramSocket socket;
    private final byte[] buffer = new byte[512];
    private final ClientStatus status;

    public ClientUdpThread(DatagramSocket socket, ClientStatus status) {
        this.socket = socket;
        this.status = status;
    }

    public void stop() {
        status.setRunning(false);
        socket.close();
    }

    @Override
    public void run() {
        while (status.isRunning()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);

                String received = new String(packet.getData(), 0, packet.getLength());
                synchronized (System.out) {
                    System.out.println("\n=== Notifica UDP ricevuta ===\n" + received + "\n=============================");
                }
            } catch (IOException e) {
                if (status.isRunning()) {
                    System.err.println("Errore ricezione UDP: " + e.getMessage());
                } else {
                    synchronized (System.out) {
                        System.out.println("UDP Listener chiuso.");
                    }
                }
            }
        }
    }
}
