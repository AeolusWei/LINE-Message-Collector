package tw.local.linecollector;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONObject;
import java.util.concurrent.TimeUnit;

/** Best-effort 15-minute check, separate from upload settings and network availability. */
public final class HealthWorker extends Worker {
    private static final String NAME="line-listener-health";
    public HealthWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    static void schedule(Context c,boolean enabled){
        WorkManager wm=WorkManager.getInstance(c);
        if(!enabled){wm.cancelUniqueWork(NAME);return;}
        PeriodicWorkRequest work=new PeriodicWorkRequest.Builder(HealthWorker.class,15,TimeUnit.MINUTES).build();
        wm.enqueueUniquePeriodicWork(NAME,ExistingPeriodicWorkPolicy.KEEP,work);
    }
    @NonNull @Override public Result doWork(){
        synchronized(Store.LOCK){
            Store s=new Store(getApplicationContext());
            try{
                JSONObject cfg=s.config();
                if(!cfg.optBoolean("enabled"))return Result.success();
                ListenerHealth.check(s,cfg,"periodic",false);
                ClockScheduler.ensure(s,cfg,false,false);
                s.cleanup(cfg);
                try{s.export(cfg,false);}
                catch(Exception e){s.log("[Health Export WARN] "+e.getClass().getSimpleName());}
                return Result.success();
            }catch(Exception e){
                s.log("[Health ERROR] "+e.getClass().getSimpleName());
                return Result.retry();
            }
        }
    }
}
