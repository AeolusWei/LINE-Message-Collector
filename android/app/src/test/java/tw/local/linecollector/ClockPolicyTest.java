package tw.local.linecollector;

import org.junit.Test;
import java.time.*;
import static org.junit.Assert.*;

public class ClockPolicyTest {
    private static final ZoneId TAIPEI=ZoneId.of("Asia/Taipei");
    private static long t(String local,ZoneId zone){return LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli();}
    private static void next(String now,int minutes,String expected){
        assertEquals(t(expected,TAIPEI),ClockPolicy.next(t(now,TAIPEI),TAIPEI,minutes));
    }
    @Test public void noDriftAfterDelay(){
        next("2026-12-29T12:00:00",120,"2026-12-29T14:00:00");
        next("2026-12-29T14:10:00",120,"2026-12-29T16:00:00");
        next("2026-12-29T16:15:35",120,"2026-12-29T18:00:00");
        next("2026-12-29T14:12:55",15,"2026-12-29T14:15:00");
    }
    @Test public void midnightAndMissedSlots(){
        next("2026-12-29T23:58:00",15,"2026-12-30T00:00:00");
        next("2026-12-29T22:00:00",120,"2026-12-30T00:00:00");
        next("2026-12-30T06:42:00",120,"2026-12-30T08:00:00");
        next("2026-12-29T12:05:00",1440,"2026-12-30T00:00:00");
        next("2026-12-29T23:40:00",100,"2026-12-30T00:00:00");
        next("2026-12-29T12:20:00",100,"2026-12-29T13:20:00");
    }
    @Test public void minuteBounds(){
        assertEquals(15,ClockPolicy.minutes(1));assertEquals(1440,ClockPolicy.minutes(2500));
        next("2026-12-29T12:00:00",1,"2026-12-29T12:15:00");
    }
    @Test public void zoneAndDaylightSaving(){
        ZoneId ny=ZoneId.of("America/New_York");
        // Spring-forward skips nonexistent 02:00, chooses 03:00.
        assertEquals(t("2026-03-08T03:00:00",ny),ClockPolicy.next(t("2026-03-08T01:58:00",ny),ny,60));
        // Fall-back includes the later offset's 01:00 slot.
        long first=ZonedDateTime.of(LocalDateTime.parse("2026-11-01T01:40:00"),ny).withEarlierOffsetAtOverlap().toInstant().toEpochMilli();
        long later=ZonedDateTime.of(LocalDateTime.parse("2026-11-01T01:00:00"),ny).withLaterOffsetAtOverlap().toInstant().toEpochMilli();
        assertEquals(later,ClockPolicy.next(first,ny,60));
        long now=t("2026-12-29T12:10:00",TAIPEI);
        ZoneId india=ZoneId.of("Asia/Kolkata");
        assertEquals(t("2026-12-29T10:00:00",india),ClockPolicy.next(now,india,60));
    }
}
