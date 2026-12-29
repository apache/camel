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
package org.apache.camel.telemetry.decorators;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.InterceptSendToEndpoint;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurerGetter;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.telemetry.SemanticConvention;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.SpanDecorator;
import org.apache.camel.telemetry.StableConventionsSpan;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The tags that the decorators of the databases write, in their order: with the default names, and with those of the
 * stable database conventions.
 */
public class StableDatabaseTagsTest {

    private static final String SQL = "select * from customer where name = 'Jane'";

    private final Exchange exchange = new DefaultExchange(new DefaultCamelContext());

    @Test
    public void testJdbc() {
        exchange.getIn().setBody(SQL);
        Endpoint endpoint = endpoint("jdbc://dataSource", Map.of());

        assertDefaultTags(new JdbcSpanDecorator(), endpoint, "db.system=sql", "db.statement=" + SQL);
        assertStableTags(new JdbcSpanDecorator(), endpoint, "db.system.name=other_sql");
    }

    @Test
    public void testSql() {
        exchange.getIn().setHeader(SqlSpanDecorator.CAMEL_SQL_QUERY, SQL);
        Endpoint endpoint = endpoint("sql://select 1", Map.of("allowQueryFromHeader", true));

        assertDefaultTags(new SqlSpanDecorator(), endpoint, "db.system=sql", "db.statement=" + SQL);
        assertStableTags(new SqlSpanDecorator(), endpoint, "db.system.name=other_sql");
    }

    @Test
    public void testCassandra() {
        Endpoint endpoint = endpoint("cql://host1,host2:9042/shop?cql=select", Map.of());

        assertDefaultTags(new CqlSpanDecorator(), endpoint, "db.system=cassandra", "db.name=shop", "db.statement=select");
        assertStableTags(new CqlSpanDecorator(), endpoint, "db.system.name=cassandra", "db.namespace=shop");

        exchange.getIn().setHeader(CqlSpanDecorator.CAMEL_CQL_QUERY, SQL);
        assertDefaultTags(new CqlSpanDecorator(), endpoint, "db.system=cassandra", "db.name=shop", "db.statement=" + SQL);
        assertStableTags(new CqlSpanDecorator(), endpoint, "db.system.name=cassandra", "db.namespace=shop");
    }

    @Test
    public void testCassandraWithQuotedKeyspace() {
        Endpoint endpoint = endpoint("cql://host1/%22Shop%22", Map.of());

        assertDefaultTags(new CqlSpanDecorator(), endpoint, "db.system=cassandra", "db.name=\"Shop\"");
        assertStableTags(new CqlSpanDecorator(), endpoint, "db.system.name=cassandra", "db.namespace=\"Shop\"");
    }

    @Test
    public void testCassandraWithoutKnownKeyspace() {
        for (String uri : List.of("cql://host1", "cql://host1/", "cql://bean:session/shop", "cql://bean:session",
                "cql://host1/shop?session=#session", "cql://host1/shop?cql=select&Session=#session")) {
            assertStableTags(new CqlSpanDecorator(), endpoint(uri, Map.of()), "db.system.name=cassandra");
        }
    }

    @Test
    public void testMongoDb() {
        exchange.getIn().setHeader(MongoDBSpanDecorator.DATABASE, "other");
        exchange.getIn().setHeader(MongoDBSpanDecorator.COLLECTION, "others");
        Endpoint endpoint = endpoint("mongodb://bean?database=shop", Map.of("database", "shop", "collection", "orders"));

        assertDefaultTags(new MongoDBSpanDecorator(), endpoint, "db.system=mongodb", "db.name=shop",
                "db.statement={database=shop}");
        // the headers are only used with the dynamicity option
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop",
                "db.collection.name=orders");
    }

    @Test
    public void testMongoDbWithDynamicity() {
        Endpoint endpoint = endpoint("mongodb://bean?database=shop",
                Map.of("database", "shop", "collection", "orders", "dynamicity", true));
        exchange.getIn().setHeader(MongoDBSpanDecorator.COLLECTION, "others");

        assertDefaultTags(new MongoDBSpanDecorator(), endpoint, "db.system=mongodb", "db.name=shop",
                "db.statement={database=shop}");
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop",
                "db.collection.name=others");

        exchange.getIn().setHeader(MongoDBSpanDecorator.DATABASE, "other");
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=other",
                "db.collection.name=others");
    }

    @Test
    public void testMongoDbOperationOfTheDatabase() {
        Endpoint endpoint = endpoint("mongodb://bean",
                Map.of("database", "shop", "collection", "orders", "operation", "getDbStats"));
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop");

        exchange.getIn().setHeader(MongoDBSpanDecorator.OPERATION_HEADER, "findAll");
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop",
                "db.collection.name=orders");

        exchange.getIn().setHeader(MongoDBSpanDecorator.OPERATION_HEADER, "command");
        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop");
    }

    @Test
    public void testElasticsearch() {
        Endpoint endpoint = endpoint("elasticsearch://local?indexName=orders", Map.of("indexName", "orders"));

        // an index is not a namespace, and the name of the cluster in the URI can be any name
        assertDefaultTags(new ElasticsearchSpanDecorator(), endpoint, "db.system=elasticsearch", "db.name=orders");
        assertStableTags(new ElasticsearchSpanDecorator(), endpoint, "db.system.name=elasticsearch",
                "db.collection.name=orders");

        exchange.getIn().setHeader(ElasticsearchSpanDecorator.PARAM_INDEX_NAME, "others");
        assertDefaultTags(new ElasticsearchSpanDecorator(), endpoint, "db.system=elasticsearch", "db.name=orders");
        assertStableTags(new ElasticsearchSpanDecorator(), endpoint, "db.system.name=elasticsearch",
                "db.collection.name=others");
    }

    @Test
    public void testElasticsearchWithoutIndex() {
        Endpoint endpoint = endpoint("elasticsearch://local", Map.of());

        assertDefaultTags(new ElasticsearchSpanDecorator(), endpoint, "db.system=elasticsearch");
        assertStableTags(new ElasticsearchSpanDecorator(), endpoint, "db.system.name=elasticsearch");

        endpoint = endpoint("elasticsearch://local", Map.of("indexName", "orders", "operation", "Search"));
        for (String operation : List.of("Ping", "MultiSearch")) {
            exchange.getIn().setHeader(ElasticsearchSpanDecorator.PARAM_OPERATION, operation);
            assertStableTags(new ElasticsearchSpanDecorator(), endpoint, "db.system.name=elasticsearch");
        }

        // the producer does not take the option then
        exchange.getIn().removeHeader(ElasticsearchSpanDecorator.PARAM_OPERATION);
        exchange.getIn().setHeader(ElasticsearchSpanDecorator.PARAM_INDEX_NAME, "");
        assertStableTags(new ElasticsearchSpanDecorator(), endpoint, "db.system.name=elasticsearch");
    }

    @Test
    public void testDynamoDb() {
        Endpoint endpoint = endpoint("aws2-ddb://orders", Map.of("operation", "PutItem"));

        assertDefaultTags(new AwsDdbSpanDecorator(), endpoint, "db.system=dynamodb");
        assertStableTags(new AwsDdbSpanDecorator(), endpoint, "db.system.name=aws.dynamodb", "db.collection.name=orders");

        exchange.getIn().setHeader(AwsDdbSpanDecorator.TABLE_NAME, "others");
        exchange.getIn().setHeader(AwsDdbSpanDecorator.OPERATION, "GetItem");
        assertDefaultTags(new AwsDdbSpanDecorator(), endpoint, "db.system=dynamodb", "tableName=others", "db.name=others",
                "operation=GetItem");
        assertStableTags(new AwsDdbSpanDecorator(), endpoint, "db.system.name=aws.dynamodb", "tableName=others",
                "operation=GetItem", "db.collection.name=others");
    }

    @Test
    public void testDynamoDbOperationInAnotherCase() {
        exchange.getIn().setHeader(AwsDdbSpanDecorator.OPERATION, " getItem");

        assertStableTags(new AwsDdbSpanDecorator(), endpoint("aws2-ddb://orders", Map.of()),
                "db.system.name=aws.dynamodb", "operation= getItem", "db.collection.name=orders");
    }

    @Test
    public void testDynamoDbWithTablesOfTheRequest() {
        Endpoint endpoint = endpoint("aws2-ddb://orders", Map.of("operation", "BatchGetItems"));

        assertStableTags(new AwsDdbSpanDecorator(), endpoint, "db.system.name=aws.dynamodb");
    }

    @Test
    public void testTimestream() {
        Endpoint endpoint = endpoint("aws2-timestream://write", Map.of());
        exchange.getIn().setHeader(AwsTimestreamSpanDecorator.OPERATION, "writeRecords");
        exchange.getIn().setHeader(AwsTimestreamSpanDecorator.DATABASE_NAME, "shop");
        exchange.getIn().setHeader(AwsTimestreamSpanDecorator.TABLE_NAME, "orders");

        assertDefaultTags(new AwsTimestreamSpanDecorator(), endpoint, "db.system=timestream", "operation=writeRecords",
                "databaseName=shop", "db.name=shop", "tableName=orders");
        assertStableTags(new AwsTimestreamSpanDecorator(), endpoint, "db.system.name=aws.timestream",
                "operation=writeRecords", "databaseName=shop", "tableName=orders", "db.namespace=shop",
                "db.collection.name=orders");
    }

    @Test
    public void testTimestreamOperations() {
        exchange.getIn().setHeader(AwsTimestreamSpanDecorator.DATABASE_NAME, "shop");
        exchange.getIn().setHeader(AwsTimestreamSpanDecorator.TABLE_NAME, "orders");

        assertStableTags(new AwsTimestreamSpanDecorator(),
                endpoint("aws2-timestream://write", Map.of("operation", "listTables")),
                "db.system.name=aws.timestream", "databaseName=shop", "tableName=orders", "db.namespace=shop");
        assertStableTags(new AwsTimestreamSpanDecorator(),
                endpoint("aws2-timestream://query", Map.of("operation", "createScheduledQuery")),
                "db.system.name=aws.timestream", "databaseName=shop", "tableName=orders", "db.namespace=shop",
                "db.collection.name=orders");
        assertStableTags(new AwsTimestreamSpanDecorator(),
                endpoint("aws2-timestream://write", Map.of("operation", "createBatchLoadTask")),
                "db.system.name=aws.timestream", "databaseName=shop", "tableName=orders");
        assertStableTags(new AwsTimestreamSpanDecorator(),
                endpoint("aws2-timestream://write", Map.of("operation", "writeRecords", "pojoRequest", true)),
                "db.system.name=aws.timestream", "databaseName=shop", "tableName=orders");
    }

    @Test
    public void testRedshiftData() {
        Endpoint endpoint = endpoint("aws2-redshift-data://test", Map.of());
        exchange.getIn().setHeader(AwsRedshiftDataSpanDecorator.OPERATION, "executeStatement");
        exchange.getIn().setHeader(AwsRedshiftDataSpanDecorator.CLUSTER_IDENTIFIER, "main");
        exchange.getIn().setHeader(AwsRedshiftDataSpanDecorator.DATABASE, "shop");
        exchange.getIn().setHeader(AwsRedshiftDataSpanDecorator.STATEMENT_NAME, "daily");

        assertDefaultTags(new AwsRedshiftDataSpanDecorator(), endpoint, "db.system=redshift", "operation=executeStatement",
                "clusterIdentifier=main", "database=shop", "db.name=shop", "statementName=daily");
        assertStableTags(new AwsRedshiftDataSpanDecorator(), endpoint, "db.system.name=aws.redshift",
                "operation=executeStatement", "clusterIdentifier=main", "database=shop", "statementName=daily",
                "db.namespace=shop");
    }

    @Test
    public void testRedshiftDataOperationWithoutTheDatabase() {
        exchange.getIn().setHeader(AwsRedshiftDataSpanDecorator.DATABASE, "shop");

        assertStableTags(new AwsRedshiftDataSpanDecorator(),
                endpoint("aws2-redshift-data://test", Map.of("operation", "getStatementResult")),
                "db.system.name=aws.redshift", "database=shop");
        assertStableTags(new AwsRedshiftDataSpanDecorator(),
                endpoint("aws2-redshift-data://test", Map.of("operation", "executeStatement", "pojoRequest", true)),
                "db.system.name=aws.redshift", "database=shop");
    }

    @Test
    public void testAthena() {
        Endpoint endpoint = endpoint("aws2-athena://test",
                Map.of("database", "shop", "operation", "startQueryExecution"));

        assertDefaultTags(new AwsAthenaSpanDecorator(), endpoint, "db.system=athena");
        assertStableTags(new AwsAthenaSpanDecorator(), endpoint, "db.system.name=aws.athena", "db.namespace=shop");

        exchange.getIn().setHeader(AwsAthenaSpanDecorator.OPERATION, "startQueryExecution");
        exchange.getIn().setHeader(AwsAthenaSpanDecorator.DATABASE, "other");
        exchange.getIn().setHeader(AwsAthenaSpanDecorator.WORK_GROUP, "primary");
        assertDefaultTags(new AwsAthenaSpanDecorator(), endpoint, "db.system=athena", "operation=startQueryExecution",
                "database=other", "db.name=other", "workGroup=primary");
        assertStableTags(new AwsAthenaSpanDecorator(), endpoint, "db.system.name=aws.athena",
                "operation=startQueryExecution", "database=other", "workGroup=primary", "db.namespace=other");

        exchange.getIn().removeHeader(AwsAthenaSpanDecorator.WORK_GROUP);
        exchange.getIn().setHeader(AwsAthenaSpanDecorator.DATABASE, "");
        assertStableTags(new AwsAthenaSpanDecorator(), endpoint, "db.system.name=aws.athena",
                "operation=startQueryExecution", "database=", "db.namespace=shop");

        exchange.getIn().setHeader(AwsAthenaSpanDecorator.OPERATION, "getQueryResults");
        assertStableTags(new AwsAthenaSpanDecorator(), endpoint, "db.system.name=aws.athena",
                "operation=getQueryResults", "database=");
    }

    @Test
    public void testInterceptedEndpoint() {
        Endpoint original = endpoint("mongodb://bean", Map.of("database", "shop", "collection", "orders"));
        InterceptSendToEndpoint endpoint = Mockito.mock(InterceptSendToEndpoint.class);
        Mockito.when(endpoint.getEndpointUri()).thenReturn("mongodb://bean");
        Mockito.when(endpoint.getOriginalEndpoint()).thenReturn(original);

        assertStableTags(new MongoDBSpanDecorator(), endpoint, "db.system.name=mongodb", "db.namespace=shop",
                "db.collection.name=orders");
    }

    /**
     * The tags without an area and when only the HTTP conventions are stable.
     */
    private void assertDefaultTags(SpanDecorator decorator, Endpoint endpoint, String... tags) {
        assertEquals(List.of(tags), tagsOfDecorator(decorator, endpoint, Set.of()));
        assertEquals(List.of(tags), tagsOfDecorator(decorator, endpoint, Set.of(SemanticConvention.HTTP)));
    }

    private void assertStableTags(SpanDecorator decorator, Endpoint endpoint, String... tags) {
        assertEquals(List.of(tags), tagsOfDecorator(decorator, endpoint, Set.of(SemanticConvention.DATABASE)));
        assertEquals(List.of(tags),
                tagsOfDecorator(decorator, endpoint, Set.of(SemanticConvention.HTTP, SemanticConvention.DATABASE)));
    }

    /**
     * The tags that the decorator writes in addition to those of all endpoints, which are the same with all areas.
     */
    private List<String> tagsOfDecorator(SpanDecorator decorator, Endpoint endpoint, Set<SemanticConvention> areas) {
        List<String> common = tags(new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        }, endpoint, Set.of());
        List<String> tags = tags(decorator, endpoint, areas);

        assertEquals(common, tags.subList(0, common.size()));
        return tags.subList(common.size(), tags.size());
    }

    private List<String> tags(SpanDecorator decorator, Endpoint endpoint, Set<SemanticConvention> areas) {
        List<String> tags = new ArrayList<>();
        Span span = new MockSpanAdapter() {
            @Override
            public void setTag(String key, String value) {
                tags.add(key + "=" + value);
            }
        };
        decorator.beforeTracingEvent(areas.isEmpty() ? span : new StableConventionsSpan(span, "INTERNAL", areas), exchange,
                endpoint);
        return tags;
    }

    private static Endpoint endpoint(String uri, Map<String, Object> options) {
        PropertyConfigurer configurer = Mockito.mock(PropertyConfigurer.class,
                Mockito.withSettings().extraInterfaces(PropertyConfigurerGetter.class));
        Component component = Mockito.mock(Component.class);
        Mockito.when(component.getEndpointPropertyConfigurer()).thenReturn(configurer);
        DefaultEndpoint endpoint = Mockito.mock(DefaultEndpoint.class);
        Mockito.when(endpoint.getEndpointUri()).thenReturn(uri);
        Mockito.when(endpoint.getComponent()).thenReturn(component);
        options.forEach((name, value) -> Mockito
                .when(((PropertyConfigurerGetter) configurer).getOptionValue(endpoint, name, true)).thenReturn(value));
        return endpoint;
    }

}
