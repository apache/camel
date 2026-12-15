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
package org.apache.camel.component.shell;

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
import org.jline.reader.LineReader;
import org.jline.terminal.Terminal;

/**
 * Receive the lines a user types at an interactive terminal prompt and print the reply of the route to the terminal.
 */
@UriEndpoint(firstVersion = "4.21.0", category = { Category.API }, scheme = "shell", title = "Shell",
             syntax = "shell:prompt", consumerOnly = true, remote = false)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The line the user typed at the prompt, as typed (an empty line too);"
                                                 + " exit or end of input stops the CamelContext"),
           consumerReply = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.VALUE, Carrier.NULL },
                                     description = "The body the route ends with, converted to text and printed to the"
                                                   + " terminal; null prints nothing, and a failed exchange prints the"
                                                   + " message of its exception. A Map or a List prints as its Java"
                                                   + " toString: marshal it first"))
public class ShellEndpoint extends DefaultEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The text of the prompt, which the terminal shows followed by '> '; for example shell:myapp"
                            + " shows the prompt 'myapp> '.")
    private String prompt;

    @UriParam(label = "consumer", defaultValue = "cyan",
              description = "The color of the prompt text, which is shown in bold: black, red, green, yellow, blue, magenta,"
                            + " cyan or white. The name is not case sensitive, and an unknown name falls back to cyan.")
    private String color = "cyan";

    public ShellEndpoint(String uri, ShellComponent component) {
        super(uri, component);
    }

    @Override
    public ShellComponent getComponent() {
        return (ShellComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("The shell component does not support a producer.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        ShellConsumer consumer = new ShellConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    public String getPrompt() {
        return prompt;
    }

    /**
     * The text of the prompt, which the terminal shows followed by '&gt; '; for example shell:myapp shows the prompt
     * 'myapp&gt; '.
     */
    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public String getColor() {
        return color;
    }

    /**
     * The color of the prompt text, which is shown in bold: black, red, green, yellow, blue, magenta, cyan or white.
     * The name is not case sensitive, and an unknown name falls back to cyan.
     */
    public void setColor(String color) {
        this.color = color;
    }

    public Terminal getTerminal() {
        return getComponent().getTerminal();
    }

    public LineReader getLineReader() {
        return getComponent().getLineReader();
    }
}
