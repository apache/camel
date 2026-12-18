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

/**
 * Implemented by a {@link org.apache.camel.spi.SendDynamicAware} or {@link org.apache.camel.spi.PollDynamicAware} of an
 * endpoint that evaluates some of its options as an expression (such as the Simple language) for each message, such as
 * a file name or a meter name with <tt>${header.name}</tt> in it.
 * <p>
 * A dynamic endpoint uri (such as <tt>toD</tt>, <tt>enrich</tt>, <tt>pollEnrich</tt> and <tt>wireTap</tt>) keeps the
 * text that is written in its uri for these options, so the endpoint evaluates that text, and not the result of the
 * dynamic uri. This applies also when the dynamic uri is not optimised.
 */
public interface ExpressionOptionsDynamicAware {

    /**
     * Returns the names of the options that the endpoint evaluates as an expression for each message.
     * <p>
     * A multi-valued option is returned by its prefix (such as <tt>tags.</tt>), and the path properties are included as
     * well.
     */
    Set<String> expressionPropertyNames();

    /**
     * The syntax of the path of the endpoint uri (what follows the scheme), such as <tt>:metricsType:metricsName</tt>,
     * when one of the path properties is evaluated as an expression for each message (see
     * {@link #expressionPropertyNames()}), or <tt>null</tt> otherwise. A dynamic endpoint uri of a producer keeps the
     * text that is written in its uri for those path properties, and computes the other path properties as before.
     */
    default String expressionPathSyntax() {
        return null;
    }
}
