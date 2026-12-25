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
package org.apache.camel.component.quickfixj;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.quickfixj.converter.QuickfixjConverters;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import quickfix.Message;
import quickfix.SessionID;

/**
 * Send and receive Financial Information eXchange (FIX) messages over the FIX sessions of an embedded QuickFIX/J
 * engine.
 */
@UriEndpoint(firstVersion = "2.1.0", scheme = "quickfix", title = "QuickFix", syntax = "quickfix:configurationName",
             category = { Category.MESSAGING }, headersClass = QuickfixjEndpoint.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.POJO, Carrier.NULL },
                                   description = "The FIX message: a quickfix.Message, such as a quickfix.fix44.Email, with"
                                                 + " the kind of event in the EventCategory header and the MsgType in the"
                                                 + " MessageType header. SessionCreated, SessionLogon and SessionLogoff"
                                                 + " events have no body"),
           consumerReply = @BodyType(value = { Carrier.POJO, Carrier.TEXT, Carrier.BYTES },
                                     description = "With exchangePattern=InOut, the reply sent back on the session of the"
                                                   + " request: a quickfix.Message, or the FIX message as text or bytes."
                                                   + " Only an application message received (AppMessageReceived) is"
                                                   + " answered, with the body the route ends with: a new message or the"
                                                   + " received message changed in place. A route that does not change"
                                                   + " the body sends back the message it received, and a null body"
                                                   + " sends no reply. A reply that is not a FIX message, such as a Map,"
                                                   + " goes to the exception handler"),
           producerIn = @BodyType(value = { Carrier.POJO, Carrier.TEXT, Carrier.BYTES },
                                  description = "The FIX message to send: a quickfix.Message, or the FIX message as text or"
                                                + " bytes, parsed with the DataDictionary exchange property or the data"
                                                + " dictionary of the session. A stream, a Map or no body fails"),
           producerOut = @BodyType(value = { Carrier.UNCHANGED, Carrier.POJO },
                                   description = "The body is left as it was. An InOut exchange waits for the reply that"
                                                 + " matches the CorrelationCriteria exchange property, and the reply"
                                                 + " quickfix.Message is the body. An InOut exchange without the property"
                                                 + " fails before the message is sent"))
public class QuickfixjEndpoint extends DefaultEndpoint implements QuickfixjEventListener, MultipleConsumersSupport {
    /**
     * The kind of QuickFIX/J event the consumer received: AppMessageReceived, AppMessageSent, AdminMessageReceived or
     * AdminMessageSent for an application or session-level (admin) message received or sent (the fromApp, toApp,
     * fromAdmin and toAdmin callbacks of the QuickFIX/J Application), or SessionCreated, SessionLogon or SessionLogoff
     * for a session that was created, logged on or logged out, with no body.
     */
    @Metadata(description = "The kind of QuickFIX/J event the consumer received: AppMessageReceived, AppMessageSent,"
                            + " AdminMessageReceived or AdminMessageSent for an application or session-level (admin) message"
                            + " received or sent (the fromApp, toApp, fromAdmin and toAdmin callbacks of the QuickFIX/J"
                            + " Application), or SessionCreated, SessionLogon or SessionLogoff for a session that was created,"
                            + " logged on or logged out, with no body.",
              javaType = "org.apache.camel.component.quickfixj.QuickfixjEventCategory")
    public static final String EVENT_CATEGORY_KEY = "EventCategory";
    /**
     * The SessionID of the FIX session the event belongs to. A consumer with exchangePattern=InOut sends the reply on
     * this session, as it was before routing. The producer does not use this header to choose the session (it uses the
     * sessionID option or the header fields of the FIX message), only to find the data dictionary of the session when
     * it parses a text or bytes body.
     */
    @Metadata(description = "The SessionID of the FIX session the event belongs to. A consumer with exchangePattern=InOut"
                            + " sends the reply on this session, as it was before routing. The producer does not use this"
                            + " header to choose the session (it uses the sessionID option or the header fields of the FIX"
                            + " message), only to find the data dictionary of the session when it parses a text or bytes body.",
              javaType = "quickfix.SessionID")
    public static final String SESSION_ID_KEY = "SessionID";
    /**
     * The MsgType (tag 35) of the FIX message the consumer received or sent, such as D for a NewOrderSingle or 8 for an
     * ExecutionReport. Not set for the SessionCreated, SessionLogon and SessionLogoff events.
     */
    @Metadata(description = "The MsgType (tag 35) of the FIX message the consumer received or sent, such as D for a"
                            + " NewOrderSingle or 8 for an ExecutionReport. Not set for the SessionCreated, SessionLogon and"
                            + " SessionLogoff events.",
              javaType = "String")
    public static final String MESSAGE_TYPE_KEY = "MessageType";
    public static final String DATA_DICTIONARY_KEY = "DataDictionary";

    private static final Logger LOG = LoggerFactory.getLogger(QuickfixjEndpoint.class);

    private final QuickfixjEngine engine;
    private final Lock engineLock = new ReentrantLock();
    private final List<QuickfixjConsumer> consumers = new CopyOnWriteArrayList<>();

    @UriPath(description = "The QuickFIX/J settings file that defines the sessions of the engine, loaded from the classpath"
                           + " by default. Prefix it with file:, http:, ref: (a lookup in the registry) or bean: (the"
                           + " result of a bean method, such as bean:myBean.myMethod) to load it from elsewhere. When the"
                           + " name is a key of the configurations map of the component, that QuickfixjConfiguration is"
                           + " used instead of a file. All endpoints with the same configurationName share one engine, with"
                           + " the initiator and acceptor that the settings define.")
    @Metadata(required = true, supportFileReference = true)
    private String configurationName;
    @UriParam(description = "The SessionID of the FIX session to use, in the format"
                            + " BeginString:SenderCompID[/SenderSubID[/SenderLocationID]]->TargetCompID[/TargetSubID[/TargetLocationID]],"
                            + " with an optional :SessionQualifier at the end, such as FIX.4.2:TRADER->MARKET. A consumer"
                            + " receives only the events of the sessions that match: a part set to * or a sub or location ID"
                            + " left out matches any value. Without the option, a consumer receives the events of all the"
                            + " sessions of the engine. A producer sends on this session, which must exist in the settings,"
                            + " and cannot use *. Without the option, a producer sends on the session named by the"
                            + " BeginString, SenderCompID and TargetCompID (and sub and location ID) header fields of the FIX"
                            + " message.")
    private String sessionID;
    private volatile SessionID sid;
    @UriParam(description = "Whether to create and start the QuickFIX/J engine of the configuration only when it is used:"
                            + " when a consumer that uses it starts, or when the first message is sent (or a producer starts"
                            + " after CamelContext has started). When false, the engine is created, and its settings"
                            + " checked, when the endpoint is created, and it is started when CamelContext has started. Only"
                            + " the endpoint that creates the engine of a configurationName applies the option; when it is"
                            + " not set, the lazyCreateEngines option of the component is used.")
    private boolean lazyCreateEngine;

    public QuickfixjEndpoint(QuickfixjEngine engine, String uri, Component component) {
        super(uri, component);
        this.engine = engine;
    }

    @Override
    public QuickfixjComponent getComponent() {
        return (QuickfixjComponent) super.getComponent();
    }

    public String getSessionID() {
        return sessionID;
    }

    public SessionID getSID() {
        return sid;
    }

    /**
     * The SessionID of the FIX session to use, in the format
     * BeginString:SenderCompID[/SenderSubID[/SenderLocationID]]-&gt;TargetCompID[/TargetSubID[/TargetLocationID]], with
     * an optional :SessionQualifier at the end, such as FIX.4.2:TRADER-&gt;MARKET. A consumer receives only the events
     * of the sessions that match: a part set to * or a sub or location ID left out matches any value. Without the
     * option, a consumer receives the events of all the sessions of the engine. A producer sends on this session, which
     * must exist in the settings, and cannot use *. Without the option, a producer sends on the session named by the
     * BeginString, SenderCompID and TargetCompID (and sub and location ID) header fields of the FIX message.
     */
    public void setSessionID(String sessionID) {
        this.sessionID = sessionID;
        this.sid = new SessionID(sessionID);
    }

    public String getConfigurationName() {
        return configurationName;
    }

    /**
     * The QuickFIX/J settings file that defines the sessions of the engine, loaded from the classpath by default.
     * Prefix it with file:, http:, ref: (a lookup in the registry) or bean: (the result of a bean method, such as
     * bean:myBean.myMethod) to load it from elsewhere. When the name is a key of the configurations map of the
     * component, that QuickfixjConfiguration is used instead of a file. All endpoints with the same configurationName
     * share one engine, with the initiator and acceptor that the settings define.
     */
    public void setConfigurationName(String configurationName) {
        this.configurationName = configurationName;
    }

    public boolean isLazyCreateEngine() {
        return lazyCreateEngine;
    }

    /**
     * Whether to create and start the QuickFIX/J engine of the configuration only when it is used: when a consumer that
     * uses it starts, or when the first message is sent (or a producer starts after CamelContext has started). When
     * false, the engine is created, and its settings checked, when the endpoint is created, and it is started when
     * CamelContext has started. Only the endpoint that creates the engine of a configurationName applies the option;
     * when it is not set, the lazyCreateEngines option of the component is used.
     */
    public void setLazyCreateEngine(boolean lazyCreateEngine) {
        this.lazyCreateEngine = lazyCreateEngine;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        LOG.info("Creating QuickFIX/J consumer: {}, ExchangePattern={}", sessionID != null ? sessionID : "No Session",
                getExchangePattern());
        QuickfixjConsumer consumer = new QuickfixjConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        LOG.info("Creating QuickFIX/J producer: {}", sessionID != null ? sessionID : "No Session");
        if (isWildcarded()) {
            throw new ResolveEndpointFailedException("Cannot create consumer on wildcarded session identifier: " + sessionID);
        }
        return new QuickfixjProducer(this);
    }

    protected void addConsumer(QuickfixjConsumer consumer) {
        consumers.add(consumer);
        engine.incRefCount();
        getComponent().ensureEngineStarted(engine);
    }

    protected void removeConsumer(QuickfixjConsumer consumer) {
        if (!consumers.remove(consumer)) {
            // not added, such as the consumer of a route that never started and is removed: it holds no reference
            return;
        }
        int count = engine.decRefCount();
        if (count <= 0 && getComponent().isEagerStopEngines()) {
            LOG.info("Stopping QuickFIX/J Engine: {} no longer active in use", engine.getUri());
            ServiceHelper.stopService(engine);
        }
    }

    protected void addProducer() {
        engine.incRefCount();
        getComponent().ensureEngineStarted(engine);
    }

    protected void removeProducer() {
        int count = engine.decRefCount();
        if (count <= 0 && getComponent().isEagerStopEngines()) {
            LOG.info("Stopping QuickFIX/J Engine: {} no longer active in use", engine.getUri());
            ServiceHelper.stopService(engine);
        }
    }

    @Override
    public void onEvent(QuickfixjEventCategory eventCategory, SessionID sessionID, Message message) throws Exception {
        if (this.sessionID == null || isMatching(sessionID)) {
            for (QuickfixjConsumer consumer : consumers) {
                Exchange exchange
                        = QuickfixjConverters.toExchange(consumer, sessionID, message, eventCategory, getExchangePattern());
                try {
                    consumer.onExchange(exchange);
                    Exception cause = exchange.getException();
                    if (cause != null) {
                        throw cause;
                    }
                } finally {
                    consumer.releaseExchange(exchange, false);
                }
            }
        }
    }

    private boolean isMatching(SessionID sessionID) {
        if (this.sid.equals(sessionID)) {
            return true;
        }
        return isMatching(this.sid.getBeginString(), sessionID.getBeginString())
                && isMatching(this.sid.getSenderCompID(), sessionID.getSenderCompID())
                && isMatching(this.sid.getSenderSubID(), sessionID.getSenderSubID())
                && isMatching(this.sid.getSenderLocationID(), sessionID.getSenderLocationID())
                && isMatching(this.sid.getTargetCompID(), sessionID.getTargetCompID())
                && isMatching(this.sid.getTargetSubID(), sessionID.getTargetSubID())
                && isMatching(this.sid.getTargetLocationID(), sessionID.getTargetLocationID())
                && isMatching(this.sid.getSessionQualifier(), sessionID.getSessionQualifier());
    }

    private boolean isMatching(String s1, String s2) {
        return s1.isEmpty() || s1.equals("*") || s1.equals(s2);
    }

    private boolean isWildcarded() {
        if (sid == null) {
            return false;
        }
        return sid.getBeginString().equals("*")
                || sid.getSenderCompID().equals("*")
                || sid.getSenderSubID().equals("*")
                || sid.getSenderLocationID().equals("*")
                || sid.getTargetCompID().equals("*")
                || sid.getTargetSubID().equals("*")
                || sid.getTargetLocationID().equals("*");
    }

    @Override
    public boolean isMultipleConsumersSupported() {
        return true;
    }

    /**
     * Initializing and starts the engine if it wasn't initialized so far.
     */
    public void ensureInitialized() throws Exception {
        if (!engine.isInitialized()) {
            engineLock.lock();
            try {
                if (!engine.isInitialized()) {
                    engine.initializeEngine();
                    ServiceHelper.startService(engine);
                }
            } finally {
                engineLock.unlock();
            }
        }
    }

    public QuickfixjEngine getEngine() {
        return engine;
    }
}
