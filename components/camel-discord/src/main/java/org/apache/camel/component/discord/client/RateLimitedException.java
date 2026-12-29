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
package org.apache.camel.component.discord.client;

import org.apache.camel.component.discord.DiscordException;

/**
 * Discord did not answer a request because of a rate limit, and said how long to wait.
 */
final class RateLimitedException extends DiscordException {

    private static final long serialVersionUID = 1L;

    private final long retryAfter;

    /**
     * @param retryAfter how long to wait before the request can be sent again, in milliseconds
     */
    RateLimitedException(DiscordException error, long retryAfter) {
        super(error.getStatus(), error.getCode(), error.getMessage());
        this.retryAfter = retryAfter;
    }

    long getRetryAfter() {
        return retryAfter;
    }
}
