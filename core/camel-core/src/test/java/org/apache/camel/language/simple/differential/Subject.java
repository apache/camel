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
package org.apache.camel.language.simple.differential;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.ExplicitCamelContextNameStrategy;
import org.apache.camel.language.simple.SimpleParserFactory;

/**
 * One side of the differential test: an implementation of the Simple language, with its own CamelContext because the
 * language caches per context.
 */
public interface Subject {

    CamelContext context();

    default Expression createExpression(String text) {
        return context().resolveLanguage("simple").createExpression(text);
    }

    default Predicate createPredicate(String text) {
        return context().resolveLanguage("simple").createPredicate(text);
    }

    /**
     * The current Simple language on a new started context. The caller stops the context.
     */
    static Subject newDefault() {
        DefaultCamelContext context = new DefaultCamelContext();
        // both sides have the same name, as functions can return it
        context.setNameStrategy(new ExplicitCamelContextNameStrategy("differential"));
        context.start();
        return () -> context;
    }

    /**
     * As {@link #newDefault()}, with the given value of the CamelSimpleParser option, which wins over the JVM system
     * property. The caller stops the context.
     */
    static Subject newWithParser(String parser) {
        Subject subject = newDefault();
        subject.context().getGlobalOptions().put(SimpleParserFactory.OPTION, parser);
        return subject;
    }
}
