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
package org.apache.camel.component.microsoft.teams;

import org.apache.camel.RuntimeCamelException;

/**
 * An error from Microsoft Graph or from getting a token for it. The status is the HTTP status, or 0 when there was no
 * HTTP answer. Messages never carry tokens or secrets.
 */
public class MicrosoftTeamsException extends RuntimeCamelException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String graphCode;
    private final int retryAfterSeconds;

    public MicrosoftTeamsException(int status, String graphCode, String message) {
        this(status, graphCode, message, 0);
    }

    public MicrosoftTeamsException(int status, String graphCode, String message, int retryAfterSeconds) {
        super(message);
        this.status = status;
        this.graphCode = graphCode;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public MicrosoftTeamsException(int status, String graphCode, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.graphCode = graphCode;
        this.retryAfterSeconds = 0;
    }

    public int getStatus() {
        return status;
    }

    public String getGraphCode() {
        return graphCode;
    }

    /**
     * @return for a throttled request (429) the seconds to wait before the next one, otherwise 0
     */
    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
