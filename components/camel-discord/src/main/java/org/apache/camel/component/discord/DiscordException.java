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
package org.apache.camel.component.discord;

import org.apache.camel.RuntimeCamelException;

/**
 * An error from Discord. The status is the HTTP status, or 0 when there was no HTTP answer. The code is the JSON error
 * code of Discord or the close code of the gateway, or 0 when there is none. Messages never carry the bot token.
 */
public class DiscordException extends RuntimeCamelException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final int code;

    public DiscordException(int status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public DiscordException(int status, int code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public int getStatus() {
        return status;
    }

    public int getCode() {
        return code;
    }
}
