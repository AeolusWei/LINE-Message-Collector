package tw.local.linecollector;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import org.json.JSONObject;

/** Rebind attempts are not proof of connection. Only listener callbacks set connected=true. */
final class ListenerHealth {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static Runnable delayed;
    // Accessed under Store.LOCK; elapsed time for throttling, wall clock only for logs/UI.
    static long lastCheck=0,lastRequest=0,lastConnected=0,lastDisconnected=0;
    private static long lastRequestElapsed=-1;
    private static boolean requestAccepted=false;
    static String lastResult="not_checked";
    private ListenerHealth(){}

    static ComponentName component(Context c){return new ComponentName(c,LineListener.class);}
    static boolean granted(Context c){
        ComponentName me=component(c);
        if(Build.VERSION.SDK_INT>=27){
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(nm!=null)return nm.isNotificationListenerAccessGranted(me);
        }
        String all=Settings.Secure.getString(c.getContentResolver(),"enabled_notification_listeners");
        if(all!=null)for(String v:all.split(":"))if(me.equals(ComponentName.unflattenFromString(v)))return true;
        return false;
    }
    // Caller owns Store.LOCK and has read current persisted configuration.
    static String check(Store s,JSONObject cfg,String source,boolean manual){
        lastCheck=System.currentTimeMillis();
        long elapsed=SystemClock.elapsedRealtime();
        long since=lastRequestElapsed<0?-1:elapsed-lastRequestElapsed;
        boolean enabled=cfg.optBoolean("enabled"),permission=granted(s.c);
        String result=HealthPolicy.decision(enabled,permission,Store.connected,since,manual);
        if("request".equals(result)){
            lastRequestElapsed=elapsed;lastRequest=System.currentTimeMillis();requestAccepted=false;
            Store.inc("rebindAttempts");
            try{
                NotificationListenerService.requestRebind(component(s.c));
                requestAccepted=true;result="rebind_requested"; // onListenerConnected is the only confirmation
            }catch(Exception e){
                result="rebind_error:"+e.getClass().getSimpleName();
                Store.inc("rebindErrors");
            }
        }
        lastResult=result;
        s.log("[Health] source="+source+" pid="+android.os.Process.myPid()+" enabled="+enabled+
            " granted="+permission+" connected="+Store.connected+" result="+result);
        s.status();
        return result;
    }
    static void checkAsync(Context ctx,String source,boolean manual){
        Context c=ctx.getApplicationContext();
        Store.IO.execute(()->{synchronized(Store.LOCK){
            Store s=new Store(c);
            try{check(s,s.config(),source,manual);}
            catch(Exception e){s.log("[Health ERROR] source="+source+" "+e.getClass().getSimpleName());}
        }});
    }
    // Callbacks run on the main thread. This delayed work belongs to the process,
    // NOT the Service instance, so onDestroy does not cancel recovery.
    static synchronized void cancelDelayed(){
        if(delayed!=null)MAIN.removeCallbacks(delayed);
        delayed=null;
    }
    static synchronized void afterDisconnect(Context ctx){
        cancelDelayed();
        Context c=ctx.getApplicationContext();
        delayed=()->checkAsync(c,"listener_disconnected",false);
        MAIN.postDelayed(delayed,10000L);
    }
    // Allow a deliberate resume immediately, even if stopped shortly after a rebind.
    static void resetCooldown(){lastRequestElapsed=-1;lastRequest=0;requestAccepted=false;}
    static String display(boolean enabled,boolean permission,long now){
        if(!enabled)return "已停止（等待手動啟用）";
        if(!permission)return "未授權";
        if(Store.connected)return "已連線";
        if(lastRequest>0&&now-lastRequest>=0&&now-lastRequest<30000L&&
           requestAccepted)return "重連請求已送出／等待系統回呼";
        return "尚未連線／等待下次檢查";
    }
}
