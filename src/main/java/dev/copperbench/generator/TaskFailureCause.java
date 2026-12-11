/* Copyright (C) 2026 Copperbench contributors; SPDX-License-Identifier: GPL-3.0-only */
package dev.copperbench.generator;

import com.google.gson.JsonObject;
import dev.copperbench.automation.audit.SensitiveDataRedactor;
import dev.copperbench.core.application.WorkspaceTaskGateway.GenerationPreparationException;
import freemarker.core.ParseException;
import freemarker.template.TemplateException;
import freemarker.template.TemplateNotFoundException;
import net.mcreator.workspace.elements.ModElement;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Why a task failed, reduced to what a caller may see: the element, the generator template and the first lines of the
 * root error. The full stack trace stays in the application log.
 *
 * @param elementName  the element whose sources failed, or null when the failure is not tied to one element
 * @param elementType  its type as the generator names it, or null
 * @param template     the generator template that failed, or null
 * @param templateLine the failing line of that template, or null
 * @param text         the sanitized error; never blank
 */
record TaskFailureCause(String elementName, String elementType, String template, Integer templateLine, String text) {
    private static final int TEXT_LIMIT = 600;
    private static final int NAME_LIMIT = 128;
    private static final int LINE_LIMIT = 4;
    private static final int DEPTH_LIMIT = 24;
    /** FreeMarker separates the error from its tips and its template stack with a dashed rule. */
    private static final Pattern TEMPLATE_RULE = Pattern.compile("(?m)^-{4,}\\s*$");
    /** The stable code some Core exceptions start with is already the diagnostic's code. */
    private static final Pattern CODE_PREFIX = Pattern.compile("^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+:\\s*");
    private static final Pattern URL_USER = Pattern.compile("(?<=://)[^\\s/@]+@");
    private static final Pattern AUTHORIZATION = Pattern.compile("(?i)(authorization\\b[\"']?\\s*[=:]\\s*).+");
    private static final Pattern FILE_URL = Pattern.compile("(?i)\\bfile:/+(?=[a-z]:[\\\\/])|\\bfile:(?://)?(?=/)");
    private static final Pattern QUOTED_PATH = Pattern.compile(
            "(?i)(?<=['\"])(?:[a-z]:[\\\\/]|\\\\\\\\|~[\\\\/])[^'\"\\r\\n]*(?=['\"])");
    /** A directory may contain spaces because a separator must follow it; the last segment may not. */
    private static final Pattern WINDOWS_PATH = Pattern.compile(
            "(?i)(?<![a-z0-9])(?:[a-z]:[\\\\/]+|\\\\\\\\|~[\\\\/])(?:[^\\\\/:*?\"'<>|\\r\\n]+[\\\\/]+)*[^\\\\/:*?\"'<>|\\s,;)\\]]*");
    private static final Pattern UNIX_PATH = Pattern.compile(
            "(?<![A-Za-z0-9._~/-])/(?:home|Users|root|tmp|var|private|opt|usr|etc|mnt|media|srv|run|Library|Applications"
                    + "|Volumes|workspace|workspaces|github)/(?:[^\\s/:\"'<>|,;)\\]]+/)*[^\\s/:\"'<>|,;)\\]]*");
    /** Types that say nothing their message does not. */
    private static final Set<Class<?>> PLAIN = Set.of(IOException.class, UncheckedIOException.class,
            IllegalStateException.class, IllegalArgumentException.class, RuntimeException.class, Exception.class);

    TaskFailureCause {
        if (Objects.requireNonNull(text).isBlank()) throw new IllegalArgumentException("A failure cause needs text");
    }

    /**
     * Reads the cause of a failure.
     *
     * @param failure       the exception that ended the task
     * @param processOutput what the task's Gradle process reported, or null
     * @param roots         directories whose paths are shown relative: the workspace and the task's own copy of it
     * @return the cause, or null when the failure carries nothing beyond its stable code
     */
    static TaskFailureCause of(Throwable failure, String processOutput, Path... roots) {
        String elementName = null, elementType = null, template = null;
        Integer line = null;
        Throwable start = failure;
        for (Throwable error : chain(failure)) {
            if (elementName == null && error instanceof ElementGenerationException element) {
                elementName = name(element.elementName());
                elementType = name(element.elementType());
                start = element.getCause();
            }
            if (template == null) {
                if (error instanceof TemplateException source) {
                    template = template(source.getTemplateSourceName());
                    line = source.getLineNumber();
                    if (elementName == null && FailingTemplateElement.of(source) instanceof ModElement element) {
                        elementName = name(element.getName());
                        elementType = name(element.getTypeString());
                    }
                } else if (error instanceof ParseException source) {
                    template = template(source.getTemplateName());
                    line = source.getLineNumber();
                } else if (error instanceof TemplateNotFoundException source) template = template(source.getTemplateName());
                // The template is named separately, so what led to it adds nothing.
                if (template != null) start = error;
            }
        }
        if (template == null || line != null && line <= 0) line = null;
        // A template or an element fails after Gradle's own work, which then explains nothing.
        boolean generator = template != null || elementName != null;
        String text = generator || processOutput == null || processOutput.isBlank() ? describe(start) : processOutput;
        String sanitized = text == null ? "" : sanitize(text, roots);
        return sanitized.isBlank() ? null : new TaskFailureCause(elementName, elementType, template, line, sanitized);
    }

    static TaskFailureCause ofText(String text, Path... roots) {
        String sanitized = text == null ? "" : sanitize(text, roots);
        return sanitized.isBlank() ? null : new TaskFailureCause(null, null, null, null, sanitized);
    }

    /** Flat message arguments, so every client can substitute them into the localized text. */
    JsonObject args() {
        JsonObject args = new JsonObject();
        if (elementName != null) args.addProperty("elementName", elementName);
        if (elementType != null) args.addProperty("elementType", elementType);
        if (template != null) args.addProperty("template", template);
        if (templateLine != null) args.addProperty("templateLine", templateLine);
        args.addProperty("cause", text);
        return args;
    }

    /** One task log line: what failed, where, and why. */
    String logLine() {
        StringBuilder line = new StringBuilder("Cause: ");
        if (elementName != null) line.append(elementType).append(" \"").append(elementName).append('"');
        if (template != null) {
            if (elementName != null) line.append(", ");
            line.append("template ").append(template);
            if (templateLine != null) line.append(" line ").append(templateLine);
        }
        if (elementName != null || template != null) line.append(": ");
        return line.append(text).toString();
    }

    private static List<Throwable> chain(Throwable failure) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable error = failure; error != null && chain.size() < DEPTH_LIMIT && !chain.contains(error); error = error.getCause())
            chain.add(error);
        return chain;
    }

    /** The outermost and the root message: what was being done, and what went wrong. */
    private static String describe(Throwable failure) {
        List<String> messages = new ArrayList<>();
        var chain = chain(failure);
        for (Throwable error : chain) {
            String message = message(error, error == chain.getLast());
            if (message != null && messages.stream().noneMatch(message::equals)) messages.add(message);
        }
        if (messages.isEmpty()) return null;
        String first = messages.getFirst(), root = messages.getLast();
        if (first.contains(root)) return first;
        // Both stay readable when the text is cut: the root error is the part a caller cannot guess.
        return bounded(first, TEXT_LIMIT / 2) + ": " + root;
    }

    private static String message(Throwable error, boolean root) {
        // Its message is the diagnostic's own explanation; only what it wraps is new.
        if (error instanceof GenerationPreparationException) return null;
        String message = error instanceof TemplateException template ? template.getMessageWithoutStackTop() : error.getMessage();
        message = message == null ? "" : firstLines(message);
        if (message.isEmpty()) return root ? error.getClass().getSimpleName() : null;
        // Exception(Throwable) repeats its cause's toString(), which the cause describes better.
        if (error.getCause() != null && Objects.equals(error.getMessage(), error.getCause().toString())) return null;
        message = CODE_PREFIX.matcher(message).replaceFirst("");
        boolean plain = error instanceof TemplateException || error instanceof ParseException || PLAIN.contains(error.getClass())
                || error.getClass().getName().startsWith("net.mcreator.") || error.getClass().getName().startsWith("dev.copperbench.");
        return plain ? message : error.getClass().getSimpleName() + ": " + message;
    }

    private static String firstLines(String message) {
        Matcher rule = TEMPLATE_RULE.matcher(message);
        if (rule.find() && rule.start() > 0) message = message.substring(0, rule.start());
        return String.join("\n", message.lines().map(String::strip).filter(line -> !line.isEmpty()).limit(LINE_LIMIT).toList());
    }

    /** One printable line without secrets, user folders or paths outside the workspace. */
    static String sanitize(String text, Path... roots) {
        List<String> lines = new ArrayList<>();
        // Per line: a redacted value must not swallow the lines after it.
        for (String raw : text.lines().toList()) {
            String line = printable(raw);
            if (line.isEmpty()) continue;
            line = URL_USER.matcher(SensitiveDataRedactor.redact(line)).replaceAll("[REDACTED]@");
            line = AUTHORIZATION.matcher(line).replaceAll("$1[REDACTED]");
            lines.add(relativePaths(line, roots));
        }
        return bounded(String.join(" ", lines), TEXT_LIMIT);
    }

    private static String relativePaths(String line, Path... roots) {
        line = FILE_URL.matcher(line).replaceAll("");
        Map<String, String> folders = new HashMap<>();
        folders.put(System.getProperty("user.home", ""), "~/");
        for (Path root : roots) if (root != null) folders.put(root.toAbsolutePath().normalize().toString(), "");
        // Nested folders, such as a task's copy inside the workspace inside the user's home, go before what holds them.
        for (String folder : folders.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) {
            // A drive as a workspace would turn every path on it into one of the workspace's.
            if (folder.replaceAll("(?i)^(?:[a-z]:)?[\\\\/]*", "").isEmpty()) continue;
            line = folder(folder).matcher(line).replaceAll(folders.get(folder));
        }
        line = QUOTED_PATH.matcher(line).replaceAll(match -> Matcher.quoteReplacement(fileName(match.group())));
        line = WINDOWS_PATH.matcher(line).replaceAll(match -> Matcher.quoteReplacement(fileName(match.group())));
        return UNIX_PATH.matcher(line).replaceAll(match -> Matcher.quoteReplacement(fileName(match.group())));
    }

    /** Matches a folder with the separator after it, written with either separator and in any case. */
    private static Pattern folder(String folder) {
        String trimmed = folder.replaceAll("[\\\\/]+$", "");
        String[] segments = trimmed.split("[\\\\/]+", -1);
        StringBuilder pattern = new StringBuilder();
        for (int index = 0; index < segments.length; index++) {
            if (index > 0) pattern.append("[\\\\/]+");
            pattern.append(Pattern.quote(segments[index]));
        }
        return Pattern.compile("(?<![A-Za-z0-9])" + pattern + "(?:[\\\\/]+|(?![A-Za-z0-9._-]))", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static String fileName(String path) {
        String trimmed = path.replaceAll("[\\\\/]+$", "");
        String name = trimmed.substring(Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\')) + 1);
        return name.isEmpty() || name.equals("~") || name.matches("(?i)[a-z]:") ? "[path]" : "[path]/" + name;
    }

    private static String template(String name) {
        // An inline template is a fragment without a file.
        return name == null || name.isBlank() || name.equals("INLINE_TEMPLATE") ? null : name(name.replace('\\', '/'));
    }

    private static String name(String value) {
        return bounded(printable(value), NAME_LIMIT);
    }

    private static String printable(String value) {
        StringBuilder visible = new StringBuilder();
        value.codePoints().forEach(codePoint -> {
            int kind = Character.getType(codePoint);
            if (Character.isISOControl(codePoint) || kind == Character.FORMAT || kind == Character.SURROGATE
                    || kind == Character.LINE_SEPARATOR || kind == Character.PARAGRAPH_SEPARATOR) visible.append(' ');
            else visible.appendCodePoint(codePoint);
        });
        return visible.toString().replaceAll("\\s+", " ").strip();
    }

    private static String bounded(String value, int limit) {
        if (value.codePointCount(0, value.length()) <= limit) return value;
        return value.substring(0, value.offsetByCodePoints(0, limit)).stripTrailing() + "…";
    }
}
