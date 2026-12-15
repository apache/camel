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
package org.apache.camel.oaipmh;

import org.apache.camel.oaipmh.component.OAIPMHEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link OAIPMHEndpoint#isValidOaiPmhDate(String)}: accepted and rejected from/until values.
 */
class OAIPMHDateValidationTest {

    // --- Accepted values ---

    @Test
    void nullIsAccepted() {
        assertTrue(OAIPMHEndpoint.isValidOaiPmhDate(null));
    }

    @Test
    void dateOnlyIsAccepted() {
        assertTrue(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-31"));
    }

    @Test
    void dateTimeIsAccepted() {
        assertTrue(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-31T00:00:00Z"));
    }

    @Test
    void leapYearDateIsAccepted() {
        assertTrue(OAIPMHEndpoint.isValidOaiPmhDate("2020-02-29"));
    }

    @Test
    void leapYearDateTimeIsAccepted() {
        assertTrue(OAIPMHEndpoint.isValidOaiPmhDate("2020-02-29T00:00:00Z"));
    }

    // --- Rejected values ---

    @Test
    void invalidMonthIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2020-13-01"));
    }

    @Test
    void nonLeapYearFeb29IsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2021-02-29"));
    }

    @Test
    void nonLeapYearFeb29DateTimeIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2021-02-29T00:00:00Z"));
    }

    @Test
    void notADateIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("not-a-date"));
    }

    @Test
    void timezoneOffsetIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-01+05:00"));
    }

    @Test
    void invalidDayFeb30DateTimeIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2021-02-30T00:00:00Z"));
    }

    @Test
    void hour24IsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-01T24:00:00Z"));
    }

    @Test
    void emptyStringIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate(""));
    }

    @Test
    void invalidDay32IsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-32"));
    }

    @Test
    void dateWithMillisecondsIsRejected() {
        assertFalse(OAIPMHEndpoint.isValidOaiPmhDate("2020-01-01T00:00:00.000Z"));
    }
}
