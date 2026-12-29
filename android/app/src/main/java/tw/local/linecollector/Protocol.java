package tw.local.linecollector;

import org.json.*;
import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

/** Pure business logic shared with JVM tests. No Android dependency. */
final class Protocol {
    static final String VERSION = "1.1.1";
    static final int MAX_ROWS = 500, MAX_CHARS = 200000;
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
    static String time(long t) { return Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DATE_TIME); }
    static String day(long t) { return Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate().toString(); }
    static boolean validId(String s) { return s != null && s.matches("[A-Za-z0-9_-]{1,256}"); }
    static String messageId(Object v) {
        // A Java integral extra preserves all digits; floating-point values are not accepted.
        if (!(v instanceof CharSequence || v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte)) return "";
        String s = v.toString();
        return s.matches("[0-9]+") ? s : "";
    }
    static String str(Object v) { return v == null ? "" : v.toString(); }
    static String first(String... a) { for (String s:a) if (s!=null && !s.isEmpty()) return s; return ""; }
    static String type(String body, boolean sticker) {
        return sticker ? "sticker" : "(emoji)".equals(body.trim()) ? "emoji" :
                body.matches("(?s).*傳送了照片[。！]?$") ? "photo" : "text";
    }
    static String chatType(String id, boolean square) {
        return square ? "square" : id.startsWith("c") ? "group" : id.startsWith("u") ? "private" : "unknown";
    }
    static String roomName(String id,String type,String conversation,String subText,String title,String previous) {
        // A private notification has the peer's display name in android.title, not subText.
        for(String value:"private".equals(type)?new String[]{conversation,subText,title}:new String[]{conversation,subText}){
            String candidate=value.trim();
            if(!candidate.isEmpty()&&!candidate.equals(id))return candidate;
        }
        String old=previous.trim();
        return old.equals(id)?"":old;
    }
    static String typeLabel(String type){
        switch(type){case "group":return "群組";case "square":return "社群";case "private":return "私人聊天室";default:return "未知類型";}
    }
    static int typeOrder(String type){
        switch(type){case "group":return 0;case "square":return 1;case "private":return 2;default:return 3;}
    }
    static String roomLabel(String id,JSONObject row){
        String name=row==null?"":row.optString("chatName");
        if(name.trim().isEmpty()||name.equals(id))name="尚未取得名稱（"+id.substring(0,Math.min(8,id.length()))+"…）";
        String type=row==null?chatType(id,false):row.optString("chatType",chatType(id,false));
        return name+" ["+typeLabel(type)+"]";
    }
    static boolean sendingEnabled(JSONObject cfg){return cfg.optBoolean("enabled")&&!"none".equals(mode(cfg));}
    static String sender(String title,String name) {
        if (!name.isEmpty()) for (String p:new String[]{name+"：",name+":"}) if(title.startsWith(p)) return title.substring(p.length()).trim();
        return title;
    }
    static Set<String> ids(JSONArray a) {
        Set<String> r = new LinkedHashSet<>(); if(a!=null) for(int i=0;i<a.length();i++) if(validId(a.optString(i))) r.add(a.optString(i)); return r;
    }
    static boolean allowed(JSONObject cfg,String id) {
        return ids(cfg.optJSONArray("chatIds")).contains(id);
    }
    static JSONObject defaults() throws JSONException {
        return new JSONObject().put("enabled",false).put("configVersion",2).put("mode","none").put("diagnosticEnabled",false)
          .put("url","").put("token","").put("folderUri","").put("chatIds",new JSONArray())
          .put("archiveRetentionDays",7).put("uploadMinutes",60).put("logRetentionDays",7).put("ignoreSticker",true).put("ignoreEmoji",true).put("ignorePhoto",true);
    }
    static String mode(JSONObject cfg){
        String m=cfg.optString("mode","none");
        return "gas".equals(m)?"gas":"none";
    }
    // One-way, fail-closed removal of the old phone-side direct mail settings.
    // Keep the queue and all other settings, never silently enable a different destination.
    static boolean removeDirectMail(JSONObject cfg) throws JSONException {
        boolean changed=cfg.has("emailSender")||cfg.has("emailRecipient")||"email".equals(cfg.optString("mode"));
        if("email".equals(cfg.optString("mode")))cfg.put("mode","none");
        cfg.remove("emailSender");cfg.remove("emailRecipient");
        return changed;
    }
    // Preserve ID when unchanged; a filtered payload receives a deterministic new batch ID.
    static JSONObject filtered(JSONObject original,JSONObject cfg)throws JSONException {
        String content=original.getString("content"),name=original.getString("fileName");
        StringBuilder out=new StringBuilder();int count=0;
        for(String line:content.split("\\n",-1)){
            if(line.trim().isEmpty())continue;
            JSONObject row=new JSONObject(line);
            if(allowed(cfg,row.getString("chatId"))){out.append(line).append('\n');count++;}
        }
        JSONObject result=new JSONObject(original.toString()).put("count",count).put("content",out.toString());
        if(!content.equals(out.toString())){
            UUID id=UUID.nameUUIDFromBytes((name+"\n"+out).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            result.put("fileName","LINE_BATCH_"+name.substring(11,21)+"_"+id+".jsonl");
        }
        return result;
    }
    static boolean validUrl(String s) { return s.matches("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec"); }
    static boolean keep(JSONObject cfg,String type) {
        return !("sticker".equals(type)&&cfg.optBoolean("ignoreSticker",true) ||
                 "photo".equals(type)&&cfg.optBoolean("ignorePhoto",true) ||
                 "emoji".equals(type)&&cfg.optBoolean("ignoreEmoji",true));
    }
    static JSONObject row(String id,String name,String mid,boolean square,String title,String type,String body,long when,long received) throws JSONException {
        return new JSONObject().put("chatId",id).put("chatName",name).put("chatType",chatType(id,square)).put("messageId",mid)
           .put("isSquare",square).put("sender",sender(title,name)).put("type",type).put("text",body)
           .put("time",time(when)).put("timestamp",when).put("receivedAt",time(received));
    }
    static boolean responseMatches(JSONObject response,JSONObject b) {
        return Boolean.TRUE.equals(response.opt("success"))&&b.optString("fileName").equals(response.optString("fileName"));
    }
}
