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
package org.apache.camel.component.ai.guardrail;

import java.util.List;

/**
 * A guardrail route registered under one or more tags.
 *
 * @since 4.25
 */
public final class AiGuardrailSpec {

    private final String name;
    private final AiGuardrailType type;
    private final int order;
    private final List<String> tags;
    private final AiGuardrailConsumer consumer;

    AiGuardrailSpec(String name, AiGuardrailType type, int order, List<String> tags, AiGuardrailConsumer consumer) {
        this.name = name;
        this.type = type;
        this.order = order;
        this.tags = List.copyOf(tags);
        this.consumer = consumer;
    }

    public String getName() {
        return name;
    }

    public AiGuardrailType getType() {
        return type;
    }

    public int getOrder() {
        return order;
    }

    public List<String> getTags() {
        return tags;
    }

    AiGuardrailConsumer getConsumer() {
        return consumer;
    }

    @Override
    public String toString() {
        return "AiGuardrailSpec[" + name + ", " + type + ", order=" + order + ", tags=" + tags + "]";
    }
}
