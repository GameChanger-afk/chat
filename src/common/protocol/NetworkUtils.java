package common.protocol;

import java.io.*;
import java.net.Socket;

public class NetworkUtils {
    public static void sendXml(Socket socket, byte[] xml) throws IOException {
        OutputStream out = socket.getOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(xml.length);
        dos.write(xml);
        dos.flush();
    }

    public static byte[] receiveXml(InputStream in) throws IOException {
        DataInputStream dis = new DataInputStream(in);
        int len = dis.readInt();
        byte[] buf = new byte[len];
        dis.readFully(buf);
        return buf;
    }
}
