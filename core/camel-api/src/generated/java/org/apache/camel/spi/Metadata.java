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
package org.apache.camel.spi;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Meta data for EIPs, components, data formats and other Camel concepts
 *
 * For example to associate labels to Camel components
 */
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Target({ ElementType.TYPE, ElementType.METHOD, ElementType.FIELD })
public @interface Metadata {

    /**
     * A human display name of the parameter.
     *
     * This is used for documentation and tooling only.
     */
    String displayName() default "";

    /**
     * To define one or more labels.
     *
     * Multiple labels can be defined as a comma separated value.
     */
    String label() default "";

    /**
     * To define a default value.
     */
    String defaultValue() default "";

    /**
     * To define that this entity is required.
     */
    boolean required() default false;

    /**
     * An optional human readable title of this entity, to be used instead of a computed title.
     */
    String title() default "";

    /**
     * Returns a description of this entity.
     *
     * This is used for documentation and tooling only.
     */
    String description() default "";

    /**
     * Allows to define enums this options accepts.
     *
     * If the type is already an enum, then this option should not be used; instead you can use this option when the
     * type is a String that only accept certain values.
     *
     * Multiple values is separated by comma.
     */
    String enums() default "";

    /**
     * Whether the option takes several of its {@link #enums()} values, separated by comma, such as
     * <code>CREATED,UPDATED</code>. Spaces around the commas are allowed.
     *
     * Tooling can then offer to pick several values, and validation checks each value of the list.
     */
    boolean multiEnum() default false;

    /**
     * Whether the option is secret/sensitive information such as a password.
     *
     * @deprecated use {@code security = "secret"} instead.
     */
    @Deprecated(since = "4.19.0")
    boolean secret() default false;

    /**
     * Security category for this option.
     * <p>
     * Supported categories:
     * <ul>
     * <li>{@code secret} — the value is sensitive (password, token, etc.) and should not be stored in plain text</li>
     * <li>{@code insecure:ssl} — disables SSL/TLS certificate validation or hostname verification</li>
     * <li>{@code insecure:serialization} — enables dangerous deserialization of untrusted data</li>
     * <li>{@code insecure:dev} — development-only feature not safe for production use</li>
     * </ul>
     * <p>
     * When set, the Camel security policy ({@code camel.security.*}) can warn or prevent startup depending on the
     * configured policy for that category.
     */
    String security() default "";

    /**
     * The value that makes this option insecure. Only used when {@link #security()} is set to an {@code insecure:*}
     * category.
     * <p>
     * For boolean options, this defaults to {@code "true"} (i.e., enabling the option is insecure). Set to
     * {@code "false"} for options where disabling the feature is insecure (e.g., {@code validateCertificates=false}).
     */
    String insecureValue() default "";

    /**
     * Whether to parameter can be configured as autowired
     *
     * This is used for automatic autowiring the option via its Java type, by looking up in the registry to find if
     * there is a single instance of matching type, which then gets configured. This can be used for automatic
     * configuring JDBC data sources, JMS connection factories, AWS Clients, etc.
     *
     * This is only supported on components, data formats, languages, etc; not on endpoints.
     */
    boolean autowired() default false;

    /**
     * To re-associate the preferred Java type of this parameter.
     *
     * This is used for parameters which are of a specialized type but can be configured by another Java type, such as
     * from a String.
     */
    String javaType() default "";

    /**
     * The first version this functionality was added to Apache Camel.
     */
    String firstVersion() default "";

    /**
     * Additional description that can explain the user about the deprecation and give reference to what to use instead.
     */
    String deprecationNote() default "";

    /**
     * Whether to skip this option
     */
    boolean skip() default false;

    /**
     * To exclude one or more properties.
     *
     * This is for example used when a Camel component extend another component, and then may need to not use some of
     * the properties from the parent component. Multiple properties can be separated by comma.
     */
    String excludeProperties() default "";

    /**
     * To include one or more properties.
     *
     * Some dataformats share same base but individually they have some specific options, then this can be used to
     * specify which options each implementation only supports.
     */
    String includeProperties() default "";

    /**
     * Indicates the list of schemes for which this metadata is applicable. This is used to filter out message headers
     * that are shared with several endpoints but only applicable for some of them.
     *
     * In the next example, the header {@code SOME_HEADER} is only applicable for endpoints whose scheme is "foo" or
     * "bar".
     *
     * <pre>
     * <code>
     *
     * &#64;Metadata(description = "some description", javaType = "String", applicableFor = {"foo", "bar"})
     * public static final String SOME_HEADER = "someHeaderName";
     * </code>
     * </pre>
     */
    String[] applicableFor() default {};

    /**
     * Whether the option can refer to a file by using file: or classpath: as prefix and specify the location of the
     * file.
     */
    boolean supportFileReference() default false;

    /**
     * Whether the option can be large input such as a SQL query, XSLT template, or scripting code.
     *
     * This can be used to help tooling to provide an input form instead of a single input field to give better user
     * experience.
     */
    boolean largeInput() default false;

    /**
     * Whether the option is evaluated as a Simple expression for each message, so that ${body.foo} in its value is the
     * value of that message rather than the text itself.
     *
     * This is what tells a dynamic option apart from a fixed one: an expression in a fixed option is sent as the text
     * it is. Tooling uses it to offer expression completion where it belongs, and to say where it does not.
     */
    boolean supportSimpleExpression() default false;

    /**
     * Whether only the producer evaluates the option as a Simple expression (see {@link #supportSimpleExpression()}),
     * while the consumer uses the value as it is.
     *
     * Set this on an option that the consumer uses as well. A dynamic endpoint uri for a consumer (such as with poll
     * and pollEnrich) then gives the consumer the value that is computed from the message, and not the text of the
     * expression that is written in the uri. It is only used together with {@link #supportSimpleExpression()}.
     *
     * @since 4.25
     */
    boolean simpleExpressionProducerOnly() default false;

    /**
     * If the option is some specific language such as SQL, XSLT, XML, JavaScript or something else.
     *
     * This can be used to help tooling to provide a better user experience.
     */
    String inputLanguage() default "";

    /**
     * Annotations data for Camel concepts such as components, EIP, etc.
     */
    String[] annotations() default {};

    /**
     * Whether this option is important
     */
    boolean important() default false;

    /**
     * Usage examples for documentation and AI tooling.
     *
     * Each entry is a compact expression and result pair such as "${abs(-5)} -> 5".
     */
    String[] examples() default {};

    /**
     * Alternative names or common aliases for this entity.
     *
     * Used for AI and search tooling to discover EIPs by common terminology (e.g., "fan-out" for Multicast, "retry" for
     * Error Handler). Aliases are descriptive names only — they cannot be used in the DSL.
     */
    String[] aliases() default {};

}
