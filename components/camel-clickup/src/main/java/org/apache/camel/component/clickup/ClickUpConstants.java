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
package org.apache.camel.component.clickup;

import org.apache.camel.spi.Metadata;

/**
 * The message headers of the ClickUp component.
 */
public final class ClickUpConstants {

    /**
     * The signature that ClickUp sends in the X-Signature HTTP header of a webhook request: the HMAC-SHA256 of the
     * request body with the secret of the webhook, as a hexadecimal String. The consumer checks it against
     * webhookSecret before the event reaches the route, and fails the request when it is missing or does not match.
     */
    @Metadata(label = "consumer",
              description = "The signature that ClickUp sends in the X-Signature HTTP header of a webhook request: the"
                            + " HMAC-SHA256 of the request body with the secret of the webhook, as a hexadecimal String."
                            + " The consumer checks it against webhookSecret before the event reaches the route, and fails"
                            + " the request when it is missing or does not match.",
              javaType = "String")
    public static final String SIGNATURE = "x-signature";

    private ClickUpConstants() {
    }
}
