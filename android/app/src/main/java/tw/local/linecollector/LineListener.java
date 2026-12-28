package tw.local.linecollector;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.*;
import org.json.*;
import java.io.File;
import java.util.*;
import android.util.Log;

public final class LineListener extends NotificationListenerService {
    private static volatile LineListener live;
    // Caller has already persisted enabled=false and holds Store.LOCK.
    static void unbind(Store s){
        ListenerHealth.cancelDelayed();
        try{
            LineListener listener=live;
            if(Build.VERSION.SDK_INT>=34)NotificationListenerService.requestUnbind(ListenerHealth.component(s.c));
            else if(listener!=null&&Store.connected)listener.requestUnbind();
            Store.connected=false;
            s.log("[Listener] 已要求解除綁定（使用者停用）");
        }catch(Exception e){s.log("[Listener Unbind WARN] "+e.getClass().getSimpleName());}
    }
    @Override public void onListenerConnected(){
        super.onListenerConnected();
        live=this;Store.connected=true;
        ListenerHealth.cancelDelayed();
        Store.IO.execute(()->{synchronized(Store.LOCK){
            Store s=new Store(this);
            try{
                JSONObject cfg=s.config();
                if(!cfg.optBoolean("enabled")){
                    // Android may still bind after boot, update or permission changes.
                    // The persisted stop flag always wins; never start background jobs.
                    RuntimeControl.apply(s,cfg,false);
                    return;
                }
                ListenerHealth.lastConnected=System.currentTimeMillis();
                s.log("[Listener] 已連線");s.status();
                HealthWorker.schedule(s.c,true);
                ClockScheduler.ensure(s,cfg,false,false);
            }catch(Exception e){s.log("[Listener Config ERROR] "+e.getClass().getSimpleName());unbind(s);}
        }});
    }
    private void disconnected(String event){
        if(live==this){live=null;Store.connected=false;}
        Store.IO.execute(()->{synchronized(Store.LOCK){
            Store s=new Store(this);ListenerHealth.lastDisconnected=System.currentTimeMillis();
            s.log("[Listener] "+event);s.status();
            try{
                if(s.config().optBoolean("enabled")&&!Store.connected)ListenerHealth.afterDisconnect(s.c);
            }catch(Exception ignored){}
        }});
    }
    @Override public void onListenerDisconnected(){
        super.onListenerDisconnected();disconnected("已斷線");
    }
    @Override public void onDestroy(){
        disconnected("Service destroyed");super.onDestroy();
    }
    @Override public void onNotificationPosted(StatusBarNotification sbn){
        if(sbn==null||!"jp.naver.line.android".equals(sbn.getPackageName()))return;
        try{
            Notification n=sbn.getNotification();
            if(n==null)return;
            final Bundle extras=n.extras==null?null:new Bundle(n.extras);
            final long at=System.currentTimeMillis(),when=n.when>0?n.when:at;
            final int notificationId=sbn.getId(),flags=n.flags;
            final String category=n.category;
            PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
            KeyguardManager km=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
            final Boolean screen=pm==null?null:pm.isInteractive(), locked=km==null?null:km.isKeyguardLocked();
            Store.IO.execute(()->process(extras,at,when,notificationId,flags,category,screen,locked));
        }catch(Exception e){Log.w("LINECollector","Notification snapshot failed");}
    }
    static Object value(Bundle e,String k){return e==null?null:e.get(k);}
    static String extra(Bundle e,String k){return Protocol.str(value(e,k));}
    static Object limited(Bundle e,String k,int max){
        try{Object o=value(e,k);if(o==null)return JSONObject.NULL;String s=o.toString();return s.substring(0,Math.min(s.length(),max));}
        catch(Exception x){return JSONObject.NULL;}
    }
    static JSONObject diagnostic(Bundle e,long at,long when,int nid,int flags,String category,Boolean screen,Boolean locked,String result,boolean isNew)throws Exception{
        JSONArray keys=new JSONArray();if(e!=null)for(String k:new TreeSet<>(e.keySet())){if(keys.length()>=100)break;keys.put(k);}
        Object messages=value(e,"android.messages");int count=messages instanceof Object[]?((Object[])messages).length:0;
        return new JSONObject().put("at",Protocol.time(at)).put("receivedAtMs",at).put("notificationWhen",when)
            .put("screenInteractive",screen==null?JSONObject.NULL:screen).put("keyguardLocked",locked==null?JSONObject.NULL:locked)
            .put("notificationId",nid).put("flags",flags).put("category",category==null?JSONObject.NULL:category)
            .put("groupSummary",(flags&Notification.FLAG_GROUP_SUMMARY)!=0).put("hasExtras",e!=null).put("extrasKeys",keys)
            .put("chatId",limited(e,"line.chat.id",256)).put("chatIdFormatValid",Protocol.validId(extra(e,"line.chat.id")))
            .put("messageId",Protocol.messageId(value(e,"line.message.id"))).put("messageIdPresent",value(e,"line.message.id")!=null)
            .put("title",limited(e,"android.title",160)).put("subText",limited(e,"android.subText",160))
            .put("conversationTitle",limited(e,"android.conversationTitle",160)).put("template",limited(e,"android.template",120))
            .put("messageArrayCount",count).put("hasText",value(e,"android.text")!=null).put("hasBigText",value(e,"android.bigText")!=null)
            .put("newChat",isNew).put("result",result);
    }
    void process(Bundle e,long at,long when,int nid,int flags,String cat,Boolean screen,Boolean locked){
        synchronized(Store.LOCK){
            Store s=new Store(this);JSONObject cfg;
            try{cfg=s.config();}catch(Exception x){s.log("[Config ERROR] 無法讀取設定");return;}
            if(!cfg.optBoolean("enabled"))return;
            Store.inc("received");Store.lastLine=at;
            String result="error";boolean isNew=false;
            try{
                if(e==null){result="noExtras";Store.inc("ignored");Store.inc(result);return;}
                String id=extra(e,"line.chat.id");
                if(id.isEmpty()){result="noChatId";Store.inc("ignored");Store.inc(result);return;}
                if(!Protocol.validId(id)){result="invalidChatId";Store.inc("ignored");Store.inc(result);return;}
                boolean square="true".equals(extra(e,"line.square.notification"));
                String type=Protocol.chatType(id,square);
                JSONObject chats=s.chats(),old=chats.optJSONObject(id);
                String name=Protocol.roomName(id,type,extra(e,"android.conversationTitle"),extra(e,"android.subText"),extra(e,"android.title"),old==null?"":old.optString("chatName"));
                if(old==null||!name.equals(old.optString("chatName"))||!type.equals(old.optString("chatType"))){
                    JSONObject chat=new JSONObject().put("chatId",id).put("chatName",name).put("chatType",type).put("isSquare",square)
                        .put("firstSeen",old==null?Protocol.time(at):old.optString("firstSeen",Protocol.time(at))).put("updatedAt",Protocol.time(at));
                    chats.put(id,chat);s.write(new File(s.data,"chatrooms.json"),chats);
                    isNew=old==null;if(isNew)Store.inc("newChat");s.log("[聊天室] "+(isNew?"新增":"更新")+" "+type);
                }
                if(!Protocol.ids(cfg.optJSONArray("chatIds")).contains(id)){result="otherChat";Store.inc(result);return;}
                String mid=Protocol.messageId(value(e,"line.message.id"));
                if(mid.isEmpty()){result="noMessageId";Store.inc("ignored");Store.inc(result);return;}
                s.loadSeen();Store.seen.entrySet().removeIf(x->at-x.getValue()>172800000L);
                String key=id+":"+mid;
                if(Store.seen.containsKey(key)){result="duplicate";Store.inc(result);return;}
                String body=Protocol.first(extra(e,"android.bigText"),extra(e,"android.text"));
                String kind=Protocol.type(body,!extra(e,"line.sticker.id").isEmpty());
                if(body.trim().isEmpty()||!Protocol.keep(cfg,kind)){
                    Store.seen.put(key,at);Store.inc("ignored");result=body.trim().isEmpty()?"emptyText":"ignoredType:"+kind;
                    Store.inc(body.trim().isEmpty()?"emptyText":"ignoredType");return;
                }
                JSONObject row=Protocol.row(id,name,mid,square,extra(e,"android.title"),kind,body,when,at);
                s.queue.append(row.toString(),at);
                Store.seen.put(key,at);Store.inc("saved");Store.lastSaved=at;result="saved";
            }catch(Exception x){Store.inc("error");s.log("[通知 ERROR] "+x.getClass().getSimpleName());}
            finally{
                if(cfg.optBoolean("diagnosticEnabled"))try{
                    JSONObject d=diagnostic(e,at,when,nid,flags,cat,screen,locked,result,isNew);
                    s.append(new File(s.logs,"LINEDiagnostic_"+Protocol.day(at)+".log"),d.toString(),false);Store.inc("diagWritten");
                }catch(Exception x){Store.inc("diagError");}
                s.status();
                if(System.currentTimeMillis()-Store.lastExport>=300000){
                    try{s.cleanup(cfg);s.export(cfg,false);}catch(Exception x){s.log("[Export WARN] 無法同步文件夾");Store.lastExport=System.currentTimeMillis();}
                }
            }
        }
    }
}
