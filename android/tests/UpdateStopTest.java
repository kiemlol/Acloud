package online.j2mc.acloud;

public final class UpdateStopTest {
    private static final String SAVED="[08:04:00 INFO]: Saved the game";
    private static final String STOP="[08:04:01 INFO]: Stopping server";
    private static void test(boolean permitted,int exit,String... log) {
        UpdateStop stop=new UpdateStop();
        for (String line:log) stop.observe(line);
        if (stop.complete(exit)!=permitted) throw new AssertionError(String.join(", ",log));
    }
    public static void main(String[] args) {
        test(true,0,SAVED,STOP);
        test(true,0,"\033[32m"+SAVED+"\033[0m",STOP);
        test(false,0);
        test(false,0,STOP);
        test(false,0,SAVED);
        test(false,0,STOP,SAVED);
        test(false,1,SAVED,STOP);
        test(false,0,"[08:04:00 INFO]: <test> Saved the game",STOP);
        test(false,0,SAVED,STOP,"[08:04:02 ERROR]: Failed to save chunks");
        System.out.println("Update requires a successful save, stop and clean exit");
    }
}
