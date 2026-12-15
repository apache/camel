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
package org.apache.camel.component.bean.validator;

import java.util.Map;

import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationProviderResolver;
import jakarta.validation.ValidatorFactory;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

/**
 * Bean Validator Component for validating Java beans against reference implementation of JSR 303 Validator (Hibernate
 * Validator).
 */
@Component("bean-validator")
public class BeanValidatorComponent extends DefaultComponent {

    @Metadata(description = "Whether to ignore the META-INF/validation.xml file when the ValidatorFactory is built, so"
                            + " the provider, MessageInterpolator, TraversableResolver, ConstraintValidatorFactory,"
                            + " constraint mapping files and properties it configures are not used. Not used when a"
                            + " validatorFactory is set.")
    private boolean ignoreXmlConfiguration;
    @Metadata(label = "advanced",
              description = "The ValidationProviderResolver that returns the Jakarta Bean Validation providers. The"
                            + " first provider (or the default-provider of META-INF/validation.xml) builds the"
                            + " ValidatorFactory. When not set, the single ValidationProviderResolverFactory in the"
                            + " registry creates it, if there is one; otherwise the default resolver finds the"
                            + " providers with the Java ServiceLoader. Not used when a validatorFactory is set.")
    private ValidationProviderResolver validationProviderResolver;
    @Metadata(label = "advanced",
              description = "The MessageInterpolator that turns the message templates of the violated constraints,"
                            + " such as {jakarta.validation.constraints.NotNull.message}, into the messages of the"
                            + " BeanValidationException. When not set, the one of META-INF/validation.xml or the"
                            + " ResourceBundleMessageInterpolator of Hibernate Validator is used. Not used when a"
                            + " validatorFactory is set.")
    private MessageInterpolator messageInterpolator;
    @Metadata(label = "advanced",
              description = "The TraversableResolver that decides whether the validation may reach a property, and"
                            + " whether it may cascade into it. When not set, the one of META-INF/validation.xml or"
                            + " the default of Hibernate Validator is used: it reaches every property, but skips the"
                            + " properties that Jakarta Persistence has not loaded yet when Jakarta Persistence is on"
                            + " the classpath. Not used when a validatorFactory is set.")
    private TraversableResolver traversableResolver;
    @Metadata(label = "advanced",
              description = "The ConstraintValidatorFactory that creates the ConstraintValidator instances of the"
                            + " constraints, for example to inject dependencies into custom validators. When not set,"
                            + " the one of META-INF/validation.xml or the default of Hibernate Validator is used,"
                            + " which calls the no-argument constructor. Not used when a validatorFactory is set.")
    private ConstraintValidatorFactory constraintValidatorFactory;
    @Metadata(label = "advanced", autowired = true,
              description = "The ValidatorFactory that gives the Validator of all endpoints; a single ValidatorFactory"
                            + " in the registry is used automatically. When set, the ignoreXmlConfiguration,"
                            + " validationProviderResolver, messageInterpolator, traversableResolver and"
                            + " constraintValidatorFactory options of the component and of its endpoints are not used."
                            + " When not set, each endpoint builds its own ValidatorFactory from these options.")
    private ValidatorFactory validatorFactory;

    public BeanValidatorComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        BeanValidatorEndpoint endpoint = new BeanValidatorEndpoint(uri, this);

        endpoint.setLabel(remaining);
        endpoint.setIgnoreXmlConfiguration(ignoreXmlConfiguration);
        endpoint.setValidationProviderResolver(validationProviderResolver);
        endpoint.setMessageInterpolator(messageInterpolator);
        endpoint.setTraversableResolver(traversableResolver);
        endpoint.setConstraintValidatorFactory(constraintValidatorFactory);
        endpoint.setValidatorFactory(validatorFactory);

        setProperties(endpoint, parameters);
        return endpoint;
    }

    public boolean isIgnoreXmlConfiguration() {
        return ignoreXmlConfiguration;
    }

    /**
     * Whether to ignore the META-INF/validation.xml file when the ValidatorFactory is built, so the provider,
     * MessageInterpolator, TraversableResolver, ConstraintValidatorFactory, constraint mapping files and properties it
     * configures are not used. Not used when a validatorFactory is set.
     */
    public void setIgnoreXmlConfiguration(boolean ignoreXmlConfiguration) {
        this.ignoreXmlConfiguration = ignoreXmlConfiguration;
    }

    public ValidationProviderResolver getValidationProviderResolver() {
        return validationProviderResolver;
    }

    /**
     * The ValidationProviderResolver that returns the Jakarta Bean Validation providers. The first provider (or the
     * default-provider of META-INF/validation.xml) builds the ValidatorFactory. When not set, the single
     * ValidationProviderResolverFactory in the registry creates it, if there is one; otherwise the default resolver
     * finds the providers with the Java ServiceLoader. Not used when a validatorFactory is set.
     */
    public void setValidationProviderResolver(ValidationProviderResolver validationProviderResolver) {
        this.validationProviderResolver = validationProviderResolver;
    }

    public MessageInterpolator getMessageInterpolator() {
        return messageInterpolator;
    }

    /**
     * The MessageInterpolator that turns the message templates of the violated constraints, such as
     * {jakarta.validation.constraints.NotNull.message}, into the messages of the BeanValidationException. When not set,
     * the one of META-INF/validation.xml or the ResourceBundleMessageInterpolator of Hibernate Validator is used. Not
     * used when a validatorFactory is set.
     */
    public void setMessageInterpolator(MessageInterpolator messageInterpolator) {
        this.messageInterpolator = messageInterpolator;
    }

    public TraversableResolver getTraversableResolver() {
        return traversableResolver;
    }

    /**
     * The TraversableResolver that decides whether the validation may reach a property, and whether it may cascade into
     * it. When not set, the one of META-INF/validation.xml or the default of Hibernate Validator is used: it reaches
     * every property, but skips the properties that Jakarta Persistence has not loaded yet when Jakarta Persistence is
     * on the classpath. Not used when a validatorFactory is set.
     */
    public void setTraversableResolver(TraversableResolver traversableResolver) {
        this.traversableResolver = traversableResolver;
    }

    public ConstraintValidatorFactory getConstraintValidatorFactory() {
        return constraintValidatorFactory;
    }

    /**
     * The ConstraintValidatorFactory that creates the ConstraintValidator instances of the constraints, for example to
     * inject dependencies into custom validators. When not set, the one of META-INF/validation.xml or the default of
     * Hibernate Validator is used, which calls the no-argument constructor. Not used when a validatorFactory is set.
     */
    public void setConstraintValidatorFactory(ConstraintValidatorFactory constraintValidatorFactory) {
        this.constraintValidatorFactory = constraintValidatorFactory;
    }

    /**
     * The ValidatorFactory that gives the Validator of all endpoints; a single ValidatorFactory in the registry is used
     * automatically. When set, the ignoreXmlConfiguration, validationProviderResolver, messageInterpolator,
     * traversableResolver and constraintValidatorFactory options of the component and of its endpoints are not used.
     * When not set, each endpoint builds its own ValidatorFactory from these options.
     */
    public void setValidatorFactory(ValidatorFactory validatorFactory) {
        this.validatorFactory = validatorFactory;
    }

    public ValidatorFactory getValidatorFactory() {
        return validatorFactory;
    }
}
