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

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.StartupListener;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import quickfix.LogFactory;
import quickfix.MessageFactory;
import quickfix.MessageStoreFactory;
import quickfix.SessionSettings;

@Component("quickfix")
public class QuickfixjComponent extends DefaultComponent implements StartupListener {

    private static final Logger LOG = LoggerFactory.getLogger(QuickfixjComponent.class);

    private static final String PARAMETER_LAZY_CREATE_ENGINE = "lazyCreateEngine";

    private final Map<String, QuickfixjEngine> engines = new HashMap<>();
    private final Map<String, QuickfixjEngine> provisionalEngines = new HashMap<>();
    private final Map<String, QuickfixjEndpoint> endpoints = new HashMap<>();

    private Map<String, QuickfixjConfiguration> configurations = new HashMap<>();

    @Metadata(label = "advanced",
              description = "The QuickFIX/J MessageStoreFactory that creates the message store of each session (the"
                            + " sequence numbers and the sent messages kept for resend requests) of the engines. It replaces"
                            + " the store that the component picks from the settings file (FileStorePath, JdbcDriver or"
                            + " JdbcDataSourceName, SleepycatDatabaseDir), which is a MemoryStoreFactory (lost on restart)"
                            + " when the settings name none.")
    private MessageStoreFactory messageStoreFactory;
    @Metadata(label = "advanced",
              description = "The QuickFIX/J LogFactory that creates the session logs (session events and incoming and"
                            + " outgoing messages) of the engines. It replaces the log factory that the component picks"
                            + " from the settings file (ScreenLogShowEvents, ScreenLogShowIncoming, ScreenLogShowOutgoing,"
                            + " FileLogPath, SLF4J* or the JDBC log settings), which is a ScreenLogFactory (logging to"
                            + " standard output) when the settings name none.")
    private LogFactory logFactory;
    @Metadata(label = "advanced",
              description = "The QuickFIX/J MessageFactory that creates the message objects of the received FIX messages,"
                            + " such as a quickfix.fix44.ExecutionReport, from their BeginString and MsgType. By default"
                            + " the engines use the DefaultMessageFactory.")
    private MessageFactory messageFactory;
    @Metadata(description = "Whether to create and start the QuickFIX/J engines only when they are used: when a consumer"
                            + " that uses the engine starts, or when the first message is sent, instead of when the endpoint"
                            + " is created. The lazyCreateEngine option of an endpoint overrides it for the engine of that"
                            + " endpoint.")
    private boolean lazyCreateEngines;
    @Metadata(defaultValue = "true",
              description = "Whether to stop the QuickFIX/J engine of a configuration, which logs out its sessions, as"
                            + " soon as no consumer or producer uses it any more, for example when its routes are stopped."
                            + " The engine starts again when a consumer or producer that uses it starts. When false, the"
                            + " engines are stopped only when the component stops, such as when Camel shuts down.")
    private boolean eagerStopEngines = true;

    public QuickfixjComponent() {
    }

    public QuickfixjComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // Look up the engine instance based on the settings file ("remaining")
        QuickfixjEngine engine;
        // the option applies to the engine of the configuration, and only when this endpoint creates it,
        // so it is always removed (the endpoint reports the lazy flag of the engine that it uses)
        Boolean lazyCreateEngineForEndpoint
                = super.getAndRemoveParameter(parameters, PARAMETER_LAZY_CREATE_ENGINE, Boolean.class);
        lock.lock();
        try {
            QuickfixjEndpoint endpoint = endpoints.get(uri);

            if (endpoint == null) {
                engine = engines.get(remaining);
                if (engine == null) {
                    engine = provisionalEngines.get(remaining);
                }
                if (engine == null) {
                    QuickfixjConfiguration configuration = configurations.get(remaining);
                    SessionSettings settings;
                    if (configuration != null) {
                        settings = configuration.createSessionSettings();
                    } else {
                        settings = QuickfixjEngine.loadSettings(getCamelContext(), remaining);
                    }
                    boolean lazy = lazyCreateEngineForEndpoint != null ? lazyCreateEngineForEndpoint : isLazyCreateEngines();
                    engine = new QuickfixjEngine(
                            uri, settings, messageStoreFactory, logFactory, messageFactory, lazy);

                    // only start engine if CamelContext is already started, otherwise the engines gets started
                    // automatic later when CamelContext has been started using the StartupListener
                    if (getCamelContext().getStatus().isStarted()) {
                        startQuickfixjEngine(engine);
                        engines.put(remaining, engine);
                    } else {
                        // engines to be started later
                        provisionalEngines.put(remaining, engine);
                    }
                } else if (lazyCreateEngineForEndpoint != null && lazyCreateEngineForEndpoint != engine.isLazy()) {
                    LOG.warn("The lazyCreateEngine={} option of endpoint: {} is ignored, as the QuickFIX/J engine of the"
                             + " configuration: {} already exists with lazyCreateEngine={}",
                            lazyCreateEngineForEndpoint, URISupport.sanitizeUri(uri), remaining, engine.isLazy());
                }

                endpoint = new QuickfixjEndpoint(engine, uri, this);
                endpoint.setConfigurationName(remaining);
                endpoint.setLazyCreateEngine(engine.isLazy());
                engine.addEventListener(endpoint);
                endpoints.put(uri, endpoint);
            }

            return endpoint;
        } finally {
            lock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        // stop engines when stopping component
        lock.lock();
        try {
            for (QuickfixjEngine engine : engines.values()) {
                engine.stop();
            }
        } finally {
            lock.unlock();
        }
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        // cleanup when shutting down
        engines.clear();
        provisionalEngines.clear();
        endpoints.clear();
        super.doShutdown();
    }

    private void startQuickfixjEngine(QuickfixjEngine engine) {
        if (!engine.isLazy()) {
            LOG.info("Starting QuickFIX/J engine: {}", engine.getUri());
            ServiceHelper.startService(engine);
        } else {
            LOG.info("QuickFIX/J engine: {} will start lazily", engine.getUri());
        }
    }

    // Test Support
    Map<String, QuickfixjEngine> getEngines() {
        return Collections.unmodifiableMap(engines);
    }

    // Test Support
    Map<String, QuickfixjEngine> getProvisionalEngines() {
        return Collections.unmodifiableMap(provisionalEngines);
    }

    /**
     * The QuickFIX/J MessageFactory that creates the message objects of the received FIX messages, such as a
     * quickfix.fix44.ExecutionReport, from their BeginString and MsgType. By default the engines use the
     * DefaultMessageFactory.
     */
    public void setMessageFactory(MessageFactory messageFactory) {
        this.messageFactory = messageFactory;
    }

    public MessageFactory getMessageFactory() {
        return messageFactory;
    }

    /**
     * The QuickFIX/J LogFactory that creates the session logs (session events and incoming and outgoing messages) of
     * the engines. It replaces the log factory that the component picks from the settings file (ScreenLogShowEvents,
     * ScreenLogShowIncoming, ScreenLogShowOutgoing, FileLogPath, SLF4J* or the JDBC log settings), which is a
     * ScreenLogFactory (logging to standard output) when the settings name none.
     */
    public void setLogFactory(LogFactory logFactory) {
        this.logFactory = logFactory;
    }

    public LogFactory getLogFactory() {
        return logFactory;
    }

    /**
     * The QuickFIX/J MessageStoreFactory that creates the message store of each session (the sequence numbers and the
     * sent messages kept for resend requests) of the engines. It replaces the store that the component picks from the
     * settings file (FileStorePath, JdbcDriver or JdbcDataSourceName, SleepycatDatabaseDir), which is a
     * MemoryStoreFactory (lost on restart) when the settings name none.
     */
    public void setMessageStoreFactory(MessageStoreFactory messageStoreFactory) {
        this.messageStoreFactory = messageStoreFactory;
    }

    public MessageStoreFactory getMessageStoreFactory() {
        return messageStoreFactory;
    }

    public Map<String, QuickfixjConfiguration> getConfigurations() {
        return configurations;
    }

    /**
     * To use the given map of pre configured QuickFix configurations mapped to the key
     */
    public void setConfigurations(Map<String, QuickfixjConfiguration> configurations) {
        this.configurations = configurations;
    }

    public boolean isLazyCreateEngines() {
        return this.lazyCreateEngines;
    }

    /**
     * Whether to create and start the QuickFIX/J engines only when they are used: when a consumer that uses the engine
     * starts, or when the first message is sent, instead of when the endpoint is created. The lazyCreateEngine option
     * of an endpoint overrides it for the engine of that endpoint.
     */
    public void setLazyCreateEngines(boolean lazyCreateEngines) {
        this.lazyCreateEngines = lazyCreateEngines;
    }

    public boolean isEagerStopEngines() {
        return eagerStopEngines;
    }

    /**
     * Whether to stop the QuickFIX/J engine of a configuration, which logs out its sessions, as soon as no consumer or
     * producer uses it any more, for example when its routes are stopped. The engine starts again when a consumer or
     * producer that uses it starts. When false, the engines are stopped only when the component stops, such as when
     * Camel shuts down.
     */
    public void setEagerStopEngines(boolean eagerStopEngines) {
        this.eagerStopEngines = eagerStopEngines;
    }

    @Override
    public void onCamelContextStarted(CamelContext camelContext, boolean alreadyStarted) throws Exception {
        // only start quickfix engines when CamelContext have finished starting
        lock.lock();
        try {
            for (QuickfixjEngine engine : engines.values()) {
                startQuickfixjEngine(engine);
            }
            for (Map.Entry<String, QuickfixjEngine> entry : provisionalEngines.entrySet()) {
                startQuickfixjEngine(entry.getValue());
                engines.put(entry.getKey(), entry.getValue());
            }
            provisionalEngines.clear();
        } finally {
            lock.unlock();
        }
    }

    public void ensureEngineStarted(QuickfixjEngine engine) {
        // only start engine after provisional engines is no longer in use
        // as they are used for holding created engines during bootstrap of Camel
        if (provisionalEngines.isEmpty()) {
            ServiceHelper.startService(engine);
        }
    }
}
