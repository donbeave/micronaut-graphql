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
import io.micronaut.graphql.generator.model.SourceEmitter;
import io.micronaut.graphql.generator.model.SourceTarget;

import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.TreeMap;

/**
 * Finds the {@link SourceEmitter} of a style.
 *
 * @since 6.0.0
 */
@Internal
public final class SourceEmitters {

    private SourceEmitters() {
    }

    /**
     * @param defaultEmitter the emitter of the default style, whose target is the one to find an emitter for
     * @param style          the name of the style
     * @return the emitter of the style
     * @throws IllegalArgumentException if there is none, or if two emitters have one name
     */
    public static SourceEmitter find(SourceEmitter defaultEmitter, String style) {
        SourceTarget target = defaultEmitter.target();
        String what = "GraphQL " + target.name().toLowerCase(Locale.ROOT) + " style";
        Map<String, SourceEmitter> available = new TreeMap<>();
        available.put(defaultEmitter.name(), defaultEmitter);
        ClassLoader ownLoader = SourceEmitters.class.getClassLoader();
        addEmitters(available, target, ownLoader, what);
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null && tccl != ownLoader) {
            addEmitters(available, target, tccl, what);
        }
        SourceEmitter selected = available.get(style);
        if (selected == null) {
            throw new IllegalArgumentException("Unknown " + what + " '" + style
                + "'. Available styles: " + String.join(", ", available.keySet()));
        }
        return selected;
    }

    private static void addEmitters(Map<String, SourceEmitter> available, SourceTarget target, ClassLoader classLoader, String what) {
        for (SourceEmitter emitter : ServiceLoader.load(SourceEmitter.class, classLoader)) {
            if (emitter.target() != target) {
                continue;
            }
            SourceEmitter other = available.put(emitter.name(), emitter);
            // both class loaders may find the same emitter
            if (other != null && !other.getClass().getName().equals(emitter.getClass().getName())) {
                throw new IllegalArgumentException("Two emitters write the " + what + " '" + emitter.name() + "': "
                    + other.getClass().getName() + " and " + emitter.getClass().getName()
                    + ". Rename one, or remove it from the classpath of the generator");
            }
        }
    }
}
