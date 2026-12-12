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
        String main = System.getenv("SS_PLAN_MAIN");
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(Paths.get(directory, name)))) {
            field(out, new File(".").getCanonicalPath());
            // Only record the loader's own fields. The rest of the worker
            // environment, including CI credentials, stays out of the plan.
            String mods = System.getenv("MOD_CLASSES");
            if (mods != null && !mods.isEmpty()) field(out, "MOD_CLASSES=" + mods);
            if ("net.minecraftforge.userdev.LaunchTesting".equals(main)) {
                // Forge 1.16.5 resolves these in userdev's client run config.
                for (String key : new String[] {"target", "MC_VERSION", "MCP_VERSION", "MCP_MAPPINGS",
                        "FORGE_GROUP", "FORGE_VERSION", "assetIndex", "assetDirectory", "nativesDirectory"}) {
                    String value = System.getenv(key);
                    if (value != null) field(out, key + "=" + value);
                }
            }
            field(out, "");
            field(out, new File(System.getProperty("java.home"), "bin/java").getAbsolutePath());
            for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (!option.equals("-Xbootclasspath/a:" + directory)) field(out, option);
            }
            field(out, "-cp");
            field(out, System.getProperty("java.class.path"));
            field(out, main);
            for (String arg : args) field(out, arg);
        }
    }
}
