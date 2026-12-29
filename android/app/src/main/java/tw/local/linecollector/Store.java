package tw.local.linecollector;

import android.content.*;
import android.net.Uri;
import android.util.AtomicFile;
import androidx.documentfile.provider.DocumentFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Private authoritative storage; narrowly granted local Documents folder contains readable snapshots. */
final class Store {
    static final Object LOCK=new Object();
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String LOG="(?:LINECollector|LINEDiagnostic)_\\d{4}-\\d{2}-\\d{2}\\.log";
    static final Map<String,Long> seen=new HashMap<>();
    static boolean seenLoaded=false;
    static volatile boolean connected=false;
    static long lastExport=0,lastLine=0,lastSaved=0,lastStatusLog=0;
    static boolean startupLogged=false;
    static final Map<String,Long> counters=new LinkedHashMap<>();
    final Context c;
    final File root,data,logs;
    final BatchFiles queue;
    Store(Context ctx){c=ctx.getApplicationContext();root=c.getFilesDir();data=new File(root,"data");logs=new File(data,"logs");queue=new BatchFiles(data);}
    void mkdir(File f)throws IOException{if(!f.isDirectory()&&!f.mkdirs())throw new IOException("目錄建立失敗");}
    JSONObject read(File f,JSONObject fallback)throws Exception{
        AtomicFile a=new AtomicFile(f);
        try(FileInputStream in=a.openRead()){return new JSONObject(new String(readBytes(in),StandardCharsets.UTF_8));}
        catch(FileNotFoundException e){if(f.exists()||new File(f.getPath()+".bak").exists())throw e;return fallback;}
    }
    static byte[] readBytes(InputStream in)throws IOException{ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)o.write(b,0,n);return o.toByteArray();}
    void write(File f,JSONObject v)throws Exception{
        mkdir(f.getParentFile());AtomicFile a=new AtomicFile(f);FileOutputStream out=null;
        try{out=a.startWrite();out.write((v.toString(2)+"\n").getBytes(StandardCharsets.UTF_8));a.finishWrite(out);}
        catch(Exception e){if(out!=null)a.failWrite(out);throw e;}
    }
    JSONObject config()throws Exception{
        File f=new File(root,"config.json");
        JSONObject cfg=read(f,Protocol.defaults());
        if(cfg.optInt("configVersion")!=2)throw new IOException("不支援的設定版本");
        boolean wasDirect="email".equals(cfg.optString("mode"));
        if(Protocol.removeDirectMail(cfg)){
            write(f,cfg);
            if(wasDirect)log("[Settings] 已切換為本機暫存；請手動設定 GAS。");
        }
        return cfg;
    }
    void config(JSONObject v)throws Exception{write(new File(root,"config.json"),v);}
    JSONObject chats()throws Exception{return read(new File(data,"chatrooms.json"),new JSONObject());}
    JSONObject sendStatus()throws Exception{
        return read(new File(root,"send_status.json"),new JSONObject());
    }
    // A status write failure must not undo an acknowledged batch.
    void sendResult(String mode,String result,String detail,int count){
        try{
            JSONObject v=sendStatus();long now=System.currentTimeMillis();
            v.put("mode",mode).put("result",result).put("detail",detail).put("at",now);
            if("ok".equals(result))v.put("lastSuccess",now).put("lastMode",mode).put("lastCount",count);
            write(new File(root,"send_status.json"),v);
        }catch(Exception e){log("[Send status WARN] "+e.getClass().getSimpleName());}
    }
    static void inc(String k){counters.put(k,counters.getOrDefault(k,0L)+1);}
    void append(File f,String line,boolean sync)throws IOException{
        mkdir(f.getParentFile());
        try(RandomAccessFile a=new RandomAccessFile(f,"rw")){
            // Remove only a torn, unterminated tail left by process death.
            long end=a.length();
            if(end>0){a.seek(end-1);if(a.read()!='\n'){long i=end-1;while(i>=0){a.seek(i);if(a.read()=='\n')break;i--;}a.setLength(i+1);}}
            a.seek(a.length());a.write((line+"\n").getBytes(StandardCharsets.UTF_8));if(sync)a.getFD().sync();
        }
    }
    void log(String line){
        try{append(new File(logs,"LINECollector_"+Protocol.day(System.currentTimeMillis())+".log"),Protocol.time(System.currentTimeMillis())+" "+line.replace('\n',' '),false);}
        catch(Exception ignored){}
    }
    void status(){
        try{
            long now=System.currentTimeMillis();
            File f=new File(root,"status.json");
            if(!startupLogged){
                startupLogged=true;
                try{JSONObject old=read(f,new JSONObject());if(old.length()>0)log("[Previous status] "+old.toString());}catch(Exception ignored){}
                log("[Process] "+Protocol.VERSION+" PID "+android.os.Process.myPid());
                if(android.os.Build.VERSION.SDK_INT>=30){
                    try{
                        android.app.ActivityManager am=(android.app.ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
                        if(am!=null)for(android.app.ApplicationExitInfo x:am.getHistoricalProcessExitReasons(c.getPackageName(),0,5)){
                            String d=x.getDescription();if(d==null)d="未提供";if(d.length()>300)d=d.substring(0,300);
                            log("[Android Exit] "+Protocol.time(x.getTimestamp())+" PID "+x.getPid()+" reason="+x.getReason()+" status="+x.getStatus()+" description="+d);
                        }
                    }catch(Exception ignored){log("[Android Exit] 無法讀取系統紀錄");}
                }
            }
            JSONObject v=new JSONObject().put("version",Protocol.VERSION).put("at",now)
              .put("pid",android.os.Process.myPid()).put("connected",connected).put("lastLine",lastLine).put("lastSaved",lastSaved)
              .put("lastHealthCheck",ListenerHealth.lastCheck).put("lastHealthResult",ListenerHealth.lastResult)
              .put("lastRebindRequest",ListenerHealth.lastRequest).put("lastConnected",ListenerHealth.lastConnected)
              .put("lastDisconnected",ListenerHealth.lastDisconnected).put("stats",new JSONObject(counters));
            write(f,v);
            if(now-lastStatusLog>=300000){log("[Status] "+v.toString());lastStatusLog=now;}
        }catch(Exception ignored){}
    }
    List<String> completeLines(File f)throws IOException{
        if(!f.exists())return Collections.emptyList();
        String s=new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
        int end=s.lastIndexOf('\n');return end<0?Collections.emptyList():Arrays.asList(s.substring(0,end).split("\n",-1));
    }
    void loadSeen()throws Exception{
        if(seenLoaded)return;
        long now=System.currentTimeMillis();
        for(File f:queue.recent(LocalDate.now())){
            for(String l:completeLines(f)){if(l.isEmpty())continue;JSONObject r=new JSONObject(l);
                seen.put(r.getString("chatId")+":"+r.getString("messageId"),now);}
        }
        seenLoaded=true;
    }
    void cleanup(JSONObject cfg){
        queue.cleanup(cfg.optInt("archiveRetentionDays",7),LocalDate.now());
        int days=cfg.optInt("logRetentionDays",7);if(days<=0)return;
        File[] fs=logs.listFiles();if(fs==null)return;
        for(File f:fs)if(f.isFile()&&expired(f.getName(),days))f.delete();
    }
    static boolean expired(String name,int days){
        if(days<=0||!name.matches(LOG))return false;
        try{String s=name.substring(name.length()-14,name.length()-4);return LocalDate.parse(s).isBefore(LocalDate.now().minusDays(days-1));}catch(Exception e){return false;}
    }
    boolean hasFolder(String uri){
        if(uri.isEmpty())return false;
        for(UriPermission p:c.getContentResolver().getPersistedUriPermissions())if(p.getUri().toString().equals(uri)&&p.isReadPermission()&&p.isWritePermission())return true;
        return false;
    }
    /** A missing, revoked or unusable optional destination is never a collection prerequisite. */
    DocumentFile exportFolder(String uri){
        try{
            if(!hasFolder(uri))return null;
            DocumentFile d=DocumentFile.fromTreeUri(c,Uri.parse(uri));
            return d!=null&&d.isDirectory()&&d.canWrite()?d:null;
        }catch(Exception ignored){return null;}
    }
    /** Only own generated files; never read shared snapshots back as authoritative data. */
    void export(JSONObject cfg,boolean force)throws Exception{
        long now=System.currentTimeMillis();
        if(!force&&now-lastExport<300000)return;
        String uri=cfg.optString("folderUri");
        DocumentFile dir=exportFolder(uri);
        if(dir==null){if(force)throw new IOException("資料夾尚未授權或無法寫入");return;}
        DocumentFile ld=dir.findFile("logs");if(ld==null)ld=dir.createDirectory("logs");if(ld==null||!ld.isDirectory())throw new IOException("logs 無法建立");
        File manifestFile=new File(root,"export_state.json");
        JSONObject m=read(manifestFile,new JSONObject());if(!uri.equals(m.optString("uri")))m=new JSONObject().put("uri",uri);
        JSONObject marks=m.optJSONObject("files");if(marks==null){marks=new JSONObject();m.put("files",marks);}
        List<File> list=new ArrayList<>();File chats=new File(data,"chatrooms.json");if(chats.isFile())list.add(chats);
        File[] lf=logs.listFiles(f->f.isFile()&&f.getName().matches(LOG));if(lf!=null)list.addAll(Arrays.asList(lf));
        for(File f:list){
            boolean isLog=f.getParentFile().equals(logs);DocumentFile parent=isLog?ld:dir;
            String name=f.getName(),key=(isLog?"logs/":"")+name,stamp=f.length()+":"+f.lastModified();
            DocumentFile out=parent.findFile(name);
            if(out!=null&&stamp.equals(marks.optString(key))&&!force)continue;
            if(out==null)out=parent.createFile("application/octet-stream",name);
            if(out==null||!out.isFile()||!name.equals(out.getName()))throw new IOException("匯出檔名不符");
            try(InputStream in=new FileInputStream(f);OutputStream os=c.getContentResolver().openOutputStream(out.getUri(),"wt")){
                if(os==null)throw new IOException("無法寫入匯出檔");
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)os.write(buf,0,n);
            }
            marks.put(key,stamp);
        }
        int keep=cfg.optInt("logRetentionDays",7);
        for(DocumentFile f:ld.listFiles())if(f.isFile()&&f.getName()!=null&&expired(f.getName(),keep))f.delete();
        write(manifestFile,m);lastExport=now;
    }
}
