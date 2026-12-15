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
package org.apache.camel.component.salesforce.internal.client;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.avro.Schema;
import org.apache.avro.reflect.ReflectData;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.avro.util.ClassSecurityValidator.ClassSecurityPredicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lets Avro load the event classes that the Pub/Sub API support uses: the generated {@code SpecificRecord} classes
 * found on the classpath and the configured {@code pubSubPojoClass}.
 * <p>
 * Only these classes and the named types (record, enum, fixed) of their own schemas are trusted: not the classes of
 * java-class or java-key-class properties, not the classes of the java, javax, jdk and sun packages, and never names
 * from a schema received from Salesforce. Avro's validator is JVM-wide, so the trust is too, and it only grows. It is
 * added to the validator already installed, so it applies on top of a custom one.
 */
public final class PubSubAvroClassTrust {

    private static final Logger LOG = LoggerFactory.getLogger(PubSubAvroClassTrust.class);
    private static final Set<String> TRUSTED = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> PROBED = new ThreadLocal<>();
    private static final ClassSecurityPredicate PREDICATE = PubSubAvroClassTrust::isTrusted;
    private static final Object LOCK = new Object();

    private PubSubAvroClassTrust() {
    }

    /**
     * Trusts the generated {@code SpecificRecord} event classes, skipping (with a warning) a class with no usable
     * schema.
     */
    public static void trustEventClasses(Collection<Class<?>> classes) {
        for (Class<?> clazz : classes) {
            try {
                trustSpecificRecordClass(clazz);
            } catch (RuntimeException e) {
                LOG.warn("Cannot trust the Avro event class {}: {}", clazz.getName(), e.getMessage(), e);
            }
        }
    }

    /**
     * Trusts a generated {@code SpecificRecord} class and the named types of its schema.
     */
    public static void trustSpecificRecordClass(Class<?> clazz) {
        trust(clazz, SpecificData.get().getSchema(clazz));
    }

    /**
     * Trusts a class read or written with Avro reflection and the named types of its reflected schema.
     */
    public static void trustReflectClass(Class<?> clazz) {
        trust(clazz, ReflectData.get().getSchema(clazz));
    }

    private static void trust(Class<?> clazz, Schema schema) {
        Set<String> names = new HashSet<>();
        if (!isSystemClass(clazz.getName())) {
            names.add(clazz.getName());
        }
        collectNamedTypes(schema, names, new HashSet<>());
        if (TRUSTED.containsAll(names) && isInstalled()) {
            return;
        }
        synchronized (LOCK) {
            TRUSTED.addAll(names);
            if (!isInstalled()) {
                // ours first, so isInstalled() reaches it; keep the current validator, so the
                // org.apache.avro.SERIALIZABLE_* system properties still apply
                ClassSecurityValidator.setGlobal(
                        ClassSecurityValidator.composite(PREDICATE, ClassSecurityValidator.getGlobal()));
            }
        }
    }

    private static boolean isTrusted(Class<?> clazz) {
        if (clazz == Marker.class) {
            PROBED.set(Boolean.TRUE);
            return false;
        }
        return TRUSTED.contains(clazz.getName());
    }

    // whether the global validator calls our predicate, also when another one (camel-avro) wraps it, so the chain does
    // not grow on each call; a predicate placed before ours that trusts Marker hides it, and ours is installed again
    private static boolean isInstalled() {
        try {
            ClassSecurityValidator.getGlobal().isTrusted(Marker.class);
            return PROBED.get() != null;
        } finally {
            PROBED.remove();
        }
    }

    private static void collectNamedTypes(Schema schema, Set<String> names, Set<Schema> visited) {
        if (schema == null || !visited.add(schema)) {
            return;
        }
        switch (schema.getType()) {
            case RECORD, ENUM, FIXED -> {
                addClassNames(schema.getFullName(), names);
                if (schema.getType() == Schema.Type.RECORD) {
                    for (Schema.Field field : schema.getFields()) {
                        collectNamedTypes(field.schema(), names, visited);
                    }
                }
            }
            case ARRAY -> collectNamedTypes(schema.getElementType(), names, visited);
            case MAP -> collectNamedTypes(schema.getValueType(), names, visited);
            case UNION -> schema.getTypes().forEach(branch -> collectNamedTypes(branch, names, visited));
            default -> {
                // primitive types name no class
            }
        }
    }

    // the class names Avro tries for a schema name: as is, then with the dots turned into $ from the right, one by one
    private static void addClassNames(String fullName, Set<String> names) {
        String name = fullName.replace("$.", "$");
        if (isSystemClass(name)) {
            return;
        }
        names.add(name);
        int dot = name.lastIndexOf('.');
        while (dot > 0) {
            name = name.substring(0, dot) + '$' + name.substring(dot + 1);
            names.add(name);
            dot = name.lastIndexOf('.');
        }
    }

    private static boolean isSystemClass(String name) {
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.") || name.startsWith("sun.");
    }

    private static final class Marker {
    }
}
