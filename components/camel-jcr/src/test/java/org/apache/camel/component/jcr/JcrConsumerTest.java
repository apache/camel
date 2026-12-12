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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.jcr.Credentials;
import javax.jcr.Repository;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;
import javax.jcr.observation.Event;
import javax.jcr.observation.EventListener;
import javax.jcr.observation.ObservationManager;

import org.apache.camel.Consumer;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JcrConsumerTest extends CamelTestSupport {

    private final Repository repository = mock(Repository.class);

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("repository", repository);
    }

    @Test
    public void testRetryAfterRepositoryException() throws Exception {
        assertRegistrationRetried(new RepositoryException("Registration failed"), false);
    }

    @Test
    public void testRetryAfterInvalidUuidException() throws Exception {
        assertRegistrationRetried(new IllegalArgumentException("Invalid UUID"), false);
    }

    @Test
    public void testRetryEvenIfFailedSessionLogoutThrows() throws Exception {
        assertRegistrationRetried(new RepositoryException("Registration failed"), true);
    }

    @Test
    public void testRetryAfterLoginFailure() throws Exception {
        ObservationManager manager = mock(ObservationManager.class);
        Session session = createSession(manager);
        when(repository.login((Credentials) null)).thenThrow(new RepositoryException("Login failed")).thenReturn(session);

        Consumer consumer = createConsumer(null, null);
        try {
            consumer.start();
            awaitRegistration(manager, null, null);
        } finally {
            consumer.stop();
        }
        verify(session).logout();
    }

    @Test
    public void testTrimsUuidAndNodeTypeFilters() throws Exception {
        String firstUuid = "00000000-0000-0000-0000-000000000001";
        String secondUuid = "00000000-0000-0000-0000-000000000002";
        ObservationManager manager = mock(ObservationManager.class);
        Session session = createSession(manager);
        when(repository.login((Credentials) null)).thenReturn(session);

        Consumer consumer = createConsumer(" " + firstUuid + ", " + secondUuid + " ", " nt:folder , nt:unstructured ");
        try {
            consumer.start();
            awaitRegistration(manager, new String[] { firstUuid, secondUuid }, new String[] { "nt:folder", "nt:unstructured" });
        } finally {
            consumer.stop();
        }
        verify(session).logout();
    }

    @Test
    public void testIgnoresEmptyFilterEntries() throws Exception {
        String firstUuid = "00000000-0000-0000-0000-000000000001";
        String secondUuid = "00000000-0000-0000-0000-000000000002";
        ObservationManager manager = mock(ObservationManager.class);
        Session session = createSession(manager);
        when(repository.login((Credentials) null)).thenReturn(session);

        Consumer consumer = createConsumer(
                " , " + firstUuid + ",, , " + secondUuid + ", ",
                " , nt:folder,, , nt:unstructured, ");
        try {
            consumer.start();
            awaitRegistration(manager, new String[] { firstUuid, secondUuid }, new String[] { "nt:folder", "nt:unstructured" });
        } finally {
            consumer.stop();
        }
        verify(session).logout();
    }

    @Test
    public void testSeparatorOnlyFiltersRemainUnrestricted() throws Exception {
        ObservationManager manager = mock(ObservationManager.class);
        Session session = createSession(manager);
        when(repository.login((Credentials) null)).thenReturn(session);

        Consumer consumer = createConsumer(" , , ", ",,");
        try {
            consumer.start();
            awaitRegistration(manager, null, null);
        } finally {
            consumer.stop();
        }
        verify(session).logout();
    }

    @Test
    public void testReconnectAfterSessionExpires() throws Exception {
        ObservationManager firstManager = mock(ObservationManager.class);
        ObservationManager secondManager = mock(ObservationManager.class);
        AtomicBoolean firstSessionLive = new AtomicBoolean(true);
        Session firstSession = createSession(firstManager);
        when(firstSession.isLive()).thenAnswer(invocation -> firstSessionLive.get());
        Session secondSession = createSession(secondManager);
        when(repository.login((Credentials) null)).thenReturn(firstSession, secondSession);

        Consumer consumer = createConsumer(null, null);
        try {
            consumer.start();
            awaitRegistration(firstManager, null, null);
            firstSessionLive.set(false);
            awaitRegistration(secondManager, null, null);
            verify(firstSession).logout();
        } finally {
            consumer.stop();
        }
        verify(secondManager).removeEventListener(any(EventListener.class));
        verify(secondSession).logout();
    }

    @Test
    public void testWhitespaceOnlyFiltersRemainUnrestricted() throws Exception {
        ObservationManager manager = mock(ObservationManager.class);
        Session session = createSession(manager);
        when(repository.login((Credentials) null)).thenReturn(session);

        Consumer consumer = createConsumer("  ", "  ");
        try {
            consumer.start();
            awaitRegistration(manager, null, null);
        } finally {
            consumer.stop();
        }
        verify(session).logout();
    }

    private void assertRegistrationRetried(Exception failure, boolean failLogout) throws Exception {
        ObservationManager failedManager = mock(ObservationManager.class);
        ObservationManager successfulManager = mock(ObservationManager.class);
        Session failedSession = createSession(failedManager);
        Session successfulSession = createSession(successfulManager);
        when(repository.login((Credentials) null)).thenReturn(failedSession, successfulSession);
        doThrow(failure).when(failedManager)
                .addEventListener(any(EventListener.class), eq(Event.NODE_ADDED), eq("/test"), eq(false), isNull(), isNull(),
                        eq(false));
        if (failLogout) {
            doThrow(new IllegalStateException("Logout failed")).when(failedSession).logout();
        }

        Consumer consumer = createConsumer(null, null);
        try {
            consumer.start();
            awaitRegistration(successfulManager, null, null);
            verify(failedSession).logout();
            verify(failedManager, never()).removeEventListener(any(EventListener.class));
        } finally {
            consumer.stop();
        }
        verify(successfulManager).removeEventListener(any(EventListener.class));
        verify(successfulSession).logout();
    }

    private Session createSession(ObservationManager manager) throws RepositoryException {
        Session session = mock(Session.class);
        Workspace workspace = mock(Workspace.class);
        when(session.getWorkspace()).thenReturn(workspace);
        when(workspace.getObservationManager()).thenReturn(manager);
        when(session.isLive()).thenReturn(true);
        return session;
    }

    private Consumer createConsumer(String uuids, String nodeTypeNames) throws Exception {
        JcrEndpoint endpoint = context.getEndpoint("jcr://repository/test", JcrEndpoint.class);
        endpoint.setEventTypes(Event.NODE_ADDED);
        endpoint.setSessionLiveCheckIntervalOnStart(1);
        endpoint.setSessionLiveCheckInterval(20);
        endpoint.setUuids(uuids);
        endpoint.setNodeTypeNames(nodeTypeNames);
        return endpoint.createConsumer(exchange -> {
        });
    }

    private void awaitRegistration(ObservationManager manager, String[] uuids, String[] nodeTypeNames) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> verify(manager)
                .addEventListener(any(EventListener.class), eq(Event.NODE_ADDED), eq("/test"), eq(false), eq(uuids),
                        eq(nodeTypeNames), eq(false)));
    }
}
