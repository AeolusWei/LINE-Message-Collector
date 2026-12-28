package tw.local.linecollector;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public final class UploadWorker extends Worker {
    private static final Object UPLOAD_LOCK=new Object();
    public UploadWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    static void schedule(Context c,boolean enabled,int mins){
        WorkManager wm=WorkManager.getInstance(c);
        if(!enabled){wm.cancelUniqueWork("line-periodic");wm.cancelUniqueWork("line-start");return;}
        PeriodicWorkRequest p=new PeriodicWorkRequest.Builder(UploadWorker.class,Math.max(15,mins),TimeUnit.MINUTES)
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.MINUTES).build();
        wm.enqueueUniquePeriodicWork("line-periodic",ExistingPeriodicWorkPolicy.UPDATE,p);
        OneTimeWorkRequest first=new OneTimeWorkRequest.Builder(UploadWorker.class).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.MINUTES).build();
        wm.enqueueUniqueWork("line-start",ExistingWorkPolicy.KEEP,first);
    }
    @NonNull @Override public Result doWork(){
        synchronized(UPLOAD_LOCK){
            Store s=new Store(getApplicationContext());
            String mode="none";
            try{
                JSONObject cfg;
                synchronized(Store.LOCK){
                    cfg=s.config();mode=Protocol.mode(cfg);if(!cfg.optBoolean("enabled"))return Result.success();
                    s.cleanup(cfg);try{s.export(cfg,false);}catch(Exception e){s.log("[Export WARN] 無法同步文件夾");}
                    if("none".equals(Protocol.mode(cfg)))return Result.success();
                    s.queue.rotate(System.currentTimeMillis());
                }
                // Only current/pending/archive queues. Legacy daily files are no longer read.
                for(int batchIndex=0;batchIndex<6&&!isStopped();batchIndex++){
                    JSONObject original,pending;File queued;
                    synchronized(Store.LOCK){
                        cfg=s.config();mode=Protocol.mode(cfg);
                        if(!Protocol.sendingEnabled(cfg)||isStopped())return Result.success();
                        if("gas".equals(mode)&&(!Protocol.validUrl(cfg.optString("url"))||cfg.optString("token").length()<32)||
                           "email".equals(mode)&&(!Protocol.validEmail(cfg.optString("emailSender"))||!Protocol.validEmail(cfg.optString("emailRecipient")))){
                            s.sendResult(mode,"error","傳送設定不完整",0);s.log("[Send ERROR] "+mode+" 設定不完整");return Result.success();
                        }
                        java.util.List<File> ready=BatchFiles.list(s.queue.pending);
                        if(ready.isEmpty())return Result.success();
                        queued=ready.get(0);original=s.queue.payload(queued);
                        pending=Protocol.filtered(original,cfg);
                        // At this point this batch is in flight. A stop cancels future work,
                        // not a request already in progress.
                        if(isStopped())return Result.success();
                    }
                    int count=pending.getInt("count");JSONObject response=null;
                    if(count>0){
                        if("gas".equals(mode)){
                            response=send(cfg,pending);
                            if(!Protocol.responseMatches(response,pending))throw new SendFailure("GAS 未確認批次");
                        }else response=GmailTransport.send(s.c,cfg,pending);
                    }
                    synchronized(Store.LOCK){
                        s.queue.acknowledge(queued,System.currentTimeMillis());
                        if(count>0){
                            Store.counters.put("uploaded",Store.counters.getOrDefault("uploaded",0L)+count);
                            s.sendResult(mode,"ok","",count);
                            s.log(("email".equals(mode)?"[Email OK] ":"[Upload OK] ")+count+" 則 batch="+pending.getString("fileName")+
                                ("gas".equals(mode)?" duplicate="+response.optBoolean("duplicate"):""));
                        }else s.log("[Send skip] 批次已無符合白名單的訊息");
                        if(count<original.getInt("count"))s.log("[Send skip] 移除不再勾選的訊息 "+(original.getInt("count")-count)+" 則");
                        s.status();
                    }
                }
                return isStopped()?Result.success():Result.retry();
            }catch(GmailTransport.AuthorizationNeeded e){
                synchronized(Store.LOCK){
                    s.sendResult(mode,"auth","需要重新授權 Gmail",0);
                    s.log("[Email AUTH] 需要開啟設定重新授權 Gmail，保留待傳檔案");
                }
                return Result.retry();
            }catch(Exception e){
                synchronized(Store.LOCK){
                    String detail=SendFailure.describe(e);
                    s.sendResult(mode,"error",detail,0);
                    s.log("[Send ERROR] "+mode+" "+detail+"，保留待傳狀態");
                }
                return Result.retry();
            }finally{
                synchronized(Store.LOCK){try{if(s.config().optBoolean("enabled"))s.export(s.config(),false);}catch(Exception ignored){}}
            }
        }
    }
    static JSONObject send(JSONObject cfg,JSONObject b)throws Exception{
        JSONObject req=new JSONObject().put("token",cfg.getString("token")).put("fileName",b.getString("fileName")).put("content",b.getString("content"));
        URL url=new URL(cfg.getString("url"));if(!Protocol.validUrl(url.toString()))throw new IOException("invalid endpoint");
        byte[] data=req.toString().getBytes(StandardCharsets.UTF_8);
        boolean post=true;
        for(int i=0;i<4;i++){
            HttpURLConnection h=(HttpURLConnection)url.openConnection();
            try{
                h.setInstanceFollowRedirects(false);h.setConnectTimeout(20000);h.setReadTimeout(30000);
                h.setRequestMethod(post?"POST":"GET");
                if(post){h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json; charset=UTF-8");h.setFixedLengthStreamingMode(data.length);
                    try(OutputStream o=h.getOutputStream()){o.write(data);}}
                int code=h.getResponseCode();
                if(code==301||code==302||code==303){
                    String location=h.getHeaderField("Location");if(location==null)throw new IOException("missing redirect");
                    URL next=new URL(url,location);
                    if(!"https".equals(next.getProtocol())||!"script.googleusercontent.com".equalsIgnoreCase(next.getHost()))throw new IOException("unexpected redirect");
                    url=next;post=false;continue;
                }
                if(code!=200)throw SendFailure.http("GAS",code);
                try(InputStream in=h.getInputStream()){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>65536)throw new IOException("response too large");}
                    return new JSONObject(out.toString("UTF-8"));
                }
            }finally{h.disconnect();}
        }
        throw new IOException("redirect limit");
    }
}
