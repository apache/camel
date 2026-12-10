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

import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.annotation.Inherited;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.spi.PackageScanFilter;
import org.apache.camel.spi.PackageScanResourceResolver;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.scan.AnnotatedWithAnyPackageScanFilter;
import org.apache.camel.support.scan.AnnotatedWithPackageScanFilter;
import org.apache.camel.support.scan.AssignableToPackageScanFilter;
import org.apache.camel.support.scan.DefaultPackageScanClassResolver;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.CompositeIndex;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexReader;
import org.jboss.jandex.IndexView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@JdkService("jandex-class-resolver")
public class JandexPackageScanClassResolver extends DefaultPackageScanClassResolver {

    private static final Logger LOG = LoggerFactory.getLogger(JandexPackageScanClassResolver.class);

    private static final String INDEX = "classpath:META-INF/jandex.*";
    private static final DotName INHERITED = DotName.createSimple(Inherited.class);
    // one view over all the indexes: a JAR's index only records the direct supertypes of its own classes, so a lookup
    // must follow a hierarchy into the other indexes (a user route extending RouteBuilder from camel-core-model)
    private IndexView index = CompositeIndex.create();

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        PackageScanResourceResolver resolver = PluginHelper.getPackageScanResourceResolver(getCamelContext());
        resolver.addClassLoader(getCamelContext().getApplicationContextClassLoader());
        resolver.start();

        var list = resolver.findResources(INDEX);

        List<IndexView> indexes = new ArrayList<>();

        for (Resource res : list) {
            if (res.getLocation().endsWith("jandex.idx")) {
                try (InputStream is = res.getInputStream()) {
                    if (is != null) {
                        LOG.debug("Reading jandex.idx from: {}", res.getLocation());
                        indexes.add(new IndexReader(is).read());
                    }
                }
            }
        }
        index = CompositeIndex.create(indexes);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        index = CompositeIndex.create();
    }

    @Override
    protected void find(PackageScanFilter test, String packageName, Set<Class<?>> classes) {
        // the indexes cover all the class loaders, so they are walked once instead of once per class loader
        String pkg = packageName.replace('/', '.');
        if (pkg.endsWith(".")) {
            // like the classpath scan, accept a trailing separator
            pkg = pkg.substring(0, pkg.length() - 1);
        }
        String prefix = pkg.isEmpty() ? "" : pkg + ".";

        Set<String> names = new LinkedHashSet<>();
        if (test instanceof AnnotatedWithPackageScanFilter ann) {
            findByAnnotation(ann.getAnnotation(), names);
        } else if (test instanceof AnnotatedWithAnyPackageScanFilter ann) {
            for (var c : ann.getAnnotations()) {
                findByAnnotation(c, names);
            }
        } else if (test instanceof AssignableToPackageScanFilter ann) {
            for (var c : ann.getParents()) {
                findBySubClass(c, names);
            }
        } else {
            // the index cannot narrow down other filters (such as the composite filter that addFilter creates)
            for (ClassInfo ci : index.getKnownClasses()) {
                names.add(ci.name().toString());
            }
        }

        for (String name : names) {
            if (name.startsWith(prefix)) {
                // loads the class and keeps it only when the filter matches
                addIfMatching(test, name.replace('.', '/') + ".class", classes);
            }
        }
    }

    private void findByAnnotation(Class<? extends Annotation> c, Set<String> names) {
        // the annotation, and the annotations annotated with it (AnnotatedWithPackageScanFilter checks meta annotations
        // one level deep), each with whether it is @Inherited
        Map<DotName, Boolean> types = new LinkedHashMap<>();
        types.put(DotName.createSimple(c), c.isAnnotationPresent(Inherited.class));
        for (var ai : index.getAnnotations(c)) {
            var at = ai.target();
            if (at.kind() == AnnotationTarget.Kind.CLASS && at.asClass().isAnnotation()) {
                types.put(at.asClass().name(), at.asClass().hasDeclaredAnnotation(INHERITED));
            }
        }

        for (var type : types.entrySet()) {
            for (var ai : index.getAnnotations(type.getKey())) {
                var at = ai.target();
                if (at.kind() == AnnotationTarget.Kind.CLASS) {
                    addCandidate(at.asClass(), names);
                    if (type.getValue()) {
                        // the subclasses inherit the annotation
                        for (ClassInfo sub : index.getAllKnownSubclasses(at.asClass().name())) {
                            addCandidate(sub, names);
                        }
                    }
                }
            }
        }
    }

    private static void addCandidate(ClassInfo ci, Set<String> names) {
        // annotation types are abstract, so they are skipped too
        if (ci.nestingType() == ClassInfo.NestingType.TOP_LEVEL && !ci.isAbstract()) {
            names.add(ci.name().toString());
        }
    }

    private void findBySubClass(Class<?> c, Set<String> names) {
        var found = c.isInterface() ? index.getAllKnownImplementations(c) : index.getAllKnownSubclasses(c);
        for (ClassInfo ci : found) {
            if (!ci.isAbstract()) {
                names.add(ci.name().toString());
            }
        }
    }

}
