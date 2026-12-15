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
package org.apache.camel.component.cm;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class CMConfiguration {

    @NotNull
    @UriParam(javaType = "java.lang.String",
              description = "The product token of the CM.com account, a UUID, that authenticates the requests. The"
                            + " component sends it in the AUTHENTICATION/PRODUCTTOKEN element of the XML body of each"
                            + " request. A value that is not a UUID fails when the producer is created.")
    @Metadata(required = true)
    private String productToken;
    @NotNull
    @Size(min = 1, max = 11)
    @UriParam(javaType = "java.lang.String",
              description = "The sender name (FROM) of the SMS, 1 to 11 characters, used when the SMSMessage has no"
                            + " from of its own. The from of an SMSMessage must be 1 to 11 letters or digits.")
    @Metadata(required = true)
    private String defaultFrom;
    @Min(1)
    @Max(8)
    @UriParam(defaultValue = "8", javaType = "int",
              description = "The maximum number of parts of a multipart message, from 1 to 8. A message that fits the"
                            + " GSM 03.38 character set and is longer than 160 characters is split into parts of 153"
                            + " characters, where a character of the GSM 03.38 extension table, such as the euro sign or a"
                            + " square or curly bracket, counts as two; any other message is sent as unicode (DCS 8) and is"
                            + " split into parts of 67 characters when it is longer than 70 characters. The component sets"
                            + " MAXIMUMNUMBEROFMESSAGEPARTS to the number of parts needed, capped at this value, and"
                            + " MINIMUMNUMBEROFMESSAGEPARTS to 1; it sets neither when one part is enough or when this"
                            + " value is 1. A message that needs more parts can be truncated.")
    private int defaultMaxNumberOfParts = 8;
    @UriParam(description = "Whether the producer checks on startup that the gateway is reachable, by sending an HTTP"
                            + " HEAD request to the gateway URL. The startup fails with a HostUnavailableException when"
                            + " the request fails, such as for an unknown host or a TLS error; any HTTP status code"
                            + " counts as reachable, and the product token is not checked.")
    private boolean testConnectionOnStartup;

    public String getProductToken() {
        return productToken;
    }

    /**
     * The product token of the CM.com account, a UUID, that authenticates the requests. The component sends it in the
     * AUTHENTICATION/PRODUCTTOKEN element of the XML body of each request. A value that is not a UUID fails when the
     * producer is created.
     */
    public void setProductToken(String productToken) {
        this.productToken = productToken;
    }

    public String getDefaultFrom() {
        return defaultFrom;
    }

    /**
     * The sender name (FROM) of the SMS, 1 to 11 characters, used when the SMSMessage has no from of its own. The from
     * of an SMSMessage must be 1 to 11 letters or digits.
     */
    public void setDefaultFrom(final String defaultFrom) {
        this.defaultFrom = defaultFrom;
    }

    public int getDefaultMaxNumberOfParts() {
        return defaultMaxNumberOfParts;
    }

    /**
     * The maximum number of parts of a multipart message, from 1 to 8. A message that fits the GSM 03.38 character set
     * and is longer than 160 characters is split into parts of 153 characters, where a character of the GSM 03.38
     * extension table, such as the euro sign or a square or curly bracket, counts as two; any other message is sent as
     * unicode (DCS 8) and is split into parts of 67 characters when it is longer than 70 characters. The component sets
     * MAXIMUMNUMBEROFMESSAGEPARTS to the number of parts needed, capped at this value, and MINIMUMNUMBEROFMESSAGEPARTS
     * to 1; it sets neither when one part is enough or when this value is 1. A message that needs more parts can be
     * truncated.
     */
    public void setDefaultMaxNumberOfParts(final int defaultMaxNumberOfParts) {
        this.defaultMaxNumberOfParts = defaultMaxNumberOfParts;
    }

    public boolean isTestConnectionOnStartup() {
        return testConnectionOnStartup;
    }

    /**
     * Whether the producer checks on startup that the gateway is reachable, by sending an HTTP HEAD request to the
     * gateway URL. The startup fails with a HostUnavailableException when the request fails, such as for an unknown
     * host or a TLS error; any HTTP status code counts as reachable, and the product token is not checked.
     */
    public void setTestConnectionOnStartup(final boolean testConnectionOnStartup) {
        this.testConnectionOnStartup = testConnectionOnStartup;
    }

}
