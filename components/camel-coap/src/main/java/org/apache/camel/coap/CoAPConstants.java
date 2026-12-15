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
package org.apache.camel.coap;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * CoAP component constants
 */
public interface CoAPConstants {

    /**
     * Supported request methods
     */
    String METHOD_DELETE = "DELETE";
    String METHOD_GET = "GET";
    String METHOD_PING = "PING";
    String METHOD_POST = "POST";
    String METHOD_PUT = "PUT";

    /**
     * Supported CoAP server methods
     */
    String METHOD_RESTRICT_ALL = String.format("%s,%s,%s,%s", METHOD_DELETE, METHOD_GET, METHOD_POST, METHOD_PUT);

    /**
     * The ETag option of the response that the consumer sends, as a byte array (1 to 8 bytes in RFC 7252).
     */
    @Metadata(description = "The ETag option of the response that the consumer sends, as a byte array (1 to 8 bytes in"
                            + " RFC 7252).",
              javaType = "byte[]")
    String COAP_ETAG = "CamelCoapETag";
    /**
     * The Max-Age option of the response that the consumer sends: for how many seconds a client may cache the response
     * (60 when not set).
     */
    @Metadata(description = "The Max-Age option of the response that the consumer sends: for how many seconds a client may"
                            + " cache the response (60 when not set).",
              javaType = "java.lang.Long")
    String COAP_MAX_AGE = "CamelCoapMaxAge";
    /**
     * The request method that the producer sends: DELETE, GET, PING, POST or PUT, in any case. PING sends a CoAP ping
     * (an empty confirmable message) and sets the body to a Boolean that tells whether the server answered. Without
     * this header, the producer sends a GET when the body is null or the endpoint URI has a query string (endpoint
     * options included), and else a POST.
     */
    @Metadata(description = "The request method that the producer sends: DELETE, GET, PING, POST or PUT, in any case. PING"
                            + " sends a CoAP ping (an empty confirmable message) and sets the body to a Boolean that tells"
                            + " whether the server answered. Without this header, the producer sends a GET when the body is"
                            + " null or the endpoint URI has a query string (endpoint options included), and else a POST.",
              javaType = "String")
    String COAP_METHOD = "CamelCoapMethod";
    /**
     * The code of the CoAP response that the producer or an observe consumer received, in the c.dd format of RFC 7252,
     * such as 2.05 (Content) or 4.04 (Not Found).
     */
    @Metadata(description = "The code of the CoAP response that the producer or an observe consumer received, in the c.dd"
                            + " format of RFC 7252, such as 2.05 (Content) or 4.04 (Not Found).",
              javaType = "String")
    String COAP_RESPONSE_CODE = "CamelCoapResponseCode";
    /**
     * The media type of the payload, mapped to the Content-Format option: the content format of a request that the
     * consumer receives and of the response it sends, and of a POST or PUT payload that the producer sends
     * (application/octet-stream when not set) and of the response it receives (undefined when the response has none).
     */
    @Metadata(description = "The media type of the payload, mapped to the Content-Format option: the content format of a"
                            + " request that the consumer receives and of the response it sends, and of a POST or PUT"
                            + " payload that the producer sends (application/octet-stream when not set) and of the"
                            + " response it receives (undefined when the response has none).",
              javaType = "String")
    String CONTENT_TYPE = Exchange.CONTENT_TYPE;
}
