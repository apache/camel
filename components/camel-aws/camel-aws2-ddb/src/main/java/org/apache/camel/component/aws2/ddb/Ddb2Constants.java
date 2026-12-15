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
package org.apache.camel.component.aws2.ddb;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS DynamoDB component
 */
public interface Ddb2Constants {
    /**
     * The attributes that the operation returned, as a map of attribute name to AttributeValue. For GetItem, the
     * attributes of the item, or an empty map when no item has the key. For PutItem, UpdateItem and DeleteItem, the
     * attributes that CamelAwsDdbReturnValues asks for, or an empty map when that header is not set.
     */
    @Metadata(label = "DeleteItem GetItem PutItem UpdateItem",
              description = "The attributes that the operation returned, as a map of attribute name to AttributeValue. For "
                            + "GetItem, the attributes of the item, or an empty map when no item has the key. For PutItem, "
                            + "UpdateItem and DeleteItem, the attributes that CamelAwsDdbReturnValues asks for, or an empty "
                            + "map when that header is not set.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String ATTRIBUTES = "CamelAwsDdbAttributes";
    /**
     * The names of the attributes that GetItem, Query and Scan read (the legacy AttributesToGet parameter). If not set,
     * all attributes are read. DynamoDB rejects it in a request that also has an expression, such as
     * CamelAwsDdbProjectExpression.
     */
    @Metadata(description = "The names of the attributes that GetItem, Query and Scan read (the legacy AttributesToGet "
                            + "parameter). If not set, all attributes are read. DynamoDB rejects it in a request that also has "
                            + "an expression, such as CamelAwsDdbProjectExpression.",
              javaType = "Collection<String>")
    String ATTRIBUTE_NAMES = "CamelAwsDdbAttributeNames";
    /**
     * The items that BatchGetItems reads: a map of table name to the KeysAndAttributes with the primary keys of the
     * items of that table.
     */
    @Metadata(description = "The items that BatchGetItems reads: a map of table name to the KeysAndAttributes with the "
                            + "primary keys of the items of that table.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.KeysAndAttributes>")
    String BATCH_ITEMS = "CamelAwsDdbBatchItems";
    /**
     * The items that BatchGetItems read: a map of table name to the list of items of that table, each a map of
     * attribute name to AttributeValue.
     */
    @Metadata(label = "BatchGetItems",
              description = "The items that BatchGetItems read: a map of table name to the list of items of that table, each "
                            + "a map of attribute name to AttributeValue.",
              javaType = "Map<String, List<Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>>>")
    String BATCH_RESPONSE = "CamelAwsDdbBatchResponse";
    /**
     * Whether GetItem, Query, Scan and ExecuteStatement use a strongly consistent read (true) or an eventually
     * consistent read (false). It replaces the consistentRead option.
     */
    @Metadata(description = "Whether GetItem, Query, Scan and ExecuteStatement use a strongly consistent read (true) or an "
                            + "eventually consistent read (false). It replaces the consistentRead option.",
              javaType = "Boolean")
    String CONSISTENT_READ = "CamelAwsDdbConsistentRead";
    /**
     * The capacity the operation consumed: its capacityUnits are the total Capacity Units of the table and its indexes
     * used by the operation.
     */
    @Metadata(label = "Query Scan",
              description = "The capacity the operation consumed: its capacityUnits are the total Capacity Units of the table\n"
                            + "and its indexes used by the operation.",
              javaType = "software.amazon.awssdk.services.dynamodb.model.ConsumedCapacity")
    String CONSUMED_CAPACITY = "CamelAwsDdbConsumedCapacity";
    /**
     * Number of items in the response.
     */
    @Metadata(label = "Query Scan", description = "Number of items in the response.", javaType = "Integer")
    String COUNT = "CamelAwsDdbCount";
    /**
     * The date and time when the table was created.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable", description = "The date and time when the table was created.",
              javaType = "java.time.Instant")
    String CREATION_DATE = "CamelAwsDdbCreationDate";
    // Removed from DynamoDB v1 to v2
    // @Metadata(description = "If set to true, Amazon DynamoDB returns a total number of items that\n" +
    //     "match the query parameters, instead of a list of the matching items and\n" +
    //     "their attributes.", javaType = "Boolean")
    // String EXACT_COUNT = "CamelAwsDdbExactCount";
    // Removed from DynamoDB v1 to v2
    // @Metadata(description = "Value of the hash component of the composite primary key.", javaType = "software.amazon.awssdk.services.dynamodb.model.AttributeValue")
    // String HASH_KEY_VALUE = "CamelAwsDdbHashKeyValue";
    // Added INDEX_NAME for querying secondary indexes
    /**
     * The name of a local or global secondary index of the table that Query or Scan reads instead of the table.
     */
    @Metadata(description = "The name of a local or global secondary index of the table that Query or Scan reads instead of "
                            + "the table.",
              javaType = "String")
    String INDEX_NAME = "CamelAwsDdbIndexName";
    /**
     * The item that PutItem writes, as a map of attribute name to AttributeValue, which must include the attributes of
     * the primary key. It replaces an item with the same primary key.
     */
    @Metadata(description = "The item that PutItem writes, as a map of attribute name to AttributeValue, which must include "
                            + "the attributes of the primary key. It replaces an item with the same primary key.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String ITEM = "CamelAwsDdbItem";
    /**
     * The items that Query or Scan read, each a map of attribute name to AttributeValue.
     */
    @Metadata(label = "Query Scan",
              description = "The items that Query or Scan read, each a map of attribute name to AttributeValue.",
              javaType = "List<Map<String,software.amazon.awssdk.services.dynamodb.model.AttributeValue>>")
    String ITEMS = "CamelAwsDdbItems";
    /**
     * The number of items in the table, which DynamoDB updates about every six hours.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable",
              description = "The number of items in the table, which DynamoDB updates about every six hours.",
              javaType = "Long")
    String ITEM_COUNT = "CamelAwsDdbTableItemCount";
    String ITEM_NAME = "CamelAwsDdbItemName";
    String MESSAGE_ID = "CamelAwsDdbMessageId";
    /**
     * ExecuteStatement reads it as the token of the page to read, and sets it to the token of the next page (null on
     * the last page). A loop can page through a statement with it; remove it before running another statement, as that
     * statement would read this page of the earlier one.
     */
    @Metadata(label = "ExecuteStatement",
              description = "ExecuteStatement reads it as the token of the page to read, and sets it to the token of the next\n"
                            + "page (null on the last page). A loop can page through a statement with it; remove it before\n"
                            + "running another statement, as that statement would read this page of the earlier one.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsDdbNextToken";
    /**
     * The primary key of the item that GetItem, UpdateItem or DeleteItem works on, as a map of attribute name to
     * AttributeValue with all attributes of the primary key.
     */
    @Metadata(description = "The primary key of the item that GetItem, UpdateItem or DeleteItem works on, as a map of "
                            + "attribute name to AttributeValue with all attributes of the primary key.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String KEY = "CamelAwsDdbKey";
    // Added from DynamoDB v1 to v2
    /**
     * The conditions on the key attributes that select the items that Query reads, as a map of attribute name to
     * Condition (the legacy KeyConditions parameter). Query requires a condition on the partition key. DynamoDB rejects
     * it in a request that also has an expression, such as CamelAwsDdbFilterExpression or CamelAwsDdbProjectExpression.
     */
    @Metadata(description = "The conditions on the key attributes that select the items that Query reads, as a map of "
                            + "attribute name to Condition (the legacy KeyConditions parameter). Query requires a condition on "
                            + "the partition key. DynamoDB rejects it in a request that also has an expression, such as "
                            + "CamelAwsDdbFilterExpression or CamelAwsDdbProjectExpression.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.Condition>")
    String KEY_CONDITIONS = "CamelAwsDdbKeyConditions";
    /**
     * The key schema of the table: the KeySchemaElement of the partition key, and of the sort key if the table has one.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable",
              description = "The key schema of the table: the KeySchemaElement of the partition key, and of the sort key if "
                            + "the table has one.",
              javaType = "List<software.amazon.awssdk.services.dynamodb.model.KeySchemaElement>")
    String KEY_SCHEMA = "CamelAwsDdbKeySchema";
    /**
     * The primary key of the last item that Query or Scan read, or null when there are no more items to read. Set it as
     * CamelAwsDdbStartKey to read the next page.
     */
    @Metadata(label = "Query Scan",
              description = "The primary key of the last item that Query or Scan read, or null when there are no more items "
                            + "to read. Set it as CamelAwsDdbStartKey to read the next page.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String LAST_EVALUATED_KEY = "CamelAwsDdbLastEvaluatedKey";
    /**
     * Whether Query or Scan stopped before reading all items, because of the limit of CamelAwsDdbLimit or of the 1 MB
     * size of a response. If true, set CamelAwsDdbLastEvaluatedKey as CamelAwsDdbStartKey to read the next page.
     */
    @Metadata(label = "Query Scan",
              description = "Whether Query or Scan stopped before reading all items, because of the limit of "
                            + "CamelAwsDdbLimit or of the 1 MB size of a response. If true, set CamelAwsDdbLastEvaluatedKey as "
                            + "CamelAwsDdbStartKey to read the next page.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsDdbIsTruncated";
    /**
     * The maximum number of items that Query or Scan reads (Limit), before the filter is applied, so fewer items can be
     * returned. DynamoDB also stops at 1 MB of data, with or without this header.
     */
    @Metadata(description = "The maximum number of items that Query or Scan reads (Limit), before the filter is applied, so "
                            + "fewer items can be returned. DynamoDB also stops at 1 MB of data, with or without this header.",
              javaType = "Integer")
    String LIMIT = "CamelAwsDdbLimit";
    /**
     * The operation to perform. It replaces the operation option.
     */
    @Metadata(description = "The operation to perform. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.ddb.Ddb2Operations")
    String OPERATION = "CamelAwsDdbOperation";
    /**
     * The provisioned throughput of the table: its read and write capacity units, and the times of their last increase
     * and decrease.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable",
              description = "The provisioned throughput of the table: its read and write capacity units, and the times of "
                            + "their last increase and decrease.",
              javaType = "software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughputDescription")
    String PROVISIONED_THROUGHPUT = "CamelAwsDdbProvisionedThroughput";
    /**
     * ReadCapacityUnits property of this table. UpdateTable reads it as the read capacity to set, and DescribeTable
     * sets it to the read capacity of the table: remove it before an UpdateTable that follows a DescribeTable, or the
     * UpdateTable sets the capacity the DescribeTable read instead of the readCapacity option.
     */
    @Metadata(label = "UpdateTable DescribeTable",
              description = "ReadCapacityUnits property of this table. UpdateTable reads it as the read capacity to set, and\n"
                            + "DescribeTable sets it to the read capacity of the table: remove it before an UpdateTable that\n"
                            + "follows a DescribeTable, or the UpdateTable sets the capacity the DescribeTable read instead\n"
                            + "of the readCapacity option.",
              javaType = "Long")
    String READ_CAPACITY = "CamelAwsDdbReadCapacity";
    /**
     * The attributes that PutItem, UpdateItem or DeleteItem return in CamelAwsDdbAttributes (ReturnValues): NONE,
     * ALL_OLD, UPDATED_OLD, ALL_NEW or UPDATED_NEW. PutItem and DeleteItem accept only NONE and ALL_OLD. If not set, no
     * attributes are returned.
     */
    @Metadata(description = "The attributes that PutItem, UpdateItem or DeleteItem return in CamelAwsDdbAttributes "
                            + "(ReturnValues): NONE, ALL_OLD, UPDATED_OLD, ALL_NEW or UPDATED_NEW. PutItem and DeleteItem "
                            + "accept only NONE and ALL_OLD. If not set, no attributes are returned.",
              javaType = "String")
    String RETURN_VALUES = "CamelAwsDdbReturnValues";
    /**
     * The number of items that Scan read, before the filter was applied. It differs from CamelAwsDdbCount when a filter
     * is set.
     */
    @Metadata(label = "Scan",
              description = "The number of items that Scan read, before the filter was applied. It differs from "
                            + "CamelAwsDdbCount when a filter is set.",
              javaType = "Integer")
    String SCANNED_COUNT = "CamelAwsDdbScannedCount";
    /**
     * Whether Query reads the items in ascending order of the sort key (true) or in descending order (false). If not
     * set, DynamoDB reads them in ascending order.
     */
    @Metadata(description = "Whether Query reads the items in ascending order of the sort key (true) or in descending order "
                            + "(false). If not set, DynamoDB reads them in ascending order.",
              javaType = "Boolean")
    String SCAN_INDEX_FORWARD = "CamelAwsDdbScanIndexForward";
    // Removed from DynamoDB v1 to v2
    // @Metadata(description = "A container for the attribute values and comparison operators to use for\n" +
    //    "the query.", javaType = "software.amazon.awssdk.services.dynamodb.model.Condition")
    // String SCAN_RANGE_KEY_CONDITION = "CamelAwsDdbScanRangeKeyCondition";
    /**
     * The conditions that the items that Scan reads must meet to be returned, as a map of attribute name to Condition
     * (the legacy ScanFilter parameter). DynamoDB rejects it in a request that also has an expression, such as
     * CamelAwsDdbFilterExpression.
     */
    @Metadata(description = "The conditions that the items that Scan reads must meet to be returned, as a map of attribute "
                            + "name to Condition (the legacy ScanFilter parameter). DynamoDB rejects it in a request that also "
                            + "has an expression, such as CamelAwsDdbFilterExpression.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.Condition>")
    String SCAN_FILTER = "CamelAwsDdbScanFilter";
    /**
     * The primary key of the item after which Query or Scan starts reading (ExclusiveStartKey): the
     * CamelAwsDdbLastEvaluatedKey of the page before.
     */
    @Metadata(description = "The primary key of the item after which Query or Scan starts reading (ExclusiveStartKey): the "
                            + "CamelAwsDdbLastEvaluatedKey of the page before.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String START_KEY = "CamelAwsDdbStartKey";
    /**
     * The name of the table that the operation works on, instead of the table of the endpoint. The batch, transaction
     * and PartiQL operations do not use it.
     */
    @Metadata(description = "The name of the table that the operation works on, instead of the table of the endpoint. The "
                            + "batch, transaction and PartiQL operations do not use it.",
              javaType = "String")
    String TABLE_NAME = "CamelAwsDdbTableName";
    /**
     * The size of the table in bytes, which DynamoDB updates about every six hours.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable",
              description = "The size of the table in bytes, which DynamoDB updates about every six hours.", javaType = "Long")
    String TABLE_SIZE = "CamelAwsDdbTableSize";
    /**
     * The status of the table, such as CREATING, UPDATING, DELETING or ACTIVE.
     */
    @Metadata(label = "DeleteTable DescribeTable UpdateTable",
              description = "The status of the table, such as CREATING, UPDATING, DELETING or ACTIVE.",
              javaType = "software.amazon.awssdk.services.dynamodb.model.TableStatus")
    String TABLE_STATUS = "CamelAwsDdbTableStatus";
    /**
     * The conditions that the item must meet for PutItem, UpdateItem or DeleteItem to change it, as a map of attribute
     * name to ExpectedAttributeValue (the legacy Expected parameter). If the item does not meet them, the operation
     * fails with a ConditionalCheckFailedException.
     */
    @Metadata(description = "The conditions that the item must meet for PutItem, UpdateItem or DeleteItem to change it, as a "
                            + "map of attribute name to ExpectedAttributeValue (the legacy Expected parameter). If the item "
                            + "does not meet them, the operation fails with a ConditionalCheckFailedException.",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.ExpectedAttributeValue>")
    String UPDATE_CONDITION = "CamelAwsDdbUpdateCondition";
    /**
     * The changes that UpdateItem makes to the item, as a map of attribute name to AttributeValueUpdate with the new
     * value and the action: PUT, ADD or DELETE (the legacy AttributeUpdates parameter).
     */
    @Metadata(description = "The changes that UpdateItem makes to the item, as a map of attribute name to "
                            + "AttributeValueUpdate with the new value and the action: PUT, ADD or DELETE (the legacy "
                            + "AttributeUpdates parameter).",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValueUpdate>")
    String UPDATE_VALUES = "CamelAwsDdbUpdateValues";
    /**
     * The keys that BatchGetItems did not read, for example because of throttling or of the size limit of a response,
     * in the form of CamelAwsDdbBatchItems: send them in another BatchGetItems to read them.
     */
    @Metadata(label = "BatchGetItems",
              description = "The keys that BatchGetItems did not read, for example because of throttling or of the size "
                            + "limit of a response, in the form of CamelAwsDdbBatchItems: send them in another BatchGetItems "
                            + "to read them.",
              javaType = "Map<String,software.amazon.awssdk.services.dynamodb.model.KeysAndAttributes>")
    String UNPROCESSED_KEYS = "CamelAwsDdbUnprocessedKeys";
    /**
     * WriteCapacityUnits property of this table. UpdateTable reads it as the write capacity to set, and DescribeTable
     * sets it to the write capacity of the table: remove it before an UpdateTable that follows a DescribeTable, or the
     * UpdateTable sets the capacity the DescribeTable read instead of the writeCapacity option.
     */
    @Metadata(label = "UpdateTable DescribeTable",
              description = "WriteCapacityUnits property of this table. UpdateTable reads it as the write capacity to set, and\n"
                            + "DescribeTable sets it to the write capacity of the table: remove it before an UpdateTable that\n"
                            + "follows a DescribeTable, or the UpdateTable sets the capacity the DescribeTable read instead\n"
                            + "of the writeCapacity option.",
              javaType = "Long")
    String WRITE_CAPACITY = "CamelAwsDdbWriteCapacity";
    /**
     * The PartiQL statement that ExecuteStatement runs. It can have ? placeholders for the values of
     * CamelAwsDdbStatementParameters.
     */
    @Metadata(label = "ExecuteStatement",
              description = "The PartiQL statement that ExecuteStatement runs. It can have ? placeholders for the values of "
                            + "CamelAwsDdbStatementParameters.",
              javaType = "String")
    String STATEMENT = "CamelAwsDdbStatement";
    /**
     * The values of the ? placeholders of the PartiQL statement, in their order in the statement.
     */
    @Metadata(label = "ExecuteStatement",
              description = "The values of the ? placeholders of the PartiQL statement, in their order in the statement.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String STATEMENT_PARAMETERS = "CamelAwsDdbStatementParameters";
    /**
     * The list of PartiQL statements representing the batch to run.
     */
    @Metadata(label = "BatchExecuteStatement",
              description = "The list of PartiQL statements representing the batch to run.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.BatchStatementRequest>")
    String BATCH_STATEMENTS = "CamelAwsDdbBatchStatements";
    /**
     * The items that the PartiQL statement read, each a map of attribute name to AttributeValue. It is one page of the
     * result: see CamelAwsDdbNextToken.
     */
    @Metadata(label = "ExecuteStatement",
              description = "The items that the PartiQL statement read, each a map of attribute name to AttributeValue. It "
                            + "is one page of the result: see CamelAwsDdbNextToken.",
              javaType = "java.util.List<java.util.Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>>")
    String EXECUTE_STATEMENT_ITEMS = "CamelAwsDdbExecuteStatementItems";
    /**
     * The response to each PartiQL statement in the batch.
     */
    @Metadata(label = "BatchExecuteStatement",
              description = "The response to each PartiQL statement in the batch.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.BatchStatementResponse>")
    String BATCH_STATEMENT_RESPONSE = "CamelAwsDdbBatchStatementResponse";
    /**
     * The list of TransactWriteItem objects for a transactional write.
     */
    @Metadata(label = "TransactWriteItems",
              description = "The list of TransactWriteItem objects for a transactional write.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.TransactWriteItem>")
    String TRANSACT_WRITE_ITEMS = "CamelAwsDdbTransactWriteItems";
    /**
     * The client request token of TransactWriteItems, which makes the call idempotent: DynamoDB does not apply again a
     * call with the same token that succeeded within the last 10 minutes.
     */
    @Metadata(label = "TransactWriteItems",
              description = "The client request token of TransactWriteItems, which makes the call idempotent: DynamoDB does "
                            + "not apply again a call with the same token that succeeded within the last 10 minutes.",
              javaType = "String")
    String TRANSACT_CLIENT_REQUEST_TOKEN = "CamelAwsDdbTransactClientRequestToken";
    /**
     * The capacity that TransactWriteItems consumed. It is always an empty list, as the request does not ask DynamoDB
     * for it (ReturnConsumedCapacity).
     */
    @Metadata(label = "TransactWriteItems",
              description = "The capacity that TransactWriteItems consumed. It is always an empty list, as the request does "
                            + "not ask DynamoDB for it (ReturnConsumedCapacity).",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.ConsumedCapacity>")
    String TRANSACT_WRITE_CONSUMED_CAPACITY = "CamelAwsDdbTransactWriteConsumedCapacity";
    /**
     * The item collection metrics of TransactWriteItems. It is always an empty map, as the request does not ask
     * DynamoDB for them (ReturnItemCollectionMetrics).
     */
    @Metadata(label = "TransactWriteItems",
              description = "The item collection metrics of TransactWriteItems. It is always an empty map, as the request "
                            + "does not ask DynamoDB for them (ReturnItemCollectionMetrics).",
              javaType = "java.util.Map<String, java.util.List<software.amazon.awssdk.services.dynamodb.model.ItemCollectionMetrics>>")
    String TRANSACT_WRITE_ITEM_COLLECTION_METRICS = "CamelAwsDdbTransactWriteItemCollectionMetrics";
    /**
     * The list of TransactGetItem objects for a transactional read.
     */
    @Metadata(label = "TransactGetItems",
              description = "The list of TransactGetItem objects for a transactional read.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.TransactGetItem>")
    String TRANSACT_GET_ITEMS = "CamelAwsDdbTransactGetItems";
    /**
     * The items that TransactGetItems read: an ItemResponse for each TransactGetItem of CamelAwsDdbTransactGetItems, in
     * the same order.
     */
    @Metadata(label = "TransactGetItems",
              description = "The items that TransactGetItems read: an ItemResponse for each TransactGetItem of "
                            + "CamelAwsDdbTransactGetItems, in the same order.",
              javaType = "java.util.List<software.amazon.awssdk.services.dynamodb.model.ItemResponse>")
    String TRANSACT_GET_RESPONSE = "CamelAwsDdbTransactGetResponse";
    /**
     * A map of table names to lists of WriteRequest objects for batch writes.
     */
    @Metadata(label = "BatchWriteItems",
              description = "A map of table names to lists of WriteRequest objects for batch writes.",
              javaType = "java.util.Map<String, java.util.List<software.amazon.awssdk.services.dynamodb.model.WriteRequest>>")
    String BATCH_WRITE_ITEMS = "CamelAwsDdbBatchWriteItems";
    /**
     * The write requests that BatchWriteItems did not process, for example because of throttling, in the form of
     * CamelAwsDdbBatchWriteItems: send them in another BatchWriteItems to process them.
     */
    @Metadata(label = "BatchWriteItems",
              description = "The write requests that BatchWriteItems did not process, for example because of throttling, in "
                            + "the form of CamelAwsDdbBatchWriteItems: send them in another BatchWriteItems to process them.",
              javaType = "java.util.Map<String, java.util.List<software.amazon.awssdk.services.dynamodb.model.WriteRequest>>")
    String BATCH_WRITE_UNPROCESSED_ITEMS = "CamelAwsDdbBatchWriteUnprocessedItems";
    /**
     * The filter expression (FilterExpression) that the items that Query or Scan reads must meet to be returned.
     * DynamoDB rejects it in a request that also has a legacy parameter, such as the CamelAwsDdbKeyConditions of Query
     * or CamelAwsDdbScanFilter.
     */
    @Metadata(label = "Query Scan",
              description = "The filter expression (FilterExpression) that the items that Query or Scan reads must meet to "
                            + "be returned. DynamoDB rejects it in a request that also has a legacy parameter, such as the "
                            + "CamelAwsDdbKeyConditions of Query or CamelAwsDdbScanFilter.",
              javaType = "String")
    String FILTER_EXPRESSION = "CamelAwsDdbFilterExpression";
    /**
     * The attribute names of the placeholders (#name) in the filter and projection expressions of Query or Scan, as a
     * map of placeholder to attribute name (ExpressionAttributeNames).
     */
    @Metadata(label = "Query Scan",
              description = "The attribute names of the placeholders (#name) in the filter and projection expressions of "
                            + "Query or Scan, as a map of placeholder to attribute name (ExpressionAttributeNames).",
              javaType = "Map<String, String>")
    String FILTER_EXPRESSION_ATTRIBUTE_NAMES = "CamelAwsDdbFilterExpressionAttributeNames";
    /**
     * The values of the placeholders (:value) in the filter expression of Query or Scan, as a map of placeholder to
     * AttributeValue (ExpressionAttributeValues).
     */
    @Metadata(label = "Query Scan",
              description = "The values of the placeholders (:value) in the filter expression of Query or Scan, as a map of "
                            + "placeholder to AttributeValue (ExpressionAttributeValues).",
              javaType = "Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>")
    String FILTER_EXPRESSION_ATTRIBUTE_VALUES = "CamelAwsDdbFilterExpressionAttributeValues";
    /**
     * The projection expression (ProjectionExpression) of Query or Scan: the attributes to read, separated by commas.
     * If not set, all attributes are read. DynamoDB rejects it in a request that also has a legacy parameter, such as
     * CamelAwsDdbAttributeNames or the CamelAwsDdbKeyConditions of Query.
     */
    @Metadata(label = "Query Scan",
              description = "The projection expression (ProjectionExpression) of Query or Scan: the attributes to read, "
                            + "separated by commas. If not set, all attributes are read. DynamoDB rejects it in a request that "
                            + "also has a legacy parameter, such as CamelAwsDdbAttributeNames or the CamelAwsDdbKeyConditions "
                            + "of Query.",
              javaType = "String")
    String PROJECT_EXPRESSION = "CamelAwsDdbProjectExpression";
}
