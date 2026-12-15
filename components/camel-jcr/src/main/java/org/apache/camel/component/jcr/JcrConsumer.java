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
package org.apache.camel.component.jcr;

import java.util.Arrays;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.observation.EventListener;

import org.apache.camel.Processor;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link org.apache.camel.Consumer} to consume JCR events.
 */
public class JcrConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(JcrConsumer.class);

    private Session session;
    private EventListener eventListener;
    private ScheduledExecutorService sessionListenerCheckerExecutor;

    public JcrConsumer(JcrEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        scheduleSessionListenerChecker();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        cancelSessionListenerChecker();
        unregisterListenerAndLogoutSession();
    }

    protected JcrEndpoint getJcrEndpoint() {
        return (JcrEndpoint) getEndpoint();
    }

    private void createSessionAndRegisterListener() throws RepositoryException {
        LOG.trace("createSessionAndRegisterListener START");

        Session newSession;
        if (ObjectHelper.isEmpty(getJcrEndpoint().getWorkspaceName())) {
            newSession = getJcrEndpoint().getRepository().login(getJcrEndpoint().getCredentials());
        } else {
            newSession = getJcrEndpoint().getRepository().login(getJcrEndpoint().getCredentials(),
                    getJcrEndpoint().getWorkspaceName());
        }

        try {
            int eventTypes = getJcrEndpoint().getEventTypes();
            String absPath = getJcrEndpoint().getBase();

            if (absPath == null) {
                absPath = "/";
            } else if (!absPath.startsWith("/")) {
                absPath = "/" + absPath;
            }

            boolean isDeep = getJcrEndpoint().isDeep();
            String[] uuid = splitAndTrim(getJcrEndpoint().getUuids());
            String[] nodeTypeName = splitAndTrim(getJcrEndpoint().getNodeTypeNames());

            boolean noLocal = getJcrEndpoint().isNoLocal();

            EventListener newListener = new EndpointEventListener(this, getJcrEndpoint(), getProcessor());

            if (LOG.isDebugEnabled()) {
                LOG.debug(
                        "Adding JCR Event Listener, {}, on {}. eventTypes={}, isDeep={}, uuid={}, nodeTypeName={}, noLocal={}",
                        newListener, absPath, eventTypes, isDeep, Arrays.toString(uuid), Arrays.toString(nodeTypeName),
                        noLocal);
            }

            newSession.getWorkspace().getObservationManager()
                    .addEventListener(newListener, eventTypes, absPath, isDeep, uuid, nodeTypeName, noLocal);

            // A live session alone does not mean that the listener was registered successfully.
            session = newSession;
            eventListener = newListener;
        } catch (RepositoryException | RuntimeException e) {
            try {
                newSession.logout();
            } catch (RuntimeException logoutException) {
                // A repository may reuse the same exception instance; self-suppression is illegal.
                if (logoutException != e) {
                    e.addSuppressed(logoutException);
                }
            }
            throw e;
        }
        LOG.trace("createSessionAndRegisterListener END");
    }

    private static String[] splitAndTrim(String value) {
        if (value == null) {
            return null;
        }
        String[] entries = Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
        return entries.length == 0 ? null : entries;
    }

    private void unregisterListenerAndLogoutSession() throws RepositoryException {
        lock.lock();
        try {
            LOG.trace("unregisterListenerAndLogoutSession START");

            if (session != null) {
                try {
                    if (!session.isLive()) {
                        LOG.info("Session was is no more live.");
                    } else {
                        if (eventListener != null) {
                            session.getWorkspace().getObservationManager().removeEventListener(eventListener);
                            eventListener = null;
                        }

                        session.logout();
                    }
                } finally {
                    eventListener = null;
                    session = null;
                }
            }

            LOG.trace("unregisterListenerAndLogoutSession END");
        } finally {
            lock.unlock();
        }
    }

    private void cancelSessionListenerChecker() {
        if (sessionListenerCheckerExecutor != null) {
            getJcrEndpoint().getCamelContext().getExecutorServiceManager()
                    .shutdownNow(sessionListenerCheckerExecutor);
            sessionListenerCheckerExecutor = null;
        }
    }

    private void scheduleSessionListenerChecker() {
        String name = "JcrConsumerSessionChecker[" + getJcrEndpoint().getEndpointConfiguredDestinationName() + "]";
        sessionListenerCheckerExecutor = getJcrEndpoint().getCamelContext().getExecutorServiceManager()
                .newSingleThreadScheduledExecutor(this, name);
        JcrConsumerSessionListenerChecker sessionListenerChecker = new JcrConsumerSessionListenerChecker();
        long sessionLiveCheckIntervalOnStart = JcrConsumer.this.getJcrEndpoint().getSessionLiveCheckIntervalOnStart();
        long sessionLiveCheckInterval = JcrConsumer.this.getJcrEndpoint().getSessionLiveCheckInterval();
        sessionListenerCheckerExecutor.scheduleWithFixedDelay(
                sessionListenerChecker, sessionLiveCheckIntervalOnStart, sessionLiveCheckInterval,
                TimeUnit.MILLISECONDS);
    }

    private class JcrConsumerSessionListenerChecker implements Runnable {

        @Override
        public void run() {
            LOG.debug("JcrConsumerSessionListenerChecker starts.");

            try {
                // Stopping the consumer shuts down the executor while holding the lifecycle lock.
                lock.lockInterruptibly();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                if (!isRunAllowed()) {
                    return;
                }

                boolean isSessionLive = false;
                if (session != null) {
                    try {
                        isSessionLive = session.isLive();
                    } catch (Exception e) {
                        LOG.debug("Exception while checking jcr session", e);
                    }
                }

                if (!isSessionLive) {
                    if (session != null) {
                        try {
                            session.logout();
                        } catch (RuntimeException e) {
                            LOG.debug("Exception while logging out the previous jcr session", e);
                        } finally {
                            session = null;
                            eventListener = null;
                        }
                    }
                    try {
                        createSessionAndRegisterListener();
                    } catch (Exception e) {
                        LOG.error("Failed to create session and register listener", e);
                    }
                }
            } finally {
                lock.unlock();
                LOG.debug("JcrConsumerSessionListenerChecker stops.");
            }
        }
    }

}
