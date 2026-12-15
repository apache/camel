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
package org.apache.camel.component.dataset;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Check that the messages received match the expected bodies, which are polled from another endpoint on startup.
 *
 * That is, you use the test endpoint in a route and messages arriving on it will be implicitly compared to some
 * expected messages extracted from some other location. So you can use, for example, an expected set of message bodies
 * as files. This will then set up a properly configured Mock endpoint, which is only valid if the received messages
 * match the number of expected messages and their message payloads are equal.
 */
@UriEndpoint(firstVersion = "1.3.0", scheme = "dataset-test", title = "DataSet Test", syntax = "dataset-test:name",
             remote = false, producerOnly = true, category = { Category.CORE, Category.TESTING }, lenientProperties = true)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Each message is compared with the next body read at startup from the endpoint"
                                                + " in the name. A mismatch fails the assertions of the endpoint, not the"
                                                + " message"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class DataSetTestEndpoint extends MockEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(DataSetTestEndpoint.class);

    private Endpoint expectedMessageEndpoint;

    @UriPath(description = "The URI of the endpoint to poll the expected message bodies from when this endpoint starts,"
                           + " for example file:src/test/data?noop=true. The URI parameters that this endpoint does not use"
                           + " are passed on to that endpoint.")
    @Metadata(required = true)
    private String name;
    @UriParam(description = "Whether the messages can arrive in any order. By default, they must arrive in the order in"
                            + " which the expected bodies were polled.")
    private boolean anyOrder;
    @UriParam(defaultValue = "2000", javaType = "java.time.Duration",
              description = "The time in milliseconds to wait for the next message when polling the expected bodies on"
                            + " startup: the polling stops when no message arrives within this time.")
    private long timeout = 2000L;
    @UriParam(description = "Whether to split each polled body into several expected bodies by the delimiter option (by"
                            + " default, one expected body per line), for example to load a file in which each line is an"
                            + " expected message.")
    private boolean split;
    @UriParam(description = "The regular expression that splits the polled bodies when split is enabled. The default splits"
                            + " at each line break (a newline or carriage return), and empty parts are skipped. Only a body"
                            + " that is a String or a file (read as text) is split by it; a collection or array body is"
                            + " split into its elements.")
    private String delimiter = "\\n|\\r";

    public DataSetTestEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    public void setExpectedMessageEndpoint(Endpoint expectedMessageEndpoint) {
        this.expectedMessageEndpoint = expectedMessageEndpoint;
    }

    @Override
    protected void doStart() throws Exception {
        LOG.debug("Consuming expected messages from: {}", expectedMessageEndpoint);

        final List<Object> expectedBodies = new ArrayList<>();
        EndpointHelper.pollEndpoint(expectedMessageEndpoint, new Processor() {
            public void process(Exchange exchange) throws Exception {
                // if file based we need to load the file into memory as the file may be deleted/moved afterwards
                Object body = getInBody(exchange);
                if (body instanceof WrappedFile) {
                    body = exchange.getIn().getBody(String.class);
                }
                if (split) {
                    // use new lines in both styles
                    Iterator<?> it = ObjectHelper.createIterator(body, delimiter, false, true);
                    while (it.hasNext()) {
                        Object line = it.next();
                        LOG.trace("Received message body {}", line);
                        expectedBodies.add(line);
                    }
                } else {
                    expectedBodies.add(body);
                }
            }
        }, timeout);

        LOG.info("Received: {} expected message(s) from: {}", expectedBodies.size(), expectedMessageEndpoint);
        if (anyOrder) {
            expectedBodiesReceivedInAnyOrder(expectedBodies);
        } else {
            expectedBodiesReceived(expectedBodies);
        }
    }

    /**
     * This method allows us to convert or coerce the expected message body into some other type
     */
    protected Object getInBody(Exchange exchange) {
        return exchange.getIn().getBody();
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds to wait for the next message when polling the expected bodies on startup: the polling
     * stops when no message arrives within this time.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public boolean isAnyOrder() {
        return anyOrder;
    }

    /**
     * Whether the messages can arrive in any order. By default, they must arrive in the order in which the expected
     * bodies were polled.
     */
    public void setAnyOrder(boolean anyOrder) {
        this.anyOrder = anyOrder;
    }

    public boolean isSplit() {
        return split;
    }

    /**
     * Whether to split each polled body into several expected bodies by the delimiter option (by default, one expected
     * body per line), for example to load a file in which each line is an expected message.
     */
    public void setSplit(boolean split) {
        this.split = split;
    }

    public String getDelimiter() {
        return delimiter;
    }

    /**
     * The regular expression that splits the polled bodies when split is enabled. The default splits at each line break
     * (a newline or carriage return), and empty parts are skipped. Only a body that is a String or a file (read as
     * text) is split by it; a collection or array body is split into its elements.
     */
    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }
}
