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
package org.apache.camel.component.aws2.timestream;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.aws2.timestream.query.AmazonTimestreamQueryClientMock;
import org.apache.camel.component.aws2.timestream.write.AmazonTimestreamWriteClientMock;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.timestreamquery.model.ListScheduledQueriesRequest;
import software.amazon.awssdk.services.timestreamquery.model.ListScheduledQueriesResponse;
import software.amazon.awssdk.services.timestreamwrite.model.ListBatchLoadTasksRequest;
import software.amazon.awssdk.services.timestreamwrite.model.ListBatchLoadTasksResponse;
import software.amazon.awssdk.services.timestreamwrite.model.ListDatabasesRequest;
import software.amazon.awssdk.services.timestreamwrite.model.ListDatabasesResponse;
import software.amazon.awssdk.services.timestreamwrite.model.ListTablesRequest;
import software.amazon.awssdk.services.timestreamwrite.model.ListTablesResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The list operations read the page of the CamelAwsTimestreamNextToken header and set the token of the next page, or
 * remove the header after the last page.
 */
public class Timestream2ListPagingTest extends CamelTestSupport {

    private final List<String> tokens = new ArrayList<>();

    /**
     * Two pages of each list operation: the first page has the next token "p2", the second page has none.
     */
    @BindToRegistry("awsTimestreamWriteClient")
    AmazonTimestreamWriteClientMock writeClientMock = new AmazonTimestreamWriteClientMock() {
        @Override
        public ListDatabasesResponse listDatabases(ListDatabasesRequest request) {
            tokens.add(request.nextToken());
            return ListDatabasesResponse.builder().nextToken(next(request.nextToken())).build();
        }

        @Override
        public ListTablesResponse listTables(ListTablesRequest request) {
            tokens.add(request.nextToken());
            return ListTablesResponse.builder().nextToken(next(request.nextToken())).build();
        }

        @Override
        public ListBatchLoadTasksResponse listBatchLoadTasks(ListBatchLoadTasksRequest request) {
            tokens.add(request.nextToken());
            return ListBatchLoadTasksResponse.builder().nextToken(next(request.nextToken())).build();
        }
    };

    @BindToRegistry("awsTimestreamQueryClient")
    AmazonTimestreamQueryClientMock queryClientMock = new AmazonTimestreamQueryClientMock() {
        @Override
        public ListScheduledQueriesResponse listScheduledQueries(ListScheduledQueriesRequest request) {
            tokens.add(request.nextToken());
            return ListScheduledQueriesResponse.builder().nextToken(next(request.nextToken())).build();
        }
    };

    private static String next(String token) {
        return token == null ? "p2" : null;
    }

    @Test
    public void listDatabasesPages() {
        assertPaging("direct:write", Timestream2Operations.listDatabases);
    }

    @Test
    public void listTablesPages() {
        assertPaging("direct:write", Timestream2Operations.listTables);
    }

    @Test
    public void listBatchLoadTasksPages() {
        assertPaging("direct:write", Timestream2Operations.listBatchLoadTasks);
    }

    @Test
    public void listScheduledQueriesPages() {
        assertPaging("direct:query", Timestream2Operations.listScheduledQueries);
    }

    private void assertPaging(String uri, Timestream2Operations operation) {
        Exchange first = template.request(uri, e -> e.getIn().setHeader(Timestream2Constants.OPERATION, operation));
        assertThat(first.getException()).isNull();
        assertThat(first.getMessage().getHeader(Timestream2Constants.NEXT_TOKEN)).isEqualTo("p2");

        Exchange second = template.request(uri, e -> {
            e.getIn().setHeader(Timestream2Constants.OPERATION, operation);
            e.getIn().setHeader(Timestream2Constants.NEXT_TOKEN, "p2");
        });
        assertThat(second.getException()).isNull();
        assertThat(second.getMessage().getHeaders()).doesNotContainKey(Timestream2Constants.NEXT_TOKEN);

        assertThat(tokens).containsExactly(null, "p2");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // no operation option: the CamelAwsTimestreamOperation header gives it
                from("direct:write")
                        .to("aws2-timestream://write:test?awsTimestreamWriteClient=#awsTimestreamWriteClient");
                from("direct:query")
                        .to("aws2-timestream://query:test?awsTimestreamQueryClient=#awsTimestreamQueryClient");
            }
        };
    }
}
