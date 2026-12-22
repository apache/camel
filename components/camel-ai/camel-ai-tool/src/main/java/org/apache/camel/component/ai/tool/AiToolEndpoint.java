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
package org.apache.camel.component.ai.tool;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

import static org.apache.camel.component.ai.tool.AiTool.SCHEME;

/**
 * Expose a Camel route as a tool that a model calls through a Camel AI producer, or that MCP clients call through the
 * Camel MCP server.
 *
 * @since 4.22
 */
@UriEndpoint(
             firstVersion = "4.22.0",
             scheme = SCHEME,
             title = "AI Tool",
             syntax = "ai-tool:toolName",
             consumerOnly = true,
             remote = false,
             headersClass = AiToolConstants.class,
             category = { Category.AI })
@BodyTypes(consumerOut = @BodyType(value = Carrier.NULL, dependsOn = "argumentsAsBody",
                                   byOption = @BodyType.When(option = "argumentsAsBody", value = "true",
                                                             carriers = Carrier.TEXT, javaType = "java.lang.String"),
                                   description = "No body: each argument of the tool call is a header named as its"
                                                 + " parameter, a Map or a List for a nested JSON value. Undeclared"
                                                 + " arguments and names starting with camel are dropped. With"
                                                 + " argumentsAsBody=true the body is also set: the same arguments as a"
                                                 + " JSON object, as a String"),
           consumerReply = @BodyType(value = Carrier.ANY, dependsOn = { "outputSchema", "outputParameters" },
                                     description = "The tool result, as text: the body converted to a String, so a Map, a"
                                                   + " List or a POJO is sent as its toString(): marshal it to JSON first. No"
                                                   + " body gives No result. With outputSchema or outputParameter.NAME"
                                                   + " options the body must be JSON: a JSON String, a Map, a List, a number"
                                                   + " or a boolean, and bytes, a stream or another object fail the call"))
public class AiToolEndpoint extends DefaultEndpoint {

    @Metadata(required = true)
    @UriPath(description = "The name of the tool, which the model sees and uses to call it, and which MCP clients see"
                           + " in tools/list. It must not contain a slash. A route whose tool name is already registered"
                           + " under one of its tags, or in the pool of tools without tags, fails to start.")
    private final String toolName;

    @UriParam(description = "Tool configuration including tags, description, and parameter definitions.")
    private AiToolConfiguration configuration;

    private volatile AiToolConsumer consumer;

    public AiToolEndpoint(String uri, AiToolComponent component, String toolName,
                          AiToolConfiguration configuration) {
        super(uri, component);
        this.toolName = toolName;
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() {
        throw new UnsupportedOperationException(
                "ai-tool does not support producer mode. "
                                                + "Use a framework-specific component (langchain4j-agent, spring-ai-chat, openai) "
                                                + "with a matching tags parameter to invoke tools.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        AiToolConsumer consumer = new AiToolConsumer(this, processor);
        configureConsumer(consumer);
        this.consumer = consumer;
        return consumer;
    }

    public String getToolName() {
        return toolName;
    }

    public AiToolConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Tool configuration including tags, description, and parameter definitions.
     */
    public void setConfiguration(AiToolConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // the endpoint is started during route warm-up, before any route consumer is started
        if (consumer != null) {
            consumer.registerEarly();
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (consumer != null) {
            consumer.deregisterEarly();
        }
        super.doStop();
    }
}
