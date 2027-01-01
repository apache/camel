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
package org.apache.camel.dsl.yaml.deserializers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.dsl.yaml.common.YamlDeserializationContext;
import org.apache.camel.dsl.yaml.common.YamlDeserializerResolver;
import org.apache.camel.dsl.yaml.common.YamlDeserializerSupport;
import org.apache.camel.dsl.yaml.common.exception.YamlDeserializationException;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.BeanModelHelper;
import org.apache.camel.model.Model;
import org.apache.camel.spi.CamelBeanPostProcessor;
import org.apache.camel.spi.CamelContextCustomizer;
import org.apache.camel.spi.annotations.YamlIn;
import org.apache.camel.spi.annotations.YamlProperty;
import org.apache.camel.spi.annotations.YamlType;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PojoBeanHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.snakeyaml.engine.v2.api.ConstructNode;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;

@YamlIn
@YamlType(
          nodes = "beans",
          order = YamlDeserializerResolver.ORDER_DEFAULT,
          properties = {
                  @YamlProperty(name = "__extends",
                                type = "array:org.apache.camel.model.BeanFactoryDefinition")
          })
public class BeansDeserializer extends YamlDeserializerSupport implements ConstructNode {

    private static final Logger LOG = LoggerFactory.getLogger(BeansDeserializer.class);

    private final Set<String> beanCache = new HashSet<>();
    // the beans of all the resources that could not be created yet, by their key in the cache
    private final Map<String, BeanFactoryDefinition<?>> postponed = new LinkedHashMap<>();

    @Override
    public Object construct(Node node) {
        return construct(node, false);
    }

    /**
     * As {@link #construct(Node)} for the pre-parsing of a resource, which happens before the beans of
     * <tt>camel.beans</tt> and of the Java classes are in the registry. A bean that cannot be created yet does not
     * fail, but is created when the routes of the resource are loaded.
     */
    public Object preParse(Node node) {
        return construct(node, true);
    }

    private Object construct(Node node, boolean preParse) {
        final BeansCustomizer answer = new BeansCustomizer(preParse);
        checkBeansIsAList(node);
        final SequenceNode sn = asSequenceNode(node);
        final YamlDeserializationContext dc = getDeserializationContext(node);

        for (Node item : sn.getValue()) {
            setDeserializationContext(item, dc);

            BeanFactoryDefinition<?> bean = asType(item, BeanFactoryDefinition.class);
            if (dc != null) {
                bean.setResource(dc.getResource());
            }

            ObjectHelper.notNull(bean.getName(), "The bean name must be set");
            if (bean.getScriptLanguage() != null || bean.getScript() != null) {
                ObjectHelper.notNull(bean.getScriptLanguage(), "The bean script language must be set");
                ObjectHelper.notNull(bean.getScript(), "The bean script must be set");
            }
            boolean script = bean.getScriptLanguage() != null && bean.getScript() != null;
            // the type (class name) is optional for a bean created by a script or a builder
            if (!script && bean.getBuilderClass() == null) {
                ObjectHelper.notNull(bean.getType(), "The bean type must be set");
            }
            if (bean.getType() != null && !bean.getType().startsWith("#class:")) {
                bean.setType("#class:" + bean.getType());
            }

            // due to yaml-dsl is pre parsing beans which gets created eager
            // and then later beans can be parsed again such as from Yaml dsl files
            // we need to avoid double creating beans and therefore has a cache to check for duplicates
            String key = beanKey(bean);
            boolean duplicate = beanCache.contains(key);
            if (!duplicate) {
                answer.addBean(bean);
                beanCache.add(key);
            }
        }

        return answer;
    }

    public void clearCache() {
        beanCache.clear();
        postponed.clear();
    }

    private static String beanKey(BeanFactoryDefinition<?> bean) {
        return bean.getName() + ":" + bean.getType();
    }

    /**
     * Fails with what to write when beans: is written keyed by the bean name, as a map (beans: {myBean: {type: ...}})
     * or as list items (- myBean: {type: ...}), which is what people and AI models tend to write first (CAMEL-24704).
     * The list with name: is the only form of beans: (also in routeTemplate and templatedRoute).
     */
    static void checkBeansIsAList(Node node) {
        if (node instanceof MappingNode mn) {
            String name = "myBean";
            if (!mn.getValue().isEmpty()) {
                NodeTuple first = mn.getValue().get(0);
                String key = first.getKeyNode() instanceof ScalarNode sk ? sk.getValue() : name;
                // beans:\n  name: myBean\n  type: ...: the "- " of the list item was forgotten
                if ("name".equals(key) && first.getValueNode() instanceof ScalarNode sv) {
                    key = sv.getValue();
                }
                name = key;
            }
            throw new YamlDeserializationException(
                    node, "beans is a list: each bean starts with \"- \": - name: " + name
                          + " followed by type: \"#class:com.example.MyBean\" (indented under the -)");
        }
        if (node instanceof SequenceNode sn) {
            for (Node item : sn.getValue()) {
                // - myBean: {type: ...}: a single key holding the bean, which is not one of its map properties
                if (item instanceof MappingNode mn && mn.getValue().size() == 1
                        && mn.getValue().get(0).getKeyNode() instanceof ScalarNode sk
                        && mn.getValue().get(0).getValueNode() instanceof MappingNode
                        && !Set.of("properties", "constructors").contains(sk.getValue())) {
                    throw new YamlDeserializationException(
                            item, "a bean item is written as - name: " + sk.getValue()
                                  + " followed by type: \"#class:com.example.MyBean\" (the name is a property, not the key)");
                }
            }
        }
    }

    protected void registerBean(
            CamelContext camelContext,
            List<BeanFactoryDefinition<?>> delayedRegistrations,
            BeanFactoryDefinition<?> def, boolean delayIfFailed) {

        CamelBeanPostProcessor cbpp = PluginHelper.getBeanPostProcessor(camelContext);
        Predicate<?> lazy = cbpp.getLazyBeanStrategy();

        String name = def.getName();
        String type = def.getType();
        if (def.getScript() != null && isModelOnly(camelContext)) {
            // the script is not for this process to run, and its language is a stub (CAMEL-28974)
            addToModel(camelContext, def);
            return;
        }
        try {
            // only do lazy bean on 2nd pass as 1st pass may work
            if (!delayIfFailed && lazy != null && lazy.test(null)) {
                bindLazyBean(camelContext, def, name, () -> {
                    try {
                        return BeanModelHelper.newInstance(def, camelContext);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            } else {
                Object target = BeanModelHelper.newInstance(def, camelContext);
                bindBean(camelContext, def, name, target);
            }
        } catch (Exception e) {
            if (delayIfFailed) {
                delayedRegistrations.add(def);
            } else if (isModelOnly(camelContext)) {
                // such as a class that is not on the classpath
                addToModel(camelContext, def);
            } else {
                String msg
                        = name != null ? "Error creating bean: " + name + " of type: " + type : "Error creating bean: " + type;
                throw new RuntimeException(msg + classNotFoundHint(camelContext, e), e);
            }
        }
    }

    /**
     * Whether the routes are only loaded to work on the model, such as to write them in another format: beans and
     * processors are not called.
     */
    private static boolean isModelOnly(CamelContext camelContext) {
        // the option of ProcessorReifier.DISABLE_BEAN_OR_PROCESS_PROCESSORS
        return "true".equalsIgnoreCase(camelContext.getGlobalOption("DisableBeanOrProcessProcessors"));
    }

    private static void addToModel(CamelContext camelContext, BeanFactoryDefinition<?> def) {
        Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        model.addCustomBean(def);
    }

    /**
     * Creates the postponed beans, for as long as this creates one that another can be waiting for.
     *
     * @return why the beans that are still postponed cannot be created, by their key in the cache
     */
    private Map<String, RuntimeException> createPostponedBeans(CamelContext camelContext) {
        Map<String, RuntimeException> failures = new HashMap<>();
        boolean created = true;
        while (created && !postponed.isEmpty()) {
            created = false;
            failures.clear();
            for (Map.Entry<String, BeanFactoryDefinition<?>> entry : List.copyOf(postponed.entrySet())) {
                try {
                    registerBean(camelContext, null, entry.getValue(), false);
                    postponed.remove(entry.getKey());
                    // so it is not created again when its resource is loaded
                    beanCache.add(entry.getKey());
                    created = true;
                } catch (RuntimeException e) {
                    failures.put(entry.getKey(), e);
                }
            }
        }
        return failures;
    }

    private class BeansCustomizer implements CamelContextCustomizer {

        private final List<BeanFactoryDefinition<?>> delayedRegistrations = new ArrayList<>();
        private final List<BeanFactoryDefinition<?>> beans = new ArrayList<>();
        private final boolean preParse;

        private BeansCustomizer(boolean preParse) {
            this.preParse = preParse;
        }

        public void addBean(BeanFactoryDefinition<?> bean) {
            beans.add(bean);
        }

        @Override
        public void configure(CamelContext camelContext) {
            // first-pass of creating beans
            for (BeanFactoryDefinition<?> bean : beans) {
                postponed.remove(beanKey(bean));
                registerBean(camelContext, delayedRegistrations, bean, true);
            }
            beans.clear();
            for (BeanFactoryDefinition<?> bean : delayedRegistrations) {
                postponed.put(beanKey(bean), bean);
            }
            // second-pass of creating beans, together with those of the other resources as they can need each other
            Map<String, RuntimeException> failures = createPostponedBeans(camelContext);
            for (BeanFactoryDefinition<?> bean : delayedRegistrations) {
                RuntimeException e = failures.get(beanKey(bean));
                if (e != null) {
                    onFailure(bean, e);
                }
            }
            delayedRegistrations.clear();
        }

        private void onFailure(BeanFactoryDefinition<?> bean, RuntimeException e) {
            // forget the bean, so that it is created the next time (when loading the routes, or on reload)
            beanCache.remove(beanKey(bean));
            if (preParse) {
                // it may need a bean that is created later (camel.beans, or from a Java class), so it is created when the
                // routes are loaded, which fails if it is still not possible. The reason is logged as something else that
                // needs this bean can fail before that.
                LOG.info("Bean: {} cannot be created yet, and is created when the routes are loaded, due to: {}",
                        bean.getName(), ExceptionHelper.messageWithRootCause(e));
                return;
            }
            postponed.remove(beanKey(bean));
            // say which resource has the bean, as the loader does for a failure during pre-parsing
            throw bean.getResource() == null
                    ? e
                    : new RuntimeCamelException("Error pre-parsing resource: " + bean.getResource().getLocation(), e);
        }
    }

    protected void bindBean(
            CamelContext camelContext, BeanFactoryDefinition<?> def,
            String name, Object target)
            throws Exception {

        // unbind in case we reload
        camelContext.getRegistry().unbind(name);
        camelContext.getRegistry().bind(name, target, def.getInitMethod(), def.getDestroyMethod());

        // register bean in model
        Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        model.addCustomBean(def);
    }

    protected void bindLazyBean(
            CamelContext camelContext, BeanFactoryDefinition<?> def,
            String name, Supplier<Object> target)
            throws Exception {

        Class<?> beanType = null;
        if (def.getType() != null) {
            beanType = camelContext.getClassResolver().resolveClass(def.getType());
        }
        if (beanType == null) {
            beanType = Object.class;
        }

        // unbind in case we reload
        camelContext.getRegistry().unbind(name);
        camelContext.getRegistry().bind(name, beanType, target, def.getInitMethod(), def.getDestroyMethod());

        // register bean in model
        Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        model.addCustomBean(def);
    }

    /**
     * The cause of a bean that could not be created is a ClassNotFoundException more often than not (a wrong package, a
     * missing dependency); say so, and for a built-in Camel bean written with the wrong package name (or with no
     * package) the right one, from the bean metadata on the classpath.
     */
    static String classNotFoundHint(CamelContext camelContext, Throwable e) {
        String cls = PojoBeanHelper.missingClassName(e);
        if (cls == null) {
            return "";
        }
        String hint = ": class " + cls + " was not found";
        PojoBeanHelper.PojoBean bean = PojoBeanHelper.findByName(camelContext, cls);
        if (bean != null && !bean.javaType().equals(cls)) {
            return hint + " (did you mean " + bean.javaType()
                   + (bean.interfaceType() != null ? " (" + bean.interfaceType() + ")" : "")
                   + "? write: type: " + bean.javaType() + ")";
        }
        return hint + PojoBeanHelper.classNotFoundHint(camelContext, cls, null);
    }

}
