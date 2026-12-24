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
import io.micronaut.graphql.generator.client.ClientGeneratorConfig;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Java types of scalars that the {@value ClientGeneratorConfig#SCALARS_RESOURCE} descriptors on the classpath name.
 *
 * @since 6.0.0
 */
@Internal
public final class ClasspathScalars {

    private ClasspathScalars() {
    }

    /**
     * @return the Java types by scalar name, from the class loader of the generator and then that of the thread
     */
    public static Map<String, String> load() {
        ClassLoader ownLoader = ClasspathScalars.class.getClassLoader();
        Map<String, String> scalars = new LinkedHashMap<>(ClientGeneratorConfig.loadClasspathScalars(ownLoader));
        ClassLoader threadLoader = Thread.currentThread().getContextClassLoader();
        if (threadLoader != ownLoader) {
            ClientGeneratorConfig.loadClasspathScalars(threadLoader).forEach(scalars::putIfAbsent);
        }
        return Map.copyOf(scalars);
    }
}
