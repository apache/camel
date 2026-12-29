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
package org.apache.camel.spi;

import java.util.Collection;

/**
 * To be implemented by an {@link org.apache.camel.Endpoint} whose consumer sends the messages to other routes by
 * itself, and not with the outputs of its route, so that the route topology can have these links. For example the
 * contract-first Rest DSL, which calls a route for each operation of the OpenAPI specification.
 *
 * @see   RouteTopologyDumper
 * @since 4.25
 */
public interface RouteTopologyTargets {

    /**
     * The uris of the endpoints that the consumer sends to and waits for the answer of, such as
     * {@code direct:getOrder}. There does not have to be a route for each of them.
     *
     * @return the uris, or empty when it is not known where the consumer sends to
     */
    Collection<String> getRouteTopologyTargets();

}
