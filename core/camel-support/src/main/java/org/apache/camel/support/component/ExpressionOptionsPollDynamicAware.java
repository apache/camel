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
package org.apache.camel.support.component;

import java.util.Set;

import org.apache.camel.Exchange;

/**
 * A {@link org.apache.camel.spi.PollDynamicAware} that only declares the options that the consumer evaluates as an
 * expression for each message (see {@link ExpressionOptionsDynamicAware}), and does not optimise the dynamic uri
 * otherwise.
 */
public abstract class ExpressionOptionsPollDynamicAware extends PollDynamicAwareSupport
        implements ExpressionOptionsDynamicAware {

    private final Set<String> expressionPropertyNames;

    protected ExpressionOptionsPollDynamicAware(Set<String> expressionPropertyNames) {
        this.expressionPropertyNames = expressionPropertyNames;
    }

    @Override
    public Set<String> expressionPropertyNames() {
        return expressionPropertyNames;
    }

    @Override
    public boolean isLenientProperties() {
        return false;
    }

    @Override
    public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) throws Exception {
        // the dynamic uri is not optimised
        return null;
    }

    @Override
    public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return null;
    }
}
