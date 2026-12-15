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
package org.apache.camel.component.dynamicrouter.control;

import org.apache.camel.Predicate;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Configuration for the {@link DynamicRouterControlEndpoint}.
 */
@UriParams
public class DynamicRouterControlConfiguration {

    private String controlAction;

    @UriParam(label = "control", description = "The channel of the subscription, which is the channel of the"
                                               + " dynamic-router endpoint that routes to it. For list and statistics,"
                                               + " the channel whose subscriptions to return. For unsubscribe, when not"
                                               + " set, the subscription is looked up on all channels. The"
                                               + " CamelDynamicRouterSubscribeChannel header overrides it.")
    private String subscribeChannel;

    @UriParam(label = "control", description = "The ID of the subscription to add, update or remove, unique within its"
                                               + " channel. Subscribe and update return it as the message body. The"
                                               + " CamelDynamicRouterSubscriptionId header overrides it.")
    private String subscriptionId;

    @UriParam(label = "control", description = "The endpoint URI that the Dynamic Router sends the exchanges that match"
                                               + " the predicate of the subscription to. The"
                                               + " CamelDynamicRouterDestinationUri header overrides it.")
    private String destinationUri;

    @UriParam(label = "control", description = "The priority of the subscription, required for subscribe and update."
                                               + " The Dynamic Router evaluates the subscriptions of a channel in order"
                                               + " of priority, the lowest number first (and by subscriptionId for the"
                                               + " same priority), so with recipientMode firstMatch the matching"
                                               + " subscription with the lowest number gets the exchange. The"
                                               + " CamelDynamicRouterPriority header overrides it.")
    private Integer priority;

    @UriParam(label = "control", description = "The predicate expression of the subscription, in the language of"
                                               + " expressionLanguage, which the Dynamic Router evaluates against each"
                                               + " exchange on the channel. Without a predicate and without the"
                                               + " CamelDynamicRouterPredicateBean header, the message body must be the"
                                               + " Predicate.")
    private String predicate;

    @UriParam(label = "control", javaType = "org.apache.camel.Predicate",
              description = "The name of a Predicate bean in the registry to use as the predicate of the subscription."
                            + " It is only applied when the endpoint is called with toD, which passes it on as the"
                            + " CamelDynamicRouterPredicateBean header; with to, set that header instead.")
    private Predicate predicateBean;

    @UriParam(label = "control", defaultValue = "simple", description = "The name of the language that compiles the"
                                                                        + " predicate expression, such as simple or"
                                                                        + " groovy.")
    private String expressionLanguage = "simple";

    @UriParam(label = "control,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether the subscription predicate, and the language used to compile it, may be taken"
                            + " from the incoming control message. When disabled, the predicate and expressionLanguage"
                            + " configured on this endpoint are used instead. Enabling this lets the sender of a"
                            + " control message choose both the expression language and the expression that the"
                            + " Dynamic Router compiles into a live predicate, so only enable it when control messages"
                            + " come from a trusted source.")
    private boolean allowPredicateFromMessage;

    /**
     * The control action (subscribe or unsubscribe).
     *
     * @return the control action
     */
    public String getControlAction() {
        return controlAction;
    }

    /**
     * The control action (subscribe or unsubscribe) that returns the default value of "subscribe" if null.
     *
     * @return the control action
     */
    public String getControlActionOrDefault() {
        return controlAction == null ? "subscribe" : controlAction;
    }

    /**
     * The control action (subscribe or unsubscribe).
     *
     * @param controlAction the control action -- subscribe or unsubscribe
     */
    public void setControlAction(final String controlAction) {
        this.controlAction = controlAction;
    }

    /**
     * The channel to subscribe to.
     *
     * @return subscribe channel name
     */
    public String getSubscribeChannel() {
        return subscribeChannel;
    }

    /**
     * The channel of the subscription, which is the channel of the dynamic-router endpoint that routes to it. For list
     * and statistics, the channel whose subscriptions to return. For unsubscribe, when not set, the subscription is
     * looked up on all channels. The CamelDynamicRouterSubscribeChannel header overrides it.
     *
     * @param subscribeChannel subscribe channel name
     */
    public void setSubscribeChannel(final String subscribeChannel) {
        this.subscribeChannel = subscribeChannel;
    }

    /**
     * The subscription ID. If one is not supplied, one will be generated and returned.
     *
     * @return the subscription ID
     */
    public String getSubscriptionId() {
        return subscriptionId;
    }

    /**
     * The ID of the subscription to add, update or remove, unique within its channel. Subscribe and update return it as
     * the message body. The CamelDynamicRouterSubscriptionId header overrides it.
     *
     * @param subscriptionId the subscription ID
     */
    public void setSubscriptionId(final String subscriptionId) {
        this.subscriptionId = subscriptionId;
    }

    /**
     * The destination URI where the subscriber will receive matching exchanges.
     *
     * @return the destination URI
     */
    public String getDestinationUri() {
        return destinationUri;
    }

    /**
     * The endpoint URI that the Dynamic Router sends the exchanges that match the predicate of the subscription to. The
     * CamelDynamicRouterDestinationUri header overrides it.
     *
     * @param destinationUri the destination URI
     */
    public void setDestinationUri(final String destinationUri) {
        this.destinationUri = destinationUri;
    }

    /**
     * The subscription priority. Lower numbers have higher priority.
     *
     * @return the subscription priority
     */
    public Integer getPriority() {
        return priority;
    }

    /**
     * The priority of the subscription, required for subscribe and update. The Dynamic Router evaluates the
     * subscriptions of a channel in order of priority, the lowest number first (and by subscriptionId for the same
     * priority), so with recipientMode firstMatch the matching subscription with the lowest number gets the exchange.
     * The CamelDynamicRouterPriority header overrides it.
     *
     * @param priority the subscription priority
     */
    public void setPriority(Integer priority) {
        this.priority = priority;
    }

    /**
     * The {@link Predicate} used to evaluate exchanges for subscribers. Only predicates that can be expressed as a
     * string (e.g., using the Simple language) can be specified via URI param. Other types must be sent as the message
     * body, or as a reference to a bean in the registry via {@link #predicateBean}.
     *
     * @return the predicate for evaluating exchanges
     */
    public String getPredicate() {
        return predicate;
    }

    /**
     * The predicate expression of the subscription, in the language of expressionLanguage, which the Dynamic Router
     * evaluates against each exchange on the channel. Without a predicate and without the
     * CamelDynamicRouterPredicateBean header, the message body must be the Predicate.
     *
     * @param predicate the predicate for evaluating exchanges
     */
    public void setPredicate(final String predicate) {
        this.predicate = predicate;
    }

    /**
     * Reference to a {@link Predicate} in the registry.
     *
     * @return the predicate for evaluating exchanges
     */
    public Predicate getPredicateBean() {
        return predicateBean;
    }

    /**
     * The name of a Predicate bean in the registry to use as the predicate of the subscription. It is only applied when
     * the endpoint is called with toD, which passes it on as the CamelDynamicRouterPredicateBean header; with to, set
     * that header instead.
     *
     * @param predicateBean the predicate for evaluating exchanges
     */
    public void setPredicateBean(final Predicate predicateBean) {
        this.predicateBean = predicateBean;
    }

    /**
     * The expression language for creating the {@link Predicate}. The default is "simple".
     *
     * @return the expression language name
     */
    public String getExpressionLanguage() {
        return expressionLanguage;
    }

    /**
     * The name of the language that compiles the predicate expression, such as simple or groovy.
     *
     * @param expressionLanguage the expression language name
     */
    public void setExpressionLanguage(final String expressionLanguage) {
        this.expressionLanguage = expressionLanguage;
    }

    /**
     * Whether the subscription predicate, and the language used to compile it, may be taken from the incoming control
     * message.
     *
     * @return true if the control message may supply the predicate
     */
    public boolean isAllowPredicateFromMessage() {
        return allowPredicateFromMessage;
    }

    /**
     * Whether the subscription predicate, and the language used to compile it, may be taken from the incoming control
     * message. When disabled, the predicate and expressionLanguage configured on this endpoint are used instead.
     * Enabling this lets the sender of a control message choose both the expression language and the expression that
     * the Dynamic Router compiles into a live predicate, so only enable it when control messages come from a trusted
     * source.
     *
     * @param allowPredicateFromMessage true if the control message may supply the predicate
     */
    public void setAllowPredicateFromMessage(final boolean allowPredicateFromMessage) {
        this.allowPredicateFromMessage = allowPredicateFromMessage;
    }

    public DynamicRouterControlConfiguration() {
        // Default constructor is empty because we need an instance, and
        // then things can be populated through mutator methods.
    }
}
