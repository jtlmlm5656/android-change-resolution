package com.taowen.androidchangeresolution;

/** Edits Android's in-memory property area, never persistent-property storage. */
final class MemoryProperties {
    private final RootShell root;
    private final String resetprop;

    MemoryProperties(RootShell root) throws Exception {
        this.root = root;
        String path = root.require("command -v resetprop || true");
        if (!path.matches("/[A-Za-z0-9_./-]+")) {
            throw new IllegalStateException("Temporary mode control requires resetprop (KernelSU / Magisk). "
                    + "No persistent-property fallback is used.");
        }
        resetprop = RootShell.quote(path);
    }

    String read(String property) throws Exception {
        RootShell.Result result = root.run(resetprop + " " + RootShell.quote(property));
        return readValue(result, property);
    }

    String readStored(String property) throws Exception {
        return readValue(root.run(resetprop + " -P " + RootShell.quote(property)), property);
    }

    private String readValue(RootShell.Result result, String property) {
        if (result.exitCode == 0) return result.output.trim();
        if (result.exitCode == 1 && result.output.trim().equals("resetprop: " + property + " not found")) return null;
        throw new IllegalStateException("Cannot read property " + property + ": " + result.output.trim());
    }

    void write(String property, String value) throws Exception {
        String current = read(property);
        if (value == null ? current == null : value.equals(current)) return;
        String name = RootShell.quote(property);
        root.require(resetprop + (value == null ? " -n --delete " + name
                : " -n " + name + " " + RootShell.quote(value)));
        String actual = read(property);
        if (value == null ? actual != null : !value.equals(actual)) {
            throw new IllegalStateException("Temporary property verification failed: " + property);
        }
    }

    /** Both values are restored if either write fails, including originally absent keys. */
    void writePair(String first, String firstValue, String second, String secondValue) throws Exception {
        String previousFirst = read(first);
        String previousSecond = read(second);
        try {
            write(first, firstValue);
            write(second, secondValue);
        } catch (Exception failure) {
            try {
                write(first, previousFirst);
            } catch (Exception rollback) {
                failure.addSuppressed(rollback);
            }
            try {
                write(second, previousSecond);
            } catch (Exception rollback) {
                failure.addSuppressed(rollback);
            }
            if (failure.getSuppressed().length != 0) {
                throw new IllegalStateException("Temporary mode update and rollback failed. "
                        + "Restore the monitor preference before restarting the display service.", failure);
            }
            throw failure;
        }
    }
}
