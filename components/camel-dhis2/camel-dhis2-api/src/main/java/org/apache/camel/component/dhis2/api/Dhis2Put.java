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
package org.apache.camel.component.dhis2.api;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hisp.dhis.integration.sdk.api.Dhis2Client;
import org.hisp.dhis.integration.sdk.api.operation.PutOperation;

/**
 * Update resources in DHIS2 with HTTP PUT
 */
public class Dhis2Put {
    private final Dhis2Client dhis2Client;

    public Dhis2Put(Dhis2Client dhis2Client) {
        this.dhis2Client = dhis2Client;
    }

    /**
     * Send a resource to DHIS2 with HTTP PUT
     *
     * @param  path        the path of the resource, relative to the base API URL, such as
     *                     organisationUnits/jUb8gELQApl.
     * @param  resource    the resource to send as the JSON body of the request: a String with the JSON as it is, or an
     *                     object, such as a DHIS2 model class or a Map, that is serialized to JSON. When not set, the
     *                     producer sends the message body. An empty body is sent when there is none.
     * @param  queryParams extra query parameters to add to the request URL. Each value is a String, or a List of String
     *                     to repeat the parameter with each value.
     * @return             the JSON response of DHIS2, such as the import summary, as a stream
     */
    public InputStream resource(String path, Object resource, Map<String, Object> queryParams) {
        PutOperation putOperation = dhis2Client.put(path);
        if (queryParams != null) {
            for (Map.Entry<String, Object> queryParam : queryParams.entrySet()) {
                if (queryParam.getValue() instanceof List) {
                    for (Object queryValue : (List<?>) queryParam.getValue()) {
                        putOperation.withParameter(queryParam.getKey(), Objects.toString(queryValue, null));
                    }
                } else {
                    putOperation.withParameter(queryParam.getKey(), Objects.toString(queryParam.getValue(), null));
                }
            }
        }

        if (resource != null) {
            putOperation.withResource(resource);
        }

        return putOperation.transfer().read();
    }
}
