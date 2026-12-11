/* Copyright (C) 2026 Copperbench contributors; SPDX-License-Identifier: GPL-3.0-only */
package dev.copperbench.generator;

import java.util.Objects;

/** Names the element whose sources could not be generated; the generator's own error stays the cause. */
public final class ElementGenerationException extends RuntimeException {
    private final String elementName;
    private final String elementType;

    public ElementGenerationException(String elementName, String elementType, Throwable cause) {
        super("Element generation failed: " + elementName, Objects.requireNonNull(cause));
        this.elementName = Objects.requireNonNull(elementName);
        this.elementType = Objects.requireNonNullElse(elementType, "unknown");
    }

    public String elementName() { return elementName; }

    /** The registry name of the element type, for example {@code armor}. */
    public String elementType() { return elementType; }
}
