package com.taowen.androidchangeresolution;

import java.util.LinkedHashMap;
import java.util.Map;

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

    private String readValue(RootShell.Result result, String property) {
        if (result.exitCode == 0) return result.output.trim();
        if (result.exitCode == 1 && (result.output.trim().isEmpty()
                || result.output.trim().equals("resetprop: " + property + " not found"))) return null;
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

    /** Shared transaction for any property profile; absent keys remain absent on rollback. */
    Map<String, String> update(Map<String, String> values) throws Exception {
        Map<String, String> previous = new LinkedHashMap<>();
        for (String key : values.keySet()) previous.put(key, read(key));
        try {
            for (Map.Entry<String, String> entry : values.entrySet()) write(entry.getKey(), entry.getValue());
        } catch (Exception failure) {
            for (Map.Entry<String, String> entry : previous.entrySet()) {
                try { write(entry.getKey(), entry.getValue()); }
                catch (Exception rollback) { failure.addSuppressed(rollback); }
            }
            if (failure.getSuppressed().length != 0) {
                throw new IllegalStateException("Property update and rollback failed. Restore before applying the mode.", failure);
            }
            throw failure;
        }
        return previous;
    }
}
