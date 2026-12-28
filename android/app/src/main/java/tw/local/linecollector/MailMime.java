package tw.local.linecollector;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** RFC 5322 MIME message, exact UTF-8 JSONL attachment, no chat bodies in mail text. */
final class MailMime {
    static String b64(String text){
        return Base64.getMimeEncoder(76,new byte[]{13,10}).encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
    static byte[] create(String from,String to,JSONObject b)throws Exception{
        String name=b.getString("fileName");
        if(!Protocol.validEmail(from)||!Protocol.validEmail(to)||!name.matches(BatchFiles.NAME))throw new IllegalArgumentException("unsafe mail header");
        String boundary="LC-"+UUID.randomUUID();
        String content=b.getString("content");
        Set<String> rooms=new HashSet<>();
        String first="",last="";
        for(String l:content.split("\n",-1)){
            if(l.isEmpty())continue;
            JSONObject row=new JSONObject(l);
            rooms.add(row.getString("chatId"));
            String t=row.optString("time");
            if(!t.isEmpty()){if(first.isEmpty()||t.compareTo(first)<0)first=t;if(last.isEmpty()||t.compareTo(last)>0)last=t;}
        }
        String id=name.substring(0,name.length()-6);
        String body="LINECollector JSONL batch\nBatch: "+name+"\nMessages: "+b.getInt("count")+"\nChat rooms: "+rooms.size()+
              "\nFirst: "+first+"\nLast: "+last+"\nProcess the attached JSONL; deduplicate by chatId and messageId.\n";
        String msg="From: "+from+"\r\nTo: "+to+"\r\nSubject: [LINECollector] "+id+
           "\r\nMessage-ID: <"+id+"@linecollector.local>\r\nMIME-Version: 1.0\r\nContent-Type: multipart/mixed; boundary=\""+boundary+"\"\r\n\r\n"+
           "--"+boundary+"\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n"+b64(body)+"\r\n"+
           "--"+boundary+"\r\nContent-Type: application/octet-stream; name=\""+name+"\"\r\nContent-Disposition: attachment; filename=\""+name+
           "\"\r\nContent-Transfer-Encoding: base64\r\n\r\n"+b64(content)+"\r\n--"+boundary+"--\r\n";
        return msg.getBytes(StandardCharsets.US_ASCII);
    }
}
