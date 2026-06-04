package client;

import common.model.Message;

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.net.Socket;

public class ObjectChatClient {
    private final String host; private final int port;
    private Socket socket; private ObjectOutputStream oos; private ObjectInputStream ois;
    private JFrame frame; private JTextArea area; private JTextField input;
    private String name;
    public ObjectChatClient(String host, int port) { this.host=host; this.port=port; }
    public void start() throws Exception {
        name = JOptionPane.showInputDialog("Enter nickname:");
        socket = new Socket(host, port);
        oos = new ObjectOutputStream(socket.getOutputStream());
        ois = new ObjectInputStream(socket.getInputStream());
        SwingUtilities.invokeLater(this::buildGui);
        new Thread(this::reader).start();
    }
    private void buildGui() {
        frame = new JFrame("ObjChat: " + name); frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        area = new JTextArea(20,40); area.setEditable(false);
        input = new JTextField(30);
        JButton send = new JButton("Send"); send.addActionListener(e -> { try { sendMessage(input.getText()); input.setText(""); } catch (Exception ex) { ex.printStackTrace(); } });
        JPanel p = new JPanel(); p.add(input); p.add(send);
        frame.getContentPane().add(new JScrollPane(area), BorderLayout.CENTER);
        frame.getContentPane().add(p, BorderLayout.SOUTH); frame.pack(); frame.setVisible(true);
    }
    private void reader() {
        try {
            Object o;
            while ((o = ois.readObject()) != null) {
                if (o instanceof Message) {
                    Message m = (Message)o;
                    area.append(m.getSender() + ": " + m.getText() + "\n");
                }
            }
        } catch (Exception e) { area.append("Disconnected\n"); }
    }
    private void sendMessage(String text) throws Exception {
        Message m = new Message(); m.setCommand("message"); m.setSender(name); m.setText(text);
        oos.writeObject(m); oos.flush();
    }
    public static void main(String[] args) throws Exception { String host="localhost"; int port=12346; if (args.length>0) host=args[0]; if (args.length>1) port=Integer.parseInt(args[1]); new ObjectChatClient(host,port).start(); }
}
