package online.j2mc.acloud;
import java.io.*;
public class RuntimeTest {
    public static void main(String[] args) throws Exception {
        File root=new File(args[0]);
        System.out.println(new Installer(System.out::println).prepare(root,new File(root,"server"),new FileInputStream("assets/runtime.lock")));
    }
}
