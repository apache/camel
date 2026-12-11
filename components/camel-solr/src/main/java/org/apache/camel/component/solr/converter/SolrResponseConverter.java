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
package org.apache.camel.component.solr.converter;

import java.lang.reflect.InvocationTargetException;
import java.util.Map;

import org.apache.camel.Converter;
import org.apache.camel.Exchange;
import org.apache.camel.component.solr.SolrUtils;
import org.apache.solr.client.solrj.SolrResponse;
import org.apache.solr.client.solrj.response.HealthCheckResponse;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.response.SolrPingResponse;
import org.apache.solr.client.solrj.response.SolrResponseBase;
import org.apache.solr.common.util.NamedList;

@Converter(generateLoader = true)
@SuppressWarnings("unchecked")
public final class SolrResponseConverter {

    private SolrResponseConverter() {
    }

    @Converter
    public static Map<String, Object> createSolrResponseMap(Object body, Exchange exchange) {
        // only a solr response can be converted, as this converter is used for any conversion to a Map
        SolrResponse solrResponse = createSolrResponse(body, exchange);
        if (solrResponse == null) {
            return null;
        }
        return SolrUtils.parseAsFlatMap(SolrUtils.parseAsMap(solrResponse));
    }

    @Converter
    public static SolrResponse createSolrResponse(Object body, Exchange exchange) {
        if (body instanceof SolrResponse solrResponse) {
            return solrResponse;
        }
        return createSolrResponse(body, SolrResponseBase.class);
    }

    /**
     * @deprecated SolrPingResponse is deprecated in SolrJ 10.1, use {@link HealthCheckResponse}.
     */
    @Deprecated
    @Converter
    public static SolrPingResponse createSolrPingResponse(Object body, Exchange exchange) {
        return createSolrResponse(body, SolrPingResponse.class);
    }

    @Converter
    public static HealthCheckResponse createHealthCheckResponse(Object body, Exchange exchange) {
        return createSolrResponse(body, HealthCheckResponse.class);
    }

    @Converter
    public static QueryResponse createQueryResponse(Object body, Exchange exchange) {
        return createSolrResponse(body, QueryResponse.class);
    }

    private static <T extends SolrResponse> T createSolrResponse(Object body, Class<T> type) {
        if (body instanceof NamedList<?> namedList) {
            T t;
            try {
                t = type.getDeclaredConstructor().newInstance();
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
                throw new RuntimeException(e);
            }
            t.setResponse((NamedList<Object>) namedList);
            return t;
        }
        return null;
    }

}
