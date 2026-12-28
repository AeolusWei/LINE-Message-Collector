package tw.local.linecollector;

import org.junit.Test;
import static org.junit.Assert.*;

public class HealthPolicyTest {
    @Test public void noRequestWhenDisabledOrUnauthorized(){
        assertEquals("disabled",HealthPolicy.decision(false,true,false,-1,false));
        assertEquals("disabled",HealthPolicy.decision(false,true,false,-1,true));
        assertEquals("permission_missing",HealthPolicy.decision(true,false,false,-1,true));
    }
    @Test public void healthyListenerIsNotRebound(){
        assertEquals("connected",HealthPolicy.decision(true,true,true,-1,false));
        assertEquals("connected",HealthPolicy.decision(true,true,true,-1,true));
    }
    @Test public void coldProcessAndDisconnectedListenerCanRebind(){
        assertEquals("request",HealthPolicy.decision(true,true,false,-1,false));
        assertEquals("request",HealthPolicy.decision(true,true,false,30000,false));
        assertEquals("cooldown",HealthPolicy.decision(true,true,false,29999,false));
    }
    @Test public void manualRequestHasShorterCooldown(){
        assertEquals("cooldown",HealthPolicy.decision(true,true,false,4999,true));
        assertEquals("request",HealthPolicy.decision(true,true,false,5000,true));
    }
}
