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
package org.apache.camel.component.graphql;

import java.io.IOException;

import org.apache.camel.util.json.JsonArray;

/**
 * A terminal GraphQL operation error. The server's errors may contain sensitive details, so callers must opt in to
 * reading them. They are deliberately excluded from the exception message.
 */
public class GraphqlSubscriptionException extends IOException {

    private static final long serialVersionUID = 1L;

    private final JsonArray errors;

    public GraphqlSubscriptionException(JsonArray errors) {
        super("GraphQL server rejected the subscription");
        this.errors = errors;
    }

    /** The errors array from the GraphQL error message. */
    public JsonArray getErrors() {
        return errors;
    }
}
