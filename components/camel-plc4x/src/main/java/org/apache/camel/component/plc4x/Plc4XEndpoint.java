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
package org.apache.camel.component.plc4x;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.plc4x.java.DefaultPlcDriverManager;
import org.apache.plc4x.java.api.PlcConnection;
import org.apache.plc4x.java.api.exceptions.PlcConnectionException;
import org.apache.plc4x.java.api.exceptions.PlcIncompatibleDatatypeException;
import org.apache.plc4x.java.api.exceptions.PlcInvalidTagException;
import org.apache.plc4x.java.api.messages.PlcReadRequest;
import org.apache.plc4x.java.api.messages.PlcReadResponse;
import org.apache.plc4x.java.api.messages.PlcWriteRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Read tags from and write tags to Programmable Logic Controllers (PLC) with Apache PLC4X.
 */
@UriEndpoint(scheme = "plc4x", firstVersion = "3.20.0", title = "PLC4X",
             lenientProperties = true, syntax = "plc4x:driver", category = Category.IOT)
@BodyTypes(consumerOut = @BodyType(value = Carrier.MAP,
                                   description = "A Map of the tag names and the values read from the PLC, such as an"
                                                 + " Integer or a String, as the driver reads them; the polling consumer"
                                                 + " and a trigger give the same Map"),
           producerIn = @BodyType(value = Carrier.MAP,
                                  description = "A Map of the tag names, each to a Map of one address of the tag and the"
                                                + " value to write, such as {temperature: {\"%DB1:DINT\": 21}}; another body,"
                                                + " or a tag with no or several addresses, fails"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.apache.plc4x.java.api.messages.PlcWriteResponse",
                                   description = "The write response of PLC4X, with the response code of each tag"))
public class Plc4XEndpoint extends DefaultEndpoint implements EndpointServiceLocation {
    private static final Logger LOGGER = LoggerFactory.getLogger(Plc4XEndpoint.class);

    // how long the producer and the consumers wait for the PLC to answer a request, unless the caller of the polling
    // consumer gives a timeout
    static final long REQUEST_TIMEOUT_MILLIS = 5000;

    protected DefaultPlcDriverManager plcDriverManager;
    protected volatile PlcConnection connection;

    @UriPath
    @Metadata(required = true,
              description = "The PLC4X connection string of the PLC, such as s7://192.168.0.10 or modbus-tcp://192.168.0.10:502."
                            + " Its scheme is the code of the PLC4X driver that connects to the PLC, whose jar must be on the"
                            + " classpath. The query parameters that are not options of this endpoint are passed to the driver"
                            + " as its configuration parameters.")
    private String driver;
    @UriParam(label = "consumer", prefix = "tag.", multiValue = true)
    @Metadata(description = "The tags to read, as tag names to PLC4X tag addresses, such as tag.counter=holding-register:2:INT"
                            + " for Modbus. The syntax of a tag address depends on the driver. The tags are read in one read"
                            + " request, and the body is a Map of the tag names to the values read. The producer does not use"
                            + " them: it writes the tags in the message body.")
    private Map<String, String> tags;
    @UriParam
    @Metadata(label = "consumer",
              description = "The PLC4X tag address of a Boolean tag that triggers the reading of the tags, such as coil:1 for"
                            + " Modbus. The consumer reads the trigger together with the tags every period milliseconds, and"
                            + " sends one message on each rising edge of the trigger: from false, or from no value read yet, to"
                            + " true. Without a trigger, the consumer reads the tags once, shortly after it starts. The polling"
                            + " consumer does not use it.")
    private String trigger;
    @UriParam
    @Metadata(label = "consumer",
              description = "The delay in milliseconds between two reads of the trigger. It is required, and must be"
                            + " positive, when a trigger is set, and it is not used without a trigger.")
    private int period;
    @UriParam
    @Metadata(description = "Whether to open a new connection to the PLC before a read or write request, when the connection"
                            + " is lost or could not be opened when starting. When false, a lost connection stops the endpoint"
                            + " and the later requests fail, and a connection that cannot be opened when starting fails the"
                            + " start of the consumer or producer.")
    private boolean autoReconnect;

    private String uri;
    // the connection string handed to the driver: the uri without the options of this endpoint
    private String connectionString;

    public Plc4XEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
        this.uri = endpointUri.replaceFirst("plc4x:/?/?", "");
    }

    @Override
    public String getServiceUrl() {
        return StringHelper.after(uri, ":", uri);
    }

    @Override
    public String getServiceProtocol() {
        return StringHelper.before(uri, ":", "plc4x");
    }

    public int getPeriod() {
        return period;
    }

    /**
     * The delay in milliseconds between two reads of the trigger. It is required, and must be positive, when a trigger
     * is set, and it is not used without a trigger.
     */
    public void setPeriod(int period) {
        this.period = period;
    }

    public String getUri() {
        return uri;
    }

    public String getTrigger() {
        return trigger;
    }

    /**
     * The PLC4X tag address of a Boolean tag that triggers the reading of the tags, such as coil:1 for Modbus. The
     * consumer reads the trigger together with the tags every period milliseconds, and sends one message on each rising
     * edge of the trigger: from false, or from no value read yet, to true. Without a trigger, the consumer reads the
     * tags once, shortly after it starts. The polling consumer does not use it.
     */
    public void setTrigger(String trigger) {
        this.trigger = trigger;
    }

    /**
     * Whether to open a new connection to the PLC before a read or write request, when the connection is lost or could
     * not be opened when starting. When false, a lost connection stops the endpoint and the later requests fail, and a
     * connection that cannot be opened when starting fails the start of the consumer or producer.
     */
    public void setAutoReconnect(boolean autoReconnect) {
        this.autoReconnect = autoReconnect;
    }

    public boolean isAutoReconnect() {
        return autoReconnect;
    }

    /**
     * Set up the connection.
     *
     * @throws PlcConnectionException if no connection could be established and auto-reconnect is turned off
     */
    public void setupConnection() throws PlcConnectionException {
        try {
            synchronized (this) {
                // a restarted route or another consumer or producer of the endpoint keeps a live connection
                if (!isConnected()) {
                    closeConnection();
                    connection = plcDriverManager.getConnection(connectionString);
                }
            }
            if (!isConnected()) {
                reconnectIfNeeded();
            }
        } catch (PlcConnectionException e) {
            if (isAutoReconnect()) {
                if (LOGGER.isTraceEnabled()) {
                    LOGGER.warn("Could not connect during setup, retrying on next request", e);
                } else {
                    LOGGER.warn("Could not connect during setup, retrying on next request");
                }
            } else {
                LOGGER.warn("Could not connect during setup and auto reconnect is turned off due to: {}", e.getMessage());
                throw e;
            }
        }
    }

    /**
     * Reconnects if needed. If connection is lost and auto-reconnect is turned off, endpoint will be shutdown, once for
     * each lost connection.
     * <p>
     *
     * @throws PlcConnectionException If reconnect failed and auto-reconnect is turned on
     */
    public void reconnectIfNeeded() throws PlcConnectionException {
        // the producer and the consumers of the endpoint share the connection: one of them replaces it at a time
        synchronized (this) {
            if (isConnected()) {
                LOGGER.trace("No reconnect needed, already connected");
                return;
            }
            if (autoReconnect) {
                // a lost PLC4X connection cannot always connect again (the S7 and EtherNet/IP drivers fail on a closed
                // transport), so it is replaced by a new one
                closeConnection();
                connection = plcDriverManager.getConnection(connectionString);
                LOGGER.debug("Successfully reconnected");
                return;
            }
            if (connection == null) {
                // no connection left to lose, as when an earlier call shut the lost one down or none could be set up
                return;
            }
            // closed under the lock, so that only one caller shuts the endpoint down for the lost connection
            closeConnection();
        }
        // stop() is called outside the lock, as a concurrent stop() holds the service lock while doStop() waits for it
        LOGGER.warn("Connection lost and auto-reconnect is turned off, shutting down Plc4XEndpoint");
        stop();
    }

    private void closeConnection() {
        if (connection != null) {
            try {
                connection.close();
            } catch (Exception e) {
                LOGGER.debug("Closing the connection failed: {}", e.getMessage());
            }
            connection = null;
        }
    }

    /**
     * @return true if connection supports writing, else false
     */
    public boolean canWrite() {
        PlcConnection current = connection;
        return current != null && current.getMetadata().isWriteSupported();
    }

    /**
     * @return true if connection is established and still connected
     */
    public boolean isConnected() {
        PlcConnection current = connection;
        return current != null && current.isConnected();
    }

    /**
     * @return false if the lost connection was shut down, or none was set up
     */
    boolean hasConnection() {
        return connection != null;
    }

    @Override
    public Producer createProducer() {
        return new Plc4XProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer = trigger == null
                ? new Plc4XConsumer(this, processor) : new Plc4XTriggeredConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public PollingConsumer createPollingConsumer() {
        return new Plc4XPollingConsumer(this);
    }

    /**
     * Build a {@link PlcReadRequest} using the tags specified in the endpoint.
     */
    public PlcReadRequest buildPlcReadRequest() throws PlcConnectionException {
        return buildPlcReadRequest(Map.of());
    }

    /**
     * Build a {@link PlcReadRequest} using the given tags and the tags specified in the endpoint.
     *
     * @param  additionalTags         tag addresses by name to read in addition to the tags of the endpoint
     * @return                        {@link PlcReadRequest}
     * @throws PlcConnectionException if there is no connection
     */
    PlcReadRequest buildPlcReadRequest(Map<String, String> additionalTags) throws PlcConnectionException {
        // read the field once: a concurrent stop or reconnect can clear it at any time
        PlcConnection current = connection;
        if (current == null) {
            throw new PlcConnectionException("Cannot establish connection");
        }
        PlcReadRequest.Builder builder = current.readRequestBuilder();
        additionalTags.forEach(builder::addTagAddress);
        if (tags != null) {
            for (Map.Entry<String, String> tag : tags.entrySet()) {
                try {
                    builder.addTagAddress(tag.getKey(), tag.getValue());
                } catch (PlcIncompatibleDatatypeException e) {
                    LOGGER.warn("For consumer, please use Map<String,String>, currently using {}",
                            tags.getClass().getSimpleName());
                }
            }
        }
        return builder.build();
    }

    /**
     * @return the values of a read response by tag name
     */
    static Map<String, Object> tagValues(PlcReadResponse response) {
        Map<String, Object> values = new HashMap<>();
        for (String tag : response.getTagNames()) {
            values.put(tag, response.getObject(tag));
        }
        return values;
    }

    /**
     * Build a {@link PlcWriteRequest}.
     * <p>
     *
     * @param  tags                   the tags to add to the write request, each to a Map of its address and the value
     *                                to write
     * @return                        {@link PlcWriteRequest}
     * @throws PlcConnectionException if there is no connection
     * @throws PlcInvalidTagException if the value of a tag is not a Map of one address to the value to write
     */
    public PlcWriteRequest buildPlcWriteRequest(Map<String, Map<String, Object>> tags) throws PlcConnectionException {
        // read the field once: a concurrent stop or reconnect can clear it at any time
        PlcConnection current = connection;
        if (current == null) {
            throw new PlcConnectionException("Cannot establish connection");
        }
        PlcWriteRequest.Builder builder = current.writeRequestBuilder();

        for (Map.Entry<String, ?> entry : tags.entrySet()) {
            //Tags are stored like this --> Map<Tagname,Map<Query,Value>> for writing
            String name = entry.getKey();
            // the body of a message is not checked for these types, so a value may be anything
            if (!(entry.getValue() instanceof Map<?, ?> queryAndValue) || queryAndValue.size() != 1
                    || !(queryAndValue.keySet().iterator().next() instanceof String query)) {
                // the exception ends the message with " invalid"
                throw new PlcInvalidTagException(
                        "Tag " + name + ": the value must be a Map of one address of the tag to the value to write,"
                                                 + " such as {\"%DB1:DINT\": 21}, but " + describe(entry.getValue())
                                                 + " is");
            }
            builder.addTagAddress(name, query, queryAndValue.get(query));
        }
        return builder.build();
    }

    private static String describe(Object value) {
        if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) {
                return "a Map without an address";
            }
            return "a Map of " + map.size() + (map.size() == 1 ? " address" : " addresses");
        }
        return value == null ? "null" : "a " + value.getClass().getName();
    }

    public DefaultPlcDriverManager getPlcDriverManager() {
        return plcDriverManager;
    }

    public String getDriver() {
        return driver;
    }

    /**
     * The PLC4X connection string of the PLC, such as s7://192.168.0.10 or modbus-tcp://192.168.0.10:502. Its scheme is
     * the code of the PLC4X driver that connects to the PLC, whose jar must be on the classpath. The query parameters
     * that are not options of this endpoint are passed to the driver as its configuration parameters.
     */
    public void setDriver(String driver) {
        this.driver = driver;
    }

    public Map<String, String> getTags() {
        return tags;
    }

    /**
     * The tags to read, as tag names to PLC4X tag addresses, such as tag.counter=holding-register:2:INT for Modbus. The
     * syntax of a tag address depends on the driver. The tags are read in one read request, and the body is a Map of
     * the tag names to the values read. The producer does not use them: it writes the tags in the message body.
     */
    public void setTags(Map<String, String> tags) {
        this.tags = tags;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        connectionString = withoutEndpointOptions(uri);
        ClassLoader cl = getCamelContext().getApplicationContextClassLoader();
        this.plcDriverManager = new DefaultPlcDriverManager(cl);
    }

    /**
     * Removes the options of this endpoint from a connection string, so the PLC4X driver only gets the parameters it
     * knows.
     */
    private String withoutEndpointOptions(String endpointUri) throws URISyntaxException {
        EndpointUriFactory factory = getCamelContext().getCamelContextExtension().getEndpointUriFactory("plc4x");
        if (factory == null) {
            throw new IllegalStateException("Cannot find the EndpointUriFactory of the plc4x component");
        }
        Map<String, Object> parameters
                = new LinkedHashMap<>(URISupport.parseQuery(URISupport.extractQuery(endpointUri), true));
        parameters.keySet().removeIf(name -> factory.propertyNames().contains(name)
                || factory.multiValuePrefixes().values().stream().anyMatch(name::startsWith));
        String query = URISupport.createQueryString(parameters, false);
        String path = URISupport.stripQuery(endpointUri);
        return query.isEmpty() ? path : path + "?" + query;
    }

    @Override
    public void doStop() throws Exception {
        super.doStop();
        synchronized (this) {
            closeConnection();
        }
    }

}
