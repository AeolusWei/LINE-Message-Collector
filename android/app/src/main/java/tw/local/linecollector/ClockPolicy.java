package tw.local.linecollector;

import java.time.*;
import java.time.zone.ZoneRules;

/** Local wall-clock slots, anchored to midnight, not to previous execution time. */
final class ClockPolicy {
    private ClockPolicy(){}
    static int minutes(int value){return Math.max(15,Math.min(1440,value));}
    static long next(long now,ZoneId zone,int interval){
        int m=minutes(interval);
        LocalDate date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        ZoneRules rules=zone.getRules();
        // Consider all offsets during fall-back, skip nonexistent times during spring-forward.
        // An entire skipped day (date-line change) is also possible.
        for(int day=0;day<4;day++){
            long best=Long.MAX_VALUE;
            LocalDate d=date.plusDays(day);
            for(int slot=0;slot<1440;slot+=m){
                LocalDateTime local=d.atStartOfDay().plusMinutes(slot);
                for(ZoneOffset offset:rules.getValidOffsets(local)){
                    long candidate=local.toInstant(offset).toEpochMilli();
                    if(candidate>now&&candidate<best)best=candidate;
                }
            }
            if(best!=Long.MAX_VALUE)return best;
        }
        throw new IllegalStateException("No local upload slot");
    }
}
