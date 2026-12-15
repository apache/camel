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
package org.apache.camel.component.twilio;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.twilio.internal.TwilioApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for Twilio component.
 */
@UriParams
@Configurer(extended = true)
public class TwilioConfiguration implements Cloneable {

    @UriPath(description = "The Twilio resource to use, such as message, call or incoming-phone-number. Each API is a"
                           + " resource class of the Twilio Java SDK under the com.twilio.rest.api.v2010 package, for"
                           + " example message is com.twilio.rest.api.v2010.account.Message.")
    @Metadata(required = true)
    private TwilioApiName apiName;
    @UriPath(enums = "create,delete,fetch,read,update",
             description = "The operation on the resource: create, delete, fetch, read or update (the creator, deleter,"
                           + " fetcher, reader and updater methods of the SDK). Not every API has every operation.")
    @Metadata(required = true)
    private String methodName;

    /**
     * Returns a copy of this configuration
     */
    public TwilioConfiguration copy() {
        try {
            return (TwilioConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public TwilioApiName getApiName() {
        return apiName;
    }

    /**
     * The Twilio resource to use, such as message, call or incoming-phone-number. Each API is a resource class of the
     * Twilio Java SDK under the com.twilio.rest.api.v2010 package, for example message is
     * com.twilio.rest.api.v2010.account.Message.
     */
    public void setApiName(TwilioApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The operation on the resource: create, delete, fetch, read or update (the creator, deleter, fetcher, reader and
     * updater methods of the SDK). Not every API has every operation.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }
}
