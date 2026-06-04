package server;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public class ServerLogger {
    private final boolean enabled;
    private final PrintWriter writer;

    public ServerLogger(Properties properties) {
        this.enabled = Boolean.parseBoolean(properties.getProperty("log.enabled", "true"));
        PrintWriter tmpWriter = null;
        if (enabled) {
            try {
                String filePath = properties.getProperty("log.file", "chat/server.log");
                File file = new File(filePath);
                File parent = file.getParentFile();
                if (parent != null) parent.mkdirs();
                tmpWriter = new PrintWriter(new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8), true);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        this.writer = tmpWriter;
    }

    public void log(String message) {
        if (!enabled) return;
        String line = "[SERVER] " + message;
        System.out.println(line);
        if (writer != null) writer.println(line);
    }

    public void close() {
        if (writer != null) writer.close();
    }
}