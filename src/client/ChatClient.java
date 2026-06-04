package client;

import common.model.Message;
import common.protocol.NetworkUtils;
import common.protocol.XmlUtils;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.swing.*;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.Desktop;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ChatClient {
    private final String host;
    private final int port;
    private Socket socket;
    private String session;
    private String name;

    private JFrame frame;
    private JTextField input;
    private JPanel messagesPanel;
    private JScrollPane messagesScroll;
    private JList<RoomItem> chatsList;
    private DefaultListModel<RoomItem> chatsModel;
    private JList<String> usersList;
    private DefaultListModel<String> usersModel;
    private JLabel currentRoomLabel;
    private String currentRoom = "main";
    private String pendingUsersPopupTitle;
    private final Map<String, List<ChatEntry>> history = new HashMap<>();

    public ChatClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public void start() throws Exception {
        name = JOptionPane.showInputDialog("Enter nickname:");
        if (name == null || name.isBlank()) return;

        socket = new Socket(host, port);
        Message login = new Message();
        login.setCommand("login");
        login.setSender(name);
        NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(login));

        byte[] resp = NetworkUtils.receiveXml(socket.getInputStream());
        String sresp = new String(resp, "UTF-8");
        if (sresp.contains("<session>")) {
            int a = sresp.indexOf("<session>") + 9;
            int b = sresp.indexOf("</session>");
            session = sresp.substring(a, b);
        }

        SwingUtilities.invokeAndWait(this::buildGui);
        new Thread(this::readerLoop, "chat-reader").start();
    }

    private void buildGui() {
        frame = new JFrame("Chat: " + name);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout(8, 8));

        chatsModel = new DefaultListModel<>();
        usersModel = new DefaultListModel<>();
        chatsList = new JList<>(chatsModel);
        usersList = new JList<>(usersModel);

        chatsModel.addElement(new RoomItem("main", "main", "group"));
        chatsList.setSelectedIndex(0);

        chatsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        usersList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        chatsList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                RoomItem item = chatsList.getSelectedValue();
                if (item != null) selectRoom(item.id);
            }
        });

        chatsList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    RoomItem item = chatsList.getSelectedValue();
                    if (item != null) selectRoom(item.id);
                }
            }
        });

        usersList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) createDirectChatWithSelectedUser();
            }
        });

        JPanel left = new JPanel(new GridLayout(2, 1, 8, 8));
        left.add(wrapWithTitle("Chats", new JScrollPane(chatsList)));
        left.add(wrapWithTitle("Users", new JScrollPane(usersList)));
        left.setPreferredSize(new Dimension(240, 0));

        messagesPanel = new JPanel();
        messagesPanel.setLayout(new BoxLayout(messagesPanel, BoxLayout.Y_AXIS));
        messagesScroll = new JScrollPane(messagesPanel);

        currentRoomLabel = new JLabel("Room: main");
        currentRoomLabel.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));

        JPanel center = new JPanel(new BorderLayout(6, 6));
        center.add(currentRoomLabel, BorderLayout.NORTH);
        center.add(messagesScroll, BorderLayout.CENTER);

        input = new JTextField();
        JButton send = new JButton("Send");
        send.addActionListener((ActionEvent e) -> {
            try { sendMessage(input.getText()); input.setText(""); } catch (Exception ex) { ex.printStackTrace(); }
        });

        JButton attach = new JButton("Attach");
        attach.addActionListener(e -> { try { attachFile(); } catch (Exception ex) { ex.printStackTrace(); } });

        JButton joinBtn = new JButton("Join");
        joinBtn.addActionListener(e -> joinRoomDialog());

        JButton dmBtn = new JButton("DM");
        dmBtn.addActionListener(e -> createDirectChatWithSelectedUser());

        JButton refreshUsersBtn = new JButton("Users");
        refreshUsersBtn.addActionListener(e -> { try { requestUsers(true); } catch (Exception ex) { ex.printStackTrace(); } });

        JButton logoutBtn = new JButton("Logout");
        logoutBtn.addActionListener(e -> { try { doLogout(); } catch (Exception ex) { ex.printStackTrace(); } });

        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.add(send);
        buttons.add(attach);
        buttons.add(joinBtn);
        buttons.add(dmBtn);
        buttons.add(refreshUsersBtn);
        buttons.add(logoutBtn);
        bottom.add(input, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.SOUTH);

        frame.add(left, BorderLayout.WEST);
        frame.add(center, BorderLayout.CENTER);
        frame.add(bottom, BorderLayout.SOUTH);
        frame.setSize(1000, 650);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        try {
            requestUsers(false);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private JComponent wrapWithTitle(String title, JComponent component) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(title));
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    private void readerLoop() {
        try {
            InputStream in = socket.getInputStream();
            while (true) {
                byte[] data = NetworkUtils.receiveXml(in);
                handleIncoming(data);
            }
        } catch (IOException ex) {
            appendSystemLine("Disconnected");
        }
    }

    private void handleIncoming(byte[] data) {
        String s = new String(data);
        try {
            if (s.contains("<listusers>")) {
                updateUsersFromListResponse(data);
                return;
            }
            if (s.contains("<rooms>")) {
                updateRoomsFromResponse(data);
                return;
            }

            Message m = XmlUtils.fromXmlBytes(data);
            String cmd = m.getCommand();

            if ("success".equalsIgnoreCase(cmd)) {
                String room = extractTagValue(s, "room");
                if (room != null && !room.isBlank()) {
                    selectRoom(room);
                }
                return;
            }

            if ("error".equalsIgnoreCase(cmd)) {
                appendSystemLine("Server error: " + (m.getText() == null ? "unknown" : m.getText()));
                return;
            }

            if ("userlogin".equalsIgnoreCase(cmd)) {
                addUser(m.getSender());
                appendSystemLine("[+] " + safeName(m.getSender()) + " joined");
                return;
            }

            if ("userlogout".equalsIgnoreCase(cmd)) {
                removeUser(m.getSender());
                appendSystemLine("[-] " + safeName(m.getSender()) + " left");
                return;
            }

            if ("message".equalsIgnoreCase(cmd) || "event".equalsIgnoreCase(cmd)) {
                String room = m.getRoom();
                if (room == null || room.isBlank()) room = "main";
                ChatEntry entry;
                if (m.getFileName() != null && m.getFileData() != null) {
                    entry = ChatEntry.file(safeName(m.getSender()), room, m.getFileName(), m.getFileData());
                } else {
                    entry = ChatEntry.text(safeName(m.getSender()), room, m.getText() == null ? "" : m.getText());
                }
                addEntry(entry);
                ensureRoomExists(room);
                return;
            }
        } catch (Exception ex) {
            appendSystemLine(s);
        }
    }

    private void updateUsersFromListResponse(byte[] data) throws Exception {
        DocumentBuilder db = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        Document doc = db.parse(new ByteArrayInputStream(data));
        NodeList users = doc.getElementsByTagName("user");
        List<String> values = new ArrayList<>();
        for (int i = 0; i < users.getLength(); i++) {
            Element user = (Element) users.item(i);
            NodeList names = user.getElementsByTagName("name");
            if (names.getLength() > 0) values.add(names.item(0).getTextContent());
        }
        SwingUtilities.invokeLater(() -> {
            usersModel.clear();
            for (String value : values) usersModel.addElement(value);
            if (pendingUsersPopupTitle != null) {
                StringBuilder sb = new StringBuilder();
                for (String value : values) sb.append(value).append('\n');
                JOptionPane.showMessageDialog(frame, sb.length() == 0 ? "(no users)" : sb.toString(), pendingUsersPopupTitle, JOptionPane.INFORMATION_MESSAGE);
                pendingUsersPopupTitle = null;
            }
        });
    }

    private void updateRoomsFromResponse(byte[] data) throws Exception {
        DocumentBuilder db = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        Document doc = db.parse(new ByteArrayInputStream(data));
        NodeList rooms = doc.getElementsByTagName("room");
        List<RoomItem> values = new ArrayList<>();
        for (int i = 0; i < rooms.getLength(); i++) {
            Element room = (Element) rooms.item(i);
            String id = getChildText(room, "id");
            String title = getChildText(room, "title");
            String type = getChildText(room, "type");
            if (id != null) values.add(new RoomItem(id, title == null ? id : title, type == null ? "group" : type));
        }

        SwingUtilities.invokeLater(() -> {
            String selected = currentRoom;
            chatsModel.clear();
            boolean found = false;
            for (RoomItem item : values) {
                chatsModel.addElement(item);
                if (item.id.equals(selected)) found = true;
            }
            if (!containsRoom("main")) chatsModel.addElement(new RoomItem("main", "main", "group"));
            if (!containsRoom(selected)) selected = "main";
            if (!found && chatsModel.size() > 0) {
                selected = chatsModel.firstElement().id;
            }
            if (selected != null) selectRoom(selected);
        });
    }

    private void addEntry(ChatEntry entry) {
        history.computeIfAbsent(entry.roomId, k -> new ArrayList<>()).add(entry);
        if (!entry.roomId.equals(currentRoom)) return;
        SwingUtilities.invokeLater(() -> {
            messagesPanel.add(entry.renderComponent());
            messagesPanel.add(Box.createVerticalStrut(6));
            messagesPanel.revalidate();
            messagesPanel.repaint();
            scrollMessagesToBottom();
        });
    }

    private void renderRoom(String roomId) {
        List<ChatEntry> entries = history.getOrDefault(roomId, List.of());
        SwingUtilities.invokeLater(() -> {
            messagesPanel.removeAll();
            for (ChatEntry entry : entries) {
                messagesPanel.add(entry.renderComponent());
                messagesPanel.add(Box.createVerticalStrut(6));
            }
            messagesPanel.revalidate();
            messagesPanel.repaint();
            scrollMessagesToBottom();
            currentRoomLabel.setText("Room: " + roomId);
            for (int i = 0; i < chatsModel.size(); i++) {
                if (chatsModel.get(i).id.equals(roomId)) {
                    chatsList.setSelectedIndex(i);
                    chatsList.ensureIndexIsVisible(i);
                    break;
                }
            }
        });
    }

    private void selectRoom(String roomId) {
        if (roomId == null || roomId.isBlank()) roomId = "main";
        currentRoom = roomId;
        renderRoom(roomId);
    }

    private void scrollMessagesToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = messagesScroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private void appendSystemLine(String text) {
        addEntry(ChatEntry.system(text, currentRoom));
    }

    private void sendMessage(String text) throws Exception {
        if (text == null || text.isBlank()) return;
        if (text.startsWith("/join ")) {
            String room = text.substring(6).trim();
            if (room.isBlank()) return;
            Message join = new Message();
            join.setCommand("join");
            join.setSession(session);
            join.setRoom(room);
            NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(join));
            selectRoom(room);
            return;
        }
        Message m = new Message();
        m.setCommand("message");
        m.setSession(session);
        m.setRoom(currentRoom);
        m.setText(text);
        NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(m));
    }

    private void requestUsers(boolean popup) throws Exception {
        if (popup) pendingUsersPopupTitle = "Users";
        Message m = new Message();
        m.setCommand("list");
        m.setSession(session);
        NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(m));
    }

    private void requestUsers() throws Exception {
        requestUsers(false);
    }

    private void joinRoomDialog() {
        try {
            String room = JOptionPane.showInputDialog(frame, "Enter room name:", currentRoom);
            if (room == null || room.isBlank()) return;
            Message m = new Message();
            m.setCommand("join");
            m.setSession(session);
            m.setRoom(room.trim());
            NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(m));
            selectRoom(room.trim());
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private void createDirectChatWithSelectedUser() {
        String target = usersList.getSelectedValue();
        if (target == null || target.isBlank() || target.equalsIgnoreCase(name)) {
            target = JOptionPane.showInputDialog(frame, "Enter username:");
        }
        if (target == null || target.isBlank() || target.equalsIgnoreCase(name)) return;
        try {
            Message dm = new Message();
            dm.setCommand("dm");
            dm.setSession(session);
            dm.setTarget(target);
            NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(dm));
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private void doLogout() throws Exception {
        Message m = new Message();
        m.setCommand("logout");
        m.setSession(session);
        NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(m));
        socket.close();
        frame.dispose();
    }

    private void attachFile() throws Exception {
        JFileChooser fc = new JFileChooser();
        int r = fc.showOpenDialog(frame);
        if (r != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        byte[] data = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int read = fis.read(data);
        }
        Message m = new Message();
        m.setCommand("message");
        m.setSession(session);
        m.setRoom(currentRoom);
        m.setText("[file] " + f.getName());
        m.setFileName(f.getName());
        m.setFileData(data);
        NetworkUtils.sendXml(socket, XmlUtils.toXmlBytes(m));
    }

    private static String safeName(String value) {
        return value == null || value.isBlank() ? "(unknown)" : value;
    }

    private void addUser(String user) {
        if (user == null || user.isBlank()) return;
        SwingUtilities.invokeLater(() -> {
            if (!containsUser(user)) usersModel.addElement(user);
        });
    }

    private void removeUser(String user) {
        if (user == null || user.isBlank()) return;
        SwingUtilities.invokeLater(() -> {
            for (int i = 0; i < usersModel.size(); i++) {
                if (usersModel.get(i).equalsIgnoreCase(user)) {
                    usersModel.remove(i);
                    break;
                }
            }
        });
    }

    private boolean containsUser(String user) {
        for (int i = 0; i < usersModel.size(); i++) {
            if (usersModel.get(i).equalsIgnoreCase(user)) return true;
        }
        return false;
    }

    private boolean containsRoom(String roomId) {
        for (int i = 0; i < chatsModel.size(); i++) {
            if (chatsModel.get(i).id.equals(roomId)) return true;
        }
        return false;
    }

    private void ensureRoomExists(String roomId) {
        if (roomId == null || roomId.isBlank()) roomId = "main";
        String finalRoomId = roomId;
        SwingUtilities.invokeLater(() -> {
            if (!containsRoom(finalRoomId)) {
                chatsModel.addElement(new RoomItem(finalRoomId, finalRoomId, finalRoomId.startsWith("dm:") ? "direct" : "group"));
            }
        });
    }

    private static String extractTagValue(String xml, String tag) {
        String open = "<" + tag + ">";
        String close = "</" + tag + ">";
        int start = xml.indexOf(open);
        int end = xml.indexOf(close);
        if (start < 0 || end < 0 || end <= start) return null;
        return xml.substring(start + open.length(), end);
    }

    private static String getChildText(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        if (list.getLength() == 0) return null;
        Node node = list.item(0);
        return node == null ? null : node.getTextContent();
    }

    private static void playAudio(File file) {
        try {
            String lower = file.getName().toLowerCase();
            if (lower.endsWith(".wav") || lower.endsWith(".au")) {
                try (AudioInputStream ais = AudioSystem.getAudioInputStream(file)) {
                    Clip clip = AudioSystem.getClip();
                    clip.open(ais);
                    clip.start();
                }
            } else if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(file);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static class RoomItem {
        final String id;
        final String title;
        final String type;

        RoomItem(String id, String title, String type) {
            this.id = id;
            this.title = title;
            this.type = type;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private static class ChatEntry {
        final String sender;
        final String roomId;
        final String text;
        final String fileName;
        final File audioFile;
        final boolean system;

        private ChatEntry(String sender, String roomId, String text, String fileName, File audioFile, boolean system) {
            this.sender = sender;
            this.roomId = roomId;
            this.text = text;
            this.fileName = fileName;
            this.audioFile = audioFile;
            this.system = system;
        }

        static ChatEntry text(String sender, String roomId, String text) {
            return new ChatEntry(sender, roomId, text, null, null, false);
        }

        static ChatEntry system(String text, String roomId) {
            return new ChatEntry("System", roomId, text, null, null, true);
        }

        static ChatEntry file(String sender, String roomId, String fileName, byte[] data) {
            File tmp = null;
            try {
                tmp = File.createTempFile("chatfile-", fileName.replaceAll("[^A-Za-z0-9.]", "_"));
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(data);
                }
            } catch (Exception ignored) {}
            return new ChatEntry(sender, roomId, null, fileName, tmp, false);
        }

        JComponent renderComponent() {
            JPanel panel = new JPanel();
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            panel.setBackground(Color.WHITE);

            if (system) {
                JLabel line = new JLabel(text);
                line.setForeground(new Color(120, 120, 120));
                panel.add(line);
                return panel;
            }

            if (fileName != null) {
                JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
                row.setOpaque(false);
                row.add(new JLabel(sender + ": [file] " + fileName));
                JButton play = new JButton("Play");
                play.addActionListener(e -> {
                    if (audioFile != null) playAudio(audioFile);
                });
                row.add(play);
                panel.add(row);
            } else {
                JLabel line = new JLabel(sender + ": " + text);
                panel.add(line);
            }
            return panel;
        }
    }

    public static void main(String[] args) throws Exception {
        String host = "localhost";
        int port = 12345;
        if (args.length >= 1) host = args[0];
        if (args.length >= 2) port = Integer.parseInt(args[1]);
        new ChatClient(host, port).start();
    }
}
