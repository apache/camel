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
package org.apache.camel.support;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Component;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurerGetter;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.StringQuoteHelper;

import static org.apache.camel.util.ObjectHelper.isNotEmpty;
import static org.apache.camel.util.StringHelper.isQuoted;
import static org.apache.camel.util.StringHelper.removeLeadingAndEndingQuotes;
import static org.apache.camel.util.StringHelper.startsWithIgnoreCase;

/**
 * A convenient support class for binding String valued properties to an instance which uses a set of conventions:
 * <ul>
 * <li>property placeholders - Keys and values using Camel's property placeholder will be resolved</li>
 * <li>nested - Properties can be nested using the dot syntax (OGNL and builder pattern using with as prefix), eg
 * foo.bar=123</li>
 * <li>map - Properties can look up in Map's using map syntax, eg foo[bar] where foo is the name of the property that is
 * a Map instance, and bar is the name of the key.</li>
 * <li>list - Properties can refer or add to in List's using list syntax, eg foo[0] where foo is the name of the
 * property that is a List instance, and 0 is the index. To refer to the last element, then use last as key. An index
 * beyond the end of the list pads the list with null elements up to the index.</li>
 * <li>reference by property placeholder id - Values can refer to a property placeholder key with #property:myKey</li>
 * <li>reference by bean id - Values can refer to other beans in the registry by prefixing with # or #bean: eg #myBean
 * or #bean:myBean. It is recommended to favour using `#bean:` syntax to make it obvious it's a bean reference.</li>
 * <li>reference by type - Values can refer to singleton beans by their type in the registry by prefixing with #type:
 * syntax, eg #type:com.foo.MyClassType</li>
 * <li>autowire by type - Values can refer to singleton beans by auto wiring by setting the value to #autowired</li>
 * <li>reference new class - Values can refer to creating new beans by their class name by prefixing with #class, eg
 * #class:com.foo.MyClassType. The class is created using a default no-arg constructor, however if you need to create
 * the instance via a factory method then you specify the method as shown: #class:com.foo.MyClassType#myFactoryMethod.
 * And if the factory method requires parameters they can be specified as follows:
 * #class:com.foo.MyClassType#myFactoryMethod('Hello World', 5, true). Or if you need to create the instance via
 * constructor parameters then you can specify the parameters as shown: #class:com.foo.MyClass('Hello World', 5, true).
 * If the factory method is on another bean or class, then you must specify this as shown:
 * #class:com.foo.MyClassType#com.foo.MyFactory:myFactoryMethod. Where com.foo.MyFactory either refers to a class name,
 * or can refer to an existing bean by id, such as: #class:com.foo.MyClassType#myFactoryBean:myFactoryMethod. A class
 * that has no public no-arg constructor but is created through a builder, such as #class:com.foo.MyImmutableType with a
 * public static builder() (or newBuilder()) method whose builder has a public build() method, is created by calling the
 * builder, and any properties to set are set on the builder before build() is invoked (see
 * {@link #newBuilderInstance(Class)}).</li>
 * <li>valueAs(type):value - To declare that the value should be converted to the given type, such as #valueAs(int):123
 * which indicates that the value 123 should be converted to an integer.</li>
 * <li>ignore case - Whether to ignore case for property keys</li>
 * </ul>
 *
 * <p>
 * Keys with dash style is supported and will internally be converted from dash to camel case style (eg
 * queue-connection-factory => queueConnectionFactory)
 * <p>
 * Keys can be marked as optional if the key name starts with a question mark, such as:
 *
 * <pre>
 * foo=123
 * ?bar=false
 * </pre>
 * <p>
 * Where foo is mandatory, and bar is optional.
 *
 * <p>
 * Values can be marked as optional property placeholder if the values name starts with a question mark, such as:
 *
 * <pre>
 * username={{?clientUserName}}
 * </pre>
 * <p>
 * Where the username property will only be set if the property placeholder <code>clientUserName</code> exists,
 * otherwise the username is not affected.
 * </p>
 */
public final class PropertyBindingSupport {

    private PropertyBindingSupport() {
    }

    // a thread-scoped signal that the endpoint currently being created has a uri computed from the current message at
    // runtime (a dynamic endpoint such as toD/enrich/wireTap/pollEnrich/recipientList/routingSlip/dynamicRouter), so
    // its option values are bound as literal text. The CamelContext sets it (in a try/finally) around
    // Component#createEndpoint(String, Map) only. While it is set, the Builder binds in literal mode, and resolveBean
    // and EndpointHelper#resolveReferenceParameter refuse the values that are kept literal, so every way a component
    // binds its options is covered (generated configurers, setProperties overloads, resolveAndRemoveReferenceParameter
    // and direct use of this class).
    private static final ThreadLocal<Boolean> LITERAL_OPTION_BINDING = new ThreadLocal<>();

    // set while a value is bound via a PropertyConfigurer with reference parameters turned off (see
    // Builder#withReference(boolean)), so PropertyConfigurerSupport#property takes a value starting with # as given
    private static final ThreadLocal<Boolean> REFERENCE_BINDING_DISABLED = new ThreadLocal<>();

    public static Builder build() {
        return new Builder();
    }

    /**
     * Whether the endpoint currently being created on this thread binds its option values as literal text, because its
     * uri was computed from the current message at runtime, see {@link Builder#withLiteral(boolean)}.
     *
     * @return true if literal option binding is active on the current thread
     * @since  4.24
     */
    public static boolean isLiteralOptionBinding() {
        return Boolean.TRUE.equals(LITERAL_OPTION_BINDING.get());
    }

    /**
     * Marks (or clears) the current thread as creating an endpoint whose option values are bound as literal text. The
     * caller MUST restore the returned previous value in a {@code finally} block. The CamelContext does this around
     * {@link org.apache.camel.Component#createEndpoint(String, Map)} when the uri was computed from the current
     * message.
     *
     * @param  literalOptionBinding whether literal option binding is active
     * @return                      the previous value, to be restored by the caller
     * @since                       4.24
     */
    public static boolean setLiteralOptionBinding(boolean literalOptionBinding) {
        boolean prev = isLiteralOptionBinding();
        if (literalOptionBinding) {
            LITERAL_OPTION_BINDING.set(Boolean.TRUE);
        } else {
            LITERAL_OPTION_BINDING.remove();
        }
        return prev;
    }

    /**
     * Whether the value currently being bound on this thread via a {@link PropertyConfigurer} is bound with reference
     * parameters turned off, see {@link Builder#withReference(boolean)}. The configurer then takes a value that starts
     * with # as given, instead of resolving it as a reference.
     *
     * @return true if reference parameters are turned off for the value currently being bound on this thread
     * @since  4.24
     */
    public static boolean isReferenceBindingDisabled() {
        return Boolean.TRUE.equals(REFERENCE_BINDING_DISABLED.get());
    }

    /**
     * Whether the value is kept as literal text when bound in literal mode: a value with a property placeholder
     * ({@code {{...}}}), a {@code #class:} value or a {@code #property:} value. Plain registry references such as
     * {@code #bean:}, {@code #type:} and {@code #name} are not.
     */
    static boolean isLiteralOnlyValue(String value) {
        if (value == null) {
            return false;
        }
        String s = value.trim();
        return s.contains(PropertiesComponent.PREFIX_TOKEN) || s.startsWith("#class:") || s.startsWith("#property:");
    }

    /**
     * Fails when literal option binding is active and the value is one that is only bound as literal text, so it is not
     * resolved as a property placeholder, created as a class, or looked up as a property.
     */
    static void checkLiteralOptionReference(String value) {
        if (isLiteralOnlyValue(value) && isLiteralOptionBinding()) {
            throw new IllegalArgumentException(
                    "The option value is bound as literal text because the endpoint uri is computed from the message"
                                               + " (such as with toD, enrich, pollEnrich or recipientList): property"
                                               + " placeholders, #class: and #property: are not resolved there."
                                               + " Register the bean and refer to it with #bean:name instead");
        }
    }

    /**
     * Binds the properties to the target object, and removes the property that was bound from properties.
     * <p>
     * This method uses the default settings, and if you need to configure any setting then use the fluent builder
     * {@link #build()} where each option can be customized, such as whether parameter should be removed, or whether
     * options are mandatory etc.
     *
     * @param  camelContext the camel context
     * @param  target       the target object
     * @param  properties   the properties (as flat key=value paris) where the bound properties will be removed
     * @return              true if one or more properties was bound
     * @see                 #build()
     */
    public static boolean bindProperties(CamelContext camelContext, Object target, Map<String, Object> properties) {
        // mandatory parameters
        org.apache.camel.util.ObjectHelper.notNull(camelContext, "camelContext");
        org.apache.camel.util.ObjectHelper.notNull(target, "target");
        org.apache.camel.util.ObjectHelper.notNull(properties, "properties");

        return PropertyBindingSupport.build().bind(camelContext, target, properties);
    }

    /**
     * Binds the properties to the target object, and removes the property that was bound from properties.
     * <p>
     * This method uses the default settings, and if you need to configure any setting then use the fluent builder
     * {@link #build()} where each option can be customized, such as whether parameter should be removed, or whether
     * options are mandatory etc.
     *
     * @param  camelContext the camel context
     * @param  target       the target object
     * @param  properties   the properties as (map of maps) where the properties will be flattened, and bound properties
     *                      will be removed
     * @return              true if one or more properties was bound
     * @see                 #build()
     */
    public static boolean bindWithFlattenProperties(CamelContext camelContext, Object target, Map<String, Object> properties) {
        // mandatory parameters
        org.apache.camel.util.ObjectHelper.notNull(camelContext, "camelContext");
        org.apache.camel.util.ObjectHelper.notNull(target, "target");
        org.apache.camel.util.ObjectHelper.notNull(properties, "properties");

        return PropertyBindingSupport.build().withFlattenProperties(true).bind(camelContext, target, properties);
    }

    /**
     * Sets the properties to the given target.
     *
     * @param context    the context into which the properties must be set.
     * @param target     the object to which the properties must be set.
     * @param properties the properties to set.
     */
    public static void setPropertiesOnTarget(CamelContext context, Object target, Map<String, Object> properties) {
        org.apache.camel.util.ObjectHelper.notNull(context, "context");
        org.apache.camel.util.ObjectHelper.notNull(target, "target");
        org.apache.camel.util.ObjectHelper.notNull(properties, "properties");

        if (target instanceof CamelContext) {
            throw new UnsupportedOperationException("Configuring the Camel Context is not supported");
        }

        PropertyConfigurer configurer = null;
        if (target instanceof Component component) {
            // the component needs to be initialized to have the configurer ready
            ServiceHelper.initService(target);
            configurer = component.getComponentPropertyConfigurer();
        }

        if (configurer == null) {
            // see if there is a configurer for it
            configurer = PluginHelper.getConfigurerResolver(context)
                    .resolvePropertyConfigurer(target.getClass().getSimpleName(), context);
        }

        try {
            PropertyBindingSupport.build()
                    .withMandatory(true)
                    .withRemoveParameters(false)
                    .withConfigurer(configurer)
                    .withIgnoreCase(true)
                    .withFlattenProperties(true)
                    .bind(context, target, properties);
        } catch (PropertyBindingException e) {
            String key = e.getOptionKey();
            if (key == null) {
                String prefix = e.getOptionPrefix();
                if (prefix != null && !prefix.endsWith(".")) {
                    prefix = "." + prefix;
                }

                key = prefix != null
                        ? prefix + "." + e.getPropertyName()
                        : e.getPropertyName();
            }

            // enrich the error with more precise details with option prefix and key
            // (an unknown property has no cause, so the exception itself is the cause)
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new PropertyBindingException(
                    e.getTarget(),
                    e.getPropertyName(),
                    e.getValue(),
                    null,
                    key,
                    cause);
        }
    }

    /**
     * Binds the properties with the given prefix to the target object, and removes the property that was bound from
     * properties. Note that the prefix is removed from the key before the property is bound.
     *
     * @param  camelContext       the camel context
     * @param  target             the target object
     * @param  properties         the properties where the bound properties will be removed from
     * @param  optionPrefix       the prefix used to filter properties
     * @param  ignoreCase         whether to ignore case for property keys
     * @param  removeParameter    whether to remove bound parameters
     * @param  flattenProperties  whether properties should be flattened (when properties is a map of maps)
     * @param  mandatory          whether all parameters must be bound
     * @param  optional           whether parameters can be optional such as configuring endpoints that are lenient
     * @param  nesting            whether nesting is in use
     * @param  deepNesting        whether deep nesting is in use, where Camel will attempt to walk as deep as possible
     *                            by creating new objects in the OGNL graph if a property has a setter and the object
     *                            can be created from a default no-arg constructor.
     * @param  fluentBuilder      whether fluent builder is allowed as a valid getter/setter
     * @param  allowPrivateSetter whether autowiring components allows to use private setter method when setting the
     *                            value
     * @param  reference          whether reference parameter (syntax starts with #) is in use
     * @param  placeholder        whether to use Camels property placeholder to resolve placeholders on keys and values
     * @param  literal            whether to bind in literal mode: a value with a property placeholder, a #class: value
     *                            or a #property: value is bound as literal text, and option names are not resolved as
     *                            property placeholders. Plain registry references (#bean:, #type:, #name) are still
     *                            resolved. Literal mode is also on while a literal option binding scope is active, see
     *                            {@link #isLiteralOptionBinding()}.
     * @param  reflection         whether to allow using reflection (when there is no configurer available).
     * @param  configurer         to use an optional {@link PropertyConfigurer} to configure the properties
     * @param  listener           optional listener
     * @return                    true if one or more properties was bound
     */
    private static boolean doBindProperties(
            CamelContext camelContext, Object target, Map<String, Object> properties,
            String optionPrefix, boolean ignoreCase, boolean removeParameter, boolean flattenProperties,
            boolean mandatory, boolean optional,
            boolean nesting, boolean deepNesting, boolean fluentBuilder, boolean allowPrivateSetter,
            boolean reference, boolean placeholder, boolean literal,
            boolean reflection, PropertyConfigurer configurer,
            PropertyBindingListener listener) {

        if (properties == null || properties.isEmpty()) {
            return false;
        }

        // an endpoint whose uri is computed from the current message binds its options in literal mode, however the
        // component binds them
        literal = literal || isLiteralOptionBinding();

        if (flattenProperties) {
            properties = new FlattenMap(properties);
        }
        if (listener == null && camelContext != null) {
            listener = camelContext.getRegistry().findSingleByType(PropertyBindingListener.class);
        }

        boolean answer = false;

        if (optionPrefix != null) {
            properties = new OptionPrefixMap(properties, optionPrefix);
        }

        Map<String, Object> sorted;
        if (properties.size() > 1) {
            // need to process them in specific order so use a sorted map
            // and use our comparator
            sorted = new TreeMap<>(new PropertyBindingKeyComparator(properties));
            sorted.putAll(properties);
        } else {
            // no need to sort as there is only 1 element
            sorted = properties;
        }

        // process each property and bind it
        for (Map.Entry<String, Object> entry : sorted.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            // if nesting is not allowed, then only bind properties without dots (OGNL graph)
            if (!nesting && isDotKey(key)) {
                continue;
            }

            // attempt to bind the property
            if (listener != null) {
                listener.bindProperty(target, key, value);
            }
            boolean hit = doBuildPropertyOgnlPath(camelContext, target, key, value, deepNesting, fluentBuilder,
                    allowPrivateSetter, ignoreCase, reference, placeholder, literal, mandatory, optional, reflection,
                    configurer);
            if (hit && removeParameter) {
                properties.remove(key);
            }
            answer |= hit;
        }

        return answer;
    }

    private static boolean doBuildPropertyOgnlPath(
            final CamelContext camelContext, final Object originalTarget, String name, final Object value,
            boolean deepNesting, boolean fluentBuilder, boolean allowPrivateSetter,
            boolean ignoreCase, boolean reference, boolean placeholder, boolean literal, boolean mandatory,
            boolean optional, boolean reflection, PropertyConfigurer configurer) {

        if (name.startsWith("?")) {
            // the name marks the option as optional
            name = name.substring(1);
            optional = true;
        }

        Object newTarget = originalTarget;
        Class<?> newClass = originalTarget.getClass();
        String newName = name;

        if (configurer == null) {
            // do we have a configurer by any chance
            configurer = PropertyConfigurerHelper.resolvePropertyConfigurer(camelContext, newClass);
        }

        // we should only walk and create OGNL path for the middle graph
        String[] parts;
        boolean quoted = StringHelper.isQuoted(name);
        if (quoted) {
            // remove quotes around the key
            name = removeLeadingAndEndingQuotes(name);
            newName = name;
            parts = new String[] { name };
        } else if (isDotKey(name)) {
            parts = splitKey(name);
        } else {
            parts = new String[] { name };
        }
        // last node should not be walked here (that happens later)
        for (int i = 0; i < parts.length - 1; i++) {
            String part = parts[i];
            Object prop = null;
            // get ognl path for this part
            if (configurer != null) {
                prop = getOrCreatePropertyOgnlPathViaConfigurer(camelContext, newTarget, part, ignoreCase, configurer);
            }
            if (prop == null && reflection) {
                // no configurer or not possible with configurer so fallback and use reflection
                prop = getOrCreatePropertyOgnlPathViaReflection(camelContext, newTarget, part, ignoreCase);
            }
            if (prop == null) {
                if (!deepNesting) {
                    // okay we cannot go further down
                    return false;
                }
                // create ognl path for this part
                if (configurer != null) {
                    prop = attemptCreateNewInstanceViaConfigurer(camelContext, newTarget, part, ignoreCase,
                            configurer);
                }
                if (prop == null && reflection) {
                    // no configurer or not possible with configurer so fallback and use reflection
                    prop = attemptCreateNewInstanceViaReflection(camelContext, newTarget, newClass, part, fluentBuilder,
                            allowPrivateSetter,
                            ignoreCase);
                }
            }
            if (prop == null) {
                if (optional) {
                    return false;
                } else if (mandatory) {
                    // there is no getter with this given name, so lets report this as a problem
                    throw new IllegalArgumentException(
                            "Cannot find getter method: " + part + " on bean: " + newClass
                                                       + " when binding property: " + name);
                }
            } else {
                // okay ognl path is success (either get existing or created empty object)
                // now lets update the target/name/class before next iterator (next part)
                if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
                    // lets see if we have a specialized configurer
                    String key = StringHelper.before(part, "[", part);

                    // if its a map/list/array type then find out what type the collection uses
                    // so we can use that to lookup as configurer
                    Class<?> collectionType = (Class<?>) propertyConfigurerGetter
                            .getCollectionValueType(newTarget, undashKey(key), ignoreCase);

                    if (collectionType == null) {
                        collectionType = prop.getClass();
                    }

                    configurer = PropertyConfigurerHelper.resolvePropertyConfigurer(camelContext, collectionType);
                    if (configurer == null) {
                        if (Map.class.isAssignableFrom(collectionType)) {
                            configurer = MapConfigurer.INSTANCE;
                        }
                    }
                }
                // prepare for next iterator
                newTarget = prop;
                newClass = newTarget.getClass();
                // do not ignore remaining parts, which was not traversed
                newName = Arrays.stream(parts, i + 1, parts.length).collect(Collectors.joining("."));
                // if we have not yet found a configurer for the new target
                if (configurer == null) {
                    configurer = PropertyConfigurerHelper.resolvePropertyConfigurer(camelContext, newTarget);
                }
            }
        }

        // we have walked down to the last part of the ognl path and are ready to set the last piece with the value
        // now this is actually also a bit complex so lets use another method for that
        return doSetPropertyValue(camelContext, newTarget, newName, value, ignoreCase, mandatory,
                fluentBuilder, allowPrivateSetter, reference, placeholder, literal, optional, reflection, configurer);
    }

    private static Object attemptCreateNewInstanceViaReflection(
            CamelContext camelContext, Object newTarget, Class<?> newClass, String name, boolean fluentBuilder,
            boolean allowPrivateSetter, boolean ignoreCase) {

        // if the name has collection lookup then ignore that as we want to create the instance
        String key = StringHelper.before(name, "[", name);

        Object answer = null;
        Method method = findBestSetterMethod(camelContext, newClass, key, fluentBuilder, allowPrivateSetter, ignoreCase);
        if (method != null) {
            Class<?> parameterType = method.getParameterTypes()[0];
            Object obj = getObjectForType(camelContext, parameterType);

            if (obj != null) {
                ObjectHelper.invokeMethod(method, newTarget, obj);
                answer = obj;
            }
        }
        return answer;
    }

    private static Object attemptCreateNewInstanceViaConfigurer(
            CamelContext camelContext, Object newTarget, String name,
            boolean ignoreCase, PropertyConfigurer configurer) {

        // if the name has collection lookup then ignore that as we want to create the instance
        String key = StringHelper.before(name, "[", name);

        Object answer = null;
        Class<?> parameterType = null;
        if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
            parameterType = propertyConfigurerGetter.getOptionType(key, true);
        }
        if (parameterType != null) {
            Object obj = getObjectForType(camelContext, parameterType);
            if (obj != null) {
                boolean hit = configurer.configure(camelContext, newTarget, undashKey(key), obj, ignoreCase);
                if (hit) {
                    answer = obj;
                }
            }
        }
        return answer;
    }

    private static Object getObjectForCollectionType(Class<?> type) {
        if (Properties.class.isAssignableFrom(type)) {
            return new Properties();
        } else if (Map.class.isAssignableFrom(type)) {
            return new LinkedHashMap<>();
        } else if (Collection.class.isAssignableFrom(type)) {
            return new ArrayList<>();
        } else if (type.isArray()) {
            return Array.newInstance(type.getComponentType(), 0);
        }

        return null;
    }

    private static Object getObjectForCollectionType(Class<?> type, String errorMessage) {
        Object ret = getObjectForCollectionType(type);

        // not a map or list
        if (ret == null) {
            throw new IllegalArgumentException(errorMessage);
        }

        return ret;
    }

    private static Object getObjectForType(CamelContext camelContext, Class<?> parameterType) {
        // special for properties/map/list/array
        Object obj = getObjectForCollectionType(parameterType);

        if (obj == null && org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(parameterType)) {
            obj = camelContext.getInjector().newInstance(parameterType);
        }
        return obj;
    }

    private static boolean doSetPropertyValue(
            CamelContext camelContext, Object target, String name, Object value,
            boolean ignoreCase, boolean mandatory,
            boolean fluentBuilder, boolean allowPrivateSetter,
            boolean reference, boolean placeholder, boolean literal, boolean optional,
            boolean reflection, PropertyConfigurer configurer) {

        String key = name;
        Object text = value;

        // in literal mode (the endpoint uri was computed from the current message at runtime) a value with a {{...}}
        // property placeholder, a #class: value (which creates a class and can call a factory method) or a #property:
        // value is bound as literal text. Plain registry references (#bean:, #type:, #name) are still resolved, so a
        // reference a route author wrote in the dynamic uri, such as dataSource=#ds, keeps working.
        boolean literalValue = literal && text instanceof String lit && isLiteralOnlyValue(lit);

        // the option names of the uri were already resolved when the route was built, so in literal mode they are not
        // resolved again
        if (placeholder && !literal) {
            key = camelContext.resolvePropertyPlaceholders(key);
        }
        if (placeholder && !literalValue && text instanceof String s) {
            // resolve property placeholders
            text = camelContext.resolvePropertyPlaceholders(s);
            if (text == null && s.startsWith(PropertiesComponent.PREFIX_TOKEN + "?")) {
                // it was an optional value, so we should not try to set the property but regard it as a "hit"
                return true;
            }
        }

        // prepare the value before it is bound
        if (literalValue) {
            // keep the value as literal text: no property-placeholder, #class: or #property: resolution
            value = text;
        } else {
            try {
                Object str = text;
                if (reference) {
                    // resolve #property:, #autowired, #class:, #type:, #bean: and #valueAs values
                    str = resolveValue(camelContext, target, key, text, ignoreCase, fluentBuilder,
                            allowPrivateSetter, placeholder, reflection, configurer);
                }
                if (placeholder && !literal && str instanceof String strValue) {
                    // resolve property placeholders
                    str = camelContext.resolvePropertyPlaceholders(strValue);
                }
                if (str == null && reference && mandatory && !optional) {
                    // we could not resolve the reference and this is mandatory
                    throw new PropertyBindingException(target, key, value);
                }
                value = str;
            } catch (Exception e) {
                // report the exception using the long key and parent target
                throw new PropertyBindingException(target, key, text, e);
            }
        }

        // a value kept as literal text is not resolved as a reference by reflection. A configurer resolves a
        // reference (#...) on its own for an option that is not a String: there EndpointHelper.resolveReferenceParameter
        // refuses a #class: or #property: value while the literal option binding scope is active, and an option of
        // type String gets the literal text
        boolean effReference = reference && !literalValue;

        // a configurer resolves a reference (#...) on its own, so with references turned off it is told (thread-scoped)
        // to take the value as given. The flag is only touched when references are off, or when an outer binding on
        // this thread turned them off
        Boolean prevReferenceBindingDisabled = REFERENCE_BINDING_DISABLED.get();
        boolean referenceScope = configurer != null && (!reference || prevReferenceBindingDisabled != null);
        if (referenceScope) {
            setReferenceBindingDisabled(!reference ? Boolean.TRUE : null);
        }

        // okay we are ready to set the value, but the property key
        // can still be complex such as a map/list/array so we need to handle them specially than a regular key
        boolean bound = false;
        try {
            if (isCollectionKey(name)) {
                // collection key (list,map,array)
                if (configurer != null) {
                    bound = setPropertyCollectionViaConfigurer(camelContext, target, key, value, ignoreCase, configurer);
                }
                if (!bound && reflection) {
                    // fallback to reflection based
                    bound = setPropertyCollectionViaReflection(camelContext, target, key, value, ignoreCase, effReference,
                            optional);
                }
            } else {
                // regular key
                if (configurer != null) {
                    bound = setSimplePropertyViaConfigurer(camelContext, target, key, value, ignoreCase, configurer);
                }
                if (!bound && reflection) {
                    // fallback to reflection based (with references turned off, a #... value is not resolved either)
                    bound = setSimplePropertyViaReflection(camelContext, target, key, value, fluentBuilder, allowPrivateSetter,
                            effReference, ignoreCase);
                }
                // if the target value is a map type, then we can skip reflection
                // and set the entry
                if (!bound && target instanceof Map map) {
                    map.put(key, value);
                    bound = true;
                }
                // if the target value is a list type (and key is digit),
                // then we can skip reflection and set the entry
                if (!bound && target instanceof List list && StringHelper.isDigit(key)) {
                    try {
                        // key must be digit
                        int idx = Integer.parseInt(key);
                        org.apache.camel.util.ObjectHelper.addListByIndex(list, idx, value);
                        bound = true;
                    } catch (NumberFormatException e) {
                        // ignore
                    }
                }
            }
        } catch (PropertyBindingException e) {
            throw e;
        } catch (Exception e) {
            throw new PropertyBindingException(target, key, value, e);
        } finally {
            if (referenceScope) {
                setReferenceBindingDisabled(prevReferenceBindingDisabled);
            }
        }

        if (mandatory && !optional && !bound) {
            throw new PropertyBindingException(target, key, value);
        }

        return bound;
    }

    private static void setReferenceBindingDisabled(Boolean disabled) {
        if (disabled != null) {
            REFERENCE_BINDING_DISABLED.set(disabled);
        } else {
            REFERENCE_BINDING_DISABLED.remove();
        }
    }

    private static boolean isCollectionKey(String name) {
        return name.contains("[") && name.endsWith("]");
    }

    /**
     * The index of a list key: a number, or {@code last} for the last element of the list (index 0 if the list is
     * empty).
     */
    private static int listIndex(String lookupKey, int size) {
        if ("last".equals(lookupKey)) {
            return Math.max(0, size - 1);
        }
        return Integer.parseInt(lookupKey);
    }

    private static boolean setPropertyCollectionViaReflection(
            CamelContext context, Object target, String name, Object value,
            boolean ignoreCase, boolean reference, boolean optional)
            throws Exception {

        final BeanIntrospection bi = PluginHelper.getBeanIntrospection(context);

        int pos = name.indexOf('[');
        String lookupKey = name.substring(pos + 1, name.length() - 1);
        lookupKey = removeLeadingAndEndingQuotes(lookupKey);
        String key = name.substring(0, pos);

        Object obj = null;
        if (pos == 0) {
            // there are no prefix key to invoke as getter first, so check if target is an object
            // we can use for collection
            if (target instanceof Map || target instanceof List || target.getClass().isArray()) {
                obj = target;
            }
        } else {
            obj = bi.getOrElseProperty(target, key, null, ignoreCase);
        }
        if (obj == null) {
            // it was supposed to be a list or map, but its null, so lets create a new list or map and set it automatically
            Method getter = bi.getPropertyGetter(target.getClass(), key, ignoreCase);
            if (getter != null) {
                // what type does it have
                Class<?> returnType = getter.getReturnType();
                obj = getObjectForCollectionType(returnType);
            } else {
                // fallback as map type
                obj = new LinkedHashMap<>();
            }
            boolean hit = bi.setProperty(context, target, key, obj);
            if (!hit) {
                if (optional) {
                    return false;
                }
                throw new IllegalArgumentException(
                        "Cannot set property: " + name + " as a Map because target bean has no setter method for the Map");
            }
        }

        // special for reference (we should not do this for options that are String type)
        // this is only required for reflection (as configurer does this automatic in a more safe way)
        if (value instanceof String str) {
            if (reference && isReferenceParameter(str)) {
                Object bean = CamelContextHelper.lookup(context, str.substring(1));
                if (bean != null) {
                    value = bean;
                }
            }
        }

        if (obj instanceof Map map) {
            // this supports both Map and Properties
            map.put(lookupKey, value);
            return true;
        } else if (obj instanceof List list) {
            if (isNotEmpty(lookupKey)) {
                int idx = listIndex(lookupKey, list.size());
                org.apache.camel.util.ObjectHelper.addListByIndex(list, idx, value);
            } else {
                list.add(value);
            }
            return true;
        } else if (obj != null && obj.getClass().isArray() && lookupKey != null) {
            int idx = Integer.parseInt(lookupKey);
            int size = Array.getLength(obj);
            if (idx >= size) {
                obj = Arrays.copyOf((Object[]) obj, idx + 1);
                // replace array
                boolean hit = bi.setProperty(context, target, key, obj);
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + name
                                                       + " as an array because target bean has no setter method for the array");
                }
            }
            Array.set(obj, idx, value);
            return true;
        } else {
            // not a map or list
            throw new IllegalArgumentException(
                    "Cannot set property: " + name
                                               + " as either a Map/List/array because target bean is not a Map, List or array type: "
                                               + target);
        }
    }

    private static boolean setPropertyCollectionViaConfigurer(
            CamelContext camelContext, Object target, String name, Object value,
            boolean ignoreCase, PropertyConfigurer configurer) {

        final Object originalTarget = target;

        int pos = name.indexOf('[');
        String lookupKey = name.substring(pos + 1, name.length() - 1);
        lookupKey = removeLeadingAndEndingQuotes(lookupKey);
        String key = name.substring(0, pos);
        String undashKey = undashKey(key);

        Object obj = null;
        if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
            obj = propertyConfigurerGetter.getOptionValue(target, undashKey, ignoreCase);
        }
        if (obj == null) {
            // it was supposed to be a list or map, but its null, so let's create a new list or map and set it automatically
            Class<?> returnType = null;
            if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
                returnType = propertyConfigurerGetter.getOptionType(undashKey, true);
            }
            if (returnType == null) {
                return false;
            }
            obj = getObjectForCollectionType(returnType);

            if (obj != null) {
                // set
                boolean hit = configurer.configure(camelContext, target, undashKey, obj, ignoreCase);
                if (!hit) {
                    // not a map or list
                    throw new IllegalArgumentException(
                            "Cannot set property: " + name
                                                       + " as either a Map/List/array because target bean is not a Map, List or array type: "
                                                       + target);
                }

                // get the fresh created and configured option value, because the target instance may have created a new list or map as part of the setter
                obj = ((PropertyConfigurerGetter) configurer).getOptionValue(target, undashKey, ignoreCase);
                target = obj;
            }
        }

        if (obj == null) {
            return false;
        }

        if (obj instanceof Map map) {
            // this supports both Map and Properties
            map.put(lookupKey, value);
            return true;
        } else if (obj instanceof List list) {
            if (isNotEmpty(lookupKey)) {
                int idx = listIndex(lookupKey, list.size());
                if (idx < list.size()) {
                    list.set(idx, value);
                } else if (idx == list.size()) {
                    list.add(value);
                } else {
                    // If the list implementation is based on an array, we
                    // can increase tha capacity to the required value to
                    // avoid potential re-allocation weh invoking List::add.
                    //
                    // Note that ArrayList is the default List impl that
                    // is automatically created if the property is null.
                    if (list instanceof ArrayList) {
                        ((ArrayList<?>) list).ensureCapacity(idx + 1);
                    }
                    while (list.size() < idx) {
                        list.add(null);
                    }
                    list.add(idx, value);
                }
            } else {
                list.add(value);
            }
            return true;
        } else if (obj.getClass().isArray()) {
            int idx = Integer.parseInt(lookupKey);
            int size = Array.getLength(obj);
            if (idx >= size) {
                obj = Arrays.copyOf((Object[]) obj, idx + 1);
                // replace array
                boolean hit = configurer.configure(camelContext, originalTarget, undashKey, obj, ignoreCase);
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + name
                                                       + " as an array because target bean has no setter method for the array");
                }
            }
            Array.set(obj, idx, value);
            return true;
        } else {
            // not a map or list
            throw new IllegalArgumentException(
                    "Cannot set property: " + name
                                               + " as either a Map/List/array because target bean is not a Map, List or array type: "
                                               + target);
        }
    }

    private static boolean setSimplePropertyViaConfigurer(
            CamelContext camelContext, Object target, String key, Object value,
            boolean ignoreCase, PropertyConfigurer configurer) {
        try {
            return configurer.configure(camelContext, target, undashKey(key), value, ignoreCase);
        } catch (Exception e) {
            throw new PropertyBindingException(target, key, value, e);
        }
    }

    private static boolean setSimplePropertyViaReflection(
            CamelContext camelContext, Object target, String name, Object value,
            boolean fluentBuilder, boolean allowPrivateSetter, boolean reference,
            boolean ignoreCase) {

        try {
            if (name != null) {
                return doSetSimplePropertyViaReflection(camelContext, target, name, value, false, ignoreCase, fluentBuilder,
                        allowPrivateSetter, reference);
            }
        } catch (Exception e) {
            throw new PropertyBindingException(target, name, value, e);
        }

        return false;
    }

    private static Object resolveAutowired(
            CamelContext context, Object target, String name, Object value,
            boolean ignoreCase, boolean fluentBuilder, boolean allowPrivateSetter,
            boolean reflection, PropertyConfigurer configurer) {

        String undashKey = undashKey(name);

        if (value instanceof String str) {
            if (str.equals("#autowired")) {
                // we should get the type from the setter
                Class<?> parameterType = null;
                if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
                    // favour using configurer
                    parameterType = propertyConfigurerGetter.getOptionType(undashKey, true);
                }
                if (parameterType == null && reflection) {
                    // fallback to reflection
                    Method method
                            = findBestSetterMethod(context, target.getClass(), undashKey, fluentBuilder, allowPrivateSetter,
                                    ignoreCase);
                    if (method != null) {
                        parameterType = method.getParameterTypes()[0];
                    } else {
                        throw new IllegalStateException(
                                "Cannot find setter method with name: " + undashKey + " on class: "
                                                        + target.getClass().getName()
                                                        + " to use for autowiring");
                    }
                }
                if (parameterType != null) {
                    value = context.getRegistry().mandatoryFindSingleByType(parameterType);
                }
            }
        }
        return value;
    }

    private static Object resolveValue(
            CamelContext context, Object target, String name, Object value,
            boolean ignoreCase, boolean fluentBuilder, boolean allowPrivateSetter,
            boolean placeholder, boolean reflection, PropertyConfigurer configurer)
            throws Exception {
        if (value instanceof String str) {
            if (str.startsWith("#property:")) {
                String key = str.substring(10);
                Optional<String> resolved;
                if (placeholder) {
                    // the key may have property placeholder so resolve those first
                    key = context.resolvePropertyPlaceholders(key);
                    resolved = context.getPropertiesComponent().resolveProperty(key);
                } else if (key.contains(PropertiesComponent.PREFIX_TOKEN)) {
                    // the key is taken as given, and no property has a key with a placeholder in it
                    // (the properties component would resolve the placeholder in the key)
                    resolved = Optional.empty();
                } else {
                    resolved = context.getPropertiesComponent().resolveProperty(key);
                }
                if (resolved.isPresent()) {
                    value = resolved.get();
                } else {
                    throw new IllegalArgumentException("Property with key " + key + " not found by properties component");
                }
            } else if (str.equals("#autowired")) {
                value = resolveAutowired(context, target, name, value, ignoreCase, fluentBuilder, allowPrivateSetter,
                        reflection, configurer);
            } else {
                value = doResolveBean(context, value, placeholder);
            }
        }
        return value;
    }

    private static boolean doSetSimplePropertyViaReflection(
            CamelContext context, Object target, String name, Object value, boolean mandatory,
            boolean ignoreCase, boolean fluentBuilder,
            boolean allowPrivateSetter, boolean reference)
            throws Exception {

        String refName = null;
        if (reference && value instanceof String str) {
            if (str.startsWith("#bean:")) {
                // okay it's a reference so swap to look up this which is already supported in IntrospectionSupport
                refName = "#" + str.substring(6);
                value = null;
            } else if (str.equals("#autowired")) {
                value = resolveAutowired(context, target, name, value, ignoreCase, fluentBuilder, allowPrivateSetter, true,
                        null);
            } else if (isReferenceParameter(str)) {
                // special for reference (we should not do this for options that are String type)
                // this is only required for reflection (as configurer does this automatic in a more safe way)
                Object bean = CamelContextHelper.lookup(context, str.substring(1));
                if (bean != null) {
                    value = bean;
                }
            }
        }

        boolean hit = PluginHelper.getBeanIntrospection(context).setProperty(context,
                context.getTypeConverter(), target, name, value, refName, fluentBuilder, allowPrivateSetter, ignoreCase);
        if (!hit && mandatory) {
            // there is no setter with this given name, so lets report this as a problem
            throw new IllegalArgumentException(
                    "Cannot find setter method: " + name + " on bean: " + target + " of type: " + target.getClass().getName()
                                               + " when binding property: " + name);
        }
        return hit;
    }

    private static Object getOrCreatePropertyOgnlPathViaConfigurer(
            CamelContext context, Object target, String property, boolean ignoreCase, PropertyConfigurer configurer) {
        String key = property;
        String lookupKey = null;

        // support maps in keys
        if (property.contains("[") && property.endsWith("]")) {
            int pos = property.indexOf('[');
            lookupKey = property.substring(pos + 1, property.length() - 1);
            key = property.substring(0, pos);
        }
        String undashKey = undashKey(key);

        Object answer = null;
        Class<?> type = null;

        if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
            answer = propertyConfigurerGetter.getOptionValue(target, undashKey, ignoreCase);
        }
        if (answer != null) {
            type = answer.getClass();
        } else if (configurer instanceof PropertyConfigurerGetter propertyConfigurerGetter) {
            type = propertyConfigurerGetter.getOptionType(undashKey, true);
        }

        if (answer == null && type == null) {
            // not possible to build
            return null;
        }

        if (answer == null) {
            if (lookupKey != null) {
                answer = getObjectForCollectionType(type, "Cannot set property: " + property
                                                          + " as either a Map/List/array because target bean is not a Map, List or array type: "
                                                          + target);

                boolean hit = configurer.configure(context, target, undashKey, answer, ignoreCase);
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + key
                                                       + " as an map/list/array because target bean has no suitable setter method");
                }
            }
        }

        if (answer instanceof Map map && lookupKey != null) {
            answer = map.get(lookupKey);
            if (answer == null) {
                // okay there was no element in the list, so create a new empty instance if we can know its parameter type
                Class<?> parameterType;
                parameterType = (Class<?>) ((PropertyConfigurerGetter) configurer).getCollectionValueType(target, undashKey,
                        ignoreCase);
                if (parameterType != null
                        && org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(parameterType)) {
                    Object instance = context.getInjector().newInstance(parameterType);
                    map.put(lookupKey, instance);
                    answer = instance;
                }
            }
        } else if (answer instanceof List list) {
            if (isNotEmpty(lookupKey)) {
                int idx = listIndex(lookupKey, list.size());
                answer = list.size() > idx ? list.get(idx) : null;
            } else {
                if (list.isEmpty()) {
                    answer = null;
                } else {
                    answer = list.get(list.size() - 1);
                }
            }
            if (answer == null) {
                // okay there was no element in the list, so create a new empty instance if we can know its parameter type
                Class<?> parameterType
                        = (Class<?>) ((PropertyConfigurerGetter) configurer).getCollectionValueType(target, undashKey,
                                ignoreCase);
                if (parameterType != null
                        && org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(parameterType)) {
                    Object instance = context.getInjector().newInstance(parameterType);
                    if (isNotEmpty(lookupKey)) {
                        // create the element at its index (the list is padded with null if needed)
                        org.apache.camel.util.ObjectHelper.addListByIndex(list, listIndex(lookupKey, list.size()), instance);
                    } else {
                        list.add(instance);
                    }
                    answer = instance;
                }
            }
        } else if (type.isArray() && lookupKey != null) {
            Object[] arr = (Object[]) answer;
            int idx = Integer.parseInt(lookupKey);
            int size = arr.length;
            if (idx >= size) {
                // index outside current array size, so enlarge array
                arr = Arrays.copyOf(arr, idx + 1);
                // replace array
                boolean hit = configurer.configure(context, target, undashKey, arr, true);
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + key
                                                       + " as an array because target bean has no setter method for the array");
                }
            }
            Object instance = arr[idx];
            if (instance == null) {
                instance = context.getInjector().newInstance(type.getComponentType());
                Array.set(arr, idx, instance);
            }
            answer = instance;
        }

        return answer;
    }

    private static Object getOrCreatePropertyOgnlPathViaReflection(
            CamelContext context, Object target, String property, boolean ignoreCase) {
        String key = property;
        String lookupKey = null;

        // support maps in keys
        if (property.contains("[") && property.endsWith("]")) {
            int pos = property.indexOf('[');
            lookupKey = property.substring(pos + 1, property.length() - 1);
            key = property.substring(0, pos);
        }

        Object answer;
        Class<?> type = null;

        final BeanIntrospection introspection = PluginHelper.getBeanIntrospection(context);
        answer = introspection.getOrElseProperty(target, key, null, ignoreCase);
        if (answer != null) {
            type = answer.getClass();
        } else {
            // the value is null then lets find out what type it is via its getter
            try {
                Method method = introspection.getPropertyGetter(target.getClass(), key, ignoreCase);
                if (method != null) {
                    type = method.getReturnType();
                }
            } catch (NoSuchMethodException e) {
                // ignore
            }
        }

        if (answer == null && type == null) {
            // not possible to build
            return null;
        }

        if (answer == null) {
            if (lookupKey != null) {
                answer = getObjectForCollectionType(type, "Cannot set property: " + property
                                                          + " as either a Map/List/array because target bean is not a Map, List or array type: "
                                                          + target);
                boolean hit = false;
                try {
                    hit = introspection.setProperty(context, target, key, answer);
                } catch (Exception e) {
                    // ignore
                }
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + key
                                                       + " as an map/list/array because target bean has no suitable setter method");
                }
            }
        }

        if (answer instanceof Map map && lookupKey != null) {
            answer = map.get(lookupKey);
            if (answer == null) {
                Class<?> parameterType = null;
                try {
                    // our only hope is that the List has getter/setter that use a generic type to specify what kind of class
                    // they contains so we can use that to know the parameter type
                    Method method = introspection.getPropertyGetter(target.getClass(), key, ignoreCase);
                    if (method != null) {
                        String typeName = method.getGenericReturnType().getTypeName();
                        // its a map (Map<String, com.foo.MyObject>) so we look for , >
                        String fqn = StringHelper.between(typeName, ",", ">");
                        if (fqn != null) {
                            fqn = fqn.trim();
                            parameterType = context.getClassResolver().resolveClass(fqn);
                        }
                    }
                } catch (Exception e) {
                    // ignore
                }
                if (parameterType != null
                        && org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(parameterType)) {
                    Object instance = context.getInjector().newInstance(parameterType);
                    map.put(lookupKey, instance);
                    answer = instance;
                }
            }
        } else if (answer instanceof List list) {
            if (isNotEmpty(lookupKey)) {
                int idx = listIndex(lookupKey, list.size());
                answer = list.size() > idx ? list.get(idx) : null;
            } else {
                if (list.isEmpty()) {
                    answer = null;
                } else {
                    answer = list.get(list.size() - 1);
                }
            }
            if (answer == null) {
                // okay there was no element in the list, so create a new empty instance if we can know its parameter type
                Class<?> parameterType = null;
                try {
                    // our only hope is that the List has getter/setter that use a generic type to specify what kind of class
                    // they contain, so we can use that to know the parameter type
                    Method method = introspection.getPropertyGetter(target.getClass(), key, ignoreCase);
                    if (method != null) {
                        // it's a list (List<com.foo.MyObject>) so we look for < >
                        String typeName = method.getGenericReturnType().getTypeName();
                        String fqn = StringHelper.between(typeName, "<", ">");
                        if (fqn != null) {
                            parameterType = context.getClassResolver().resolveClass(fqn);
                        }
                    }
                } catch (Exception e) {
                    // ignore
                }
                if (parameterType != null
                        && org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(parameterType)) {
                    Object instance = context.getInjector().newInstance(parameterType);
                    if (isNotEmpty(lookupKey)) {
                        // create the element at its index (the list is padded with null if needed)
                        org.apache.camel.util.ObjectHelper.addListByIndex(list, listIndex(lookupKey, list.size()), instance);
                    } else {
                        list.add(instance);
                    }
                    answer = instance;
                }
            }
        } else if (type.isArray() && lookupKey != null) {
            Object[] arr = (Object[]) answer;
            int idx = Integer.parseInt(lookupKey);
            int size = arr.length;
            if (idx >= size) {
                // index outside current array size, so enlarge array
                arr = Arrays.copyOf(arr, idx + 1);
                // replace array
                boolean hit = false;
                try {
                    hit = introspection.setProperty(context, target, key, arr);
                } catch (Exception e) {
                    // ignore
                }
                if (!hit) {
                    throw new IllegalArgumentException(
                            "Cannot set property: " + key
                                                       + " as an array because target bean has no setter method for the array");
                }
            }
            Object instance = arr[idx];
            if (instance == null) {
                instance = context.getInjector().newInstance(type.getComponentType());
                Array.set(arr, idx, instance);
            }
            answer = instance;
        }

        return answer;
    }

    private static Method findBestSetterMethod(
            CamelContext context, Class<?> clazz, String name,
            boolean fluentBuilder, boolean allowPrivateSetter, boolean ignoreCase) {
        // is there a direct setter?
        final BeanIntrospection beanIntrospection = PluginHelper.getBeanIntrospection(context);
        Set<Method> candidates = beanIntrospection.findSetterMethods(clazz, name,
                false, allowPrivateSetter, ignoreCase);
        if (candidates.size() == 1) {
            return candidates.iterator().next();
        }

        // okay now try with builder pattern
        if (fluentBuilder) {
            candidates = beanIntrospection.findSetterMethods(clazz, name,
                    fluentBuilder, allowPrivateSetter, ignoreCase);
            if (candidates.size() == 1) {
                return candidates.iterator().next();
            }
        }

        return null;
    }

    /**
     * Is the given parameter a reference parameter (starting with a # char)
     *
     * @param  obj the parameter
     * @return     <code>true</code> if it's a reference parameter
     */
    private static boolean isReferenceParameter(Object obj) {
        if (obj == null) {
            return false;
        }
        String parameter = obj.toString();
        parameter = parameter.trim();
        if (!parameter.startsWith("#")) {
            return false;
        }

        // non reference parameters are
        // #bean: #class: #type: #property: #convert: #autowired
        if (parameter.equals("#autowired")
                || parameter.startsWith("#bean:")
                || parameter.startsWith("#class:")
                || parameter.startsWith("#type:")
                || parameter.startsWith("#property:")
                || parameter.startsWith("#valueAs(:")) {
            return false;
        }

        return true;
    }

    /**
     * The names of the public static no-arg factory methods that, by convention, return the builder of a class: Lombok
     * (@Builder), Immutables, LangChain4j, Spring AI, AWS SDK v2, Jackson, MongoDB and OpenTelemetry use builder(); the
     * JDK HttpClient, protobuf, gRPC, Caffeine and Guava use newBuilder().
     */
    private static final String[] BUILDER_FACTORY_METHODS = { "builder", "newBuilder" };

    /**
     * The name of the method that, by convention, creates the bean from its builder.
     */
    public static final String DEFAULT_BUILDER_METHOD = "build";

    /**
     * Whether the given type must be created through its builder, because it has no public no-arg constructor but has a
     * public static no-arg <code>builder()</code> or <code>newBuilder()</code> method, as classes built by Lombok,
     * Immutables, LangChain4j, the AWS SDK, protobuf and many others have. Camel then creates a bean of the type via
     * the builder instead of failing on the missing constructor, so such a class can be declared like any other bean,
     * in YAML and XML as <code>type</code> and in properties as <code>#class:</code>, without naming the builder class.
     * <p>
     * A class that has a public no-arg constructor is never regarded as builder-only, so that a class which offers both
     * keeps being created with its constructor as before.
     *
     * @param  type the class of the bean to create
     * @return      <code>true</code> if the type is created through an inferred builder, <code>false</code> if the type
     *              can be created with a public no-arg constructor, or has no recognised builder
     */
    public static boolean isBuilderOnly(Class<?> type) {
        return findBuilderFactoryMethod(type) != null;
    }

    /**
     * The class of the builder of a {@link #isBuilderOnly(Class) builder-only} type, from the return type of its
     * <code>builder()</code> or <code>newBuilder()</code> method, without creating a builder; for a validator that
     * reasons about a declaration without running anything.
     *
     * @param  type the class of the bean
     * @return      the class of the builder, or null if the type is not builder-only
     */
    public static Class<?> builderType(Class<?> type) {
        Method factory = findBuilderFactoryMethod(type);
        return factory != null ? factory.getReturnType() : null;
    }

    /**
     * Creates the builder of the given type, when the type is {@link #isBuilderOnly(Class) builder-only}, by invoking
     * its public static <code>builder()</code> or <code>newBuilder()</code> method.
     * <p>
     * The properties of the bean are then set on the returned builder, and the bean is created by invoking the
     * {@link #findBuilderMethod(Object, Class, String) builder method}, such as with
     * {@link Builder#build(Class, String)}.
     *
     * @param  type      the class of the bean to create
     * @return           the builder, or <code>null</code> if the type is not builder-only
     * @throws Exception is thrown if the builder factory method fails
     */
    public static Object newBuilderInstance(Class<?> type) throws Exception {
        Method factory = findBuilderFactoryMethod(type);
        if (factory == null) {
            return null;
        }
        Object builder = ObjectHelper.invokeMethodSafe(factory, null);
        if (builder == null) {
            throw new IllegalStateException(
                    "Cannot create builder for class: " + type.getName() + " as " + factory.getName() + "() returned null");
        }
        return builder;
    }

    /**
     * Finds the name of the method that creates the bean from the given builder: the given <code>builderMethod</code>
     * if set, otherwise <code>build</code>, and if the builder has no such method, its single public no-arg method that
     * returns the type of the bean (such as <code>create</code>).
     *
     * @param  builder       the builder, typically from {@link #newBuilderInstance(Class)}
     * @param  type          the class of the bean the builder creates
     * @param  builderMethod the name of the builder method if explicitly configured, or <code>null</code> to find it
     * @return               the name of the method to invoke on the builder to create the bean
     */
    public static String findBuilderMethod(Object builder, Class<?> type, String builderMethod) {
        if (builderMethod != null) {
            return builderMethod;
        }
        Class<?> builderClass = builder.getClass();
        if (hasPublicNoArgMethod(builderClass, DEFAULT_BUILDER_METHOD)) {
            return DEFAULT_BUILDER_METHOD;
        }
        // no build method, so the builder must have exactly one public no-arg method that returns the bean type
        Method found = null;
        for (Method m : builderClass.getMethods()) {
            boolean candidate = m.getParameterCount() == 0
                    && Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers())
                    && m.getDeclaringClass() != Object.class
                    && type.isAssignableFrom(m.getReturnType());
            if (candidate) {
                if (found != null) {
                    throw new IllegalArgumentException(
                            "Cannot infer the builder method of " + builderClass.getName() + " for class: " + type.getName()
                                                       + " as it has no build() method and several methods return the type ("
                                                       + found.getName() + ", " + m.getName()
                                                       + "). Specify the method to use with builderMethod");
                }
                found = m;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException(
                    "Cannot infer the builder method of " + builderClass.getName() + " for class: " + type.getName()
                                               + " as it has no build() method or other public no-arg method returning the type."
                                               + " Specify the method to use with builderMethod");
        }
        return found.getName();
    }

    /**
     * The names of the properties a builder accepts, for an error message or a validator: its public one-argument
     * methods that return the builder (the fluent setters, <code>modelName(String)</code>) and its plain setters
     * (<code>setModelName</code>), sorted.
     *
     * @param  builderType the class of the builder
     * @return             the property names, in the form used to set them (<code>modelName</code>)
     */
    public static List<String> builderPropertyNames(Class<?> builderType) {
        Set<String> names = new TreeSet<>();
        for (Method m : builderType.getMethods()) {
            if (m.getParameterCount() != 1 || Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class) {
                continue;
            }
            String name = m.getName();
            if (name.startsWith("set") && name.length() > 3 && Character.isUpperCase(name.charAt(3))) {
                names.add(Character.toLowerCase(name.charAt(3)) + name.substring(4));
            } else if (m.getReturnType() != Object.class
                    && org.apache.camel.util.ObjectHelper.isSubclass(m.getDeclaringClass(), m.getReturnType())) {
                // a fluent setter returns the builder: the class it is declared on, or (a generic base builder
                // as with a self-typed B extends Builder<B>) a superclass of it, as the property binding sees it;
                // a method that returns Object (as Groovy's propertyMissing) is not one
                names.add(name);
            }
        }
        return new ArrayList<>(names);
    }

    /**
     * The names of the properties a bean accepts once created: its public setters (<code>setLabel</code> becomes
     * <code>label</code>), sorted. Together with {@link #builderPropertyNames(Class)} this is what a declaration of a
     * bean created via a builder can set.
     */
    public static List<String> setterPropertyNames(Class<?> type) {
        Set<String> names = new TreeSet<>();
        for (Method m : type.getMethods()) {
            String name = m.getName();
            if (m.getParameterCount() == 1 && !Modifier.isStatic(m.getModifiers()) && m.getDeclaringClass() != Object.class
                    && name.startsWith("set") && name.length() > 3 && Character.isUpperCase(name.charAt(3))) {
                names.add(Character.toLowerCase(name.charAt(3)) + name.substring(4));
            }
        }
        return new ArrayList<>(names);
    }

    /**
     * Explains, for an error message or a validator, how a class that has no public no-arg constructor and no inferable
     * builder can be created: with the arguments of one of its public constructors, with one of its public static
     * factory methods that return the type, or with a builder class of its own. Null when the class has a public no-arg
     * constructor or a {@link #isBuilderOnly(Class) builder}, as it then needs no help.
     *
     * @param  type the class of the bean
     * @return      the explanation, starting with "class ... has no public no-arg constructor", or null
     */
    public static String noPublicConstructorHint(Class<?> type) {
        if (hasPublicNoArgConstructor(type) || isBuilderOnly(type) || type.isInterface() || type.isPrimitive()
                || type.isArray()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("class ").append(type.getName())
                .append(" has no public no-arg constructor and no builder() or newBuilder() method");
        if (Modifier.isAbstract(type.getModifiers())) {
            sb.append(" and is abstract: use a concrete class");
            return sb.toString();
        }
        List<String> ctors = new ArrayList<>();
        for (Constructor<?> c : type.getConstructors()) {
            ctors.add(type.getSimpleName() + "(" + parameterTypes(c.getParameterTypes()) + ")");
        }
        List<String> factories = new ArrayList<>();
        for (Method m : type.getMethods()) {
            if (Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers())
                    && type.isAssignableFrom(m.getReturnType()) && m.getDeclaringClass() != Object.class) {
                factories.add(m.getName() + "(" + parameterTypes(m.getParameterTypes()) + ")");
            }
        }
        java.util.Collections.sort(ctors);
        java.util.Collections.sort(factories);
        List<String> ways = new ArrayList<>();
        if (!ctors.isEmpty()) {
            ways.add("with constructor arguments (constructors: in YAML, or #class:" + type.getName()
                     + "('value', ...) in properties) for " + join(ctors, 6));
        }
        if (!factories.isEmpty()) {
            ways.add("with factoryMethod (and constructors: for its arguments) for the static " + join(factories, 8));
        }
        ways.add("with a builder class of its own (builderClass and builderMethod)");
        sb.append(". Create it ");
        for (int i = 0; i < ways.size(); i++) {
            if (i > 0) {
                sb.append(i == ways.size() - 1 ? ", or " : ", ");
            }
            sb.append(ways.get(i));
        }
        return sb.toString();
    }

    private static String parameterTypes(Class<?>[] types) {
        StringBuilder sb = new StringBuilder();
        for (Class<?> t : types) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(t.getSimpleName());
        }
        return sb.toString();
    }

    private static String join(List<String> items, int max) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(items.size(), max);
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(items.get(i));
        }
        if (items.size() > max) {
            sb.append(", ... (").append(items.size() - max).append(" more)");
        }
        return sb.toString();
    }

    /**
     * Finds the public static no-arg <code>builder()</code> or <code>newBuilder()</code> method of the given type, when
     * the type has no public no-arg constructor.
     */
    private static Method findBuilderFactoryMethod(Class<?> type) {
        if (type == null || type.isPrimitive() || type.isArray() || type.isInterface() || type.isEnum()) {
            return null;
        }
        if (hasPublicNoArgConstructor(type)) {
            // the class is created with its constructor as usual
            return null;
        }
        for (String name : BUILDER_FACTORY_METHODS) {
            try {
                Method m = type.getMethod(name);
                boolean ok = Modifier.isStatic(m.getModifiers()) && m.getReturnType() != Void.TYPE
                        && m.getReturnType() != type;
                if (ok) {
                    return m;
                }
            } catch (NoSuchMethodException e) {
                // try the next name
            }
        }
        return null;
    }

    private static boolean hasPublicNoArgConstructor(Class<?> type) {
        try {
            type.getConstructor();
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean hasPublicNoArgMethod(Class<?> type, String name) {
        try {
            Method m = type.getMethod(name);
            return !Modifier.isStatic(m.getModifiers());
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * Creates a new bean instance using the constructor that takes the given set of parameters.
     *
     * @param  camelContext the camel context
     * @param  type         the class type of the bean to create
     * @param  parameters   the parameters for the constructor
     * @return              the created bean, or null if there was no constructor that matched the given set of
     *                      parameters
     * @throws Exception    is thrown if error creating the bean
     */
    public static Object newInstanceConstructorParameters(CamelContext camelContext, Class<?> type, String parameters)
            throws Exception {
        return doNewInstanceConstructorParameters(camelContext, type, parameters, true);
    }

    private static Object doNewInstanceConstructorParameters(
            CamelContext camelContext, Class<?> type, String parameters, boolean placeholder)
            throws Exception {
        // keep quotes as we need to understand the parameter type if its boolean,numbers or string (quoted)
        String[] params = StringQuoteHelper.splitSafeQuote(parameters, ',', true, true);
        Constructor<?> found = findMatchingConstructor(camelContext, type.getConstructors(), params);
        if (found == null) {
            // fallback with unquoted parameters as some may have been using property placeholders to inject their values
            String[] params2 = new String[params.length];
            for (int i = 0; i < params.length; i++) {
                params2[i] = StringHelper.removeLeadingAndEndingQuotes(params[i]);
            }
            found = findMatchingConstructor(camelContext, type.getConstructors(), params2);
        }
        if (found != null) {
            Object[] arr = new Object[found.getParameterCount()];
            for (int i = 0; i < found.getParameterCount(); i++) {
                Class<?> paramType = found.getParameterTypes()[i];
                Object param = params[i];
                Object val = null;
                // special as we may refer to other #bean or #type in the parameter
                if (param instanceof String str) {
                    String ref = StringHelper.removeLeadingAndEndingQuotes(str);
                    if (ref.startsWith("#")) {
                        Object bean = resolveParameterReference(camelContext, ref, paramType, placeholder);
                        if (bean != null) {
                            val = bean;
                        }
                    } else {
                        val = str;
                    }
                }
                // unquote text
                if (val instanceof String strVal) {
                    val = removeLeadingAndEndingQuotes(strVal);
                }
                if (val != null) {
                    val = camelContext.getTypeConverter().tryConvertTo(paramType, val);
                } else {
                    val = camelContext.getTypeConverter().convertTo(paramType, param);
                }
                arr[i] = val;
            }
            return found.newInstance(arr);
        }
        return null;
    }

    /**
     * Finds the best matching constructor for the given parameters.
     * <p>
     * This implementation is similar to the logic in camel-bean.
     *
     * @param  constructors the constructors
     * @param  params       the parameters
     * @return              the constructor, or null if no matching constructor can be found
     */
    private static Constructor<?> findMatchingConstructor(
            CamelContext camelContext, Constructor<?>[] constructors, String[] params) {
        List<Constructor<?>> candidates = new ArrayList<>();
        Constructor<?> fallbackCandidate = null;

        for (Constructor<?> ctr : constructors) {
            if (ctr.getParameterCount() != params.length) {
                continue;
            }

            boolean matches = true;
            for (int i = 0; i < ctr.getParameterCount(); i++) {
                String parameter = params[i];
                if (parameter != null) {
                    // must trim
                    parameter = parameter.trim();
                }

                Class<?> parameterType = getValidParameterType(camelContext, parameter);
                Class<?> expectedType = ctr.getParameterTypes()[i];

                if (parameterType != null) {
                    // skip java.lang.Object type, when we have multiple possible methods we want to avoid it if possible
                    if (Object.class.equals(expectedType)) {
                        fallbackCandidate = ctr;
                        matches = false;
                        break;
                    }

                    boolean matchingTypes = isParameterMatchingType(parameterType, expectedType);
                    if (!matchingTypes) {
                        matches = false;
                        break;
                    }
                }
            }

            if (matches) {
                candidates.add(ctr);
            }
        }

        if (candidates.size() > 1) {
            // more than one matches (such as overloaded with int and long), so choose the most specific
            Constructor<?> best = mostSpecific(camelContext, candidates, params);
            if (best != null) {
                return best;
            }
        }
        return candidates.size() == 1 ? candidates.get(0) : fallbackCandidate;
    }

    /**
     * Creates a new bean instance using a public static factory method from the given class
     *
     * @param  camelContext the camel context
     * @param  type         the class with the public static factory method
     * @param  parameters   optional parameters for the factory method
     * @return              the created bean, or null if there was no factory method (optionally matched the given set
     *                      of parameters)
     * @throws Exception    is thrown if error creating the bean
     */
    public static Object newInstanceFactoryParameters(
            CamelContext camelContext, Class<?> type, String factoryMethod, String parameters)
            throws Exception {
        return doNewInstanceFactoryParameters(camelContext, type, null, factoryMethod, parameters, true);
    }

    /**
     * Calls the factory method with the given parameters: a static method of the type, or when a factory bean instance
     * is given, a static or instance method of that bean.
     */
    private static Object doNewInstanceFactoryParameters(
            CamelContext camelContext, Class<?> type, Object factoryBean, String factoryMethod, String parameters,
            boolean placeholder)
            throws Exception {
        // keep quotes as we need to understand the parameter type if its boolean,numbers or string (quoted)
        String[] params = StringQuoteHelper.splitSafeQuote(parameters, ',', true, true);
        Method found = findMatchingFactoryMethod(camelContext, type.getMethods(), factoryMethod, params, factoryBean != null);
        if (found == null) {
            // fallback with unquoted parameters as some may have been using property placeholders to inject their values
            String[] params2 = new String[params.length];
            for (int i = 0; i < params.length; i++) {
                params2[i] = StringHelper.removeLeadingAndEndingQuotes(params[i]);
            }
            found = findMatchingFactoryMethod(camelContext, type.getMethods(), factoryMethod, params2, factoryBean != null);
        }
        if (found != null) {
            Object[] arr = new Object[found.getParameterCount()];
            for (int i = 0; i < found.getParameterCount(); i++) {
                Class<?> paramType = found.getParameterTypes()[i];
                Object param = params[i];
                Object val = null;
                // special as we may refer to other #bean or #type in the parameter
                if (param instanceof String str) {
                    String ref = removeLeadingAndEndingQuotes(str);
                    if (ref.startsWith("#")) {
                        Object bean = resolveParameterReference(camelContext, ref, paramType, placeholder);
                        if (bean != null) {
                            val = bean;
                        }
                    } else {
                        val = str;
                    }
                }
                // unquote text
                if (val instanceof String strVal) {
                    val = removeLeadingAndEndingQuotes(strVal);
                }
                if (val != null) {
                    val = camelContext.getTypeConverter().tryConvertTo(paramType, val);
                } else {
                    val = camelContext.getTypeConverter().convertTo(paramType, param);
                }
                arr[i] = val;
            }

            return found.invoke(Modifier.isStatic(found.getModifiers()) ? null : factoryBean, arr);
        }
        return null;
    }

    /**
     * Finds the best matching factory methods for the given parameters.
     * <p>
     * This implementation is similar to the logic in camel-bean.
     *
     * @param  camelContext  the camel context
     * @param  methods       the methods
     * @param  factoryMethod the name of the factory method
     * @param  params        the parameters
     * @param  instance      whether instance methods are allowed (the factory is a bean), or only static methods
     * @return               the constructor, or null if no matching constructor can be found
     */
    private static Method findMatchingFactoryMethod(
            CamelContext camelContext, Method[] methods, String factoryMethod, String[] params, boolean instance) {
        List<Method> candidates = new ArrayList<>();
        Method fallbackCandidate = null;

        for (Method method : methods) {
            // must match factory method name
            if (!factoryMethod.equals(method.getName())) {
                continue;
            }
            // must be a public (static unless the factory is a bean) method that returns something
            if (!instance && !Modifier.isStatic(method.getModifiers())
                    || !Modifier.isPublic(method.getModifiers())
                    || method.getReturnType() == Void.TYPE) {
                continue;
            }
            // must match number of parameters
            if (method.getParameterCount() != params.length) {
                continue;
            }

            boolean matches = true;
            for (int i = 0; i < method.getParameterCount(); i++) {
                String parameter = params[i];
                if (parameter != null) {
                    // must trim
                    parameter = parameter.trim();
                }

                Class<?> parameterType = getValidParameterType(camelContext, parameter);
                Class<?> expectedType = method.getParameterTypes()[i];

                if (parameterType != null) {
                    // skip java.lang.Object type, when we have multiple possible methods we want to avoid it if possible
                    if (Object.class.equals(expectedType)) {
                        fallbackCandidate = method;
                        matches = false;
                        break;
                    }

                    boolean matchingTypes = isParameterMatchingType(parameterType, expectedType);
                    if (!matchingTypes) {
                        matches = false;
                        break;
                    }
                }
            }

            if (matches) {
                candidates.add(method);
            }
        }

        if (candidates.size() > 1) {
            // more than one matches (such as overloaded with int and long), so choose the most specific
            Method best = mostSpecific(camelContext, candidates, params);
            if (best != null) {
                return best;
            }
        }
        return candidates.size() == 1 ? candidates.get(0) : fallbackCandidate;
    }

    /**
     * Chooses the most specific of the matching constructors or factory methods, the same way as Java would choose for
     * the given parameters: a whole number is an int (and then a long), a boolean is a boolean, and a bean is of its
     * own type (rather than a super type).
     *
     * @return the most specific, or <code>null</code> if there is no single most specific
     */
    private static <T extends Executable> T mostSpecific(CamelContext camelContext, List<T> candidates, String[] params) {
        T best = null;
        int bestScore = -1;
        boolean tie = false;
        for (T candidate : candidates) {
            int score = 0;
            Class<?>[] types = candidate.getParameterTypes();
            for (int i = 0; i < types.length; i++) {
                String parameter = params[i] != null ? params[i].trim() : null;
                score += specificity(getValidParameterType(camelContext, parameter), types[i]);
            }
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
                tie = false;
            } else if (score == bestScore) {
                tie = true;
            }
        }
        return tie ? null : best;
    }

    private static int specificity(Class<?> parameterType, Class<?> expectedType) {
        if (parameterType == null) {
            // unknown type of parameter, so it does not prefer any candidate
            return 0;
        }
        if (Number.class.equals(parameterType)) {
            if (int.class.equals(expectedType) || Integer.class.equals(expectedType)) {
                return 3;
            }
            if (long.class.equals(expectedType) || Long.class.equals(expectedType)) {
                return 2;
            }
            return 1;
        }
        if (Boolean.class.equals(parameterType)) {
            return boolean.class.equals(expectedType) || Boolean.class.equals(expectedType) ? 3 : 1;
        }
        return parameterType.equals(expectedType) ? 3 : 1;
    }

    /**
     * Determines and maps the given value if it is valid according to the supported values by the bean component.
     * <p>
     * This implementation is similar to the logic in camel-bean.
     *
     * @param  camelContext the camel context
     * @param  value        the value
     * @return              the parameter type the given value is being mapped as, or <code>null</code> if not valid.
     */
    private static Class<?> getValidParameterType(CamelContext camelContext, String value) {
        if (org.apache.camel.util.ObjectHelper.isEmpty(value)) {
            return null;
        }

        // trim value
        value = value.trim();

        // parameters may be wrapped in single/double-quoted, so special check
        if (isQuoted(value)) {
            String unquoted = removeLeadingAndEndingQuotes(value);
            // try same logic again but unquoted (look for special types)
            Class<?> answer = getValidParameterType(camelContext, unquoted);
            if (answer == null) {
                // okay then it's a string
                answer = String.class;
            }
            return answer;
        }

        // true or false is valid (boolean)
        if (isBooleanValue(value)) {
            return Boolean.class;
        }

        // null is valid (to force a null value)
        if (value.equals("null")) {
            return Object.class;
        }

        // reference to #bean then lookup to get the type
        if (value.startsWith("#")) {
            value = value.startsWith("#bean:") ? value.substring(6) : value.substring(1);
            Object bean = CamelContextHelper.lookup(camelContext, value);
            if (bean != null) {
                return bean.getClass();
            }
        }

        // simple language tokens is valid
        if (StringHelper.hasStartToken(value, "simple")) {
            return Object.class;
        }

        // numeric is valid
        if (isNumericValue(value)) {
            return Number.class;
        }

        // unknown type
        return null;
    }

    private static boolean isBooleanValue(String value) {
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
    }

    private static boolean isNumericValue(String value) {
        // numeric is valid
        boolean numeric = true;
        for (char ch : value.toCharArray()) {
            if (!Character.isDigit(ch)) {
                numeric = false;
                break;
            }
        }
        return numeric;
    }

    private static boolean isParameterMatchingType(Class<?> parameterType, Class<?> expectedType) {
        if (Number.class.equals(parameterType)) {
            // number should match long/int/etc.
            if (Integer.class.isAssignableFrom(expectedType) || Long.class.isAssignableFrom(expectedType)
                    || int.class.isAssignableFrom(expectedType) || long.class.isAssignableFrom(expectedType)) {
                return true;
            }
        }
        if (Boolean.class.equals(parameterType)) {
            // boolean should match both Boolean and boolean
            if (Boolean.class.isAssignableFrom(expectedType) || boolean.class.isAssignableFrom(expectedType)) {
                return true;
            }
        }

        boolean match = false;
        while (!match && parameterType != null && parameterType != Object.class) {
            match = parameterType.isAssignableFrom(expectedType) || expectedType.isAssignableFrom(parameterType);
            if (!match) {
                parameterType = parameterType.getSuperclass();
            }
        }
        return match;
    }

    /**
     * Resolves a constructor or factory method argument that starts with #. A plain <code>#name</code> refers to the
     * bean of that name, as in the other values of property binding; the other forms (<code>#bean:</code>,
     * <code>#type:</code>, <code>#class:</code> and so on) are resolved by {@link #resolveBean(CamelContext, Object)}.
     * When there is no bean of that name, the text is kept for a String (or Object) argument, such as a color
     * <code>#ff0000</code>, and an argument of another type fails instead of getting null.
     */
    private static Object resolveParameterReference(
            CamelContext camelContext, String ref, Class<?> paramType, boolean placeholder)
            throws Exception {
        if (!isPlainReference(ref)) {
            return doResolveBean(camelContext, ref, placeholder);
        }
        String name = ref.substring(1);
        if (placeholder) {
            name = camelContext.resolvePropertyPlaceholders(name);
        }
        Object bean = CamelContextHelper.lookup(camelContext, name);
        if (bean != null) {
            return bean;
        }
        if (paramType.isAssignableFrom(String.class)) {
            return ref;
        }
        throw new NoSuchBeanException(name, paramType.getName());
    }

    /**
     * Whether the value is a plain reference <code>#name</code>, and not one of the prefixed forms that
     * {@link #resolveBean(CamelContext, Object)} resolves.
     */
    private static boolean isPlainReference(String value) {
        return value.length() > 1 && value.startsWith("#")
                && !value.equals("#autowired")
                && !value.startsWith("#bean:")
                && !value.startsWith("#class:")
                && !value.startsWith("#type:")
                && !value.startsWith("#property:")
                && !value.startsWith("#valueAs(");
    }

    /**
     * Whether the class has a public no-arg instance (not static) method of the name that returns something.
     */
    private static boolean isInstanceFactoryMethod(Class<?> type, String name) {
        try {
            Method method = type.getMethod(name);
            return !Modifier.isStatic(method.getModifiers()) && method.getReturnType() != Void.TYPE;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * Resolves the value as either a class, type or bean.
     *
     * @param  camelContext the camel context
     * @param  value        how to resolve the bean with a prefix of either #class:, #type: or #bean:
     * @return              the resolve bean
     * @throws Exception    is thrown if error resolving the bean, or if the value is invalid.
     */
    public static Object resolveBean(CamelContext camelContext, Object value) throws Exception {
        return doResolveBean(camelContext, value, true);
    }

    private static Object doResolveBean(CamelContext camelContext, Object value, boolean placeholder) throws Exception {
        if (!(value instanceof String strval)) {
            return value;
        }

        Object answer = value;

        // while an endpoint whose uri is computed from the current message is created, a placeholder, #class: or
        // #property: value is not resolved
        checkLiteralOptionReference(strval);

        if (placeholder) {
            // resolve placeholders
            strval = camelContext.resolvePropertyPlaceholders(strval);
        }

        if (strval.startsWith("#class:")) {
            // it's a new class to be created
            String className = strval.substring(7);
            String factoryMethod = null;
            String parameters = null;
            if (className.endsWith(")") && className.indexOf('(') != -1) {
                parameters = StringHelper.after(className, "(");
                parameters = parameters.substring(0, parameters.length() - 1); // clip last )
                className = StringHelper.before(className, "(");
                if (parameters.isBlank()) {
                    parameters = null;
                }
            }
            if (className != null && className.indexOf('#') != -1) {
                factoryMethod = StringHelper.after(className, "#");
                className = StringHelper.before(className, "#");
            }
            Class<?> type = camelContext.getClassResolver().resolveMandatoryClass(className);
            if (factoryMethod != null) {
                Class<?> factoryClass;
                Object factoryBean = null;
                String typeOrRef = StringHelper.before(factoryMethod, ":");
                if (typeOrRef != null) {
                    // use another class with factory method
                    factoryMethod = StringHelper.after(factoryMethod, ":");
                    // special to support factory method parameters
                    Object existing = camelContext.getRegistry().lookupByName(typeOrRef);
                    if (existing != null) {
                        factoryClass = existing.getClass();
                        factoryBean = existing;
                    } else {
                        factoryClass = camelContext.getClassResolver().resolveMandatoryClass(typeOrRef);
                    }
                } else {
                    // no specific factory class given so we need to use the bean type for that
                    factoryClass = type;
                    type = Object.class;
                }
                if (parameters != null) {
                    Class<?> target = factoryClass != null ? factoryClass : type;
                    answer = doNewInstanceFactoryParameters(camelContext, target, factoryBean, factoryMethod, parameters,
                            placeholder);
                } else if (factoryBean != null && isInstanceFactoryMethod(factoryClass, factoryMethod)) {
                    // an instance factory method of a bean in the registry (the injector only calls static methods)
                    answer = factoryClass.getMethod(factoryMethod).invoke(factoryBean);
                    CamelContextAware.trySetCamelContext(answer, camelContext);
                } else {
                    answer = camelContext.getInjector().newInstance(type, factoryClass, factoryMethod);
                }
                if (answer == null) {
                    throw new IllegalStateException(
                            "Cannot create bean instance using factory method: " + className + "#" + factoryMethod);
                }
            } else if (parameters != null) {
                // special to support constructor parameters
                answer = doNewInstanceConstructorParameters(camelContext, type, parameters, placeholder);
            } else {
                // a class without a public no-arg constructor but with a builder is created via the builder
                Object builder = newBuilderInstance(type);
                if (builder != null) {
                    String bm = findBuilderMethod(builder, type, null);
                    answer = ObjectHelper.invokeMethodSafe(bm, builder);
                } else {
                    String hint = noPublicConstructorHint(type);
                    if (hint != null) {
                        throw new IllegalArgumentException("Cannot create bean of " + hint);
                    }
                    answer = camelContext.getInjector().newInstance(type);
                }
            }
            if (answer == null) {
                throw new IllegalStateException("Cannot create instance of class: " + className);
            }
        } else if (strval.startsWith("#type:")) {
            // its reference by type, so lookup the actual value and use it if there is only one instance in the registry
            String typeName = strval.substring(6);
            Class<?> type = camelContext.getClassResolver().resolveMandatoryClass(typeName);
            answer = camelContext.getRegistry().mandatoryFindSingleByType(type);
        } else if (strval.startsWith("#bean:")) {
            String key = strval.substring(6);
            answer = CamelContextHelper.mandatoryLookup(camelContext, key);
        } else if (strval.startsWith("#valueAs(")) {
            String text = strval.substring(8);
            String typeName = StringHelper.between(text, "(", ")");
            String constant = StringHelper.after(text, ":");
            if (typeName == null || constant == null) {
                throw new IllegalArgumentException("Illegal syntax: " + text + " when using function #valueAs(type):value");
            }
            Class<?> type = camelContext.getClassResolver().resolveMandatoryClass(typeName);
            answer = camelContext.getTypeConverter().mandatoryConvertTo(type, constant);
        }

        return answer;
    }

    private static String undashKey(String key) {
        // as we un-dash property keys then we need to prepare this for the configurer (reflection does this automatic)
        key = StringHelper.dashToCamelCase(key);
        return key;
    }

    private static boolean isDotKey(String key) {
        // we only want to know if there is a dot in OGNL path, so any map keys [iso.code] is accepted

        if (key.indexOf('[') == -1 && key.indexOf('.') != -1) {
            return true;
        }

        boolean mapKey = false;
        for (char ch : key.toCharArray()) {
            if (ch == '[') {
                mapKey = true;
            } else if (ch == ']') {
                mapKey = false;
            }
            if (ch == '.' && !mapKey) {
                return true;
            }
        }
        return false;
    }

    private static String[] splitKey(String key) {
        // split the key into parts separated by dot (but handle map keys [iso.code] etc.
        List<String> parts = new ArrayList<>();

        boolean mapKey = false;
        StringBuilder sb = new StringBuilder(key.length() + 16);
        for (char ch : key.toCharArray()) {
            if (ch == '[') {
                mapKey = true;
            } else if (ch == ']') {
                mapKey = false;
            }
            if (ch == '.' && !mapKey) {
                // dont include the separator dot
                parts.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        if (!sb.isEmpty()) {
            parts.add(sb.toString());
        }

        return parts.toArray(new String[0]);
    }

    @FunctionalInterface
    public interface OnAutowiring {

        /**
         * Callback when a property was autowired on a bean
         *
         * @param target       the targeted bean
         * @param propertyName the name of the property
         * @param propertyType the type of the property
         * @param value        the property value
         */
        void onAutowire(Object target, String propertyName, Class<?> propertyType, Object value);

    }

    /**
     * To use a fluent builder style to configure this property binding support.
     */
    public static class Builder {

        private CamelContext camelContext;
        private Object target;
        private Map<String, Object> properties;
        private boolean removeParameters = true;
        private boolean flattenProperties;
        private boolean mandatory;
        private boolean optional;
        private boolean nesting = true;
        private boolean deepNesting = true;
        private boolean reference = true;
        private boolean placeholder = true;
        private boolean literal;
        private boolean fluentBuilder = true;
        private boolean allowPrivateSetter = true;
        private boolean ignoreCase;
        private String optionPrefix;
        private boolean reflection = true;
        private PropertyConfigurer configurer;
        private PropertyBindingListener listener;

        /**
         * CamelContext to be used
         */
        public Builder withCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
            return this;
        }

        /**
         * Target object that should have parameters bound
         */
        public Builder withTarget(Object target) {
            this.target = target;
            return this;
        }

        /**
         * The properties to use for binding
         */
        public Builder withProperties(Map<String, Object> properties) {
            if (this.properties != null) {
                // there may be existing options so add those if missing
                // we need to mutate existing as we are may be removing bound properties
                this.properties.forEach(properties::putIfAbsent);
            }
            this.properties = properties;
            return this;
        }

        /**
         * Adds property to use for binding
         */
        public Builder withProperty(String key, Object value) {
            if (this.properties == null) {
                this.properties = new LinkedHashMap<>();
            }
            this.properties.put(key, value);
            return this;
        }

        /**
         * Whether parameters should be removed when its bound
         */
        public Builder withRemoveParameters(boolean removeParameters) {
            this.removeParameters = removeParameters;
            return this;
        }

        /**
         * Whether properties should be flattened (when properties is a map of maps).
         */
        public Builder withFlattenProperties(boolean flattenProperties) {
            this.flattenProperties = flattenProperties;
            return this;
        }

        /**
         * Whether all parameters should be mandatory and successfully bound
         */
        public Builder withMandatory(boolean mandatory) {
            this.mandatory = mandatory;
            return this;
        }

        /**
         * Whether parameters can be optional such as configuring endpoints that are lenient
         */
        public Builder withOptional(boolean optional) {
            this.optional = optional;
            return this;
        }

        /**
         * Whether nesting is in use
         */
        public Builder withNesting(boolean nesting) {
            this.nesting = nesting;
            return this;
        }

        /**
         * Whether deep nesting is in use, where Camel will attempt to walk as deep as possible by creating new objects
         * in the OGNL graph if a property has a setter and the object can be created from a default no-arg constructor.
         */
        public Builder withDeepNesting(boolean deepNesting) {
            this.deepNesting = deepNesting;
            return this;
        }

        /**
         * Whether reference parameter (syntax starts with #) is in use. When turned off, a value starting with # (such
         * as {@code #bean:name}, {@code #name}, {@code #type:}, {@code #class:}, {@code #property:}, {@code #autowired}
         * or {@code #valueAs(type):value}) is bound as given, both when binding via reflection and via a
         * {@link PropertyConfigurer}.
         */
        public Builder withReference(boolean reference) {
            this.reference = reference;
            return this;
        }

        /**
         * Whether to use Camels property placeholder to resolve placeholders on keys and values. When turned off, a key
         * or value with a property placeholder ({@code {{...}}}) is bound as given, and placeholders inside a
         * {@code #property:} key or a {@code #class:} value are not resolved either.
         */
        public Builder withPlaceholder(boolean placeholder) {
            this.placeholder = placeholder;
            return this;
        }

        /**
         * Whether to bind in literal mode, for values computed from message content at runtime (for example the option
         * values of a dynamic endpoint). In literal mode a value with a property placeholder ({@code {{...}}}), a
         * {@code #class:} value or a {@code #property:} value is bound as literal text, and option names are not
         * resolved as property placeholders. Plain registry references ({@code #bean:}, {@code #type:}, {@code #name}),
         * {@code #autowired} and {@code #valueAs(type):value} are still resolved.
         * <p>
         * Literal mode is also on, whatever this option says, while a literal option binding scope is active on the
         * current thread, see {@link PropertyBindingSupport#isLiteralOptionBinding()}.
         *
         * @since 4.24
         */
        public Builder withLiteral(boolean literal) {
            this.literal = literal;
            return this;
        }

        /**
         * Whether fluent builder is allowed as a valid getter/setter
         */
        public Builder withFluentBuilder(boolean fluentBuilder) {
            this.fluentBuilder = fluentBuilder;
            return this;
        }

        /**
         * Whether properties should be filtered by prefix. * Note that the prefix is removed from the key before the
         * property is bound.
         */
        public Builder withAllowPrivateSetter(boolean allowPrivateSetter) {
            this.allowPrivateSetter = allowPrivateSetter;
            return this;
        }

        /**
         * Whether to ignore case in the property names (keys).
         */
        public Builder withIgnoreCase(boolean ignoreCase) {
            this.ignoreCase = ignoreCase;
            return this;
        }

        /**
         * Whether properties should be filtered by prefix. Note that the prefix is removed from the key before the
         * property is bound.
         */
        public Builder withOptionPrefix(String optionPrefix) {
            this.optionPrefix = optionPrefix;
            return this;
        }

        /**
         * Whether to use the configurer to configure the properties.
         */
        public Builder withConfigurer(PropertyConfigurer configurer) {
            this.configurer = configurer;
            return this;
        }

        /**
         * Whether to allow using reflection (when there is no configurer available).
         */
        public Builder withReflection(boolean reflection) {
            this.reflection = reflection;
            return this;
        }

        /**
         * To use the property binding listener.
         */
        public Builder withListener(PropertyBindingListener listener) {
            this.listener = listener;
            return this;
        }

        /**
         * Binds the properties to the target object, and builds the output as the given type, by invoking the build
         * method (uses build as name)
         *
         * @param type the type of the output class
         */
        public <T> T build(Class<T> type) {
            return build(type, "build");
        }

        /**
         * Binds the properties to the target object, and builds the output as the given type, by invoking the build
         * method (via reflection).
         *
         * @param type        the type of the output class
         * @param buildMethod the name of the builder method to invoke
         */
        public <T> T build(Class<T> type, String buildMethod) {
            // first bind
            bind();

            // then invoke the build method on target via reflection
            try {
                Object out = ObjectHelper.invokeMethodSafe(buildMethod, target);
                return camelContext.getTypeConverter().convertTo(type, out);
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeException(e);
            }
        }

        /**
         * Binds the properties to the target object, and removes the property that was bound from properties.
         *
         * @return true if one or more properties was bound
         */
        public boolean bind() {
            // mandatory parameters
            org.apache.camel.util.ObjectHelper.notNull(camelContext, "camelContext");
            org.apache.camel.util.ObjectHelper.notNull(target, "target");

            if (properties == null || properties.isEmpty()) {
                return false;
            }

            return doBindProperties(camelContext, target, removeParameters ? properties : new HashMap<>(properties),
                    optionPrefix, ignoreCase, removeParameters, flattenProperties, mandatory, optional,
                    nesting, deepNesting, fluentBuilder, allowPrivateSetter, reference, placeholder, literal, reflection,
                    configurer, listener);
        }

        /**
         * Binds the properties to the target object, and removes the property that was bound from properties.
         *
         * @param  camelContext the camel context
         * @param  target       the target object
         * @param  properties   the properties where the bound properties will be removed from
         * @return              true if one or more properties was bound
         */
        public boolean bind(CamelContext camelContext, Object target, Map<String, Object> properties) {
            CamelContext context = camelContext != null ? camelContext : this.camelContext;
            Object obj = target != null ? target : this.target;
            Map<String, Object> prop = properties != null ? properties : this.properties;

            return doBindProperties(context, obj, removeParameters ? prop : new HashMap<>(prop),
                    optionPrefix, ignoreCase, removeParameters, flattenProperties, mandatory, optional,
                    nesting, deepNesting, fluentBuilder, allowPrivateSetter, reference, placeholder, literal, reflection,
                    configurer, listener);
        }

        /**
         * Binds the property to the target object.
         *
         * @param  camelContext the camel context
         * @param  target       the target object
         * @param  key          the property key
         * @param  value        the property value
         * @return              true if the property was bound
         */
        public boolean bind(CamelContext camelContext, Object target, String key, Object value) {
            Map<String, Object> properties = new HashMap<>(1);
            properties.put(key, value);

            return doBindProperties(camelContext, target, properties, optionPrefix, ignoreCase, true, false, mandatory,
                    optional,
                    nesting, deepNesting, fluentBuilder, allowPrivateSetter, reference, placeholder, literal, reflection,
                    configurer, listener);
        }

    }

    /**
     * Used for making it easier to support using option prefix in property binding and to remove the bound properties
     * from the input map.
     */
    private static class OptionPrefixMap extends LinkedHashMap<String, Object> {

        private final String optionPrefix;
        private final Map<String, Object> originalMap;

        public OptionPrefixMap(Map<String, Object> map, String optionPrefix) {
            this.originalMap = map;
            this.optionPrefix = optionPrefix;
            // copy from original map into our map without the option prefix
            map.forEach((k, v) -> {
                if (startsWithIgnoreCase(k, optionPrefix)) {
                    put(k.substring(optionPrefix.length()), v);
                } else if (startsWithIgnoreCase(k, "?" + optionPrefix)) {
                    put(k.substring(optionPrefix.length() + 1), v);
                }
            });
        }

        @Override
        public Object remove(Object key) {
            // we only need to care about the remove method,
            // so we can remove the corresponding key from the original map
            Set<String> toBeRemoved = new HashSet<>();
            originalMap.forEach((k, v) -> {
                if (startsWithIgnoreCase(k, optionPrefix)) {
                    toBeRemoved.add(k);
                } else if (startsWithIgnoreCase(k, "?" + optionPrefix)) {
                    toBeRemoved.add(k);
                }
            });
            toBeRemoved.forEach(originalMap::remove);

            return super.remove(key);
        }

    }

    /**
     * Used for flatten properties when they are a map of maps
     */
    private static class FlattenMap extends LinkedHashMap<String, Object> {

        private final Map<String, Object> originalMap;

        public FlattenMap(Map<String, Object> map) {
            this.originalMap = map;
            flatten("", originalMap);
        }

        @SuppressWarnings("unchecked")
        private void flatten(String prefix, Map<?, Object> map) {
            for (Map.Entry<?, Object> entry : map.entrySet()) {
                String key = entry.getKey().toString();
                boolean optional = key.startsWith("?");
                if (optional) {
                    key = key.substring(1);
                }
                Object value = entry.getValue();
                String keyPrefix = (optional ? "?" : "") + (prefix.isEmpty() ? key : prefix + "." + key);
                if (value instanceof Map) {
                    flatten(keyPrefix, (Map<?, Object>) value);
                } else {
                    put(keyPrefix, value);
                }
            }
        }

        @Override
        public Object remove(Object key) {
            // we only need to care about the remove method,
            // so we can remove the corresponding key from the original map

            // walk key with dots to remove right node
            String[] parts = splitKey(key.toString());
            Map<?, ?> map = originalMap;
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i];
                Object obj = map.get(part);
                if (i == parts.length - 1) {
                    map.remove(part);
                } else if (obj instanceof Map m) {
                    map = m;
                }
            }

            // remove empty middle maps
            Object answer = super.remove(key);
            if (super.isEmpty()) {
                originalMap.clear();
            }
            return answer;
        }

    }

    /**
     * Used for sorting the property keys when doing property binding. We need to sort the keys in a specific order so
     * we process the binding in a way that allows us to walk down the OGNL object graph and build empty nodes on the
     * fly, and as well handle map/list and array types as well.
     */
    private static final class PropertyBindingKeyComparator implements Comparator<String> {

        private final Map<String, Object> map;

        private PropertyBindingKeyComparator(Map<String, Object> map) {
            this.map = map;
        }

        @Override
        public int compare(String o1, String o2) {
            // 1) sort by nested level (shortest OGNL graph first)
            int n1 = StringHelper.countChar(o1, '.');
            int n2 = StringHelper.countChar(o2, '.');
            if (n1 != n2) {
                return Integer.compare(n1, n2);
            }
            // 2) sort by reference (as it may refer to other beans in the OGNL graph)
            Object v1 = map.get(o1);
            Object v2 = map.get(o2);
            boolean ref1 = v1 instanceof String s1 && s1.startsWith("#");
            boolean ref2 = v2 instanceof String s2 && s2.startsWith("#");
            if (ref1 != ref2) {
                return Boolean.compare(ref1, ref2);
            }
            // 3) sort by name
            return o1.compareTo(o2);
        }
    }

    private static final class MapConfigurer implements PropertyConfigurer {
        public static final PropertyConfigurer INSTANCE = new MapConfigurer();

        @SuppressWarnings("unchecked")
        @Override
        public boolean configure(
                CamelContext camelContext, Object target, String name, Object value, boolean ignoreCase) {
            ((Map<Object, Object>) target).put(name, value);
            return true;
        }
    }

}
