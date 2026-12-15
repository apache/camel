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
package org.apache.camel.component.controlbus;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Manage and monitor Camel routes.
 *
 * For example, by sending a message to an Endpoint you can control the lifecycle of routes, or gather performance
 * statistics.
 */
@UriEndpoint(firstVersion = "2.11.0", scheme = "controlbus", title = "Control Bus", syntax = "controlbus:command:language",
             remote = false, producerOnly = true, category = { Category.CORE, Category.MONITORING })
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "command", value = "language",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE }),
                                  description = "The route actions do not read the body. The language command evaluates the"
                                                + " body as its expression, as text"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "action", value = "status",
                                                          carriers = { Carrier.TEXT, Carrier.UNCHANGED }),
                                           @BodyType.When(option = "action", value = "stats",
                                                          carriers = { Carrier.TEXT, Carrier.UNCHANGED }),
                                           @BodyType.When(option = "command", value = "language", carriers = Carrier.UNKNOWN),
                                           @BodyType.When(option = "async", value = "true", carriers = Carrier.UNCHANGED) },
                                   description = "The status of the route for action=status, such as Started, and its"
                                                 + " statistics as XML for action=stats; the result of the expression for the"
                                                 + " language command. The other actions leave the body unchanged, as does"
                                                 + " async=true or a task that fails, which is only logged"))
public class ControlBusEndpoint extends DefaultEndpoint {

    @UriPath(description = "The command: route runs the route action set in the action option on the route set in the"
                           + " routeId option, and language evaluates the message body as an expression in the language"
                           + " named after it, as in controlbus:language:simple.",
             enums = "route,language")
    @Metadata(required = true)
    private String command;
    @UriPath(description = "The name of the language of the language command, such as simple. The message body is read as"
                           + " text and evaluated as an expression of this language on a copy of the exchange, and a result"
                           + " that is not null replaces the message body. The language must be listed in the"
                           + " allowedLanguages option, otherwise the endpoint fails when it is created.",
             enums = "bean,constant,datasonnet,exchangeProperty,file,groovy,header,hl7terser,java,joor,jq,jsonpath,mvel,python,ref,simple,spel,tokenize,xpath,xquery,xtokenize")
    private Language language;
    @UriParam(description = "The id of the route that the route action applies to. The value current means the route that"
                            + " routes the message. Every action needs it, except stats, which gives the statistics of all the"
                            + " routes of the CamelContext when it is empty.")
    private String routeId;
    @UriParam(description = "The action of the route command: start starts the route, stop stops it gracefully, fail stops"
                            + " it and marks it as failed with the exception of the exchange, or the exception caught by an"
                            + " error handler or doCatch (a RejectedExecutionException when there is none), suspend suspends it (or stops it when its"
                            + " consumer cannot be suspended), resume resumes it, and restart stops it, waits for the"
                            + " restartDelay and starts it. These actions leave the message body unchanged. status sets the"
                            + " message body to the status of the route, such as Started, Stopped or Suspended (unchanged when"
                            + " the route does not exist), and stats sets it to the performance statistics of the route as"
                            + " XML, which needs JMX (camel-management): without JMX the body is a text that says so.",
              enums = "start,stop,fail,suspend,resume,restart,status,stats")
    private String action;
    @UriParam(defaultValue = "1000",
              description = "The time in milliseconds that the restart action waits between stopping and starting the"
                            + " route. 0 or less means no wait.")
    private int restartDelay = 1000;
    @UriParam(description = "Whether to run the task on a thread pool of the component, so the message continues without"
                            + " waiting for it. The result of the task (the status, the statistics or the result of the"
                            + " expression) is then lost and the message body is not changed. A stop, suspend, restart or"
                            + " fail of a route that routes the message (the current route, or a route that called it, such"
                            + " as with direct), or of the route the message came from, always runs asynchronously, as a"
                            + " graceful stop waits for the message to complete.")
    private boolean async;
    @UriParam(defaultValue = "INFO",
              description = "The logging level of the log line that is written when a task is done, with its result, and"
                            + " of the error when a task fails. A failed task does not set an exception on the exchange: the"
                            + " error is only logged, so OFF hides it.")
    private LoggingLevel loggingLevel = LoggingLevel.INFO;
    @UriParam(label = "security",
              description = "The names of the languages the language command may use, separated by comma, such as "
                            + "simple. The language command evaluates the message body as an expression, so it is off "
                            + "until the language is in this list: a controlbus:language endpoint whose language is "
                            + "not listed fails when it is created. The route actions are not affected. When not set, "
                            + "the list of the component is used.")
    private String allowedLanguages;

    private transient CamelLogger logger;

    public ControlBusEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    protected void doInit() throws Exception {
        this.logger = new CamelLogger(ControlBusProducer.class.getName(), loggingLevel);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ControlBusProducer(this, logger);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new RuntimeCamelException("Cannot consume from a ControlBusEndpoint: " + getEndpointUri());
    }

    @Override
    public ControlBusComponent getComponent() {
        return (ControlBusComponent) super.getComponent();
    }

    public Language getLanguage() {
        return language;
    }

    /**
     * The name of the language of the language command, such as simple. The message body is read as text and evaluated
     * as an expression of this language on a copy of the exchange, and a result that is not null replaces the message
     * body. The language must be listed in the allowedLanguages option, otherwise the endpoint fails when it is
     * created.
     */
    public void setLanguage(Language language) {
        this.language = language;
    }

    public String getRouteId() {
        return routeId;
    }

    /**
     * The id of the route that the route action applies to. The value current means the route that routes the message.
     * Every action needs it, except stats, which gives the statistics of all the routes of the CamelContext when it is
     * empty.
     */
    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    public String getAction() {
        return action;
    }

    /**
     * The action of the route command: start starts the route, stop stops it gracefully, fail stops it and marks it as
     * failed with the exception of the exchange, or the exception caught by an error handler or doCatch (a
     * RejectedExecutionException when there is none), suspend suspends it (or stops it when its consumer cannot be
     * suspended), resume resumes it, and restart stops it, waits for the restartDelay and starts it. These actions
     * leave the message body unchanged. status sets the message body to the status of the route, such as Started,
     * Stopped or Suspended (unchanged when the route does not exist), and stats sets it to the performance statistics
     * of the route as XML, which needs JMX (camel-management): without JMX the body is a text that says so.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public int getRestartDelay() {
        return restartDelay;
    }

    /**
     * The time in milliseconds that the restart action waits between stopping and starting the route. 0 or less means
     * no wait.
     */
    public void setRestartDelay(int restartDelay) {
        this.restartDelay = restartDelay;
    }

    public boolean isAsync() {
        return async;
    }

    /**
     * Whether to run the task on a thread pool of the component, so the message continues without waiting for it. The
     * result of the task (the status, the statistics or the result of the expression) is then lost and the message body
     * is not changed. A stop, suspend, restart or fail of a route that routes the message (the current route, or a
     * route that called it, such as with direct), or of the route the message came from, always runs asynchronously, as
     * a graceful stop waits for the message to complete.
     */
    public void setAsync(boolean async) {
        this.async = async;
    }

    public LoggingLevel getLoggingLevel() {
        return loggingLevel;
    }

    /**
     * The logging level of the log line that is written when a task is done, with its result, and of the error when a
     * task fails. A failed task does not set an exception on the exchange: the error is only logged, so OFF hides it.
     */
    public void setLoggingLevel(LoggingLevel loggingLevel) {
        this.loggingLevel = loggingLevel;
    }

    public String getAllowedLanguages() {
        return allowedLanguages;
    }

    /**
     * The names of the languages the language command may use, separated by comma, such as simple. The language command
     * evaluates the message body as an expression, so it is off until the language is in this list: a
     * controlbus:language endpoint whose language is not listed fails when it is created. The route actions are not
     * affected. When not set, the list of the component is used.
     */
    public void setAllowedLanguages(String allowedLanguages) {
        this.allowedLanguages = allowedLanguages;
    }
}
