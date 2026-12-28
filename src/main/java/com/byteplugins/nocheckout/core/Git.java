package com.byteplugins.nocheckout.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Local git commands with exact bytes in and out. Nothing here talks to a server. */
public final class Git {
    private final String executable;
    private final Path root;

    public record Result(int exit, byte[] out, String err) {
        public String text() {
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    public Git(String executable, Path root) {
        this.executable = executable;
        this.root = root;
    }

    public Result run(byte[] in, Map<String, String> env, String... args) throws GitException {
        List<String> command = new ArrayList<>(List.of(executable, "-C", root.toString()));
        command.addAll(List.of(args));
        ProcessBuilder b = new ProcessBuilder(command);
        // Left over from whatever started the IDE, these would point git at another repository or index.
        b.environment().keySet().removeAll(List.of("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_PREFIX", "GIT_OBJECT_DIRECTORY"));
        b.environment().put("GIT_TERMINAL_PROMPT", "0");
        b.environment().putAll(env);
        Process p;
        try {
            p = b.start();
        } catch (IOException e) {
            throw new GitException("git could not be started: " + e.getMessage(), e);
        }
        CompletableFuture<byte[]> err = CompletableFuture.supplyAsync(() -> all(p.getErrorStream()));
        CompletableFuture<Void> fed = CompletableFuture.runAsync(() -> {
            try (OutputStream o = p.getOutputStream()) {
                o.write(in);
            } catch (IOException e) {
                // git ended without reading everything; its exit code tells.
            }
        });
        try {
            byte[] out = all(p.getInputStream());
            int exit = p.waitFor();
            fed.join();
            return new Result(exit, out, new String(err.join(), StandardCharsets.UTF_8).strip());
        } catch (InterruptedException e) {
            p.destroy();
            Thread.currentThread().interrupt();
            throw new GitException("interrupted", e);
        } catch (UncheckedIOException | CompletionException e) {
            p.destroy();
            throw new GitException("git " + args[0] + ": " + e.getMessage(), e);
        }
    }

    public Result run(String... args) throws GitException {
        return run(new byte[0], Map.of(), args);
    }

    /** The output of a command that has to succeed, without the last line break. */
    public String text(String... args) throws GitException {
        return checked(run(args), args).text().stripTrailing();
    }

    static Result checked(Result r, String... args) throws GitException {
        if (r.exit() != 0) throw new GitException(r.err().isEmpty() ? "git " + String.join(" ", args) + " failed with " + r.exit() : r.err());
        return r;
    }

    public byte[] blob(String id) throws GitException {
        return checked(run("cat-file", "blob", id), "cat-file", "blob", id).out();
    }

    private static byte[] all(InputStream in) {
        try (in) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
