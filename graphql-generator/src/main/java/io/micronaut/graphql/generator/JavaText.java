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

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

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
     * Seals an interface of a rendered source, which Micronaut SourceGen 2.2.4 cannot write.
     *
     * @param rendered    the source of a public interface
     * @param packageName its package, and that of the permitted types
     * @param name        its simple name
     * @param permits     the simple names of the permitted types
     * @return the source
     */
    public static String sealInterface(String rendered, String packageName, String name, List<String> permits) {
        // an import of the same simple name hides the type of the package
        String clause = permits.stream()
            .map(type -> rendered.contains("." + type + ";\n") ? packageName + "." + type : type)
            .collect(Collectors.joining(", ", " permits ", " "));
        Matcher matcher = declaration(rendered, name);
        int brace = rendered.indexOf('{', matcher.end());
        return rendered.substring(0, matcher.start()) + "public sealed interface " + name
            + rendered.substring(matcher.end(), brace).stripTrailing() + clause + rendered.substring(brace);
    }

    /**
     * Declares an interface of a rendered source {@code non-sealed}, which Micronaut SourceGen 2.2.4 cannot write.
     *
     * @param rendered the source of a public interface
     * @param name     its simple name
     * @return the source
     */
    public static String unsealInterface(String rendered, String name) {
        Matcher matcher = declaration(rendered, name);
        return rendered.substring(0, matcher.start()) + "public non-sealed interface " + name + rendered.substring(matcher.end());
    }

    private static Matcher declaration(String rendered, String name) {
        Matcher matcher = Pattern.compile("(?m)^public interface " + Pattern.quote(name) + "(?![\\w$])").matcher(rendered);
        if (!matcher.find()) {
            throw new IllegalStateException("No declaration of the interface " + name + " in:\n" + rendered);
        }
        return matcher;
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
            return rendered;
        }
        return rendered.substring(0, matcher.start()) + matcher.group(1) + annotation + "\n" + rendered.substring(matcher.start());
    }
}
