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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The beans that {@link BeanReader} finds in a Java source ({@code @BindToRegistry}, {@code @Produces} with
 * {@code @Named}, {@code @Bean}), with their names and classes, and the beans of the XML DSL.
 */
class BeanReaderTest {

    private static final String JPA = "org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository";
    private static final String MEMORY = "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository";

    @Test
    void readsTheProducerMethodOfE1() {
        assertThat(BeanReader.readJava(E1AcceptanceTest.source("/JpaIdempotentRoute.java")))
                .containsExactly(
                        // camel run binds an @ApplicationScoped class as a bean too
                        new DeclaredBean("JpaIdempotentRoute", "JpaIdempotentRoute", "its @ApplicationScoped class"),
                        new DeclaredBean("jpaIdempotentRepository", JPA, "its @Produces method"));
    }

    @Test
    void readsAClassThatTheRuntimeBindsByAnAnnotationOfTheClass() {
        String source = """
                package com.acme;

                @org.springframework.stereotype.Service
                public class Other {
                }

                @Component("audit")
                class Audit {
                }

                @Singleton
                @Named("hooks")
                class Hook {
                }

                @Named("plain")
                class Plain {
                }

                @ApplicationScoped
                @Named
                class Named {
                }

                @Service
                interface Api {
                }
                """;
        assertThat(BeanReader.readJava(source)).containsExactly(
                // the loader of a Java source gives the full name of the class, and the runtime keeps it
                new DeclaredBean("com.acme.Other", "Other", "its @Service class"),
                new DeclaredBean("audit", "Audit", "its @Component class"),
                new DeclaredBean("hooks", "Hook", "its @Singleton class"),
                new DeclaredBean("named", "Named", "its @ApplicationScoped class"));
        assertThat(BeanReader.readJavaCode(source).get(0).init()).startsWith("has beanPostProcess");
    }

    @Test
    void namesABindToRegistryMethodOrFieldByItsValueElseByItsName() {
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;

                public class MyRoute extends RouteBuilder {

                    @BindToRegistry("keys")
                    public MemoryIdempotentRepository repository() {
                        return new MemoryIdempotentRepository();
                    }

                    @BindToRegistry(lazy = true)
                    public MemoryIdempotentRepository lazyKeys() {
                        return new MemoryIdempotentRepository();
                    }

                    @BindToRegistry
                    private final MemoryIdempotentRepository fieldKeys = new MemoryIdempotentRepository(500);

                    @org.apache.camel.BindToRegistry(value = "qualified")
                    MemoryIdempotentRepository other;

                    public void configure() {
                        from("file:in").idempotentConsumer(body()).idempotentRepository("keys").to("http:api");
                    }
                }
                """;
        assertThat(BeanReader.readJava(source)).containsExactly(
                new DeclaredBean("keys", MEMORY, "its @BindToRegistry method"),
                new DeclaredBean("lazyKeys", MEMORY, "its @BindToRegistry method"),
                new DeclaredBean("fieldKeys", MEMORY, "its @BindToRegistry field"),
                new DeclaredBean("qualified", MEMORY, "its @BindToRegistry field"));
    }

    @Test
    void namesAProducerAsCamelRunAndCdiNameIt() {
        String source = """
                import jakarta.enterprise.inject.Produces;
                import jakarta.inject.Inject;
                import jakarta.inject.Named;

                public class Beans {

                    @Produces
                    @Named
                    JpaMessageIdRepository byMethod() {
                        return null;
                    }

                    @Produces @Named
                    JpaMessageIdRepository getKeys() {
                        return null;
                    }

                    @Produces @Named
                    boolean isReady() {
                        return true;
                    }

                    @Produces
                    JpaMessageIdRepository noName() {
                        return null;
                    }

                    @Named("onlyNamed")
                    JpaMessageIdRepository named() {
                        return null;
                    }

                    @Inject
                    void setRepository(JpaMessageIdRepository repository) {
                    }

                    @Named("injected")
                    JpaMessageIdRepository injectionPoint;

                    @Produces
                    @Named(value = "field")
                    JpaMessageIdRepository repositoryField = new JpaMessageIdRepository();
                }
                """;
        assertThat(BeanReader.readJava(source)).containsExactly(
                new DeclaredBean("byMethod", "JpaMessageIdRepository", "its @Produces method"),
                // Quarkus (CDI) names it by the property, camel run by the method
                new DeclaredBean("keys", "JpaMessageIdRepository", "its @Produces method"),
                new DeclaredBean("getKeys", "JpaMessageIdRepository", "its @Produces method"),
                new DeclaredBean("ready", "boolean", "its @Produces method"),
                new DeclaredBean("isReady", "boolean", "its @Produces method"),
                // camel run binds a producer without @Named by the method
                new DeclaredBean("noName", "JpaMessageIdRepository", "its @Produces method"),
                new DeclaredBean("onlyNamed", "JpaMessageIdRepository", "its @Named method"),
                new DeclaredBean("field", "JpaMessageIdRepository", "its @Produces field"));
    }

    @Test
    void findsTheRepositoryOfAGetterByTheNameCamelRunGivesIt() {
        String source = """
                import jakarta.enterprise.inject.Produces;
                import jakarta.inject.Named;
                import org.apache.camel.builder.RouteBuilder;
                import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;

                public class MyRoute extends RouteBuilder {

                    @Produces
                    @Named
                    public MemoryIdempotentRepository getKeys() {
                        return new MemoryIdempotentRepository();
                    }

                    public void configure() {
                        from("file:in").idempotentConsumer(body()).idempotentRepository("getKeys").to("http:api");
                    }
                }
                """;
        assertThat(RepositoryClasses.repository("getKeys", BeanReader.readJava(source)).persistent()).isFalse();
        assertThat(RepositoryClasses.repository("keys", BeanReader.readJava(source)).persistent()).isFalse();
    }

    @Test
    void skipsTheProducesOfJaxRs() {
        String byName = """
                import jakarta.ws.rs.Produces;

                public class Resource {

                    @Produces
                    public String bare() {
                        return "";
                    }

                    @Produces("application/json")
                    public String json() {
                        return "{}";
                    }
                }
                """;
        String byWildcard = """
                import jakarta.ws.rs.*;

                public class Resource {

                    @Produces()
                    public String bare() {
                        return "";
                    }
                }
                """;
        assertThat(BeanReader.readJava(byName)).isEmpty();
        assertThat(BeanReader.readJava(byWildcard)).isEmpty();
        // an empty @Produces() of CDI is still a producer
        assertThat(BeanReader.readJava("""
                import jakarta.enterprise.inject.Produces;

                public class Beans {

                    @Produces()
                    public String text() {
                        return "";
                    }
                }
                """)).containsExactly(new DeclaredBean("text", "String", "its @Produces method"));
    }

    @Test
    void namesASpringBeanByEachOfItsNamesElseByTheMethod() {
        String source = """
                import org.springframework.context.annotation.Bean;
                import org.apache.camel.processor.idempotent.kafka.KafkaIdempotentRepository;

                public class Config {

                    @Bean
                    public KafkaIdempotentRepository createRepo() {
                        KafkaIdempotentRepository repo = new KafkaIdempotentRepository("myrepo", "localhost:9091");
                        return repo;
                    }

                    @Bean(name = { "first", "second" })
                    public Object both() {
                        return new org.apache.camel.processor.aggregate.MemoryAggregationRepository(true);
                    }

                    @Bean("generic")
                    public <T> KeyValueRepository<String, T> generic() {
                        return create();
                    }
                }
                """;
        String kafka = "org.apache.camel.processor.idempotent.kafka.KafkaIdempotentRepository";
        String memory = "org.apache.camel.processor.aggregate.MemoryAggregationRepository";
        assertThat(BeanReader.readJava(source)).containsExactly(
                new DeclaredBean("createRepo", kafka, "its @Bean method"),
                new DeclaredBean("first", memory, "its @Bean method"),
                new DeclaredBean("second", memory, "its @Bean method"),
                new DeclaredBean("generic", "KeyValueRepository", "its @Bean method"));
    }

    @Test
    void givesEveryNameOfAMemberWithSeveralAnnotations() {
        String source = """
                import jakarta.inject.Named;
                import org.apache.camel.BindToRegistry;
                import org.springframework.context.annotation.Bean;

                public class Config {

                    @Bean
                    @Named("n")
                    public MemoryIdempotentRepository x() {
                        return new MemoryIdempotentRepository();
                    }

                    @BindToRegistry("b")
                    @Named("m")
                    public MemoryIdempotentRepository y() {
                        return new MemoryIdempotentRepository();
                    }
                }
                """;
        assertThat(BeanReader.readJava(source)).extracting(DeclaredBean::name, DeclaredBean::source).containsExactly(
                // camel run binds x by @Named, Spring by the method
                tuple("n", "its @Named method"),
                tuple("x", "its @Named method"),
                // Camel binds y by @BindToRegistry, camel run also by @Named
                tuple("b", "its @BindToRegistry method"),
                tuple("m", "its @BindToRegistry method"));
    }

    @Test
    void keepsTheArrayOfAnArrayType() {
        String source = """
                import org.springframework.context.annotation.Bean;
                import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;

                public class Config {

                    @Bean
                    public MemoryIdempotentRepository[] repositories() {
                        return null;
                    }
                }
                """;
        String type = "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository[]";
        assertThat(BeanReader.readJava(source)).containsExactly(new DeclaredBean("repositories", type, "its @Bean method"));
        assertThat(RepositoryClasses.find(type)).isEmpty();
    }

    @Test
    void skipsABeanAnnotationThatIsNotSprings() {
        String source = """
                import io.micronaut.context.annotation.Bean;

                public class Config {

                    @Bean
                    public MemoryIdempotentRepository keys() {
                        return new MemoryIdempotentRepository();
                    }
                }
                """;
        assertThat(BeanReader.readJava(source)).isEmpty();
    }

    @Test
    void readsTheClassOnlyFromTheTwoExactShapesOfABody() {
        String source = """
                public class Config {

                    @BindToRegistry("reassigned")
                    public IdempotentRepository reassigned(boolean b) {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        if (b) {
                            r = jdbc();
                        }
                        return r;
                    }

                    @BindToRegistry("built")
                    public IdempotentRepository built() {
                        return new JdbcBuilder().memory();
                    }

                    @BindToRegistry("called")
                    public IdempotentRepository called() {
                        return new MemoryIdempotentRepository().self();
                    }

                    @BindToRegistry("anonymous")
                    public IdempotentRepository anonymous() {
                        return new MemoryIdempotentRepository() {
                        };
                    }

                    @BindToRegistry("generic")
                    public IdempotentRepository generic() {
                        return new MemoryIdempotentRepository<>(10);
                    }

                    @BindToRegistry("last")
                    public IdempotentRepository last() {
                        IdempotentRepository r = jdbc();
                        r = new MemoryIdempotentRepository();
                        return r;
                    }

                    @BindToRegistry("branches")
                    public IdempotentRepository branches(boolean p) {
                        IdempotentRepository r;
                        if (p) {
                            r = new FileIdempotentRepository();
                        } else {
                            r = new MemoryIdempotentRepository();
                        }
                        return r;
                    }

                    @BindToRegistry("same")
                    public IdempotentRepository same(boolean p) {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        if (p) {
                            r = new MemoryIdempotentRepository(10);
                        }
                        return r;
                    }

                    @BindToRegistry("inner")
                    public IdempotentRepository inner() {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        Supplier<Object> s = new Supplier<>() {
                            public Object get() {
                                Object r = new FileIdempotentRepository();
                                return r;
                            }
                        };
                        Runnable task = () -> {
                            Object r2 = new FileIdempotentRepository();
                            return;
                        };
                        class Local {
                            Object r = new FileIdempotentRepository();
                        }
                        return r;
                    }

                    @BindToRegistry("switchReturn")
                    public IdempotentRepository switchReturn(int k) {
                        switch (k) {
                            case 1 -> {
                                return new FileIdempotentRepository();
                            }
                            default -> {
                            }
                        }
                        return new MemoryIdempotentRepository();
                    }

                    @BindToRegistry("switchAssign")
                    public IdempotentRepository switchAssign(int k) {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        switch (k) {
                            case 1 -> {
                                r = new FileIdempotentRepository();
                            }
                            default -> {
                            }
                        }
                        return r;
                    }

                    @BindToRegistry("setters")
                    public IdempotentRepository setters() {
                        // a comment is not a statement
                        var r = new MemoryIdempotentRepository();
                        r.setCacheSize(10);
                        return r;
                    }

                    @BindToRegistry("otherCall")
                    public IdempotentRepository otherCall() {
                        MemoryIdempotentRepository r = new MemoryIdempotentRepository();
                        log(r);
                        return r;
                    }

                    @BindToRegistry("block")
                    public IdempotentRepository block() {
                        {
                            IdempotentRepository r = new FileIdempotentRepository();
                        }
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        return r;
                    }

                    @BindToRegistry("thisField")
                    public IdempotentRepository thisField(IdempotentRepository r) {
                        this.r = new MemoryIdempotentRepository();
                        return r;
                    }

                    @BindToRegistry("otherField")
                    public IdempotentRepository otherField(IdempotentRepository repo) {
                        h.repo = new MemoryIdempotentRepository();
                        return repo;
                    }

                    @BindToRegistry("qualifiedField")
                    public IdempotentRepository qualifiedField(IdempotentRepository r) {
                        a.b.r = new MemoryIdempotentRepository();
                        return r;
                    }

                    @BindToRegistry("setterAssigns")
                    public IdempotentRepository setterAssigns() {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        r.setCacheSize((r = new FileIdempotentRepository()) != null ? 1 : 2);
                        return r;
                    }

                    @BindToRegistry("setterTernary")
                    public IdempotentRepository setterTernary(boolean b) {
                        IdempotentRepository r = new MemoryIdempotentRepository();
                        r.setFoo(b ? r = new FileIdempotentRepository() : null);
                        return r;
                    }

                    @BindToRegistry("setterCompares")
                    public IdempotentRepository setterCompares() {
                        final IdempotentRepository r = new MemoryIdempotentRepository();
                        r.setFoo(r == null);
                        return r;
                    }

                    @BindToRegistry
                    IdempotentRepository a = new MemoryIdempotentRepository(), b = new FileIdempotentRepository();
                }
                """;
        String declared = "IdempotentRepository";
        String memory = "MemoryIdempotentRepository";
        assertThat(BeanReader.readJava(source)).extracting(DeclaredBean::name, DeclaredBean::type).containsExactly(
                // anything but the two exact shapes gives the declared type
                tuple("reassigned", declared),
                tuple("built", declared),
                tuple("called", declared),
                tuple("anonymous", declared),
                tuple("generic", memory),
                tuple("last", declared),
                tuple("branches", declared),
                tuple("same", declared),
                tuple("inner", declared),
                tuple("switchReturn", declared),
                tuple("switchAssign", declared),
                // a variable, then only its setters, then its return
                tuple("setters", memory),
                tuple("otherCall", declared),
                // a block before the declaration, an assignment of a field, and a setter that assigns the variable
                tuple("block", declared),
                tuple("thisField", declared),
                tuple("otherField", declared),
                tuple("qualifiedField", declared),
                tuple("setterAssigns", declared),
                tuple("setterTernary", declared),
                // a comparison in a setter does not assign it
                tuple("setterCompares", memory),
                // each field of a declaration, which Camel binds each, with its own initializer
                tuple("a", memory),
                tuple("b", "FileIdempotentRepository"));
    }

    @Test
    void readsTheClassOfAKnownStaticFactory() {
        String source = """
                import static org.apache.camel.support.processor.idempotent.FileIdempotentRepository.fileIdempotentRepository;

                import java.io.File;

                import org.apache.camel.BindToRegistry;
                import org.apache.camel.spi.IdempotentRepository;
                import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;

                public class Repositories {

                    @BindToRegistry
                    public IdempotentRepository returned() {
                        return MemoryIdempotentRepository.memoryIdempotentRepository(200);
                    }

                    @BindToRegistry
                    public IdempotentRepository declared() {
                        IdempotentRepository repository = MemoryIdempotentRepository.memoryIdempotentRepositoryFifo(10);
                        return repository;
                    }

                    @BindToRegistry
                    IdempotentRepository field = MemoryIdempotentRepository.memoryIdempotentRepository();

                    @BindToRegistry
                    IdempotentRepository staticImport = fileIdempotentRepository(new File("keys.dat"));

                    @BindToRegistry
                    IdempotentRepository qualified
                            = org.apache.camel.support.processor.idempotent.FileIdempotentRepository
                                    .fileIdempotentRepository("keys.dat", 100);

                    @BindToRegistry
                    IdempotentRepository otherMethod = MemoryIdempotentRepository.create();

                    @BindToRegistry
                    IdempotentRepository otherClass = Repositories.memoryIdempotentRepository();

                    @BindToRegistry
                    IdempotentRepository callOnIt = MemoryIdempotentRepository.memoryIdempotentRepository().wrapped();
                }
                """;
        String file = "org.apache.camel.support.processor.idempotent.FileIdempotentRepository";
        String declared = "org.apache.camel.spi.IdempotentRepository";
        assertThat(BeanReader.readJava(source)).extracting(DeclaredBean::name, DeclaredBean::type).containsExactly(
                tuple("returned", MEMORY),
                tuple("declared", MEMORY),
                tuple("field", MEMORY),
                tuple("staticImport", file),
                tuple("qualified", file),
                tuple("otherMethod", declared),
                tuple("otherClass", declared),
                tuple("callOnIt", declared));
    }

    @Test
    void letsAMethodOfTheSourceShadowAStaticImport() {
        // the call is to the method of the source, not to the factory of the static import (JLS 15.12.1)
        String source
                = """
                        import static org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository.memoryIdempotentRepository;

                        import org.apache.camel.BindToRegistry;
                        import org.apache.camel.spi.IdempotentRepository;

                        public class Repositories {

                            @BindToRegistry
                            public IdempotentRepository keys() {
                                return memoryIdempotentRepository(200);
                            }

                            static IdempotentRepository memoryIdempotentRepository(int size) {
                                return new JdbcMessageIdRepository();
                            }
                        }
                        """;
        assertThat(BeanReader.readJava(source)).extracting(DeclaredBean::type)
                .containsExactly("org.apache.camel.spi.IdempotentRepository");
    }

    @Test
    void takesTheDeclaredTypeWhenTheReturnsDiffer() {
        String source = """
                public class Config {

                    @BindToRegistry("keys")
                    public IdempotentRepository keys(boolean persistent) {
                        if (persistent) {
                            return new FileIdempotentRepository();
                        }
                        return new MemoryIdempotentRepository();
                    }
                }
                """;
        assertThat(BeanReader.readJava(source))
                .containsExactly(new DeclaredBean("keys", "IdempotentRepository", "its @BindToRegistry method"));
    }

    @Test
    void skipsANameGivenByAConstant() {
        String source = """
                public class Config {

                    static final String NAME = "keys";

                    @BindToRegistry(NAME)
                    public MemoryIdempotentRepository keys() {
                        return new MemoryIdempotentRepository();
                    }
                }
                """;
        assertThat(BeanReader.readJava(source)).isEmpty();
    }

    @Test
    void ignoresAnnotationsInCommentsStringsParametersAndOnTypes() {
        String source = """
                // @BindToRegistry("commented") public MemoryIdempotentRepository commented() {}
                /* @Bean public MemoryIdempotentRepository block() { return null; } */
                @Named("type")
                @BindToRegistry("typeToo")
                public class MyRoute extends RouteBuilder {

                    String text = "@Bean public MemoryIdempotentRepository inString() { return null; }";

                    String block = \"""
                            @BindToRegistry("inTextBlock")
                            public MemoryIdempotentRepository textBlock() { return null; }
                            \""";

                    char quote = '"';

                    public void configure(@Named("parameter") Object parameter) {
                        from("file:in").to("http:api");
                    }

                    @BindToRegistry("after")
                    public MemoryIdempotentRepository after() {
                        return new MemoryIdempotentRepository();
                    }
                }
                """;
        assertThat(BeanReader.readJava(source))
                .containsExactly(new DeclaredBean("after", "MemoryIdempotentRepository", "its @BindToRegistry method"));
    }

    @Test
    void readsNothingFromAnEmptySource() {
        assertThat(BeanReader.readJava("")).isEmpty();
        assertThat(BeanReader.readJava(null)).isEmpty();
    }

    @Test
    void readsTheTypeOfAnXmlBean() {
        assertThat(BeanReader.xmlBean("repo", "org.apache.camel.processor.aggregate.MemoryAggregationRepository"))
                .isEqualTo(new DeclaredBean(
                        "repo", "org.apache.camel.processor.aggregate.MemoryAggregationRepository", "its bean element"));
        assertThat(BeanReader.xmlBean("repo", "#class:com.foo.MyRepository('a', 2)").type()).isEqualTo("com.foo.MyRepository");
        assertThat(BeanReader.xmlBean("repo", "#type:com.foo.MyRepository").type()).isEqualTo("com.foo.MyRepository");
        assertThat(BeanReader.xmlBean("repo", null).type()).isNull();
        assertThat(BeanReader.xmlBean("repo", " ").type()).isNull();
    }

    @Test
    void theClassOfAnExpressionThatCreatesAnObject() {
        assertThat(BeanReader.classOf("new com.acme.Repo(1, \"x\")")).isEqualTo("com.acme.Repo");
        assertThat(BeanReader.classOf("new MemoryIdempotentRepository<>()")).isEqualTo("MemoryIdempotentRepository");
        assertThat(BeanReader.classOf("MemoryIdempotentRepository.memoryIdempotentRepository(200)"))
                .isEqualTo("org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository");
        assertThat(BeanReader.classOf("fileIdempotentRepository(new File(\"x\"))"))
                .isEqualTo("org.apache.camel.support.processor.idempotent.FileIdempotentRepository");
        // not the class of a call that only names a new object in its arguments, nor a variable
        assertThat(BeanReader.classOf("wrap(new MemoryIdempotentRepository())")).isNull();
        assertThat(BeanReader.classOf("com.acme.Other.memoryIdempotentRepository(1)")).isNull();
        assertThat(BeanReader.classOf("repo")).isNull();
        // an anonymous subclass, or what a call on the new object returns, is not an instance of the class named
        assertThat(BeanReader.classOf("new MemoryIdempotentRepository() { }")).isNull();
        assertThat(BeanReader.classOf("new com.acme.Repo<>(\"a)\") {}")).isNull();
        assertThat(BeanReader.classOf("new com.acme.Factory().repository()")).isNull();
        assertThat(BeanReader.classOf("MemoryIdempotentRepository.memoryIdempotentRepository(200).toString()"))
                .isNull();
        assertThat(BeanReader.classOf("new com.acme.Repo(\")\")")).isEqualTo("com.acme.Repo");
    }
}
