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
package org.apache.camel.maven.packaging.endpoint;

import java.util.Map;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;

/**
 * An endpoint with an option that only the producer evaluates as an expression, and one that both sides evaluate.
 */
@UriEndpoint(scheme = "some", syntax = "some", title = "some")
public final class SomeEndpointWithExpressionOptions {

    @UriParam(description = "Evaluated by the producer only", multiValue = true, prefix = "parameters.")
    @Metadata(supportSimpleExpression = true, simpleExpressionProducerOnly = true)
    private Map<String, Object> parameters;

    @UriParam(description = "Evaluated by both sides")
    @Metadata(supportSimpleExpression = true)
    private String fileName;
}
