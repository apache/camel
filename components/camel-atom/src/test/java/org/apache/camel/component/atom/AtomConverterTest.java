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
package org.apache.camel.component.atom;

import java.text.ParseException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AtomConverterTest {

    @Test
    void offsetIsUsed() throws Exception {
        Date date = AtomConverter.toDate("2026-01-01T10:00:00+05:00");
        assertEquals(Date.from(Instant.parse("2026-01-01T05:00:00Z")), date);
    }

    @Test
    void noOffsetUsesSystemZone() throws Exception {
        Date date = AtomConverter.toDate("2026-01-01T10:00:00");
        Date expected = Date.from(LocalDateTime.of(2026, 1, 1, 10, 0, 0)
                .atZone(ZoneId.systemDefault()).toInstant());
        assertEquals(expected, date);
    }

    @Test
    void fractionalSecondsKept() throws Exception {
        Date date = AtomConverter.toDate("2026-01-01T10:00:00.123+05:00");
        assertEquals(Date.from(Instant.parse("2026-01-01T05:00:00.123Z")), date);
    }

    @Test
    void invalidThrowsParseException() {
        assertThrows(ParseException.class, () -> AtomConverter.toDate("not-a-date"));
        // offsets without a colon, or with only an hour, are not valid ISO_DATE_TIME values
        assertThrows(ParseException.class, () -> AtomConverter.toDate("2026-01-01T10:00:00+0500"));
        assertThrows(ParseException.class, () -> AtomConverter.toDate("2026-01-01T10:00:00+05"));
    }

    @Test
    void noGlobalStringToDateConverterIsRegistered() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            assertNull(context.getTypeConverterRegistry().lookup(Date.class, String.class));
        }
    }
}
