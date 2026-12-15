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
package org.apache.camel.component.timer;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class TimerConstants {

    /**
     * The time when the timer fired. Set only when the includeMetadata option is enabled.
     */
    @Metadata(description = "The time when the timer fired. Set only when the includeMetadata option is enabled.",
              javaType = "Date")
    public static final String HEADER_FIRED_TIME = Exchange.TIMER_FIRED_TIME;
    /**
     * The time when the timer fired, in milliseconds since the epoch. Set only when the includeMetadata option is
     * enabled.
     */
    @Metadata(description = "The time when the timer fired, in milliseconds since the epoch. Set only when the"
                            + " includeMetadata option is enabled.",
              javaType = "long")
    public static final String HEADER_MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;

    private TimerConstants() {

    }
}
