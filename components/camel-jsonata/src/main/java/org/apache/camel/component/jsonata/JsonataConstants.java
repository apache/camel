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
package org.apache.camel.component.jsonata;

import org.apache.camel.spi.Metadata;

/**
 * Jsonata Constants.
 */
public final class JsonataConstants {

    /**
     * The JSONata expression to use instead of the resource of the endpoint, or the URI of a resource that holds it,
     * with a scheme such as classpath:, file: or http:. The producer reads it only when allowTemplateFromHeader is
     * true, and removes it from the message.
     */
    @Metadata(description = "The JSONata expression to use instead of the resource of the endpoint, or the URI of a resource"
                            + " that holds it, with a scheme such as classpath:, file: or http:. The producer reads it only"
                            + " when allowTemplateFromHeader is true, and removes it from the message.",
              javaType = "String")
    public static final String JSONATA_RESOURCE_URI = "CamelJsonataResourceUri";

    /**
     * @deprecated not used: the producer does not read this header.
     */
    @Deprecated(since = "4.24.0")
    public static final String JSONATA_CONTEXT = "CamelJsonataContext";

    private JsonataConstants() {
        // Utility class
    }
}
