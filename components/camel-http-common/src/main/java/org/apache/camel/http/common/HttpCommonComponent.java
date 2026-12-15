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
package org.apache.camel.http.common;

import java.util.Map;

import org.apache.camel.spi.Metadata;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.HeaderFilterStrategyComponent;

public abstract class HttpCommonComponent extends HeaderFilterStrategyComponent {

    @Metadata(label = "advanced",
              description = "To use a custom HttpBinding for the consumers of this component, which reads the HTTP servlet"
                            + " request into the Camel message and writes the Camel message to the HTTP servlet response."
                            + " The HTTP producer (camel-http) does not use it.")
    protected HttpBinding httpBinding;
    @Metadata(label = "advanced",
              description = "A shared HttpConfiguration with default options for the endpoints that this component creates;"
                            + " an option set on the endpoint takes precedence. Only the HTTP producer (camel-http) uses it,"
                            + " and only its authentication options (authMethod, which must be set, with the credentials)"
                            + " configure the HTTP client. The consumer components ignore it.")
    protected HttpConfiguration httpConfiguration;
    @Metadata(label = "consumer", defaultValue = "true",
              description = "Whether to keep the exception out of the response when an exchange fails on a consumer: the"
                            + " response is the 500 status code with an empty body. It is the default of the muteException"
                            + " option of the endpoints.")
    protected boolean muteException = true;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to allow Java serialization of a message body with Content-Type"
                            + " application/x-java-serialized-object: a consumer deserializes such a request body and can"
                            + " write a Java object as such a response, and the HTTP producer deserializes such a response"
                            + " body. When not allowed, such a body that is received is dropped (null). This is turned off by default: if you"
                            + " enable it, be aware that Java deserializes the data that the other side sends, which can be"
                            + " a security risk.")
    protected boolean allowJavaSerializedObject;
    @Metadata(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing"
                            + " Java objects from requests or responses with Content-Type"
                            + " application/x-java-serialized-object (only used when allowJavaSerializedObject or"
                            + " transferException is enabled). When not set, the JVM-wide jdk.serialFilter is used if"
                            + " present; otherwise a default filter is applied that rejects java.net.*, allows java.*,"
                            + " javax.* and org.apache.camel.*, and rejects every other class.")
    protected String deserializationFilter;

    protected HttpCommonComponent() {
    }

    /**
     * Gets the parameter. This method doesn't resolve reference parameters in the registry.
     *
     * @param  parameters the parameters
     * @param  key        the key
     * @param  type       the requested type to convert the value from the parameter
     * @return            the converted value parameter
     */
    public <T> T getParameter(Map<String, Object> parameters, String key, Class<T> type) {
        return getParameter(parameters, key, type, null);
    }

    /**
     * Gets the parameter. This method doesn't resolve reference parameters in the registry.
     *
     * @param  parameters   the parameters
     * @param  key          the key
     * @param  type         the requested type to convert the value from the parameter
     * @param  defaultValue use this default value if the parameter does not contain the key
     * @return              the converted value parameter
     */
    public <T> T getParameter(Map<String, Object> parameters, String key, Class<T> type, T defaultValue) {
        Object value = parameters.get(key);
        if (value == null) {
            value = defaultValue;
        }
        if (value == null) {
            return null;
        }

        return CamelContextHelper.convertTo(getCamelContext(), type, value);
    }

    /**
     * Connects the URL specified on the endpoint to the specified processor.
     *
     * @param  consumer  the consumer
     * @throws Exception can be thrown
     */
    public void connect(HttpConsumer consumer) throws Exception {
    }

    /**
     * Disconnects the URL specified on the endpoint from the specified processor.
     *
     * @param  consumer  the consumer
     * @throws Exception can be thrown
     */
    public void disconnect(HttpConsumer consumer) throws Exception {
    }

    /**
     * Checks whether the consumer is possible to connect to the endpoint.
     *
     * @param  consumer  the consumer
     * @throws Exception can be thrown
     */
    public boolean canConnect(HttpConsumer consumer) throws Exception {
        return true;
    }

    @Override
    protected boolean useIntrospectionOnEndpoint() {
        return false;
    }

    public HttpBinding getHttpBinding() {
        return httpBinding;
    }

    /**
     * To use a custom HttpBinding for the consumers of this component, which reads the HTTP servlet request into the
     * Camel message and writes the Camel message to the HTTP servlet response. The HTTP producer (camel-http) does not
     * use it.
     */
    public void setHttpBinding(HttpBinding httpBinding) {
        this.httpBinding = httpBinding;
    }

    public HttpConfiguration getHttpConfiguration() {
        return httpConfiguration;
    }

    /**
     * A shared HttpConfiguration with default options for the endpoints that this component creates; an option set on
     * the endpoint takes precedence. Only the HTTP producer (camel-http) uses it, and only its authentication options
     * (authMethod, which must be set, with the credentials) configure the HTTP client. The consumer components ignore
     * it.
     */
    public void setHttpConfiguration(HttpConfiguration httpConfiguration) {
        this.httpConfiguration = httpConfiguration;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * Whether to keep the exception out of the response when an exchange fails on a consumer: the response is the 500
     * status code with an empty body. It is the default of the muteException option of the endpoints.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public boolean isAllowJavaSerializedObject() {
        return allowJavaSerializedObject;
    }

    /**
     * Whether to allow Java serialization of a message body with Content-Type application/x-java-serialized-object: a
     * consumer deserializes such a request body and can write a Java object as such a response, and the HTTP producer
     * deserializes such a response body. When not allowed, such a body that is received is dropped (null). This is
     * turned off by default: if you enable it, be aware that Java deserializes the data that the other side sends,
     * which can be a security risk.
     */
    public void setAllowJavaSerializedObject(boolean allowJavaSerializedObject) {
        this.allowJavaSerializedObject = allowJavaSerializedObject;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing Java objects from requests
     * or responses with Content-Type application/x-java-serialized-object (only used when allowJavaSerializedObject or
     * transferException is enabled). When not set, the JVM-wide jdk.serialFilter is used if present; otherwise a
     * default filter is applied that rejects java.net.*, allows java.*, javax.* and org.apache.camel.*, and rejects
     * every other class.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

}
