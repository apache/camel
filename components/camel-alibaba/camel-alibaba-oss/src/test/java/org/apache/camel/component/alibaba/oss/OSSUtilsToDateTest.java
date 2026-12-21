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
package org.apache.camel.component.alibaba.oss;

import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How OSSUtils turns the last-modified value of an object into a Date, from a text or an Instant.
 */
class OSSUtilsToDateTest {

    @Test
    void textOfTheHttpHeaderGivesItsDate() {
        assertThat(OSSUtils.toDate("Tue, 15 Dec 2026 10:00:00 GMT"))
                .isEqualTo(Date.from(Instant.parse("2026-12-15T10:00:00Z")));
        assertThat(OSSUtils.toDate("Mon, 01 Jan 2024 00:00:00 GMT"))
                .isEqualTo(Date.from(Instant.parse("2024-01-01T00:00:00Z")));
    }

    @Test
    void textOfTheXmlGivesItsDateWithItsMilliseconds() {
        Date date = OSSUtils.toDate("2026-12-15T10:00:00.123Z");

        assertThat(date).isEqualTo(Date.from(Instant.parse("2026-12-15T10:00:00.123Z")));
        assertThat(date.getTime() % 1000).isEqualTo(123L);
        assertThat(OSSUtils.toDate("2026-12-15T10:00:00Z")).isEqualTo(Date.from(Instant.parse("2026-12-15T10:00:00Z")));
    }

    @Test
    void nullEmptyOrBlankTextGivesNull() {
        assertThat(OSSUtils.toDate((String) null)).isNull();
        assertThat(OSSUtils.toDate("")).isNull();
        assertThat(OSSUtils.toDate("   ")).isNull();
    }

    @Test
    void otherTextGivesNullAndDoesNotThrow() {
        assertThat(OSSUtils.toDate("yesterday")).isNull();
        assertThat(OSSUtils.toDate("2026-12-15")).isNull();
        // an instant that a Date cannot hold
        assertThat(OSSUtils.toDate("+1000000000-12-31T23:59:59Z")).isNull();
    }

    @Test
    void instantGivesItsDate() {
        Instant instant = Instant.parse("2026-12-15T10:00:00.123Z");

        assertThat(OSSUtils.toDate(instant)).isEqualTo(Date.from(instant));
        assertThat(OSSUtils.toDate((Instant) null)).isNull();
        // an instant that a Date cannot hold
        assertThat(OSSUtils.toDate(Instant.MAX)).isNull();
    }
}
