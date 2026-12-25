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
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.Date;

/**
 * Parses date-time values found in Atom feeds.
 * <p>
 * This class is intentionally not annotated with {@code @Converter}: camel-atom must not register a global
 * {@code String} to {@link Date} type converter, as that would affect type conversion in the whole Camel
 * application, far beyond Atom feeds.
 */
public final class AtomConverter {

    private AtomConverter() {
    }

    /**
     * Parses an ISO-8601 date-time such as {@code 2026-01-01T10:00:00+05:00} or {@code 2026-01-01T10:00:00}.
     * When an offset is present it is honoured; without an offset the value is interpreted in the system default
     * time zone.
     */
    public static Date toDate(String text) throws ParseException {
        try {
            TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME.parseBest(text, OffsetDateTime::from,
                    LocalDateTime::from);
            if (parsed instanceof OffsetDateTime offsetDateTime) {
                return Date.from(offsetDateTime.toInstant());
            }
            LocalDateTime localDateTime = LocalDateTime.from(parsed);
            return Date.from(localDateTime.atZone(ZoneId.systemDefault()).toInstant());
        } catch (DateTimeParseException e) {
            ParseException parseException = new ParseException(e.getMessage(), e.getErrorIndex());
            parseException.initCause(e);
            throw parseException;
        }
    }
}
