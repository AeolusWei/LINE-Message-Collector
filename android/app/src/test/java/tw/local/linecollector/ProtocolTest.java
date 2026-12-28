package tw.local.linecollector;
import org.junit.Test;
import org.json.*;
import java.util.*;
import static org.junit.Assert.*;
public class ProtocolTest {
 @Test public void idPrecision() { assertEquals("9223372036854775807",Protocol.messageId(Long.MAX_VALUE));assertEquals("",Protocol.messageId(1.0));assertEquals("",Protocol.messageId("12x")); }
 @Test public void classification(){assertEquals("square",Protocol.chatType("m1",true));assertEquals("group",Protocol.chatType("c1",false));assertEquals("private",Protocol.chatType("u1",false));assertEquals("photo",Protocol.type("A傳送了照片。",false));assertEquals("A",Protocol.sender("Group：A","Group"));}
 @Test public void whitelistAndResponse()throws Exception{
  JSONObject cfg=Protocol.defaults().put("chatIds",new JSONArray(Arrays.asList("c1","c3")));
  assertTrue(Protocol.allowed(cfg,"c1"));assertFalse(Protocol.allowed(cfg,"c2"));
  JSONObject b=new JSONObject().put("fileName","LINE_BATCH_2026-12-23_12345678-1234-1234-1234-123456789012.jsonl");
  assertTrue(Protocol.responseMatches(new JSONObject().put("success",true).put("fileName",b.getString("fileName")),b));
  assertFalse(Protocol.responseMatches(new JSONObject().put("success",true).put("fileName","wrong"),b));
 }
 @Test public void namesAndStopFlag()throws Exception{
  assertEquals("Alice",Protocol.roomName("u1","private","","","Alice","u1"));
  assertEquals("Alice",Protocol.roomName("u1","private","","","","Alice"));
  assertEquals("Alice",Protocol.roomName("u1","private","u1","","Alice",""));
  assertEquals("Group",Protocol.roomName("c1","group","","Group","Alice",""));
  assertEquals("",Protocol.roomName("c1","group","","","Alice",""));
  assertEquals("Alice [私人聊天室]",Protocol.roomLabel("u1",new JSONObject().put("chatName","Alice").put("chatType","private")));
  JSONObject cfg=Protocol.defaults().put("mode","email").put("enabled",true);
  assertTrue(Protocol.sendingEnabled(cfg));cfg.put("enabled",false);assertFalse(Protocol.sendingEnabled(cfg));
  assertEquals("email",Protocol.mode(cfg));cfg.put("enabled",true).put("mode","none");assertFalse(Protocol.sendingEnabled(cfg));
 }
 @Test public void safeErrors(){
    assertEquals("Gmail HTTP 403（確認 API 啟用／OAuth 權限與配額）",SendFailure.describe(SendFailure.http("Gmail",403)));
    assertEquals("IOException",SendFailure.describe(new java.io.IOException("hidden secret")));
 }
 @Test public void safeDefaults()throws Exception{JSONObject c=Protocol.defaults();assertFalse(c.getBoolean("enabled"));assertEquals("none",Protocol.mode(c));assertEquals(0,c.getJSONArray("chatIds").length());assertTrue(Protocol.validUrl("https://script.google.com/macros/s/ABC_1/exec"));assertFalse(Protocol.validUrl("http://script.google.com/macros/s/ABC/exec"));}
}
