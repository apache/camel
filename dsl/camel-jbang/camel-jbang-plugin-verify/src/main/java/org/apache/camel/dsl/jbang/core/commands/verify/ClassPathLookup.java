/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.verify;

import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.verify.RegistryBeans;

/**
 * Finds a class on the class path of the CLI (Camel, the JDK and the libraries of the CLI) by its full name, with all
 * its supertypes, for {@link RegistryBeans}. The class is loaded without being initialised, so none of its code runs; a
 * class of the project is not on this class path, and is not found.
 */
final class ClassPathLookup implements RegistryBeans.Lookup {

    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*");

    private final ClassLoader loader = ClassPathLookup.class.getClassLoader();
    private final Map<String, Optional<RegistryBeans.Known>> found = new HashMap<>();

    @Override
    public RegistryBeans.Known find(String className) {
        if (className == null || !NAME.matcher(className).matches()) {
            return null;
        }
        return found.computeIfAbsent(className, this::load).orElse(null);
    }

    private Optional<RegistryBeans.Known> load(String className) {
        try {
            Class<?> type = Class.forName(className, false, loader);
            List<String> types = new ArrayList<>();
            Set<String> interfaces = new LinkedHashSet<>();
            Set<Class<?>> seen = new LinkedHashSet<>();
            Deque<Class<?>> next = new ArrayDeque<>();
            next.add(type);
            while (!next.isEmpty()) {
                Class<?> c = next.poll();
                if (!seen.add(c)) {
                    continue;
                }
                types.add(c.getName());
                if (c.isInterface()) {
                    interfaces.add(c.getName());
                }
                if (c.getSuperclass() != null) {
                    next.add(c.getSuperclass());
                }
                next.addAll(List.of(c.getInterfaces()));
            }
            boolean exact = Modifier.isFinal(type.getModifiers()) && !type.isInterface();
            return Optional.of(new RegistryBeans.Known(List.copyOf(types), Set.copyOf(interfaces), exact));
        } catch (ClassNotFoundException | LinkageError | SecurityException e) {
            // not on the class path, or a supertype of it is not: verify cannot tell what it is
            return Optional.empty();
        }
    }
}
