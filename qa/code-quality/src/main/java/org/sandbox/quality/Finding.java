package org.sandbox.quality;

/** A source-specific diagnostic identity; occurrence counts are stored separately. */
public record Finding(String tool, String source, String rule, String identity) {
}
