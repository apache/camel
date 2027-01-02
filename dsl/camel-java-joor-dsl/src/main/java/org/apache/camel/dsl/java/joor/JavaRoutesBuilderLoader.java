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
package org.apache.camel.dsl.java.joor;

import java.io.FileNotFoundException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Configuration;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.dsl.support.ExtendedRouteBuilderLoaderSupport;
import org.apache.camel.language.joor.CamelJoorClassLoader;
import org.apache.camel.language.joor.CompilationUnit;
import org.apache.camel.language.joor.JavaJoorClassLoader;
import org.apache.camel.language.joor.MultiCompile;
import org.apache.camel.spi.CamelBeanPostProcessor;
import org.apache.camel.spi.CompilePostProcessor;
import org.apache.camel.spi.CompilePreProcessor;
import org.apache.camel.spi.CompileStrategy;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceAware;
import org.apache.camel.spi.annotations.RoutesLoader;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.RouteWatcherReloadStrategy;
import org.apache.camel.support.compile.BindToRegistryCompilePostProcessor;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.dsl.java.joor.Helper.determineName;

@ManagedResource(description = "Managed JavaRoutesBuilderLoader")
@RoutesLoader(JavaRoutesBuilderLoader.EXTENSION)
public class JavaRoutesBuilderLoader extends ExtendedRouteBuilderLoaderSupport {

    public static final String EXTENSION = "java";

    private static final Logger LOG = LoggerFactory.getLogger(JavaRoutesBuilderLoader.class);

    private final ConcurrentMap<Collection<Resource>, CompilationUnit.Result> compiled = new ConcurrentHashMap<>();
    private final Map<String, Resource> nameToResource = new HashMap<>();
    private JavaJoorClassLoader classLoader;
    private CamelBeanPostProcessor beanPostProcessor;

    public JavaRoutesBuilderLoader() {
        super(EXTENSION);
    }

    @Override
    protected void doBuild() throws Exception {
        super.doBuild();

        // register jOOR classloader to camel, so we are able to load classes we have compiled
        CamelContext context = getCamelContext();
        if (context != null) {
            // use existing class loader if available
            classLoader = (JavaJoorClassLoader) context.getClassResolver().getClassLoader("JavaJoorClassLoader");
            if (classLoader == null) {
                classLoader = new JavaJoorClassLoader();
                context.getClassResolver().addClassLoader(classLoader);
            }
            // use work dir for classloader as it writes compiled classes to disk
            CompileStrategy cs = context.getCamelContextExtension().getContextPlugin(CompileStrategy.class);
            if (cs != null && cs.getWorkDir() != null) {
                classLoader.setCompileDirectory(cs.getWorkDir());
            }
            beanPostProcessor = PluginHelper.getBeanPostProcessor(context);
        }
    }

    @Override
    public void preParseRoute(Resource resource) throws Exception {
        Collection<Resource> key = List.of(resource);
        preParseRoutes(key);
    }

    @Override
    public void preParseRoutes(Collection<Resource> resources) throws Exception {
        CompilationUnit.Result result = compiled.get(resources);
        if (result == null) {
            result = compileResources(resources);
            compiled.put(resources, result);
        }
    }

    @Override
    protected RouteBuilder doLoadRouteBuilder(Resource resource) throws Exception {
        Collection<Resource> key = List.of(resource);
        CompilationUnit.Result result = compiled.get(key);
        if (result == null) {
            result = compileResources(key);
            compiled.put(key, result);
        }

        Collection<RoutesBuilder> answer = doLoadRoutesBuilders(key);
        if (answer.size() == 1) {
            RoutesBuilder builder = answer.iterator().next();
            return (RouteBuilder) builder;
        }

        return super.doLoadRouteBuilder(resource);
    }

    @Override
    protected Collection<RoutesBuilder> doLoadRoutesBuilders(Collection<Resource> resources) throws Exception {
        Collection<RoutesBuilder> answer = new ArrayList<>();

        // remove from pre-compiled
        CompilationUnit.Result result = compiled.remove(resources);
        if (result == null) {
            result = compileResources(resources);
        }

        for (String className : result.getClassNames()) {
            Object obj = null;

            Class<?> clazz = result.getClass(className);
            if (clazz != null) {
                BindToRegistry bir = clazz.getAnnotation(BindToRegistry.class);
                boolean skip = clazz.isInterface() || Modifier.isAbstract(clazz.getModifiers())
                        || Modifier.isPrivate(clazz.getModifiers()) || (bir != null && bir.lazy());
                // must have a default no-arg constructor to be able to create an instance
                boolean ctr = ObjectHelper.hasDefaultNoArgConstructor(clazz);
                if (ctr && !skip) {
                    // create a new instance of the class
                    try {
                        obj = getCamelContext().getInjector().newInstance(clazz, false);
                        if (obj != null) {
                            LOG.debug("Compiled: {} -> {}", className, obj);

                            // inject context and resource
                            CamelContextAware.trySetCamelContext(obj, getCamelContext());
                            ResourceAware.trySetResource(obj, nameToResource.get(className));
                        }
                    } catch (Exception e) {
                        throw new RuntimeCamelException("Cannot create instance of class: " + className, e);
                    }
                }
            }

            // support custom annotation scanning post compilation
            // such as to register custom beans, type converters, etc.
            for (CompilePostProcessor pre : getCompilePostProcessors()) {
                byte[] byteCode = result.getByteCode(className);
                pre.postCompile(getCamelContext(), className, clazz, byteCode, obj);
            }
            if (obj == null && clazz != null && isNotBound(clazz)) {
                // logs why the bean is not in the registry
                new BindToRegistryCompilePostProcessor().postCompile(getCamelContext(), className, clazz, null, null);
            }

            if (obj instanceof RouteBuilder) {
                RouteBuilder builder = (RouteBuilder) obj;
                answer.add(builder);
            } else if (obj != null && beanPostProcessor != null && !isPostProcessed(clazz, obj)) {
                // we may have discovered pojo classes which we need to perform bean post-processing
                // as they may have @BindToRegistry
                beanPostProcessor.postProcessBeforeInitialization(obj, obj.getClass().getName());
                beanPostProcessor.postProcessAfterInitialization(obj, obj.getClass().getName());
            }
        }

        return answer;
    }

    /**
     * Whether the class should be bound to the registry when it is loaded, but there is no
     * {@link BindToRegistryCompilePostProcessor} for it (it is only there by default with the Camel CLI).
     */
    private boolean isNotBound(Class<?> clazz) {
        BindToRegistry bir = clazz.getAnnotation(BindToRegistry.class);
        return bir != null && !bir.lazy()
                && getCompilePostProcessors().stream().noneMatch(BindToRegistryCompilePostProcessor.class::isInstance);
    }

    /**
     * Whether a {@link CompilePostProcessor} has done the bean post-processing already. Doing it again would for
     * example add a second consumer for a method with @Consume, and call the methods with @BindToRegistry a second
     * time.
     */
    private boolean isPostProcessed(Class<?> clazz, Object bean) {
        for (CompilePostProcessor pp : getCompilePostProcessors()) {
            if (pp instanceof BindToRegistryCompilePostProcessor && (clazz.isAnnotationPresent(BindToRegistry.class)
                    || clazz.isAnnotationPresent(Configuration.class) || bean instanceof CamelConfiguration)) {
                return true;
            }
        }
        // bound by another post-processor, such as for @Component of Spring or @ApplicationScoped of Quarkus
        return getCamelContext().getRegistry().findByType(clazz).stream().anyMatch(b -> b == bean);
    }

    protected CompilationUnit.Result compileResources(Collection<Resource> resources) throws Exception {
        LOG.debug("Loading .java resources from: {}", resources);

        CompilationUnit unit = CompilationUnit.input();

        for (Resource resource : resources) {
            try (InputStream is = resourceInputStream(resource)) {
                if (is == null) {
                    throw new FileNotFoundException(resource.getLocation());
                }
                String content = IOHelper.loadText(is);
                String name = determineName(resource, content);

                // allow any pre-processing
                for (CompilePreProcessor pre : getCompilePreProcessors()) {
                    pre.preCompile(getCamelContext(), name, content);
                }

                unit.addClass(name, content);
                // ensure class gets recompiled
                classLoader.removeClass(name);
                nameToResource.put(name, resource);
            }
        }

        // During hot-reload only the changed file is passed in, but all Java files
        // must be recompiled together so class identity is consistent across classloaders
        for (Map.Entry<String, Resource> entry : nameToResource.entrySet()) {
            if (!unit.getInput().containsKey(entry.getKey())) {
                try (InputStream is = resourceInputStream(entry.getValue())) {
                    if (is != null) {
                        String content = IOHelper.loadText(is);
                        for (CompilePreProcessor pre : getCompilePreProcessors()) {
                            pre.preCompile(getCamelContext(), entry.getKey(), content);
                        }
                        unit.addClass(entry.getKey(), content);
                        classLoader.removeClass(entry.getKey());
                    }
                } catch (Exception e) {
                    LOG.debug("Could not read previously compiled resource: {}", entry.getValue(), e);
                }
            }
        }

        // include classloader from Camel, so we can load any already compiled and loaded classes
        ClassLoader parent = resolveParentClassLoader();
        if (parent instanceof URLClassLoader ucl) {
            ClassLoader cl = new CamelJoorClassLoader(ucl, getCamelContext());
            unit.withClassLoader(cl);
        }

        if (LOG.isDebugEnabled()) {
            String names = String.join(", ", unit.getInput().keySet());
            LOG.debug("Compiling: {}", names);
        }
        CompilationUnit.Result result = MultiCompile.compileUnit(unit);

        // remember the last loaded resource-set if route reloading is enabled
        if (getCamelContext().hasService(RouteWatcherReloadStrategy.class) != null) {
            getCamelContext().getRegistry().bind(RouteWatcherReloadStrategy.RELOAD_RESOURCES,
                    new ArrayList<>(nameToResource.values()));
        }

        for (String className : result.getClassNames()) {
            Class<?> clazz = result.getClass(className);
            byte[] code = result.getByteCode(className);
            classLoader.addClass(className, clazz, code);
        }

        return result;
    }

    /**
     * Resolves the parent {@link ClassLoader} to use for compilation.
     */
    protected ClassLoader resolveParentClassLoader() {
        return MethodHandles.lookup().lookupClass().getClassLoader();
    }

    @Override
    protected void doShutdown() throws Exception {
        compiled.clear();
        nameToResource.clear();
    }
}
