package tw.local.linecollector;

/** Pure decision logic, independent of Android and wall-clock changes. */
final class HealthPolicy {
    private HealthPolicy(){}
    static String decision(boolean enabled,boolean granted,boolean connected,
                           long sinceRequestMs,boolean manual){
        if(!enabled)return "disabled";
        if(!granted)return "permission_missing";
        if(connected)return "connected";
        long cooldown=manual?5000L:30000L;
        if(sinceRequestMs>=0&&sinceRequestMs<cooldown)return "cooldown";
        return "request";
    }
}
