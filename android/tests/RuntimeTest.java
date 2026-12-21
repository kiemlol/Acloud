package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;

public class RuntimeTest {
    public static void main(String[] args) throws Exception {
        File root=new File(args[0]);
        File home=new Installer(System.out::println).prepare(root,new File(root,"server"),new FileInputStream("assets/runtime.lock"));
        Installer.checkPolicies(home,false);
        // Reproduce the five truncated 0.3.1 paths in an isolated copy.
        Path fixture=Files.createTempDirectory(root.toPath(),"legacy-");
        String[] original={"unlimited/default_US_export.policy","unlimited/default_local.policy",
            "limited/default_US_export.policy","limited/default_local.policy","limited/exempt_local.policy"};
        String[] truncated={"unlimited/default_US_e","unlimited/default_loca",
            "limited/default_US_exp","limited/default_local.","limited/exempt_local.p"};
        String policy="conf/security/policy/";
        for (int i=0;i<original.length;i++) {
            Path path=fixture.resolve(policy+truncated[i]);
            Files.createDirectories(path.getParent());
            Files.copy(home.toPath().resolve(policy+original[i]),path);
        }
        Installer.checkPolicies(fixture.toFile(),true);
        Installer.checkPolicies(fixture.toFile(),true);
        for (String file:original) {
            if (!Files.isRegularFile(fixture.resolve(policy+file))) throw new AssertionError(file);
        }
        Files.delete(fixture.resolve(policy+original[1]));
        Files.write(fixture.resolve(policy+truncated[1]),new byte[]{0});
        try {
            Installer.checkPolicies(fixture.toFile(),true);
            throw new AssertionError("Corrupted policy accepted");
        } catch (IOException expected) {
            if (Files.exists(fixture.resolve(policy+original[1]))) throw new AssertionError("Corrupted policy restored");
        }
        System.out.println("Runtime extraction, verified policy migration and corrupt file rejection OK");
    }
}
