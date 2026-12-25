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
package org.apache.camel.dsl.jbang.verify;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The idempotent and aggregation repository classes Camel ships, with whether a crash of the JVM empties them, and the
 * {@link Repository} of a step from the bean its option names.
 * <p>
 * The answer of each class is the one its {@code InMemoryStrategy} gives at runtime (CAMEL-27006): in memory when it
 * answers true for every configuration, persistent when its state is in a file, a database or a server outside the JVM,
 * and "depends on its configuration" when its answer reads the configuration (a cache with a disk tier or not, the
 * {@code KeyValueRepository} it wraps). A class that is not in the list, or whose answer depends on its configuration,
 * gives a repository that may be either ({@link Repository#either(String, String)}): {@link Verifier} checks both
 * answers, for the idempotent consumer, the {@code idempotentRepository} of the file consumer and the
 * {@code aggregationRepository} of the aggregator, and each verdict is the worse of the two.
 */
public final class RepositoryClasses {

    /** Whether a crash of the JVM empties a repository of a class. */
    public enum Storage {
        /** In the memory of the JVM: a crash empties it. */
        MEMORY,
        /** In a file, a database or a server outside the JVM: it survives a crash. */
        PERSISTENT,
        /** Either, by its configuration, which is not in the route files. */
        CONFIGURED
    }

    /** What a class is a repository of. */
    public enum Kind {
        IDEMPOTENT,
        AGGREGATION
    }

    /**
     * A repository class Camel ships.
     *
     * @param className   the class, with its package
     * @param kind        an idempotent or an aggregation repository
     * @param storage     whether a crash empties it
     * @param note        what the report says of it next to the class, or null
     * @param recoverable for an aggregation repository, whether its class is a
     *                    {@code RecoverableAggregationRepository}, whose recover task sends again a completed group it
     *                    has not confirmed; true for an idempotent repository, where it does not apply
     */
    public record Entry(String className, Kind kind, Storage storage, String note, boolean recoverable) {

        public String simpleName() {
            return className.substring(className.lastIndexOf('.') + 1);
        }
    }

    private static final Set<String> PRIMITIVES
            = Set.of("boolean", "byte", "char", "short", "int", "long", "float", "double", "void");
    private static final String IDEMPOTENT_REPOSITORY = "org.apache.camel.spi.IdempotentRepository";
    private static final String AGGREGATION_REPOSITORY = "org.apache.camel.spi.AggregationRepository";
    private static final String DATABASE = "its database is not in the route files";
    private static final String KAFKA
            = "its Kafka topic is not in the route files, and it keeps the last 1000 keys by default, the model keeps"
              + " every key";
    private static final String HAZELCAST
            = "a crash empties it when this JVM is the only Hazelcast member that holds its data, without a map store"
              + " or persistence";
    private static final String EHCACHE
            = "a crash empties it unless its cache has a persistent disk tier or a clustered tier";
    private static final String JCACHE
            = "whether a crash empties it depends on the JCache provider and the configuration of its cache";
    private static final String INFINISPAN_EMBEDDED
            = "a crash empties it unless its cache has a store, or a copy on another member";
    private static final String KEY_VALUE = "whether a crash empties it depends on the KeyValueRepository it wraps";

    private static final List<Entry> ENTRIES = List.of(
            // in memory
            idempotent("org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository", Storage.MEMORY,
                    "it keeps the last 1000 keys by default, the model keeps every key"),
            // not a RecoverableAggregationRepository, which does not matter as a crash empties it
            new Entry(
                    "org.apache.camel.processor.aggregate.MemoryAggregationRepository", Kind.AGGREGATION, Storage.MEMORY,
                    null, false),
            idempotent("org.apache.camel.component.caffeine.processor.idempotent.CaffeineIdempotentRepository",
                    Storage.MEMORY, null),
            aggregation("org.apache.camel.component.caffeine.processor.aggregate.CaffeineAggregationRepository",
                    Storage.MEMORY, null),
            // persistent
            idempotent("org.apache.camel.support.processor.idempotent.FileIdempotentRepository", Storage.PERSISTENT,
                    "it drops the oldest 1000 keys once its file is over 32 MB by default, the model keeps every key"),
            idempotent("org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository", Storage.PERSISTENT, DATABASE),
            idempotent("org.apache.camel.processor.idempotent.jdbc.JdbcMessageIdRepository", Storage.PERSISTENT,
                    DATABASE),
            idempotent("org.apache.camel.processor.idempotent.jdbc.JdbcCachedMessageIdRepository", Storage.PERSISTENT,
                    DATABASE),
            idempotent("org.apache.camel.processor.idempotent.jdbc.JdbcOrphanLockAwareIdempotentRepository",
                    Storage.PERSISTENT, DATABASE),
            aggregation("org.apache.camel.processor.aggregate.jdbc.JdbcAggregationRepository", Storage.PERSISTENT,
                    DATABASE),
            aggregation("org.apache.camel.processor.aggregate.jdbc.ClusteredJdbcAggregationRepository",
                    Storage.PERSISTENT, DATABASE),
            aggregation("org.apache.camel.processor.aggregate.jdbc.PostgresAggregationRepository", Storage.PERSISTENT,
                    DATABASE),
            aggregation("org.apache.camel.processor.aggregate.jdbc.ClusteredPostgresAggregationRepository",
                    Storage.PERSISTENT, DATABASE),
            idempotent("org.apache.camel.processor.idempotent.cassandra.CassandraIdempotentRepository",
                    Storage.PERSISTENT, DATABASE),
            idempotent("org.apache.camel.processor.idempotent.cassandra.NamedCassandraIdempotentRepository",
                    Storage.PERSISTENT, DATABASE),
            aggregation("org.apache.camel.processor.aggregate.cassandra.CassandraAggregationRepository",
                    Storage.PERSISTENT, DATABASE),
            aggregation("org.apache.camel.processor.aggregate.cassandra.NamedCassandraAggregationRepository",
                    Storage.PERSISTENT, DATABASE),
            idempotent("org.apache.camel.component.mongodb.processor.idempotent.MongoDbIdempotentRepository",
                    Storage.PERSISTENT, DATABASE),
            idempotent("org.apache.camel.processor.idempotent.kafka.KafkaIdempotentRepository", Storage.PERSISTENT,
                    KAFKA),
            aggregation("org.apache.camel.component.redis.processor.aggregate.RedisAggregationRepository",
                    Storage.PERSISTENT, "its Redis server is not in the route files"),
            idempotent("org.apache.camel.component.redis.processor.idempotent.SpringRedisIdempotentRepository",
                    Storage.PERSISTENT, "its Redis server is not in the route files"),
            idempotent("org.apache.camel.component.redis.processor.idempotent.SpringRedisStringIdempotentRepository",
                    Storage.PERSISTENT, "its Redis server is not in the route files"),
            idempotent("org.apache.camel.component.infinispan.remote.InfinispanRemoteIdempotentRepository",
                    Storage.PERSISTENT, "its Infinispan server is not in the route files"),
            aggregation("org.apache.camel.component.infinispan.remote.InfinispanRemoteAggregationRepository",
                    Storage.PERSISTENT, "its Infinispan server is not in the route files"),
            // depends on the configuration
            idempotent("org.apache.camel.processor.idempotent.hazelcast.HazelcastIdempotentRepository",
                    Storage.CONFIGURED, HAZELCAST),
            aggregation("org.apache.camel.processor.aggregate.hazelcast.HazelcastAggregationRepository",
                    Storage.CONFIGURED, HAZELCAST),
            aggregation("org.apache.camel.processor.aggregate.hazelcast.ReplicatedHazelcastAggregationRepository",
                    Storage.CONFIGURED, HAZELCAST),
            idempotent("org.apache.camel.component.ehcache.processor.idempotent.EhcacheIdempotentRepository",
                    Storage.CONFIGURED, EHCACHE),
            aggregation("org.apache.camel.component.ehcache.processor.aggregate.EhcacheAggregationRepository",
                    Storage.CONFIGURED, EHCACHE),
            idempotent("org.apache.camel.component.jcache.processor.idempotent.JCacheIdempotentRepository",
                    Storage.CONFIGURED, JCACHE),
            // not a RecoverableAggregationRepository: no recover task sends a completed group again
            new Entry(
                    "org.apache.camel.component.jcache.processor.aggregate.JCacheAggregationRepository",
                    Kind.AGGREGATION, Storage.CONFIGURED, JCACHE, false),
            idempotent("org.apache.camel.component.infinispan.embedded.InfinispanEmbeddedIdempotentRepository",
                    Storage.CONFIGURED, INFINISPAN_EMBEDDED),
            aggregation("org.apache.camel.component.infinispan.embedded.InfinispanEmbeddedAggregationRepository",
                    Storage.CONFIGURED, INFINISPAN_EMBEDDED),
            idempotent("org.apache.camel.spring.processor.idempotent.SpringCacheIdempotentRepository",
                    Storage.CONFIGURED, "whether a crash empties it depends on the Spring cache it wraps"),
            idempotent("org.apache.camel.support.KeyValueIdempotentRepository", Storage.CONFIGURED, KEY_VALUE),
            aggregation("org.apache.camel.support.KeyValueAggregationRepository", Storage.CONFIGURED, KEY_VALUE));

    private RepositoryClasses() {
    }

    private static Entry idempotent(String className, Storage storage, String note) {
        return new Entry(className, Kind.IDEMPOTENT, storage, note, true);
    }

    private static Entry aggregation(String className, Storage storage, String note) {
        return new Entry(className, Kind.AGGREGATION, storage, note, true);
    }

    /** Every class of the list. */
    public static List<Entry> entries() {
        return ENTRIES;
    }

    /**
     * The entry of a class: by its full name when the type has a package, else by its simple name.
     *
     * @param type the class as a {@link DeclaredBean} gives it, or null
     */
    public static Optional<Entry> find(String type) {
        if (type == null) {
            return Optional.empty();
        }
        boolean qualified = type.indexOf('.') >= 0;
        return ENTRIES.stream()
                .filter(e -> qualified ? e.className().equals(type) : e.simpleName().equals(type))
                .findFirst();
    }

    /**
     * The repository that an option of a step names, such as {@code idempotentRepository}: a bean by its name
     * ({@code myRepo}, {@code #myRepo} or {@code #bean:myRepo}), looked up in the beans the route files declare, or a
     * class ({@code #class:} or {@code #type:}). It is in memory when its class is one that a crash empties, and
     * persistent otherwise; what is not known from the route files is its assumption, for the Assumed line.
     *
     * @param reference the value of the option, not null
     * @param beans     the beans the route files declare, in the order they were read; a later one with the same name
     *                  wins, as a later binding replaces an earlier one
     */
    public static Repository repository(String reference, List<DeclaredBean> beans) {
        return repository(reference, beans, null);
    }

    /**
     * The repository that an option of a step names, as {@link #repository(String, List)}, for the step {@code step}.
     * Camel creates a new instance for each {@code #class:} reference, and the model matches repositories by name, so
     * the repository of a {@code #class:} reference is named by the reference as written and the step, and is its own.
     * A bean by its name is the same bean for every step.
     * <p>
     * A {@code #type:X} reference is a lookup of the one bean of type X in the registry. When exactly one of the beans
     * the route files declare is of type X, as far as this list tells (its class is X, or X is
     * {@code IdempotentRepository} or {@code AggregationRepository} and its class is one of the list of that kind), the
     * repository is that bean, by its name, so it shares its keys with a step that names the bean. Another declared
     * bean that may be of type X as far as the model tells (it gives no class, or its class is not in the list and not
     * of the JDK or Jakarta EE) is taken not to be of type X, and the Assumed line names each such bean: if one is,
     * Camel finds two beans and the route does not start, so no message is lost or sent twice. Otherwise the repository
     * is named by the reference, with class X.
     *
     * @param step what names the step apart from the other steps of the routes, such as its position; null to name a
     *             {@code #class:} repository by the reference alone
     */
    public static Repository repository(String reference, List<DeclaredBean> beans, String step) {
        String name = reference.startsWith("#bean:")
                ? reference.substring("#bean:".length())
                : reference.startsWith("#") ? reference.substring(1) : reference;
        DeclaredBean bean = null;
        boolean assume = false;
        if (name.startsWith("class:") || name.startsWith("type:")) {
            String kind = name.substring(0, name.indexOf(':'));
            String type = BeanReader.className(reference.startsWith("#") ? reference : "#" + reference);
            bean = kind.equals("type") ? single(type, beans) : null;
            List<DeclaredBean> unknown = bean == null ? List.of() : unknown(bean.name(), beans);
            if (!unknown.isEmpty()) {
                // the storage of the one bean is known; the other beans are taken not to be of the type, as when one
                // is, Camel finds two beans and the route does not start, so no message is lost or sent twice
                String simple = type.substring(type.lastIndexOf('.') + 1);
                StringBuilder text = new StringBuilder(bean.source());
                for (DeclaredBean other : unknown) {
                    text.append("; bean ").append(other.name()).append(", from ").append(other.source())
                            .append(other.type() == null
                                    ? ", gives no class"
                                    : ", is of a class the model does not know (" + other.simpleType() + ")");
                }
                text.append(unknown.size() == 1
                        ? " and is taken not to be of type " + simple + ": if it is,"
                        : "; each is taken not to be of type " + simple + ": if one is,");
                text.append(" Camel finds two beans and the route does not start");
                bean = new DeclaredBean(bean.name(), bean.type(), text.toString());
                assume = true;
            }
            if (bean == null) {
                name = kind.equals("class") && step != null ? reference + " of " + step : reference;
                bean = new DeclaredBean(name, type, "the #" + kind + ": reference");
            } else {
                name = bean.name();
            }
        } else {
            for (DeclaredBean b : beans) {
                if (b.name().equals(name)) {
                    bean = b;
                }
            }
        }
        if (bean == null) {
            return Repository.either(name, "its bean is not declared in the route files");
        }
        if (bean.type() == null) {
            return Repository.either(name, bean.source() + " gives no class");
        }
        String found = "class " + bean.simpleType() + ", from " + bean.source();
        Entry entry = find(bean.type()).orElse(null);
        if (entry == null) {
            return Repository.either(name, found + ", is not one the model knows");
        }
        String text = entry.note() != null ? found + "; " + entry.note() : found;
        Repository repository;
        if (entry.storage() == Storage.MEMORY) {
            // a crash empties it: known from the route files, unless the class has a limit the model does not have
            repository = entry.note() != null || assume
                    ? Repository.memory(name).assumed(text) : Repository.memory(name);
        } else if (entry.storage() == Storage.CONFIGURED) {
            repository = Repository.either(name, text);
        } else {
            repository = Repository.persistent(name).assumed(text);
        }
        // a crash empties a repository in memory: it has nothing to recover, recoverable or not
        return entry.recoverable() || entry.storage() == Storage.MEMORY ? repository : repository.withoutRecovery();
    }

    /**
     * The one declared bean of type {@code type}, as far as this list tells, with the source that says it was found by
     * its type; null when there is none or more than one. A later bean with the same name replaces an earlier one.
     */
    private static DeclaredBean single(String type, List<DeclaredBean> beans) {
        if (type == null) {
            return null;
        }
        Map<String, DeclaredBean> byName = new LinkedHashMap<>();
        beans.forEach(b -> byName.put(b.name(), b));
        List<DeclaredBean> found = byName.values().stream().filter(b -> isOfType(b.type(), type)).toList();
        if (found.size() != 1) {
            return null;
        }
        DeclaredBean bean = found.get(0);
        String simple = type.substring(type.lastIndexOf('.') + 1);
        return new DeclaredBean(bean.name(), bean.type(), bean.source() + ", the one bean of type " + simple);
    }

    /**
     * The declared beans other than the one named that may be of any type as far as the model tells, in the order they
     * were declared: a bean that gives no class, or one whose class is not in the list and not of the JDK or Jakarta EE
     * (see {@link #platform}), such as {@code com.acme.MyRepo}, which may implement the type. A bean of a class of the
     * list is counted by {@link #single} as the list tells, not here. A later bean with the same name replaces an
     * earlier one.
     */
    private static List<DeclaredBean> unknown(String name, List<DeclaredBean> beans) {
        Map<String, DeclaredBean> byName = new LinkedHashMap<>();
        beans.forEach(b -> byName.put(b.name(), b));
        return byName.values().stream()
                .filter(b -> !b.name().equals(name))
                .filter(b -> b.type() == null || find(b.type()).isEmpty() && !platform(b.type()))
                .toList();
    }

    /**
     * Whether a type is of the JDK or Jakarta EE, so it is no repository: a class of {@code java.}, {@code javax.} or
     * {@code jakarta.} ({@code jakarta.persistence.EntityManagerFactory}), a class of {@code java.lang} by its simple
     * name ({@code String}), which needs no import, a primitive type or an array.
     */
    private static boolean platform(String type) {
        String raw = type.contains("<") ? type.substring(0, type.indexOf('<')).strip() : type.strip();
        if (raw.endsWith("]") || raw.startsWith("java.") || raw.startsWith("javax.") || raw.startsWith("jakarta.")) {
            return true;
        }
        if (raw.indexOf('.') >= 0) {
            return false;
        }
        if (PRIMITIVES.contains(raw)) {
            return true;
        }
        try {
            Class.forName("java.lang." + raw, false, RepositoryClasses.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static boolean isOfType(String beanType, String type) {
        if (beanType == null) {
            return false;
        }
        if (sameClass(beanType, type)) {
            return true;
        }
        Entry entry = find(beanType).orElse(null);
        return entry != null && (entry.kind() == Kind.IDEMPOTENT && sameClass(type, IDEMPOTENT_REPOSITORY)
                || entry.kind() == Kind.AGGREGATION && sameClass(type, AGGREGATION_REPOSITORY));
    }

    /** Whether two names are of the same class: equal, or with the same simple name when one has no package. */
    private static boolean sameClass(String a, String b) {
        if (a.indexOf('.') >= 0 && b.indexOf('.') >= 0) {
            return a.equals(b);
        }
        return a.substring(a.lastIndexOf('.') + 1).equals(b.substring(b.lastIndexOf('.') + 1));
    }
}
