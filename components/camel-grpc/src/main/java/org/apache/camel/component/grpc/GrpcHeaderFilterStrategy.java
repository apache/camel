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
package org.apache.camel.component.grpc;

import java.util.List;

import org.apache.camel.support.DefaultHeaderFilterStrategy;

/**
 * Default header filter strategy for gRPC endpoints.
 */
public class GrpcHeaderFilterStrategy extends DefaultHeaderFilterStrategy {

    public GrpcHeaderFilterStrategy() {
        // the call credentials of authenticationType JWT and GOOGLE: the route does not get them, and a header cannot
        // add to them
        List<String> credentials = List.of(GrpcConstants.GRPC_JWT_TOKEN_KEY, "authorization");
        getInFilter().addAll(credentials);
        getOutFilter().addAll(credentials);
        // HTTP/2 forbids the connection-specific headers of HTTP/1: a gRPC server resets a call that has one
        getOutFilter().addAll(List.of("connection", "keep-alive", "proxy-connection", "transfer-encoding", "upgrade"));
        // an HTTP consumer sets the host of the Camel server, which does not match the :authority of the call
        getOutFilter().add("host");
    }
}
