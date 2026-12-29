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

import java.util.Map;
import java.util.Set;

/**
 * The span that a {@link SpanDecorator} gets when the tracer uses stable semantic conventions. It tells the decorator
 * which names to use, as the decorators are shared by all tracers. All tags go to the span of the tracer.
 *
 * @see   SemanticConvention#isStable(Span)
 * @see   Tracer#setStableSemanticConventions(String)
 * @since 4.25
 */
public final class StableConventionsSpan implements Span {

    private final Span delegate;
    private final String kind;
    private final Set<SemanticConvention> areas;
    private volatile Object state;

    public StableConventionsSpan(Span delegate, String kind, Set<SemanticConvention> areas) {
        this.delegate = delegate;
        this.kind = kind;
        this.areas = areas;
    }

    /**
     * Whether the tags of this area must have the stable names.
     */
    public boolean isStable(SemanticConvention area) {
        return areas.contains(area);
    }

    /**
     * The kind of the span (such as <tt>CLIENT</tt> or <tt>SERVER</tt>), as {@link SpanDecorator#getSpanKind(String)}
     * gave it.
     */
    public String getKind() {
        return kind;
    }

    /**
     * What the decorator has kept with {@link #setState(Object)}, or <tt>null</tt>.
     */
    public Object getState() {
        return state;
    }

    /**
     * Keeps something for the decorator from the start to the end of the span. A decorator cannot keep it in a field,
     * as it is shared by all spans.
     */
    public void setState(Object state) {
        this.state = state;
    }

    @Override
    public void log(Map<String, String> fields) {
        delegate.log(fields);
    }

    @Override
    public void setTag(String key, String value) {
        delegate.setTag(key, value);
    }

    @Override
    public void setTag(String key, long value) {
        delegate.setTag(key, value);
    }

    @Override
    public void setTag(String key, double value) {
        delegate.setTag(key, value);
    }

    @Override
    public void setComponent(String component) {
        delegate.setComponent(component);
    }

    @Override
    public void setError(boolean isError) {
        delegate.setError(isError);
    }

    @Override
    public String toString() {
        return delegate.toString();
    }
}
