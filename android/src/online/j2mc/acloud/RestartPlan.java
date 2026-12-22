package online.j2mc.acloud;

/** A restart is opt-in, consumed once, and requires evidence of a clean save/exit. */
final class RestartPlan {
    private boolean requested;
    synchronized void request(){requested=true;}
    synchronized void cancel(){requested=false;}
    synchronized boolean pending(){return requested;}
    synchronized boolean next(boolean saved){boolean again=requested&&saved;requested=false;return again;}
}
