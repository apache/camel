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
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hisp.dhis.integration.sdk.api.Dhis2Client;
import org.hisp.dhis.integration.sdk.api.IterableDhis2Response;
import org.hisp.dhis.integration.sdk.api.operation.GetOperation;

/**
 * Fetch resources from DHIS2 with HTTP GET
 */
public class Dhis2Get {
    private final Dhis2Client dhis2Client;

    public Dhis2Get(Dhis2Client dhis2Client) {
        this.dhis2Client = dhis2Client;
    }

    /**
     * Fetch a resource from DHIS2 as JSON
     *
     * @param  path         the path of the resource, relative to the base API URL, such as
     *                      organisationUnits/O6uvpzGd5pu.
     * @param  fields       the fields to return, in the DHIS2 field filter syntax of the fields query parameter, such
     *                      as id,name or :all. DHIS2 returns its default fields when not set.
     * @param  filter       the object filters, each in the DHIS2 syntax property:operator:value of the filter query
     *                      parameter, such as phoneNumber:!null. Each filter is sent as its own filter parameter.
     * @param  rootJunction how DHIS2 combines several filters: AND to match all of them, OR to match any of them. When
     *                      not set, DHIS2 uses AND.
     * @param  queryParams  extra query parameters to add to the request URL. Each value is a String, or a List of
     *                      String to repeat the parameter with each value.
     * @return              the JSON response of DHIS2 as a stream; it is requested with paging=false
     */
    public InputStream resource(
            String path, String fields, List<String> filter, RootJunctionEnum rootJunction,
            Map<String, Object> queryParams) {
        GetOperation getOperation = newGetOperation(path, fields, filter, rootJunction, queryParams);

        return getOperation.withParameter("paging", "false").transfer().read();
    }

    protected GetOperation newGetOperation(
            String path, String fields, List<String> filters, RootJunctionEnum rootJunction,
            Map<String, Object> queryParams) {
        GetOperation getOperation = dhis2Client.get(path);
        if (fields != null) {
            getOperation.withFields(fields);
        }

        if (filters != null) {
            for (String filter : filters) {
                getOperation.withFilter(filter);
            }
        }

        if (rootJunction != null) {
            if (rootJunction.equals(RootJunctionEnum.AND)) {
                getOperation.withAndRootJunction();
            } else {
                getOperation.withOrRootJunction();
            }
        }

        if (queryParams != null) {
            for (Map.Entry<String, Object> queryParam : queryParams.entrySet()) {
                if (queryParam.getValue() instanceof List) {
                    for (Object queryValue : (List<?>) queryParam.getValue()) {
                        getOperation.withParameter(queryParam.getKey(), Objects.toString(queryValue, null));
                    }
                } else {
                    getOperation.withParameter(queryParam.getKey(), Objects.toString(queryParam.getValue(), null));
                }
            }
        }

        return getOperation;
    }

    /**
     * Fetch the items of a DHIS2 collection, one Dhis2Resource per item
     *
     * @param  path         the path of the collection, relative to the base API URL, such as organisationUnits.
     * @param  arrayName    the name of the JSON array in the response that holds the items, such as organisationUnits.
     * @param  paging       whether to fetch the collection one page at a time, with the page size of DHIS2, requesting
     *                      the next page when the iterator reaches the end of the current one. By default the whole
     *                      collection is fetched in one request with paging=false.
     * @param  fields       the fields to return, in the DHIS2 field filter syntax of the fields query parameter, such
     *                      as id,name or :all. DHIS2 returns its default fields when not set.
     * @param  filter       the object filters, each in the DHIS2 syntax property:operator:value of the filter query
     *                      parameter, such as phoneNumber:!null. Each filter is sent as its own filter parameter.
     * @param  rootJunction how DHIS2 combines several filters: AND to match all of them, OR to match any of them. When
     *                      not set, DHIS2 uses AND.
     * @param  queryParams  extra query parameters to add to the request URL. Each value is a String, or a List of
     *                      String to repeat the parameter with each value.
     * @return              an Iterator of the items, each a Map of the JSON fields of the item
     */
    public Iterator<Dhis2Resource> collection(
            String path, String arrayName, Boolean paging, String fields, List<String> filter,
            RootJunctionEnum rootJunction,
            Map<String, Object> queryParams) {
        GetOperation getOperation = newGetOperation(path, fields, filter, rootJunction, queryParams);

        IterableDhis2Response iteratorDhis2Response;
        if (paging != null && paging) {
            iteratorDhis2Response = getOperation.withPaging().transfer();
        } else {
            iteratorDhis2Response = getOperation.withoutPaging().transfer();
        }

        return iteratorDhis2Response.returnAs(Dhis2Resource.class, arrayName).iterator();
    }

}
