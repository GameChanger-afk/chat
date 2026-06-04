package server;

import common.model.Message;
import common.protocol.NetworkUtils;
import common.protocol.XmlUtils;

import java.io.IOException;
import java.net.Socket;
import java.util.UUID;

public class ClientHandler implements Runnable {
    final ChatServer server;
    final Socket socket;
    String sessionId;
    String name;

    public ClientHandler(ChatServer server, Socket socket) {
        this.server = server;
        this.socket = socket;
    }

    @Override
    public void run() {
        try {
            while (true) {
                byte[] data = NetworkUtils.receiveXml(socket.getInputStream());
                Message m = XmlUtils.fromXmlBytes(data);
                if (m.getCommand() == null) continue;
                switch (m.getCommand()) {
                    case "join": handleJoin(m); break;
                    case "login": handleLogin(m); break;
                    case "dm": handleDm(m); break;
                    case "message": handleMessage(m); break;
                    case "logout": handleLogout(m); return;
                    case "list": handleList(m); break;
                    default: break;
                }
            }
        } catch (IOException ex) {
            // disconnect or timeout
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (sessionId != null) server.unregister(sessionId);
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void handleLogin(Message m) throws Exception {
        this.name = m.getSender();
        this.sessionId = UUID.randomUUID().toString();
        server.register(sessionId, name, this);
        String success = "<success><session>" + sessionId + "</session></success>";
        NetworkUtils.sendXml(socket, success.getBytes("UTF-8"));
        server.sendRoomsUpdate(sessionId);
        server.sendRoomHistory(sessionId, "main");
        server.broadcastUserEvent("userlogin", name);
    }

    private void handleMessage(Message m) throws Exception {
        if (!server.allowMessage(sessionId)) {
            String err = "<error><message>Rate limit exceeded</message></error>";
            NetworkUtils.sendXml(socket, err.getBytes("UTF-8"));
            return;
        }
        String room = m.getRoom();
        if (room == null || room.isBlank()) room = "main";
        server.broadcastMessage(name, room, m.getText(), m.getFileData(), m.getFileName());
        String success = "<success></success>";
        NetworkUtils.sendXml(socket, success.getBytes("UTF-8"));
    }

    private void handleJoin(Message m) throws Exception {
        String room = m.getRoom();
        if (room == null || room.isEmpty()) room = m.getText();
        server.joinRoom(sessionId, room == null ? "main" : room);
        String success = "<success><room>" + (room == null ? "main" : room) + "</room></success>";
        NetworkUtils.sendXml(socket, success.getBytes("UTF-8"));
    }

    private void handleDm(Message m) throws Exception {
        String target = m.getTarget();
        String roomId = server.createDirectRoom(sessionId, target);
        if (roomId == null) {
            String err = "<error><message>User not found</message></error>";
            NetworkUtils.sendXml(socket, err.getBytes("UTF-8"));
            return;
        }
        String success = "<success><room>" + roomId + "</room></success>";
        NetworkUtils.sendXml(socket, success.getBytes("UTF-8"));
    }

    private void handleLogout(Message m) throws Exception {
        server.unregister(sessionId);
        String success = "<success></success>";
        NetworkUtils.sendXml(socket, success.getBytes("UTF-8"));
    }

    private void handleList(Message m) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("<success><listusers>");
        for (String u : server.listUsers()) {
            sb.append("<user><name>").append(u).append("</name><type>CHAT_CLIENT</type></user>");
        }
        sb.append("</listusers></success>");
        NetworkUtils.sendXml(socket, sb.toString().getBytes("UTF-8"));
    }
}
