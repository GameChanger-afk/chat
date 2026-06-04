package common.protocol;

import common.model.Message;
import org.w3c.dom.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.*;
import java.util.Base64;

public class XmlUtils {

    public static byte[] toXmlBytes(Message m) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.newDocument();

        Element root = doc.createElement("command");
        if (m.getCommand() != null) root.setAttribute("name", m.getCommand());

        if (m.getSender() != null) {
            Element name = doc.createElement("name");
            name.setTextContent(m.getSender());
            root.appendChild(name);
        }
        if (m.getSession() != null) {
            Element s = doc.createElement("session"); s.setTextContent(m.getSession()); root.appendChild(s);
        }
        if (m.getRoom() != null) {
            Element room = doc.createElement("room"); room.setTextContent(m.getRoom()); root.appendChild(room);
        }
        if (m.getTarget() != null) {
            Element target = doc.createElement("target"); target.setTextContent(m.getTarget()); root.appendChild(target);
        }
        if (m.getText() != null) {
            Element msg = doc.createElement("message"); msg.setTextContent(m.getText()); root.appendChild(msg);
        }
        if (m.getFileName() != null && m.getFileData() != null) {
            Element file = doc.createElement("file");
            Element fname = doc.createElement("filename"); fname.setTextContent(m.getFileName()); file.appendChild(fname);
            Element fdata = doc.createElement("data"); fdata.setTextContent(Base64.getEncoder().encodeToString(m.getFileData())); file.appendChild(fdata);
            root.appendChild(file);
        }

        doc.appendChild(root);
        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer t = tf.newTransformer();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        t.transform(new DOMSource(doc), new StreamResult(baos));
        return baos.toByteArray();
    }

    public static Message fromXmlBytes(byte[] bytes) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        DocumentBuilder db = dbf.newDocumentBuilder();
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
        Document doc = db.parse(bais);
        Element root = doc.getDocumentElement();
        Message m = new Message();
        String cmd = root.getAttribute("name");
        if (cmd == null || cmd.isEmpty()) cmd = root.getTagName();
        m.setCommand(cmd);
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n.getNodeType() != Node.ELEMENT_NODE) continue;
            String tag = n.getNodeName();
            String txt = n.getTextContent();
            switch (tag) {
                case "session": m.setSession(txt); break;
                case "name": m.setSender(txt); break;
                case "target": m.setTarget(txt); break;
                case "room": m.setRoom(txt); break;
                case "message": m.setText(txt); break;
                case "file": {
                    Element fileElem = (Element) n;
                    NodeList fch = fileElem.getChildNodes();
                    String fname = null, fdata = null;
                    for (int j = 0; j < fch.getLength(); j++) {
                        Node fn = fch.item(j); if (fn.getNodeType() != Node.ELEMENT_NODE) continue;
                        if (fn.getNodeName().equals("filename")) fname = fn.getTextContent();
                        if (fn.getNodeName().equals("data")) fdata = fn.getTextContent();
                    }
                    if (fname != null && fdata != null) {
                        m.setFileName(fname);
                        m.setFileData(Base64.getDecoder().decode(fdata));
                    }
                    break;
                }
                default: break;
            }
        }
        return m;
    }
}
