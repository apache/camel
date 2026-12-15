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

import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationProviderResolver;
import jakarta.validation.ValidatorFactory;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

import static org.apache.camel.component.bean.validator.ValidatorFactories.buildValidatorFactory;

/**
 * Validate the message body against its Jakarta Bean Validation constraints, failing with a BeanValidationException on
 * a violation.
 *
 * Camel uses the reference implementation, which is Hibernate Validator.
 */
@UriEndpoint(firstVersion = "2.3.0", scheme = "bean-validator", title = "Bean Validator", syntax = "bean-validator:label",
             remote = false, producerOnly = true, category = { Category.VALIDATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.LIST },
                                  description = "A POJO with Jakarta Bean Validation constraints, or a List or another"
                                                + " Iterable of them, each one validated. Text, a Map or an array has no"
                                                + " constraints of its own and passes unchecked; no body fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged: a body that breaks a constraint fails with a"
                                                 + " BeanValidationException"))
public class BeanValidatorEndpoint extends DefaultEndpoint {

    @UriPath(description = "Any name for the endpoint, for example the purpose of the validation. It is not used to"
                           + " validate the message body.")
    @Metadata(required = true)
    private String label;
    @UriParam(defaultValue = "jakarta.validation.groups.Default",
              description = "The fully qualified class name of the validation group to validate, which can also be a"
                            + " group sequence. Only the constraints of this group (or of the groups in the sequence)"
                            + " are checked. When not set, the Default group (jakarta.validation.groups.Default) is"
                            + " validated.")
    private String group;
    @UriParam(description = "Whether to ignore the META-INF/validation.xml file when the ValidatorFactory is built, so"
                            + " the provider, MessageInterpolator, TraversableResolver, ConstraintValidatorFactory,"
                            + " constraint mapping files and properties it configures are not used. Not used when a"
                            + " validatorFactory is set.")
    private boolean ignoreXmlConfiguration;
    @UriParam(label = "advanced",
              description = "The ValidationProviderResolver that returns the Jakarta Bean Validation providers. The"
                            + " first provider (or the default-provider of META-INF/validation.xml) builds the"
                            + " ValidatorFactory. When not set, the single ValidationProviderResolverFactory in the"
                            + " registry creates it, if there is one; otherwise the default resolver finds the"
                            + " providers with the Java ServiceLoader. Not used when a validatorFactory is set.")
    private ValidationProviderResolver validationProviderResolver;
    @UriParam(label = "advanced",
              description = "The MessageInterpolator that turns the message templates of the violated constraints,"
                            + " such as {jakarta.validation.constraints.NotNull.message}, into the messages of the"
                            + " BeanValidationException. When not set, the one of META-INF/validation.xml or the"
                            + " ResourceBundleMessageInterpolator of Hibernate Validator is used. Not used when a"
                            + " validatorFactory is set.")
    private MessageInterpolator messageInterpolator;
    @UriParam(label = "advanced",
              description = "The TraversableResolver that decides whether the validation may reach a property, and"
                            + " whether it may cascade into it. When not set, the one of META-INF/validation.xml or"
                            + " the default of Hibernate Validator is used: it reaches every property, but skips the"
                            + " properties that Jakarta Persistence has not loaded yet when Jakarta Persistence is on"
                            + " the classpath. Not used when a validatorFactory is set.")
    private TraversableResolver traversableResolver;
    @UriParam(label = "advanced",
              description = "The ConstraintValidatorFactory that creates the ConstraintValidator instances of the"
                            + " constraints, for example to inject dependencies into custom validators. When not set,"
                            + " the one of META-INF/validation.xml or the default of Hibernate Validator is used,"
                            + " which calls the no-argument constructor. Not used when a validatorFactory is set.")
    private ConstraintValidatorFactory constraintValidatorFactory;
    @UriParam(label = "advanced",
              description = "The ValidatorFactory that gives the Validator that validates the message body. When set,"
                            + " ignoreXmlConfiguration, validationProviderResolver, messageInterpolator,"
                            + " traversableResolver and constraintValidatorFactory are not used. When not set, a new"
                            + " ValidatorFactory is built from these options when the producer is created.")
    private ValidatorFactory validatorFactory;

    public BeanValidatorEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        BeanValidatorProducer producer = new BeanValidatorProducer(this);
        if (group != null) {
            producer.setGroup(getCamelContext().getClassResolver().resolveMandatoryClass(group));
        }

        ValidatorFactory validatorFactory = this.validatorFactory;
        if (validatorFactory == null) {
            validatorFactory = buildOwnedValidatorFactory();
            producer.setOwnedValidatorFactory(true);
        }

        producer.setValidatorFactory(validatorFactory);
        return producer;
    }

    /**
     * Builds a new {@link ValidatorFactory} from this endpoint's configuration options. Used by
     * {@link BeanValidatorProducer#doStart()} to rebuild the factory after a stop/start cycle.
     */
    ValidatorFactory buildOwnedValidatorFactory() {
        return buildValidatorFactory(getCamelContext(), isIgnoreXmlConfiguration(),
                validationProviderResolver, messageInterpolator, traversableResolver, constraintValidatorFactory);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not supported");
    }

    public String getLabel() {
        return label;
    }

    /**
     * Any name for the endpoint, for example the purpose of the validation. It is not used to validate the message
     * body.
     */
    public void setLabel(String label) {
        this.label = label;
    }

    public String getGroup() {
        return group;
    }

    /**
     * The fully qualified class name of the validation group to validate, which can also be a group sequence. Only the
     * constraints of this group (or of the groups in the sequence) are checked. When not set, the Default group
     * (jakarta.validation.groups.Default) is validated.
     */
    public void setGroup(String group) {
        this.group = group;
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
     * The ValidatorFactory that gives the Validator that validates the message body. When set, ignoreXmlConfiguration,
     * validationProviderResolver, messageInterpolator, traversableResolver and constraintValidatorFactory are not used.
     * When not set, a new ValidatorFactory is built from these options when the producer is created.
     */
    public void setValidatorFactory(ValidatorFactory validatorFactory) {
        this.validatorFactory = validatorFactory;
    }

    public ValidatorFactory getValidatorFactory() {
        return validatorFactory;
    }
}
