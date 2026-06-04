package common.model;

import java.io.Serializable;

public class Message implements Serializable {
    private static final long serialVersionUID = 1L;

    private String command; // login, list, message, logout or event
    private String session;
    private String sender;
    private String target;
    private String room;
    private String text;
    private String fileName;
    private byte[] fileData;

    public Message() {}

    public String getCommand() { return command; }
    public void setCommand(String command) { this.command = command; }
    public String getSession() { return session; }
    public void setSession(String session) { this.session = session; }
    public String getSender() { return sender; }
    public void setSender(String sender) { this.sender = sender; }
    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public String getRoom() { return room; }
    public void setRoom(String room) { this.room = room; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public byte[] getFileData() { return fileData; }
    public void setFileData(byte[] fileData) { this.fileData = fileData; }
}
