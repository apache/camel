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
package org.apache.camel.component.google.calendar.stream;

import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies that {@link GoogleCalendarStreamEndpoint#getServiceUrl()} returns the correct value: a non-null string when
 * both {@code user} and {@code calendarId} are set, and {@code null} when {@code user} is absent.
 * <p>
 * Before the fix, the outer {@code ObjectHelper.isNotEmpty(booleanExpression)} always returned {@code true} (a Boolean
 * is never empty), so the method returned {@code "calendar-stream:null:primary"} when no user was configured.
 */
class GoogleCalendarStreamEndpointServiceUrlTest {

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void returnsNullWhenUserIsNotSet() {
        GoogleCalendarStreamEndpoint endpoint = context.getEndpoint(
                "google-calendar-stream://events?clientId=id&clientSecret=secret",
                GoogleCalendarStreamEndpoint.class);

        // Before the fix: "calendar-stream:null:primary"; after fix: null
        assertNull(endpoint.getServiceUrl());
    }

    @Test
    void returnsUrlWhenBothUserAndCalendarIdAreSet() {
        GoogleCalendarStreamEndpoint endpoint = context.getEndpoint(
                "google-calendar-stream://events?clientId=id&clientSecret=secret&user=alice@example.com&calendarId=cal123",
                GoogleCalendarStreamEndpoint.class);

        assertEquals("calendar-stream:alice@example.com:cal123", endpoint.getServiceUrl());
    }

    @Test
    void returnsNullWhenCalendarIdIsNotSet() {
        GoogleCalendarStreamEndpoint endpoint = context.getEndpoint(
                "google-calendar-stream://events?clientId=id&clientSecret=secret&user=alice@example.com&calendarId=",
                GoogleCalendarStreamEndpoint.class);

        assertNull(endpoint.getServiceUrl());
    }
}
