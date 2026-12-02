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
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.jandex.scan.Greeter;
import org.apache.camel.jandex.scan.Scanned;
import org.apache.camel.jandex.scan.a.AlphaBean;
import org.apache.camel.jandex.scan.a.sub.SubBean;
import org.apache.camel.jandex.scan.ab.OtherBean;
import org.jboss.jandex.IndexWriter;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The resolver answers from the jandex.idx files instead of scanning the classpath, so it must still honor the two
 * things a classpath scan honors by construction: the package to scan, and the filter that decides which classes match.
 */
public class JandexPackageScanClassResolverTest {

    private static final String PACKAGE_A = "org.apache.camel.jandex.scan.a";

    @TempDir
    Path indexDir;

    private URLClassLoader indexLoader;
    private CamelContext context;
    private JandexPackageScanClassResolver resolver;

    @BeforeEach
    public void setUp() throws Exception {
        // index the fixture classes into a META-INF/jandex.idx that only this test sees
        Indexer indexer = new Indexer();
        for (Class<?> clazz : new Class<?>[] { AlphaBean.class, SubBean.class, OtherBean.class }) {
            indexer.indexClass(clazz);
        }
        Path file = Files.createDirectories(indexDir.resolve("META-INF")).resolve("jandex.idx");
        try (OutputStream os = Files.newOutputStream(file)) {
            new IndexWriter(os).write(indexer.complete());
        }

        indexLoader = new URLClassLoader(new URL[] { indexDir.toUri().toURL() }, getClass().getClassLoader());
        context = new DefaultCamelContext();
        context.setApplicationContextClassLoader(indexLoader);

        resolver = new JandexPackageScanClassResolver();
        resolver.setCamelContext(context);
        resolver.start();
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
}
