package com.rashd.rasvex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Executes shell commands, optionally through su (root).
 */
public class RootShell {

    public static class Result {
        public String output = "";
        public int exitCode = -1;
        public boolean timedOut = false;
        public boolean rootUsed = false;
    }

    private static Boolean rootCached = null;

    public static class RootStatus {
        public final boolean available;
        public final String detail;

        RootStatus(boolean available, String detail) {
            this.available = available;
            this.detail = detail;
        }
    }

    /** Cached check (runs `su -c id` once). May prompt the root manager on first call. */
    public static synchronized boolean isRootAvailable() {
        if (rootCached != null) return rootCached;
        RootStatus s = checkRoot();
        rootCached = s.available;
        return rootCached;
    }

    /** Fresh root check. Intended to be called from a background thread. */
    public static RootStatus checkRoot() {
        Result r = execWithSu("id", 15000);
        String out = r.output == null ? "" : r.output.trim();
        boolean ok = r.exitCode == 0 && out.contains("uid=0");
        if (ok) {
            rootCached = Boolean.TRUE;
            return new RootStatus(true, out);
        }
        // A previous positive cache should not be cleared just because the check timed out.
        if (rootCached == null) rootCached = Boolean.FALSE;
        String detail = out.isEmpty() ? "su not available or permission not granted" : out;
        return new RootStatus(false, detail);
    }

    /** Export Termux's bin dir so root commands can use apktool, aapt2, apksigner, java, python3, zip, etc. */
    private static final String TERMUX_ENV =
            "export PATH=\"/data/data/com.termux/files/usr/bin:$PATH\"; "
                    + "export TERMUX_HOME=\"/data/data/com.termux/files/home\"; "
                    + "which() { command -v \"$@\"; }; ";

    private static Result execWithSu(String command, int timeoutSec) {
        Result r = new Result();
        r.rootUsed = true;
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", TERMUX_ENV + command);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            final int limit = 300000;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                        char[] buf = new char[4096];
                        int n;
                        while ((n = br.read(buf)) != -1) {
                            synchronized (sb) {
                                int remaining = limit - sb.length();
                                if (remaining > 0) sb.append(buf, 0, Math.min(n, remaining));
                            }
                        }
                    } catch (IOException ignored) {
                    }
                }
            }, "rasvex-su-reader");
            reader.setDaemon(true);
            reader.start();

            long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
            while (true) {
                try {
                    r.exitCode = p.exitValue();
                    break;
                } catch (IllegalThreadStateException e) {
                    if (System.currentTimeMillis() > deadline) {
                        r.timedOut = true;
                        r.exitCode = -1;
                        try { p.destroy(); } catch (Exception ignored) { }
                        break;
                    }
                    try { Thread.sleep(40); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        r.exitCode = -1;
                        break;
                    }
                }
            }
            try { reader.join(500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            synchronized (sb) { r.output = sb.toString(); }
        } catch (Exception e) {
            r.output = "Execution error: " + e.getMessage();
            r.exitCode = -1;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Exception ignored) { }
            }
        }
        return r;
    }

    /** Execute a command as root (su) or as the app user (/system/bin/sh). */
    public static Result exec(String command, boolean useRoot, int timeoutSec) {
        if (useRoot) return execWithSu(command, timeoutSec);

        Result r = new Result();
        r.rootUsed = false;
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", command);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            final int limit = 300000;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                        char[] buf = new char[4096];
                        int n;
                        while ((n = br.read(buf)) != -1) {
                            synchronized (sb) {
                                int remaining = limit - sb.length();
                                if (remaining > 0) sb.append(buf, 0, Math.min(n, remaining));
                            }
                        }
                    } catch (IOException ignored) {
                    }
                }
            }, "rasvex-sh-reader");
            reader.setDaemon(true);
            reader.start();

            long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
            while (true) {
                try {
                    r.exitCode = p.exitValue();
                    break;
                } catch (IllegalThreadStateException e) {
                    if (System.currentTimeMillis() > deadline) {
                        r.timedOut = true;
                        r.exitCode = -1;
                        try { p.destroy(); } catch (Exception ignored) { }
                        break;
                    }
                    try { Thread.sleep(40); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        r.exitCode = -1;
                        break;
                    }
                }
            }
            try { reader.join(500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            synchronized (sb) { r.output = sb.toString(); }
        } catch (Exception e) {
            r.output = "Execution error: " + e.getMessage();
            r.exitCode = -1;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Exception ignored) { }
            }
        }
        return r;
    }

    /** Single-quote a string for safe use inside sh. */
    public static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
