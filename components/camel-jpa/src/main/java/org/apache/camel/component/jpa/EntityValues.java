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
package org.apache.camel.component.jpa;

import java.lang.annotation.Annotation;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Lob;
import jakarta.persistence.PersistenceUnitUtil;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EmbeddableType;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.SingularAttribute;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The simple values of an entity type, such as texts, numbers, dates and enums, to tell whether the row of an entity
 * has changed since a query read it.
 * <p/>
 * Only types with a reliable {@code equals} are compared. Associations, collections, large objects, and types of the
 * application are left out. So is the version, which the JPA provider checks when it locks the entity, and which the
 * lock mode PESSIMISTIC_FORCE_INCREMENT changes.
 */
final class EntityValues {

    private static final Logger LOG = LoggerFactory.getLogger(EntityValues.class);

    private static final String HIBERNATE = "org.hibernate.Hibernate";
    private static final String HIBERNATE_PROXY = "org.hibernate.proxy.HibernateProxy";
    private static final String FORMULA = "org.hibernate.annotations.Formula";
    // the value of an attribute that is not loaded, which is the same as any other value
    private static final Object NOT_LOADED = new Object();

    private final EntityType<?> type;
    // the attribute, or the attributes that lead to one in an embeddable
    private final List<List<SingularAttribute<?, ?>>> paths = new ArrayList<>();
    private final boolean associations;

    EntityValues(EntityType<?> type) {
        this.type = type;
        this.associations = hasAssociations(type);
        collect(type, List.of());
    }

    private void collect(ManagedType<?> owner, List<SingularAttribute<?, ?>> parents) {
        for (SingularAttribute<?, ?> attribute : owner.getSingularAttributes()) {
            if (attribute.isId() || attribute.isVersion()) {
                continue;
            }
            List<SingularAttribute<?, ?>> path = new ArrayList<>(parents);
            path.add(attribute);
            if (attribute.getPersistentAttributeType() == Attribute.PersistentAttributeType.EMBEDDED) {
                collect((EmbeddableType<?>) attribute.getType(), path);
            } else if (attribute.getPersistentAttributeType() == Attribute.PersistentAttributeType.BASIC
                    && isComparable(attribute)) {
                paths.add(path);
            }
        }
    }

    private static boolean isComparable(SingularAttribute<?, ?> attribute) {
        if (!(attribute.getJavaMember() instanceof Field) && !(attribute.getJavaMember() instanceof Method)) {
            return false;
        }
        for (Annotation annotation : ((AnnotatedElement) attribute.getJavaMember()).getAnnotations()) {
            // a formula can have another value each time, such as one with the current time
            if (annotation instanceof Lob || FORMULA.equals(annotation.annotationType().getName())) {
                return false;
            }
        }
        Class<?> clazz = attribute.getJavaType();
        return clazz.isPrimitive() || clazz.isEnum() || clazz == String.class || clazz == Boolean.class
                || clazz == Character.class || clazz == UUID.class
                || clazz == BigDecimal.class || clazz == BigInteger.class
                || Number.class.isAssignableFrom(clazz) && clazz.getName().startsWith("java.lang.")
                || Date.class.isAssignableFrom(clazz)
                || Temporal.class.isAssignableFrom(clazz) && clazz.getName().startsWith("java.time.");
    }

    boolean isEmpty() {
        return paths.isEmpty();
    }

    /**
     * Whether the entity refers to others, which may be detached together with it.
     */
    boolean hasAssociations() {
        return associations;
    }

    private static boolean hasAssociations(ManagedType<?> owner) {
        for (Attribute<?, ?> attribute : owner.getAttributes()) {
            if (attribute.isAssociation() || attribute.isCollection()
                    || attribute.getPersistentAttributeType() == Attribute.PersistentAttributeType.EMBEDDED
                            && hasAssociations((ManagedType<?>) ((SingularAttribute<?, ?>) attribute).getType())) {
                return true;
            }
        }
        return false;
    }

    /**
     * What to select to read the values from the database.
     */
    Selection<?>[] selections(Root<?> root) {
        List<Selection<?>> answer = new ArrayList<>(paths.size());
        for (List<SingularAttribute<?, ?>> path : paths) {
            Path<?> selection = root;
            for (SingularAttribute<?, ?> attribute : path) {
                selection = selection.get(attribute.getName());
            }
            answer.add(selection);
        }
        return answer.toArray(new Selection<?>[0]);
    }

    /**
     * The values that the entity has now, or null if they cannot be read.
     */
    Object[] read(Object entity, PersistenceUnitUtil util) {
        try {
            entity = unproxy(entity);
            if (entity.getClass() != type.getJavaType()) {
                return null;
            }
            Object[] answer = new Object[paths.size()];
            for (int i = 0; i < answer.length; i++) {
                answer[i] = read(entity, paths.get(i), util);
            }
            return answer;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.debug("Cannot read the values of entity: {}. Reason: {}", entity.getClass().getName(), e.getMessage(), e);
            return null;
        }
    }

    /**
     * The entity of a Hibernate proxy, which a query returns when an entity that is already loaded refers to this one
     * with a lazy association. The fields of the proxy itself have no values.
     */
    private static Object unproxy(Object entity) throws ReflectiveOperationException {
        for (Class<?> clazz : entity.getClass().getInterfaces()) {
            if (HIBERNATE_PROXY.equals(clazz.getName())) {
                return Class.forName(HIBERNATE, false, clazz.getClassLoader()).getMethod("unproxy", Object.class)
                        .invoke(null, entity);
            }
        }
        return entity;
    }

    private static Object read(Object entity, List<SingularAttribute<?, ?>> path, PersistenceUnitUtil util)
            throws ReflectiveOperationException {
        if (!util.isLoaded(entity, path.get(0).getName())) {
            return NOT_LOADED;
        }
        Object answer = entity;
        for (SingularAttribute<?, ?> attribute : path) {
            if (answer == null) {
                return null;
            }
            answer = get(attribute.getJavaMember(), answer);
        }
        return answer;
    }

    private static Object get(Member member, Object target) throws ReflectiveOperationException {
        ((AccessibleObject) member).setAccessible(true);
        return member instanceof Field field ? field.get(target) : ((Method) member).invoke(target);
    }

    /**
     * Whether all the values are the same.
     */
    boolean isSame(Object[] values, Object[] others) {
        for (int i = 0; i < values.length; i++) {
            if (!isSame(values[i], others[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSame(Object value, Object other) {
        if (value == NOT_LOADED || other == NOT_LOADED) {
            return true;
        }
        if (value instanceof BigDecimal number && other instanceof BigDecimal otherNumber) {
            return number.compareTo(otherNumber) == 0;
        }
        if (value instanceof Date date && other instanceof Date otherDate) {
            // a java.sql.Timestamp is not equal to a java.util.Date of the same time
            return date.getTime() == otherDate.getTime();
        }
        return Objects.equals(value, other);
    }
}
