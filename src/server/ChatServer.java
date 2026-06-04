package server;

import common.model.Message;
import common.protocol.NetworkUtils;
import common.protocol.XmlUtils;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public class ChatServer {
    static class ChatRecord {
        final String roomId;
        final byte[] xml;

        ChatRecord(String roomId, byte[] xml) {
            this.roomId = roomId;
            this.xml = xml;
        }
    }

    static class ChatRoom {
        final String id;
        final String title;
        final boolean direct;
        final Set<String> members = ConcurrentHashMap.newKeySet();
        final Deque<ChatRecord> history = new ArrayDeque<>();

        ChatRoom(String id, String title, boolean direct) {
            this.id = id;
            this.title = title;
            this.direct = direct;
        }
    }

    private final int port;
    private final ExecutorService threadPool;
    private final Map<String, ClientHandler> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> users = new ConcurrentHashMap<>(); // session -> name
    private final Map<String, ChatRoom> rooms = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> msgTimestamps = new ConcurrentHashMap<>();
    private final Properties properties;
    private final ServerLogger logger;
    private final int MSG_LIMIT = 5; // messages
    private final long WINDOW_MS = 10_000L; // per 10 seconds
    private final int historyLimit;
    private final int socketTimeoutMs;

    public ChatServer(int port) {
        this(port, loadProperties());
    }

    public ChatServer(int port, Properties properties) {
        this.port = port;
        this.properties = properties;
        this.logger = new ServerLogger(properties);
        this.historyLimit = Integer.parseInt(properties.getProperty("history.limit", "20"));
        this.socketTimeoutMs = Integer.parseInt(properties.getProperty("socket.timeout.ms", "120000"));
        this.threadPool = Executors.newFixedThreadPool(50);
    }

    private static Properties loadProperties() {
        Properties properties = new Properties();
        File file = new File("chat/server.properties");
        if (!file.exists()) file = new File("server.properties");
        if (file.exists()) {
            try (FileInputStream fis = new FileInputStream(file)) {
                properties.load(fis);
            } catch (IOException ignored) {}
        }
        return properties;
    }

    public void start() throws IOException {
        ServerSocket serverSocket = new ServerSocket(port);
        logger.log("ChatServer listening on port " + port);
        rooms.put("main", new ChatRoom("main", "main", false));
        while (true) {
            Socket s = serverSocket.accept();
            s.setSoTimeout(socketTimeoutMs);
            logger.log("client connected from " + s.getRemoteSocketAddress());
            ClientHandler h = new ClientHandler(this, s);
            threadPool.submit(h);
        }
    }

    public void register(String session, String name, ClientHandler handler) {
        sessions.put(session, handler);
        users.put(session, name);
        rooms.get("main").members.add(session);
        logger.log("login: " + name + " session=" + session);
    }

    public void unregister(String session) {
        String name = users.remove(session);
        sessions.remove(session);
        for (ChatRoom room : rooms.values()) {
            room.members.remove(session);
        }
        logger.log("logout: " + (name == null ? session : name));
        if (name != null) broadcastUserEvent("userlogout", name);
    }

    public List<String> listUsers() {
        return new ArrayList<>(users.values());
    }

    public void joinRoom(String session, String room) {
        String roomId = (room == null || room.isBlank()) ? "main" : room.trim();
        ChatRoom chatRoom = rooms.computeIfAbsent(roomId, id -> new ChatRoom(id, roomId, false));
        chatRoom.members.add(session);
        sendRoomsUpdate(session);
        sendRoomHistory(session, roomId);
        logger.log("join room: session=" + session + " room=" + roomId);
    }

    public String createDirectRoom(String session, String targetName) {
        String senderName = users.get(session);
        if (senderName == null || targetName == null || targetName.isBlank()) return null;
        String targetSession = findSessionByName(targetName.trim());
        if (targetSession == null) return null;

        String first = senderName.compareToIgnoreCase(targetName) <= 0 ? senderName : targetName.trim();
        String second = senderName.compareToIgnoreCase(targetName) <= 0 ? targetName.trim() : senderName;
        String roomId = "dm:" + first + ":" + second;
        ChatRoom room = rooms.computeIfAbsent(roomId, id -> new ChatRoom(id, "DM: " + targetName.trim(), true));
        room.members.add(session);
        room.members.add(targetSession);
        sendRoomsUpdate(session);
        sendRoomsUpdate(targetSession);
        sendRoomHistory(session, roomId);
        sendRoomHistory(targetSession, roomId);
        logger.log("dm room created: " + roomId);
        return roomId;
    }

    private String findSessionByName(String name) {
        for (Map.Entry<String, String> entry : users.entrySet()) {
            if (entry.getValue() != null && entry.getValue().equalsIgnoreCase(name)) return entry.getKey();
        }
        return null;
    }

    public boolean allowMessage(String session) {
        long now = System.currentTimeMillis();
        Deque<Long> dq = msgTimestamps.computeIfAbsent(session, k -> new ArrayDeque<>());
        synchronized (dq) {
            while (!dq.isEmpty() && dq.peekFirst() < now - WINDOW_MS) dq.pollFirst();
            if (dq.size() >= MSG_LIMIT) return false;
            dq.addLast(now);
            return true;
        }
    }

    public void broadcastMessage(String from, String roomId, String text, byte[] file, String fileName) {
        try {
            Message m = new Message();
            m.setCommand("event");
            m.setSender(from);
            m.setText(text);
            m.setFileData(file);
            m.setFileName(fileName);
            m.setRoom(roomId == null || roomId.isBlank() ? "main" : roomId);
            byte[] xml = XmlUtils.toXmlBytes(m);
            ChatRoom room = rooms.get(m.getRoom());
            if (room == null) room = rooms.get("main");
            appendRoomHistory(room.id, xml);
            logger.log("message room=" + room.id + " sender=" + from + " text=" + (text == null ? "[file]" : text));
            for (String sess : room.members) {
                ClientHandler h = sessions.get(sess);
                if (h == null) continue;
                try { NetworkUtils.sendXml(h.socket, xml); } catch (IOException ignored) {}
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private List<ChatRoom> listRoomsForSession(String session) {
        List<ChatRoom> result = new ArrayList<>();
        for (ChatRoom room : rooms.values()) {
            if (room.members.contains(session)) result.add(room);
        }
        result.sort(Comparator.comparing(r -> r.id));
        return result;
    }

    public void sendRoomsUpdate(String session) {
        ClientHandler handler = sessions.get(session);
        if (handler == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("<event name=\"rooms\"><rooms>");
        for (ChatRoom room : listRoomsForSession(session)) {
            String title = room.title;
            if (room.direct) {
                String myName = users.get(session);
                String otherName = null;
                for (String member : room.members) {
                    if (!member.equals(session)) { otherName = users.get(member); break; }
                }
                if (otherName != null) title = otherName;
                else if (myName != null) title = room.title;
            }
            sb.append("<room><id>").append(room.id).append("</id><title>").append(title).append("</title><type>")
                    .append(room.direct ? "direct" : "group").append("</type></room>");
        }
        sb.append("</rooms></event>");
        try {
            NetworkUtils.sendXml(handler.socket, sb.toString().getBytes("UTF-8"));
        } catch (IOException ignored) {}
    }

    public void sendRoomHistory(String session, String roomId) {
        ClientHandler handler = sessions.get(session);
        if (handler == null) return;
        ChatRoom room = rooms.get(roomId);
        if (room == null) return;
        try {
            for (ChatRecord record : room.history) {
                NetworkUtils.sendXml(handler.socket, record.xml);
            }
        } catch (IOException ignored) {}
    }

    private void appendRoomHistory(String roomId, byte[] xml) {
        ChatRoom room = rooms.computeIfAbsent(roomId, id -> new ChatRoom(id, id, false));
        synchronized (room.history) {
            room.history.addLast(new ChatRecord(roomId, xml));
            while (room.history.size() > historyLimit) room.history.removeFirst();
        }
    }

    public void broadcastUserEvent(String evName, String name) {
        try {
            String xml = "<event name=\"" + evName + "\"><name>" + name + "</name></event>";
            byte[] bytes = xml.getBytes("UTF-8");
            for (ClientHandler h : sessions.values()) {
                try { NetworkUtils.sendXml(h.socket, bytes); } catch (IOException ignored) {}
            }
        } catch (UnsupportedEncodingException ignored) {}
    }

    public static void main(String[] args) throws Exception {
        int port = 12345;
        if (args.length > 0) port = Integer.parseInt(args[0]);
        ChatServer server = new ChatServer(port);
        server.start();
    }
}
