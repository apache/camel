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
package org.apache.camel.telemetry;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The areas of the <a href="https://opentelemetry.io/docs/specs/semconv/">OpenTelemetry semantic conventions</a> for
 * which the tags of the spans can have the stable names.
 *
 * @see   Tracer#setStableSemanticConventions(String)
 * @since 4.25
 */
public enum SemanticConvention {

    /**
     * The spans of the HTTP components.
     */
    HTTP,

    /**
     * The spans of the database components. There is no tag for the text of the query, as it can have values of the
     * message.
     */
    DATABASE;

    /**
     * Whether a {@link SpanDecorator} must set the tags of this area with the stable names on the span.
     */
    public boolean isStable(Span span) {
        return span instanceof StableConventionsSpan stable && stable.isStable(this);
    }

    /**
     * The areas in a comma-separated list of names, such as <tt>http,database</tt>.
     */
    static Set<SemanticConvention> parse(String names) {
        Set<SemanticConvention> answer = EnumSet.noneOf(SemanticConvention.class);
        if (names != null) {
            for (String name : names.split(",")) {
                name = name.trim();
                if (!name.isEmpty()) {
                    answer.add(find(name));
                }
            }
        }
        return answer;
    }

    private static SemanticConvention find(String name) {
        for (SemanticConvention area : values()) {
            if (area.name().equalsIgnoreCase(name)) {
                return area;
            }
        }
        throw new IllegalArgumentException(
                "Unknown semantic convention: " + name + ". Supported: "
                                           + Arrays.stream(values()).map(a -> a.name().toLowerCase(Locale.ENGLISH))
                                                   .collect(Collectors.joining(", ")));
    }

}
