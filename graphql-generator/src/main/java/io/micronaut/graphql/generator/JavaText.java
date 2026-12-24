/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.generator;

import io.micronaut.core.annotation.Internal;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text of generated Java sources that comes from a schema.
 *
 * @since 6.0.0
 */
@Internal
public final class JavaText {

    private JavaText() {
    }

    /**
     * @param packageName a package
     * @return the {@code package-info.java} that null marks it
     */
    public static String nullMarkedPackage(String packageName) {
        return "@NullMarked\npackage " + packageName + ";\n\nimport org.jspecify.annotations.NullMarked;\n";
    }

    /**
     * @param text a description
     * @return the text as the Javadoc of a SourceGen definition
     */
    public static String javadoc(String text) {
        return escapeForJavaPoet(escapeJavadoc(text));
    }

    /**
     * @param text escaped Javadoc
     * @return the text with the format characters of JavaPoet escaped
     */
    public static String escapeForJavaPoet(String text) {
        // JavaPoet treats '$' as a format specifier in addJavadoc(String, Object...)
        return text.replace("$", "$$");
    }

    /**
     * @param text a description
     * @return the text escaped for Javadoc, keeping the {@code @code} tags the generator writes
     */
    public static String escapeJavadoc(String text) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            if (text.startsWith("{@code ", i)) {
                int end = text.indexOf('}', i);
                if (end > 0) {
                    sb.append("{@code ").append(escapeHtml(text.substring(i + 7, end))).append('}');
                    i = end + 1;
                    continue;
                }
            }
            sb.append(escapeHtml(String.valueOf(text.charAt(i))));
            i++;
        }
        return sb.toString().replace("*/", "*&#47;");
    }

    /**
     * @param name        the name of a parameter or record component
     * @param description its description
     * @return its {@code @param} tag, escaped for Javadoc
     */
    public static String param(String name, String description) {
        return "@param " + name + " " + String.join("\n       ", escapeJavadoc(description).split("\\R", -1));
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("@", "&#64;")
            .replace("\\", "&#92;")
            .replace("{", "&#123;")
            .replace("}", "&#125;");
    }

    /**
     * @param value a string
     * @return the Java string literal of the value
     */
    public static String literal(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    /**
     * @param value a string
     * @return whether javac accepts the value as a string constant: fewer than 65,535 characters, and at most
     * 65,535 bytes in the modified UTF-8 of the constant pool of a class file
     */
    public static boolean isConstant(String value) {
        return value.length() < 65_535 && utf8Length(value) <= 65_535;
    }

    private static int utf8Length(String value) {
        int length = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            length += c > 0 && c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        return length;
    }

    /**
     * Inserts an annotation before an enum constant of a rendered source, which Micronaut SourceGen 2.2.4
     * cannot write.
     *
     * @param rendered   the source of an enum
     * @param constant   the name of the constant
     * @param annotation the annotation, such as {@code @a.B("c")}
     * @return the source
     */
    public static String annotateEnumConstant(String rendered, String constant, String annotation) {
        Matcher matcher = Pattern.compile("(?m)^(\\s+)" + Pattern.quote(constant) + "(?=[,;/\\s]*$)").matcher(rendered);
        if (!matcher.find()) {
            throw new IllegalStateException("No enum constant " + constant + " in the generated source");
        }
        return rendered.substring(0, matcher.start()) + matcher.group(1) + annotation + "\n" + rendered.substring(matcher.start());
    }
}
