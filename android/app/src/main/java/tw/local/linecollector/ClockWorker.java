package tw.local.linecollector;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import org.json.JSONObject;

public final class ClockWorker extends Worker {
    public ClockWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    @NonNull @Override public Result doWork(){
        synchronized(Store.LOCK){
            Store s=new Store(getApplicationContext());
            try{
                JSONObject cfg=s.config();
                if(isStopped())return Result.success();
                return ClockScheduler.fire(s,cfg,getInputData().getLong("due",0))?Result.success():Result.retry();
            }catch(Exception e){
                s.log("[Schedule ERROR] "+e.getClass().getSimpleName());
                return Result.retry();
            }
        }
    }
}
