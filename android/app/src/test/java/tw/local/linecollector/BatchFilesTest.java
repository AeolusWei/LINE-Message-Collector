package tw.local.linecollector;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import static org.junit.Assert.*;

public class BatchFilesTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 static JSONObject row(String chat,String id,String text)throws Exception{
    return Protocol.row(chat,"Test Room",id,false,"A","text",text,1,2);
 }
 @Test public void rotateAndRetryThenArchive()throws Exception{
    BatchFiles q=new BatchFiles(temp.newFolder());long now=System.currentTimeMillis();
    String first=row("c1","1","繁體中文").toString();
    q.append(first,now);File old=q.rotate(now);assertNotNull(old);assertFalse(q.active.exists());
    q.append(row("c1","2","second").toString(),now);
    assertEquals(2,q.waitingRows());assertEquals(first+"\n",q.payload(old).getString("content"));assertEquals(1,BatchFiles.list(q.pending).size());
    // A reopened queue after a failure sees exactly the same pending name and payload.
    BatchFiles restart=new BatchFiles(q.active.getParentFile());
    assertEquals(old.getName(),BatchFiles.list(restart.pending).get(0).getName());
    restart.acknowledge(old,now);assertTrue(BatchFiles.list(restart.pending).isEmpty());assertEquals(1,restart.waitingRows());
    assertTrue(new File(new File(q.archive,Protocol.day(now)),old.getName()).isFile());
    assertEquals(1,Files.readAllLines(q.active.toPath()).size());
 }
 @Test public void capAndTornTail()throws Exception{
    BatchFiles q=new BatchFiles(temp.newFolder());long now=System.currentTimeMillis();
    String row=row("c1","1","small").toString();
    // Fill without 500 fsyncs, then append must rotate.
    StringBuilder text=new StringBuilder();for(int i=0;i<500;i++)text.append(row).append('\n');
    Files.write(q.active.toPath(),text.toString().getBytes(StandardCharsets.UTF_8));
    q.append(row,now);assertEquals(500,q.payload(BatchFiles.list(q.pending).get(0)).getInt("count"));
    Files.write(q.active.toPath(),"{partial".getBytes(StandardCharsets.UTF_8),StandardOpenOption.APPEND);
    assertEquals(501,q.waitingRows());File f=q.rotate(now);assertEquals(row+"\n",q.payload(f).getString("content"));
    assertNull(q.rotate(now));
 }
 @Test public void filterStableIdAndMime()throws Exception{
    String name="LINE_BATCH_2026-12-25_12345678-1234-1234-1234-123456789012.jsonl";
    String one=row("c1","1234567890123456789","繁體中文\n多行").toString(),two=row("c2","2","private").toString();
    JSONObject b=new JSONObject().put("fileName",name).put("count",2).put("content",one+"\n"+two+"\n");
    JSONObject cfg=Protocol.defaults().put("chatIds",new JSONArray(Arrays.asList("c1")));
    JSONObject f=Protocol.filtered(b,cfg);assertEquals(1,f.getInt("count"));assertEquals(one+"\n",f.getString("content"));
    assertNotEquals(name,f.getString("fileName"));assertEquals(f.getString("fileName"),Protocol.filtered(b,cfg).getString("fileName"));
    assertEquals(f.getString("fileName"),Protocol.filtered(f,cfg).getString("fileName"));
    String mime=new String(MailMime.create("sender@example.com","agent@example.com",f),StandardCharsets.US_ASCII);
    assertTrue(mime.contains("To: agent@example.com\r\n"));assertTrue(mime.contains("filename=\""+f.getString("fileName")+"\""));
    assertTrue(mime.contains(MailMime.b64(one+"\n")));assertFalse(mime.contains("private"));assertFalse(Protocol.validEmail("a@x.com\r\nBcc: z@x.com"));
 }
 @Test public void cleanupOnlyArchive()throws Exception{
    BatchFiles q=new BatchFiles(temp.newFolder());long now=System.currentTimeMillis();
    q.append(row("c1","1","x").toString(),now);File pending=q.rotate(now);
    File old=new File(q.archive,"2026-12-17");assertTrue(old.mkdirs());
    File expired=new File(old,pending.getName());Files.write(expired.toPath(),new byte[]{1});
    File keep=new File(old,"unrelated.txt");Files.write(keep.toPath(),new byte[]{1});
    q.cleanup(0,LocalDate.of(2026,12,25));assertTrue(expired.exists());
    q.cleanup(7,LocalDate.of(2026,12,25));assertFalse(expired.exists());assertTrue(keep.exists());assertTrue(pending.exists());
    assertFalse(BatchFiles.oldDay("2026-12-19",7,LocalDate.of(2026,12,25)));assertFalse(BatchFiles.oldDay("2026-02-31",7,LocalDate.of(2026,12,25)));
 }
}
