import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Preflight entry point only. Keep the loader's resolved arguments, including
 * its expanded classpath, after the single-use Gradle supervisor has exited. */
public final class LiveClientPlan {
    private static void field(DataOutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.writeByte(0);
    }

    public static void main(String[] args) throws IOException {
        String directory = System.getenv("SS_PLAN_DIRECTORY");
        String name = System.getenv("SS_PLAN_NAME");
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(Paths.get(directory, name)))) {
            field(out, new File(".").getCanonicalPath());
            field(out, System.getenv().getOrDefault("MOD_CLASSES", ""));
            field(out, new File(System.getProperty("java.home"), "bin/java").getAbsolutePath());
            for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (!option.equals("-Xbootclasspath/a:" + directory)) field(out, option);
            }
            field(out, "-cp");
            field(out, System.getProperty("java.class.path"));
            field(out, System.getenv("SS_PLAN_MAIN"));
            for (String arg : args) field(out, arg);
        }
    }
}
