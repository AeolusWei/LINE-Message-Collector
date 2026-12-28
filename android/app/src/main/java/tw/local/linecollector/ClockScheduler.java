package tw.local.linecollector;

import androidx.work.*;
import org.json.JSONObject;
import java.io.File;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

/**
 * A durable one-shot per wall-clock slot, plus one independent upload/retry job.
 * A late clock dispatch coalesces missed slots into one upload and plans the next
 * future slot, never replaying historical slots or adding interval to completion.
 * Called off the UI thread under Store.LOCK; WorkManager's task executor is independent.
 */
final class ClockScheduler {
    private ClockScheduler(){}
    static final String CLOCK_TAG="line-clock-v1", SEND="line-send-v1";
    private static File file(Store s){return new File(s.root,"clock.json");}
    static JSONObject state(Store s)throws Exception{return s.read(file(s),new JSONObject());}
    static long due(Store s)throws Exception{return state(s).optLong("due");}

    private static void cancelLegacy(WorkManager wm){
        wm.cancelUniqueWork("line-periodic");wm.cancelUniqueWork("line-start");
    }
    private static void cancel(Store s,WorkManager wm)throws Exception{
        wm.cancelAllWorkByTag(CLOCK_TAG).getResult().get();
        wm.cancelUniqueWork(SEND).getResult().get();
        cancelLegacy(wm);
        if(due(s)!=0)s.write(file(s),new JSONObject());
    }
    static void stop(Store s)throws Exception{cancel(s,WorkManager.getInstance(s.c));}
    private static void enqueue(WorkManager wm,long due)throws Exception{
        OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(ClockWorker.class)
            .setInputData(new Data.Builder().putLong("due",due).build())
            .setInitialDelay(Math.max(0,due-System.currentTimeMillis()),TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.MINUTES)
            .addTag(CLOCK_TAG).build();
        wm.enqueueUniqueWork(CLOCK_TAG+"-"+due,ExistingWorkPolicy.KEEP,request).getResult().get();
    }
    private static void send(WorkManager wm)throws Exception{
        OneTimeWorkRequest work=new OneTimeWorkRequest.Builder(UploadWorker.class)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.MINUTES).build();
        wm.enqueueUniqueWork(SEND,ExistingWorkPolicy.KEEP,work).getResult().get();
    }
    private static void plan(Store s,long now,int minutes,String zone,WorkManager wm)throws Exception{
        long due=ClockPolicy.next(now,ZoneId.of(zone),minutes);
        s.write(file(s),new JSONObject().put("due",due).put("minutes",minutes).put("zone",zone));
        enqueue(wm,due);
        s.log("[Schedule] next="+Protocol.time(due)+" interval="+minutes+" min");
    }
    /** Ensure a pending slot exists; preserve overdue work until it dispatches. */
    static void ensure(Store s,JSONObject cfg,boolean immediate,boolean clockChanged)throws Exception{
        WorkManager wm=WorkManager.getInstance(s.c);
        if(!Protocol.sendingEnabled(cfg)){
            if(due(s)!=0)cancel(s,wm);else {cancelLegacy(wm);wm.cancelUniqueWork(SEND);}
            return;
        }
        JSONObject old=state(s);
        int minutes=ClockPolicy.minutes(cfg.optInt("uploadMinutes",60));
        String zone=ZoneId.systemDefault().getId();
        long due=old.optLong("due"),now=System.currentTimeMillis();
        boolean changed=due<=0||minutes!=old.optInt("minutes")||!zone.equals(old.optString("zone"))||clockChanged;
        if(changed){
            wm.cancelAllWorkByTag(CLOCK_TAG).getResult().get();
            cancelLegacy(wm);
            // A time-zone or manual clock change resets future targets, not queued messages.
            // If the old target was already missed, flush once before shifting to the new clock.
            if(clockChanged&&due>0&&due<=now)immediate=true;
            plan(s,now,minutes,zone,wm);
        }else enqueue(wm,due); // KEEP existing pending/running work; repair after a crash.
        if(immediate)send(wm);
    }
    static boolean fire(Store s,JSONObject cfg,long due)throws Exception{
        if(!Protocol.sendingEnabled(cfg))return true;
        JSONObject old=state(s);
        int minutes=ClockPolicy.minutes(cfg.optInt("uploadMinutes",60));
        String zone=ZoneId.systemDefault().getId();
        long now=System.currentTimeMillis();
        if(old.optLong("due")!=due||old.optInt("minutes")!=minutes||!zone.equals(old.optString("zone"))){
            ensure(s,cfg,false,false);return true;
        }
        if(now<due)return false; // scheduler/system clock moved backwards; retry instead of sending early.
        WorkManager wm=WorkManager.getInstance(s.c);
        send(wm); // KEEP an existing retry/upload; queue is already durable.
        plan(s,now,minutes,zone,wm);
        return true;
    }
}
