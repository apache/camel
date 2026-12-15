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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel Google Calendar Stream
 */
public final class GoogleCalendarStreamConstants {

    /**
     * The id of the event in the message body.
     */
    @Metadata(description = "The id of the event in the message body.", javaType = "String")
    public static final String EVENT_ID = "CamelGoogleCalendarEventId";
    /**
     * The id of the calendar the event was read from
     */
    @Metadata(description = "The id of the calendar the event was read from", javaType = "String")
    public static final String CALENDAR_ID = "CamelGoogleCalendarCalendarId";

    /**
     * Prevent instantiation.
     */
    private GoogleCalendarStreamConstants() {
    }
}
