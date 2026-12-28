package tw.local.linecollector;

import android.content.*;
import org.json.JSONObject;

/** Reconcile on app upgrade or a system wall-clock/time-zone change. */
public final class ClockReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        String action=intent.getAction();
        boolean changed=Intent.ACTION_TIME_CHANGED.equals(action)||Intent.ACTION_TIMEZONE_CHANGED.equals(action);
        boolean upgraded=Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if(!changed&&!upgraded)return;
        PendingResult result=goAsync();
        Context c=context.getApplicationContext();
        Store.IO.execute(()->{
            try{synchronized(Store.LOCK){
                Store s=new Store(c);
                JSONObject cfg=s.config();
                if(cfg.optBoolean("enabled"))HealthWorker.schedule(c,true);
                ClockScheduler.ensure(s,cfg,upgraded&&Protocol.sendingEnabled(cfg),changed);
            }}catch(Exception e){new Store(c).log("[Schedule receiver ERROR] "+e.getClass().getSimpleName());}
            finally{result.finish();}
        });
    }
}
