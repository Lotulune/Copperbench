/* Copyright (C) 2026 Copperbench contributors; SPDX-License-Identifier: GPL-3.0-only */
package dev.copperbench.generator;

import freemarker.core.Environment;
import freemarker.ext.util.WrapperTemplateModel;
import freemarker.template.TemplateException;
import freemarker.template.TemplateModelException;
import net.mcreator.element.GeneratableElement;
import net.mcreator.workspace.elements.ModElement;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the element a generator template was rendering when it failed. A template shared by all elements of a type
 * loops over them, so neither its name nor the caller knows which one; the loop variable does, but only until the
 * exception has left the loop. The finding therefore travels with the exception's template environment.
 */
public final class FailingTemplateElement {
    private static final String ATTRIBUTE = "dev.copperbench.failingElement";
    /** Names at the start of an expression: {@code armor} in {@code hasProcedure(armor.helmetPiglinNeutral)}. */
    private static final Pattern VARIABLE = Pattern.compile("(?<![\\w.$@])[A-Za-z_$@][\\w$@]*");

    private FailingTemplateElement() {
    }

    /** Called by FreeMarker where the error occurs; must not hide the error it reports on. */
    public static void record(TemplateException failure, Environment environment) {
        try {
            ModElement element = blamed(failure, environment);
            if (element == null) element = only(environment);
            if (element != null) environment.setCustomAttribute(ATTRIBUTE, element);
        } catch (TemplateModelException | RuntimeException unavailable) {
            // The element stays unknown; the template error itself is still reported.
        }
    }

    /** The element recorded for a template error, or null when it was not tied to one element. */
    static ModElement of(TemplateException failure) {
        Environment environment = failure.getEnvironment();
        return environment != null && environment.getCustomAttribute(ATTRIBUTE) instanceof ModElement element ? element : null;
    }

    private static ModElement blamed(TemplateException failure, Environment environment) throws TemplateModelException {
        String expression = failure.getBlamedExpressionString();
        if (expression == null) return null;
        var names = VARIABLE.matcher(expression);
        while (names.find()) {
            ModElement element = element(environment, names.group());
            if (element != null) return element;
        }
        return null;
    }

    /** Without a blamed variable, one element in scope is certain and several are not. */
    private static ModElement only(Environment environment) throws TemplateModelException {
        Set<ModElement> elements = new LinkedHashSet<>();
        for (Object name : environment.getKnownVariableNames()) {
            ModElement element = element(environment, name.toString());
            if (element != null) elements.add(element);
        }
        return elements.size() == 1 ? elements.iterator().next() : null;
    }

    private static ModElement element(Environment environment, String variable) throws TemplateModelException {
        if (!(environment.getVariable(variable) instanceof WrapperTemplateModel model)) return null;
        return switch (model.getWrappedObject()) {
            case GeneratableElement element -> element.getModElement();
            case ModElement element -> element;
            case null, default -> null;
        };
    }
}
