package tw.local.linecollector;

import org.json.JSONObject;

/** The persisted enabled flag controls collection, periodic work and listener binding. */
final class RuntimeControl {
    private RuntimeControl(){}
    // Caller owns Store.LOCK, and has persisted the supplied configuration.
    static void apply(Store s,JSONObject cfg,boolean explicitlyResumed)throws Exception{
        boolean enabled=cfg.optBoolean("enabled");
        if(!enabled){
            // Stop listener first; even if a scheduler fails, callbacks and workers read enabled=false.
            ListenerHealth.resetCooldown();
            LineListener.unbind(s);
            ListenerHealth.lastResult="disabled";
            HealthWorker.schedule(s.c,false);
            ClockScheduler.stop(s);
            s.status();
            return;
        }
        HealthWorker.schedule(s.c,true);
        ClockScheduler.ensure(s,cfg,explicitlyResumed,false);
        if(explicitlyResumed)ListenerHealth.resetCooldown();
        ListenerHealth.check(s,cfg,explicitlyResumed?"user_resume":"settings_saved",explicitlyResumed);
    }
}
