package server;

import common.model.Message;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;

public class ObjectChatServer {
    private final int port;
    private final ExecutorService threadPool = Executors.newFixedThreadPool(50);
    private final List<ObjectOutputStream> outs = Collections.synchronizedList(new ArrayList<>());

    public ObjectChatServer(int port) { this.port = port; }
    public void start() throws IOException {
        ServerSocket ss = new ServerSocket(port);
        System.out.println("ObjectChatServer listening " + port);
        while (true) {
            Socket s = ss.accept();
            threadPool.submit(() -> handleClient(s));
        }
    }
    private void handleClient(Socket s) {
        try (ObjectInputStream ois = new ObjectInputStream(s.getInputStream()); ObjectOutputStream oos = new ObjectOutputStream(s.getOutputStream())) {
            outs.add(oos);
            Object o;
            while ((o = ois.readObject()) != null) {
                if (!(o instanceof Message)) continue;
                Message m = (Message)o;
                if ("message".equals(m.getCommand())) {
                    // broadcast
                    synchronized (outs) {
                        for (ObjectOutputStream out : outs) {
                            try { out.writeObject(m); out.flush(); } catch (Exception ignored) {}
                        }
                    }
                }
            }
        } catch (Exception e) {
            // client disconnected
        }
    }
    public static void main(String[] args) throws Exception { int port = 12346; if (args.length>0) port=Integer.parseInt(args[0]); new ObjectChatServer(port).start(); }
}
