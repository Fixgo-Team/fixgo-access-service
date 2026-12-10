package co.fixgo.access.integration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Drives the integration stack through the local {@code docker compose}. Output goes to a log file. */
final class ComposeStack {

    private static final String DEFAULT_PROJECT = "fixgo-it";

    private final String project;
    private final Path composeFile;
    private final Path log;
    private final Map<String, String> env;

    ComposeStack(Path composeFile, Path log, Map<String, String> env) {
        this(DEFAULT_PROJECT, composeFile, log, env);
    }

    /** A distinct project name keeps two integration tests from touching each other's containers. */
    ComposeStack(String project, Path composeFile, Path log, Map<String, String> env) {
        this.project = project;
        this.composeFile = composeFile;
        this.log = log;
        this.env = Map.copyOf(env);
    }

    static boolean dockerAvailable() {
        try {
            Process p = new ProcessBuilder("docker", "info").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    /** Builds (if needed) and starts the given services, or all when none is given. */
    void up(Map<String, String> extraEnv, boolean build, String... services) {
        String[] head = build ? new String[] {"up", "-d", "--build"} : new String[] {"up", "-d", "--no-build"};
        run(Duration.ofMinutes(20), extraEnv, concat(head, services));
    }

    void stop(String service) {
        run(Duration.ofMinutes(2), Map.of(), "stop", service);
    }

    void start(String service) {
        run(Duration.ofMinutes(2), Map.of(), "start", service);
    }

    /** Saves a service's container log (for diagnosis after a failed run). */
    void saveLogs(String service, Path target) {
        run(Duration.ofMinutes(1), Map.of(), target, "logs", "--no-color", service);
    }

    void down() {
        // "--profile *": a service under a profile (the Firebase emulator) is not removed by down otherwise.
        run(Duration.ofMinutes(3), Map.of(), "--profile", "*", "down", "-v", "--remove-orphans");
    }

    private void run(Duration timeout, Map<String, String> extraEnv, String... args) {
        run(timeout, extraEnv, log, args);
    }

    private void run(Duration timeout, Map<String, String> extraEnv, Path output, String... args) {
        String[] base = {"docker", "compose", "-p", project, "-f", composeFile.toString()};
        ProcessBuilder pb = new ProcessBuilder(concat(base, args));
        Map<String, String> merged = new HashMap<>(env);
        merged.putAll(extraEnv);
        pb.environment().putAll(merged);
        pb.redirectErrorStream(true);
        pb.redirectOutput(output == log ? ProcessBuilder.Redirect.appendTo(output.toFile())
            : ProcessBuilder.Redirect.to(output.toFile()));
        try {
            Files.createDirectories(output.getParent());
            Process p = pb.start();
            if (!p.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("docker compose timed out: " + String.join(" ", args));
            }
            if (p.exitValue() != 0) {
                throw new IllegalStateException("docker compose failed (" + p.exitValue() + "): "
                    + String.join(" ", args) + ". See " + log);
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot run docker compose", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    private static String[] concat(String[] a, String[] b) {
        String[] out = new String[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
