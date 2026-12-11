/* Copyright (C) 2026 Copperbench contributors; SPDX-License-Identifier: GPL-3.0-only */
package dev.copperbench.generator;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Keeps the part of a Gradle run that explains its failure: the first compiler errors, or Gradle's own explanation. */
final class GradleFailureOutput {
    private static final int ERROR_LIMIT = 3;
    private static final int DETAIL_LIMIT = 2;
    private static final int EXPLANATION_LIMIT = 6;

    private final List<StringBuilder> errors = new ArrayList<>();
    private final List<String> explanation = new ArrayList<>();
    private int errorCount;
    private boolean explained;
    private boolean explaining;
    private int details = -1;
    private boolean caretSeen;

    /** Reads one output line. A compiler error must be reported through {@link #compileError} after this. */
    synchronized void line(String raw) {
        if (raw == null) return;
        String line = raw.strip();
        if (line.startsWith("* ")) {
            // Only the first failure: later ones of a --continue run usually follow from it.
            explaining = line.equals("* What went wrong:") && !explained;
            explained |= explaining;
        } else if (explaining && !line.isEmpty() && explanation.size() < EXPLANATION_LIMIT)
            explanation.add(line.startsWith("> ") ? line.substring(2).strip() : line);
        compilerDetail(raw, line);
    }

    /** javac prints the source line, a caret, then indented "symbol: …" and "location: …" lines in its own language. */
    private void compilerDetail(String raw, String line) {
        if (details < 0) return;
        if (line.equals("^")) caretSeen = true;
        else if (caretSeen && raw.startsWith("  ") && line.matches("\\S[^:：]*[:：].+") && details < DETAIL_LIMIT) {
            errors.getLast().append(details == 0 ? " (" : "; ").append(line.replaceAll("\\s+", " "));
            details++;
        } else if (caretSeen || line.isEmpty()) endDetails();
    }

    private void endDetails() {
        if (details > 0) errors.getLast().append(')');
        details = -1;
        caretSeen = false;
    }

    /** Records a compiler error that was not reported before. */
    synchronized void compileError(String path, String lineNumber, String message) {
        endDetails();
        errorCount++;
        if (errorCount <= ERROR_LIMIT) {
            errors.add(new StringBuilder(path.startsWith("/") ? path.substring(1) : path).append(':').append(lineNumber)
                    .append(": ").append(message));
            details = 0;
        }
    }

    /** The failure as Gradle reported it, or null when it reported none. */
    synchronized String summary() {
        endDetails();
        if (errors.isEmpty()) return explanation.isEmpty() ? null : String.join("\n", explanation);
        String first = errors.stream().map(StringBuilder::toString).collect(Collectors.joining(";\n"));
        return errorCount > errors.size() ? first + "\n(+" + (errorCount - errors.size()) + " more compile errors)" : first;
    }
}
