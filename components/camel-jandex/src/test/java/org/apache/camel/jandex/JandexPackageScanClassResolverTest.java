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
package org.apache.camel.jandex;

import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.jandex.scan.BaseBean;
import org.apache.camel.jandex.scan.Greeter;
import org.apache.camel.jandex.scan.InheritedBase;
import org.apache.camel.jandex.scan.Scanned;
import org.apache.camel.jandex.scan.a.AlphaBean;
import org.apache.camel.jandex.scan.a.ChildBean;
import org.apache.camel.jandex.scan.a.sub.SubBean;
import org.apache.camel.jandex.scan.ab.OtherBean;
import org.apache.camel.jandex.scan.ab.OtherChildBean;
import org.apache.camel.jandex.scan.meta.InheritedScanned;
import org.apache.camel.jandex.scan.meta.InheritingBean;
import org.apache.camel.jandex.scan.meta.Stereotype;
import org.apache.camel.jandex.scan.meta.StereotypedBean;
import org.apache.camel.jandex.scan.split.AbstractGreeter;
import org.apache.camel.jandex.scan.split.ConcreteGreeter;
import org.apache.camel.jandex.scan.split.LeafBean;
import org.apache.camel.jandex.scan.split.MiddleBean;
import org.apache.camel.support.scan.DefaultPackageScanClassResolver;
import org.jboss.jandex.IndexWriter;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The resolver answers from the jandex.idx files instead of scanning the classpath, so it must still honor the two
 * things a classpath scan honors by construction: the package to scan, and the filter that decides which classes match.
 */
public class JandexPackageScanClassResolverTest {

    private static final String PACKAGE_A = "org.apache.camel.jandex.scan.a";
    private static final String PACKAGE_META = "org.apache.camel.jandex.scan.meta";
    private static final String PACKAGE_SPLIT = "org.apache.camel.jandex.scan.split";

    @TempDir
    Path indexDir;

    private URLClassLoader indexLoader;
    private CamelContext context;
    private JandexPackageScanClassResolver resolver;

    @BeforeEach
    public void setUp() throws Exception {
        // index the fixture classes into META-INF/jandex.idx files that only this test sees. The second index plays a
        // user JAR whose classes extend classes of the first one, which only records their own direct supertypes
        Path main = writeIndex("main", AlphaBean.class, SubBean.class, OtherBean.class, Stereotype.class,
                StereotypedBean.class, InheritedScanned.class, InheritedBase.class, InheritingBean.class, BaseBean.class,
                ChildBean.class, OtherChildBean.class, AbstractGreeter.class, MiddleBean.class);
        Path user = writeIndex("user", ConcreteGreeter.class, LeafBean.class);

        indexLoader = new URLClassLoader(
                new URL[] { main.toUri().toURL(), user.toUri().toURL() }, getClass().getClassLoader());
        context = new DefaultCamelContext();
        context.setApplicationContextClassLoader(indexLoader);

        resolver = new JandexPackageScanClassResolver();
        resolver.setCamelContext(context);
        resolver.start();
    }

    private Path writeIndex(String name, Class<?>... classes) throws Exception {
        Indexer indexer = new Indexer();
        for (Class<?> clazz : classes) {
            indexer.indexClass(clazz);
        }
        Path root = indexDir.resolve(name);
        Path file = Files.createDirectories(root.resolve("META-INF")).resolve("jandex.idx");
        try (OutputStream os = Files.newOutputStream(file)) {
            new IndexWriter(os).write(indexer.complete());
        }
        return root;
    }

    @AfterEach
    public void tearDown() throws Exception {
        resolver.stop();
        context.stop();
        indexLoader.close();
    }

    @Test
    public void findAnnotatedOnlyInPackageAndSubPackages() {
        // OtherBean is annotated too, but lives in the sibling package scan.ab
        assertEquals(Set.of(AlphaBean.class, SubBean.class), resolver.findAnnotated(Scanned.class, PACKAGE_A));
    }

    @Test
    public void findAnnotatedAnyOnlyInPackage() {
        assertEquals(Set.of(AlphaBean.class, SubBean.class), resolver.findAnnotated(Set.of(Scanned.class), PACKAGE_A));
    }

    @Test
    public void findImplementationsOnlyInPackage() {
        assertEquals(Set.of(OtherBean.class),
                resolver.findImplementations(Greeter.class, "org.apache.camel.jandex.scan.ab"));
    }

    @Test
    public void findSubclassesOnlyInPackage() {
        // a class parent is looked up as a subclass, not as an implementation; OtherChildBean is in the sibling scan.ab
        assertEquals(Set.of(ChildBean.class), resolver.findImplementations(BaseBean.class, PACKAGE_A));
    }

    @Test
    public void findImplementationsAcrossIndexes() {
        // ConcreteGreeter implements Greeter through AbstractGreeter, which is in the other index, like a user route
        // extending RouteBuilder implements RoutesBuilder through camel-core-model
        assertEquals(Set.of(ConcreteGreeter.class), resolver.findImplementations(Greeter.class, PACKAGE_SPLIT));
    }

    @Test
    public void findPackageWithTrailingSeparator() {
        // the classpath scan accepts a trailing separator, so the index must not turn it into a prefix that never matches
        Set<Class<?>> expected = Set.of(AlphaBean.class, SubBean.class);

        assertEquals(expected, resolver.findAnnotated(Scanned.class, PACKAGE_A + "."));
        assertEquals(expected, resolver.findAnnotated(Scanned.class, PACKAGE_A.replace('.', '/') + "/"));
    }

    @Test
    public void findByFilterUsesTheFilter() {
        // the index cannot answer an arbitrary filter, so the filter itself must decide
        assertEquals(Set.of(SubBean.class),
                resolver.findByFilter(type -> type.getSimpleName().startsWith("Sub"), "org.apache.camel.jandex.scan"));
    }

    @Test
    public void findAnnotatedAppliesTheAddedFilters() {
        // addFilter wraps the annotation filter in a composite filter, which the index cannot answer by itself
        resolver.addFilter(type -> type != SubBean.class);

        assertEquals(Set.of(AlphaBean.class), resolver.findAnnotated(Scanned.class, PACKAGE_A));
    }

    @Test
    public void findAnnotatedMatchesMetaAnnotations() throws Exception {
        // StereotypedBean carries @Scanned through @Stereotype. The classpath scan also returns the annotation type
        // @Stereotype itself (annotated with @Scanned), which the index skips like any other abstract type
        assertTrue(classpathScan(Scanned.class, PACKAGE_META).contains(StereotypedBean.class),
                "the classpath scan that the index replaces");
        assertEquals(Set.of(StereotypedBean.class), resolver.findAnnotated(Scanned.class, PACKAGE_META));
    }

    @Test
    public void findAnnotatedMatchesInheritedAnnotations() throws Exception {
        // InheritingBean is not annotated itself, it inherits @InheritedScanned from InheritedBase (in another package)
        Set<Class<?>> expected = Set.of(InheritingBean.class);

        assertEquals(expected, classpathScan(InheritedScanned.class, PACKAGE_META),
                "the classpath scan that the index replaces");
        assertEquals(expected, resolver.findAnnotated(InheritedScanned.class, PACKAGE_META));
    }

    @Test
    public void findAnnotatedMatchesInheritedAnnotationsAcrossIndexes() throws Exception {
        // InheritedBase and MiddleBean are in one index, LeafBean extends MiddleBean in the other
        Set<Class<?>> expected = Set.of(MiddleBean.class, LeafBean.class);

        assertEquals(expected, classpathScan(InheritedScanned.class, PACKAGE_SPLIT),
                "the classpath scan that the index replaces");
        assertEquals(expected, resolver.findAnnotated(InheritedScanned.class, PACKAGE_SPLIT));
    }

    private static Set<Class<?>> classpathScan(Class<? extends Annotation> annotation, String packageName)
            throws Exception {
        try (DefaultPackageScanClassResolver classpath = new DefaultPackageScanClassResolver()) {
            return classpath.findAnnotated(annotation, packageName);
        }
    }
}
